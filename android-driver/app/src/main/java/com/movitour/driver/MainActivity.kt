package com.movitour.driver

import android.os.Bundle

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository
import com.movitour.driver.ui.*
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.storage.Storage
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
private data class DriverAccess(@SerialName("id") val driverId: String, val vehiculos_asignados: List<Vehicle> = emptyList())

class MainActivity : androidx.fragment.app.FragmentActivity() {
    internal var incomingRideAlert by mutableStateOf<RideAlertTarget?>(null)
        private set
    internal fun clearIncomingRideAlert() { incomingRideAlert = null }
    internal var incomingNavigationText by mutableStateOf<String?>(null)
        private set
    internal fun clearIncomingNavigationText() { incomingNavigationText = null }
    private fun receiveNavigationShare(intent: android.content.Intent?) {
        if (intent?.action != android.content.Intent.ACTION_SEND || intent.type != "text/plain") return
        incomingNavigationText = runCatching { intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT)?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length<=2000 } }.getOrNull()
        intent.removeExtra(android.content.Intent.EXTRA_TEXT)
    }

    private fun receiveRideAlert(intent: android.content.Intent?) {
        val target = RideAlertTarget.from(intent, allowExpired = true) ?: return
        incomingRideAlert = target
        intent?.removeExtra("rideId")
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveRideAlert(intent)
        receiveNavigationShare(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        receiveRideAlert(intent)
        receiveNavigationShare(intent)
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF112A49), secondary = Color(0xFFFFCF27), background = Color.White, surface = Color.White)) { DriverApp(incomingRideAlert, ::clearIncomingRideAlert, incomingNavigationText, ::clearIncomingNavigationText) } }
    }
}

@Composable
private fun DriverApp(rideAlert: RideAlertTarget?, clearRideAlert: () -> Unit, sharedNavigationText: String?, clearSharedNavigation: () -> Unit) {
    var emailAddress by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val publicKey = BuildConfig.MOVITOUR_KEY.ifBlank { "sb_publishable_LmiQoEOP9xuBuvcvSZHhIg_xwDYVC61" }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var session by remember { mutableStateOf<Pair<DispatchRideRepository, String>?>(null) }
    var acceptedRideHandoff by remember(session) { mutableStateOf<String?>(null) }
    val offeredRideIds = remember(session) { mutableSetOf<String>() }
    val deadlines = remember(session) { mutableMapOf<String,Long>() }
    val availabilityContext = androidx.compose.ui.platform.LocalContext.current
    val relaunchState = remember(session) { session?.let { (_, driver) ->
        com.movitour.driver.data.RelaunchAlertState(availabilityContext.getSharedPreferences("driver-relaunch-alerts", android.content.Context.MODE_PRIVATE), driver)
    } }
    val availabilityPrefs = availabilityContext
        .getSharedPreferences("driver-availability", android.content.Context.MODE_PRIVATE)
    val pauseKey = session?.second?.let { "paused:" + it }
    var driverPaused by remember(pauseKey) { mutableStateOf(pauseKey?.let { availabilityPrefs.getBoolean(it, false) } ?: false) }
    val pauseUntilKey = pauseKey?.let { "$it:until" }
    var pauseUntil by remember(pauseUntilKey) {
        mutableStateOf(pauseUntilKey?.let { availabilityPrefs.getLong(it, 0L).takeIf { value -> value > 0 } }
            ?.let { java.time.Instant.ofEpochMilli(it) })
    }
    var pauseBusy by remember(session) { mutableStateOf(false) }
    var pauseRevision by remember(session) { mutableIntStateOf(0) }
    var pauseError by remember(session) { mutableStateOf<String?>(null) }
    fun savePause(paused: Boolean, until: java.time.Instant?) {
        driverPaused = paused
        pauseUntil = until
        pauseKey?.let { key ->
            val edit = availabilityPrefs.edit().putBoolean(key, paused)
            pauseUntilKey?.let { if (until == null) edit.remove(it) else edit.putLong(it, until.toEpochMilli()) }
            edit.apply()
        }
    }
    LaunchedEffect(session, pauseUntil) {
        val end = pauseUntil ?: return@LaunchedEffect
        while (true) {
            val remaining = java.time.Duration.between(java.time.Instant.now(), end).toMillis()
            if (remaining <= 0L) break
            kotlinx.coroutines.delay(remaining.coerceAtMost(5000L))
        }
        savePause(false, null)
    }
    var offersSyncError by remember(session) { mutableStateOf<String?>(null) }
    var checkoutSupported by remember(session) { mutableStateOf<Boolean?>(null) }
    var fleetSafetySupported by remember(session) { mutableStateOf(false) }
    var accountClient by remember { mutableStateOf<io.github.jan.supabase.SupabaseClient?>(null) }
    var destination by remember { mutableStateOf(DriverDestination.Online) }
    var assignmentCancellationDraft by remember { mutableStateOf<String?>(null) }
    var fleet by remember { mutableStateOf(emptyList<Vehicle>()) }
    val pageScroll = rememberScrollState()
    LaunchedEffect(destination, session) { pageScroll.scrollTo(0) }
    var returnToMapRequest by remember(session) { mutableIntStateOf(0) }
    val goOnline = { destination = DriverDestination.Online }
    LaunchedEffect(sharedNavigationText,session?.second) {
        if(sharedNavigationText!=null) {
            if(session==null) {
                android.widget.Toast.makeText(availabilityContext,"Inicia sesión y pega la ubicación desde Navegar. No se guardó el enlace.",android.widget.Toast.LENGTH_LONG).show()
                clearSharedNavigation()
            } else goOnline()
        }
    }
    LaunchedEffect(session, rideAlert) {
        if (session != null && rideAlert != null) {
            goOnline()
            returnToMapRequest++
        }
    }
    androidx.activity.compose.BackHandler(session != null && destination != DriverDestination.Online, goOnline)
    var logoutAction by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val quick = remember { QuickAccess(availabilityContext as MainActivity) }
    var enrollQuick by remember { mutableStateOf(false) }
    var passwordLoginAt by remember { mutableLongStateOf(0L) }
    var recovering by remember { mutableStateOf(false) }
    fun enter(refresh: String?, phone: String?, code: String?) {
        if (busy || session != null) return
        busy = true
        error = null
        recovering = refresh != null
        val loginEmail = emailAddress.trim()
        val loginPassword = secret
        scope.launch {
            var authenticated = false
            var pendingClient: io.github.jan.supabase.SupabaseClient? = null
            try {
                val client = createSupabaseClient(
                    supabaseUrl = AUTH_HOST,
                    supabaseKey = publicKey.trim()
                ) {
                    install(Auth) {
                        autoLoadFromStorage = false
                        autoSaveToStorage = false
                        alwaysAutoRefresh = true
                        // Keep the SDK retry job alive across background/foreground transitions.
                        enableLifecycleCallbacks = false
                    }
                    install(Postgrest)
                    install(Storage)
                }
                pendingClient = client
                client.auth.awaitInitialization()
                when {
                    refresh != null -> {
                        val renewed = client.auth.refreshSession(refresh)
                        // A successful exchange can invalidate the previous token, even if loading
                        // the profile later fails. Keep the replacement before the next request.
                        quick.saveRenewal(renewed.refreshToken)
                        client.auth.importSession(renewed)
                    }
                    phone != null && code != null -> client.auth.verifyPhoneOtp(
                        io.github.jan.supabase.auth.OtpType.Phone.SMS, phone, code)
                    else -> client.auth.signInWith(Email) {
                        email = loginEmail
                        password = loginPassword
                    }
                }
                checkNotNull(client.auth.currentSessionOrNull()) { "Sesión no disponible" }
                authenticated = true
                val access = client.postgrest.rpc("movitour_conductor", buildJsonObject {
                    put("accion", "resumen")
                    put("datos", buildJsonObject { put("modo", "portal") })
                }).decodeAs<DriverAccess>()
                if (refresh != null && !quick.matches(access.driverId)) {
                    quick.clear()
                    error = "La cuenta de conductor cambió. Ingresa con tu correo y vuelve a activar la huella."
                } else if (access.driverId.isBlank()) {
                    error = "La cuenta necesita un acceso activo de conductor."
                } else {
                    secret = ""
                    if (refresh == null) {
                        try {
                            val token = checkNotNull(client.auth.currentSessionOrNull()).refreshToken
                            when {
                                enrollQuick -> {
                                    quick.activate(access.driverId, token)
                                    android.widget.Toast.makeText(availabilityContext, "Huella activada. Al volver, toca Huella.", android.widget.Toast.LENGTH_LONG).show()
                                }
                                quick.matches(access.driverId) -> quick.rotate(access.driverId, token)
                                else -> quick.clear()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            quick.clear()
                            android.widget.Toast.makeText(availabilityContext, "Huella sin activar. Comprueba la biometría de Android y vuelve a intentarlo al ingresar.", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                    passwordLoginAt = if (refresh == null && phone == null) android.os.SystemClock.elapsedRealtime() else 0L
                    enrollQuick = false
                    logoutAction = { quick.clear(); client.auth.signOut() }
                    accountClient = client
                    pendingClient = null
                    fleet = access.vehiculos_asignados
                    scope.launch {
                        try {
                            val vehicles = client.postgrest.rpc("movitour_mis_vehiculos_mapa").decodeList<Vehicle>()
                            if (accountClient === client && vehicles.isNotEmpty()) {
                                val registered = access.vehiculos_asignados.associateBy { it.placa?.trim()?.uppercase(java.util.Locale.ROOT) }
                                fleet = vehicles.map { vehicle ->
                                    val details = vehicle.placa?.trim()?.uppercase(java.util.Locale.ROOT)?.let(registered::get)
                                    if (vehicle.unidadValor == null && details?.unidadValor != null)
                                        vehicle.copy(unidadValor = details.unidadValor) else vehicle
                                }
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { /* Conservar las placas del resumen. */ }
                    }
                    goOnline()
                    session = DispatchRideRepository(client, availabilityContext.getSharedPreferences("early_trip", 0)) to access.driverId
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (ex: Exception) {
                val expired = refresh != null && ex is AuthRestException && ex.errorCode in setOf(
                    AuthErrorCode.RefreshTokenAlreadyUsed, AuthErrorCode.RefreshTokenNotFound,
                    AuthErrorCode.SessionExpired, AuthErrorCode.SessionNotFound)
                if (expired) {
                    quick.clear()
                    enrollQuick = true
                }
                val detail = ex.message.orEmpty().lowercase()
                error = when {
                    expired -> "Tu sesión venció. Ingresa una vez con correo y contraseña y confirma tu huella."
                    refresh != null && authenticated -> "No se pudo cargar tu perfil. Vuelve a tocar Huella para reintentar."
                    authenticated -> "Identidad confirmada, pero no se pudo verificar el acceso de conductor. Contacta al administrador."
                    refresh != null -> "No se pudo conectar con tu cuenta. Revisa la conexión y vuelve a tocar Huella."
                    phone != null -> "No se pudo verificar el código. Revisa si venció o intenta de nuevo."
                    "invalid_credentials" in detail || "invalid login credentials" in detail -> "Correo o contraseña incorrectos."
                    "email_not_confirmed" in detail || "email not confirmed" in detail -> "Confirma tu correo antes de ingresar."
                    else -> "No se pudo autenticar. Comprueba la conexión o intenta ingresar en el portal web."
                }
            } finally {
                pendingClient?.let { unused ->
                    unused.auth.stopAutoRefreshForCurrentSession()
                    runCatching { unused.close() }
                }
                recovering = false
                busy = false
            }
        }
    }

    var reconnecting by remember { mutableStateOf(false) }
    LaunchedEffect(session, reconnecting) {
        val active = session ?: return@LaunchedEffect
        if (!reconnecting) {
            try {
                val revision = pauseRevision
                val end = active.first.timedPause(null)?.takeIf { it.isAfter(java.time.Instant.now()) }
                if (session === active && !pauseBusy && revision == pauseRevision) savePause(end != null, end)
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (_: Exception) { /* Keep the confirmed local setting while reconnecting. */ }
        }
    }
    LaunchedEffect(session, reconnecting) {
        val active = session ?: return@LaunchedEffect
        if (reconnecting) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.withTimeoutOrNull(7_000L) { active.first.supportsDispatchStep("viper_cierres_pendientes_v2") }
                ?.let { checkoutSupported = it }
            kotlinx.coroutines.withTimeoutOrNull(7_000L) { active.first.supportsDispatchStep("viper_listar_avisos_seguridad") }
                ?.let { fleetSafetySupported = it }
            kotlinx.coroutines.delay(60_000)
        }
    }
    DisposableEffect(accountClient) {
        val owned = accountClient
        onDispose { owned?.auth?.stopAutoRefreshForCurrentSession() }
    }
    LaunchedEffect(accountClient) {
        reconnecting = false
        val activeClient = accountClient ?: return@LaunchedEffect
        activeClient.auth.sessionStatus.collect { status ->
            if (accountClient !== activeClient) return@collect
            reconnecting = status is SessionStatus.RefreshFailure || (status is SessionStatus.Initializing && activeClient.auth.currentSessionOrNull() == null)
            if (status is SessionStatus.Authenticated && quick.exists()) {
                session?.second?.let { driver ->
                    runCatching { quick.rotate(driver, status.session.refreshToken) }
                        .onFailure { quick.clear(); error = "Vuelve a activar la huella en tu próximo ingreso." }
                }
            }
            if (status is SessionStatus.NotAuthenticated) {
                kotlinx.coroutines.delay(1500)
                if (accountClient !== activeClient || activeClient.auth.sessionStatus.value !is SessionStatus.NotAuthenticated) return@collect
                reconnecting = false
                session?.first?.let { DispatchLocationService.stop(availabilityContext,it) }
                quick.clear()
                session = null
                accountClient = null
                logoutAction = null
                goOnline()
                error = "Tu sesión terminó. Inicia sesión nuevamente para consultar tus servicios."
            }
        }
    }

    val fleetSafetySender: (suspend () -> Boolean)? = session?.first?.takeIf { fleetSafetySupported }?.let { repo ->
        val send: suspend () -> Boolean = { repo.sendFleetSafetyAlert() }
        send
    }
    DriverDrawer(destination, session != null, accountClient, session?.second, onSelect = {
        when (it) {
            DriverDestination.Logout -> confirmLogout = true
            DriverDestination.Home, DriverDestination.Online -> {
                goOnline()
                returnToMapRequest++
            }
            else -> destination = it
        }
    }, sendFleetSafetyAlert = fleetSafetySender) { openMenu ->
    val chatPage = session != null && destination in listOf(DriverDestination.Chat, DriverDestination.PassengerChat)
    Scaffold(topBar = {
        if (session != null && !chatPage) {
            DriverTopBar(openMenu, destination == DriverDestination.Passenger || destination == DriverDestination.PassengerChat)
        }
    }) { padding ->
        val fixedInbox = session != null && destination in listOf(DriverDestination.Online, DriverDestination.Chat, DriverDestination.PassengerChat)
        val scrollModifier = if (fixedInbox) Modifier.fillMaxHeight() else Modifier.verticalScroll(pageScroll)
        Column(
            Modifier.padding(padding).fillMaxWidth().padding(if (session == null) 20.dp else if (chatPage) 0.dp else 10.dp).then(scrollModifier),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val current = session
            if (current != null) {
                if (fleetSafetySupported) FleetSafetyInbox(current.first, current.second, !reconnecting && !busy, showBanner = !chatPage)
                val gpsPermissionFlow = com.movitour.driver.ui.DispatchGpsConsent(current.first, current.second, driverPaused, !reconnecting && !busy)
                val street = current.first.street
                LaunchedEffect(street) {
                    while (!street.request(availabilityContext,"estado")) kotlinx.coroutines.delay(15000L)
                    while (true) {
                        street.tick(availabilityContext)
                        kotlinx.coroutines.delay(1000L)
                    }
                }
                ShiftAlerts(current.first, current.second, offeredRideIds, deadlines,
                    paused = driverPaused || street.active, sessionReady = !reconnecting && !busy, showPrompt = !gpsPermissionFlow,
                    onAvailabilityError = { offersSyncError = it }, relaunchState = relaunchState, onlineScreen = destination == DriverDestination.Online)
                if (reconnecting) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Intentando recuperar la sesión. Verifica tu conexión a Internet.", color = Color(0xFF52677E))
                    OutlinedButton(onClick = {
                        val previous = accountClient
                        previous?.auth?.stopAutoRefreshForCurrentSession()
                        val previousRepository = session?.first
                        session = null
                        accountClient = null
                        logoutAction = null
                        confirmLogout = false
                        fleet = emptyList()
                        secret = ""
                        reconnecting = false
                        error = "Ingresa tu contraseña para iniciar una nueva sesión."
                        goOnline()
                        scope.launch {
                            previousRepository?.let { DispatchLocationService.stop(availabilityContext,it) }
                            previous?.close()
                        }
                    }) { Text("Volver a iniciar sesión") }
                }
                if (destination == DriverDestination.Assigned) {
                    OutlinedButton(onClick = { destination = DriverDestination.Profile }, modifier = Modifier.fillMaxWidth()) {
                        Text("Mi perfil")
                    }
                }
                when (destination) {
                    DriverDestination.Passenger -> PassengerScreen(accountClient, goOnline) { destination = DriverDestination.PassengerChat }
                    DriverDestination.Chat -> TripChat(accountClient, false, exit = {
                        assignmentCancellationDraft = null
                        goOnline()
                    }, dispatchDraft = assignmentCancellationDraft)
                    DriverDestination.PassengerChat -> TripChat(accountClient, true) { destination = DriverDestination.Passenger }
                    DriverDestination.Profile -> accountClient?.let {
                        LinkWhatsApp(it, publicKey, passwordLoginAt)
                        DriverProfileScreen(it, current.second, goOnline)
                    }
                    DriverDestination.Referrals -> DriverReferralsPanel()
                    DriverDestination.Account -> accountClient?.let { FinanceScreen(it) }
                    else -> key(destination) {
                        DispatchInbox(current.first, current.second,
                            modifier = if (fixedInbox) Modifier.weight(1f) else Modifier,
                            onReturnToOnline = if (destination == DriverDestination.Online) null else goOnline,
                            acceptedFromAnotherScreen = if (destination == DriverDestination.Online) acceptedRideHandoff else null,
                            onAcceptedFromAnotherScreen = if (destination == DriverDestination.Online) null else { id ->
                                acceptedRideHandoff = id
                                goOnline()
                            },
                            onAcceptanceHandoffShown = { acceptedRideHandoff = null },
                            page = destination, vehicles = fleet, offeredRideIds = offeredRideIds, deadlines = deadlines,
                            returnToMapRequest = returnToMapRequest,
                            alertRideId = rideAlert?.id?.takeIf { destination == DriverDestination.Online },
                            alertExpiry = rideAlert?.expiresAt ?: 0L,
                            alertWasScheduled = rideAlert?.scheduled == true,
                            alertRelaunchEvent = rideAlert?.relaunchEvent, relaunchState = relaunchState,
                            onAlertHandled = clearRideAlert,
                            sharedNavigationText = sharedNavigationText?.takeIf { destination == DriverDestination.Online },
                            onSharedNavigationHandled = clearSharedNavigation,
                            checkoutSupported = checkoutSupported,
                            onDispatchChat = { destination = DriverDestination.Chat },
                            onRequestActiveCancellation = { draft ->
                                assignmentCancellationDraft = draft
                                destination = DriverDestination.Chat
                            },
                            showDispatchGpsSharing = destination == DriverDestination.Online,
                            locationConsentManaged = true,
                            driverPaused = driverPaused,
                            offersSyncError = offersSyncError,
                            timedPauseUntil = pauseUntil,
                            timedPauseBusy = pauseBusy,
                            timedPauseError = pauseError,
                            onTimedPause = { minutes ->
                                if (!pauseBusy) {
                                    pauseRevision++
                                    pauseBusy = true
                                    pauseError = null
                                    scope.launch {
                                        try {
                                            val end = kotlinx.coroutines.withTimeout(9_000L) { current.first.timedPause(minutes) }
                                            if (minutes != 0 && end == null) kotlin.error("Pausa no confirmada")
                                            if (session === current) savePause(minutes != 0, end)
                                        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                                            if (session === current) pauseError = "Despacho no respondió. Intenta de nuevo."
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                          catch (_: Exception) {
                                            if (session === current) pauseError = "No se confirmó el cambio en Despacho. Inténtalo de nuevo."
                                        } finally {
                                            if (session === current) pauseBusy = false
                                        }
                                    }
                                }
                            })
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (confirmLogout) AlertDialog(onDismissRequest = { confirmLogout = false }, containerColor = Color.White, titleContentColor = Color(0xFF112A49), textContentColor = Color(0xFF48566A), icon = { Surface(shape = androidx.compose.foundation.shape.CircleShape, color = Color(0xFFFFF1C0)) { Text("↪", modifier = Modifier.padding(14.dp), color = Color(0xFF112A49), style = MaterialTheme.typography.headlineMedium) } }, title = { Text("¿Cerrar sesión?", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }, text = { Text("Al cerrar sesión también se elimina el acceso con huella de este teléfono.") }, confirmButton = { Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF112A49), contentColor = Color.White), onClick = { confirmLogout = false; busy = true; error = null; scope.launch { try { DispatchLocationService.stop(availabilityContext,current.first); if (driverPaused) { try { kotlinx.coroutines.withTimeoutOrNull(3000) { current.first.timedPause(0) } } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) {} }; try { current.first.sharedOffersOnline(false) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) {} ; logoutAction?.invoke(); savePause(false, null); session = null; accountClient = null; goOnline(); fleet = emptyList(); logoutAction = null; secret = "" } catch (cancelled: CancellationException) { throw cancelled } catch (ex: Exception) { error = "No se pudo cerrar la sesión. Intenta nuevamente." } finally { busy = false } } }) { Text("Cerrar sesión") } }, dismissButton = { OutlinedButton(onClick = { confirmLogout = false }) { Text("Cancelar") } })
            } else {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        com.movitour.driver.ui.MovitourLogo()


                    }
                }
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("ACCESO DE CONDUCTORES", style = MaterialTheme.typography.labelMedium, color = Color(0xFF52677E), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text("Bienvenido a Movitour", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF112A49), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("Ingresa a tu cuenta para gestionar tus servicios.", color = Color(0xFF52677E), style = MaterialTheme.typography.bodyMedium)
                HorizontalDivider(color = Color(0xFFE4EAF1))
                AccessOptions(quick, publicKey, busy, enrollQuick, { enrollQuick = it; error = null }, ::enter)
                if (recovering) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Huella verificada. Abriendo tus carreras…")
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedTextField(emailAddress, { emailAddress = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Correo electrónico") }, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(secret, { secret = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Contraseña") }, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Ocultar" else "Ver") } })
                val context = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://viper.moviturs.com/conductores"))) }) { Text("¿Olvidaste tu contraseña?") }
                Button(modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFCF27), contentColor = Color(0xFF112A49), disabledContainerColor = Color(0xFFFFE8A0), disabledContentColor = Color(0xFF48566A)), enabled = !busy && emailAddress.isNotBlank() && secret.isNotEmpty(), onClick = {
                    enter(null,null,null)
                }) { Text(if (busy) "Ingresando…" else "Iniciar sesión", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
                    }
                }
                Text("Oficina Digital Segura", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color(0xFF112A49), style = MaterialTheme.typography.labelLarge)
                Text("Movitour · Transporte ejecutivo y turismo", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color(0xFF52677E), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    }
}

@Composable
private fun FinanceScreen(client: io.github.jan.supabase.SupabaseClient) {
    var report by remember(client) { mutableStateOf<kotlinx.serialization.json.JsonObject?>(null) }
    var error by remember(client) { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var filter by remember(client) { mutableStateOf("Estado de cuenta") }
    var fromDate by remember(client) { mutableStateOf("") }
    var toDate by remember(client) { mutableStateOf("") }
    var appliedPeriod by remember(client) { mutableStateOf<Pair<String, String>?>(null) }
    val navy = Color(0xFF112A49)
    val yellow = Color(0xFFFFCF27)
    LaunchedEffect(client, retry, appliedPeriod) {
        report = null
        error = false
        try {
            checkNotNull(client.auth.currentSessionOrNull()) { "Sesión no disponible" }
            report = client.postgrest.rpc("movitour_conductor", buildJsonObject {
                put("accion", "resumen")
                put("datos", buildJsonObject { put("modo", "portal"); appliedPeriod?.let { (from, to) -> put("desde", from); put("hasta", to) } })
            }).decodeAs<kotlinx.serialization.json.JsonObject>()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (ex: Exception) { error = true }
    }
    Text("Mi cuenta financiera", style = MaterialTheme.typography.headlineSmall)
    val validPeriod = runCatching { java.time.LocalDate.parse(fromDate) <= java.time.LocalDate.parse(toDate) }.getOrDefault(false)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FinanceDateField("Desde", fromDate, Modifier.weight(1f), maximum = toDate) { fromDate = it }
        FinanceDateField("Hasta", toDate, Modifier.weight(1f), minimum = fromDate) { toDate = it }
    }
    if (fromDate.isNotBlank() && toDate.isNotBlank() && !validPeriod) Text("La fecha final debe ser igual o posterior a la inicial.", color = MaterialTheme.colorScheme.error)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { appliedPeriod = fromDate to toDate; retry++ }, enabled = validPeriod) { Text("Consultar período") }
        TextButton(onClick = { fromDate = ""; toDate = ""; appliedPeriod = null; retry++ }) { Text("Restablecer") }
    }
    Button(onClick = { retry++ }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = navy)) { Text("Actualizar cuenta") }
    val options = listOf("Estado de cuenta", "Vouchers", "Liquidaciones", "Anticipos", "Multas y descuentos")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(selected = filter == option, onClick = { filter = option; if (option == "Estado de cuenta") retry++ }, label = { Text(option, maxLines = 1) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = navy, selectedLabelColor = Color.White, labelColor = navy))
        }
    }
    Text(filter, style = MaterialTheme.typography.titleLarge, color = navy)
    if (error) Text("No se pudo consultar tu cuenta.", color = MaterialTheme.colorScheme.error)
    val data = report
    if (data == null && !error) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Consultando cuenta financiera…") }
    if (data != null) {
        fun field(o: kotlinx.serialization.json.JsonObject, k: String) =
            (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeUnless { it == "null" } ?: "—"
        fun money(o: kotlinx.serialization.json.JsonObject, k: String) =
            field(o,k).toBigDecimalOrNull()?.setScale(2, java.math.RoundingMode.HALF_UP)?.let { "USD " + it.toPlainString() } ?: "—"
        Text("Período: " + financeDisplayDate(field(data,"desde")) + " a " + financeDisplayDate(field(data,"hasta")))
        if (filter == "Estado de cuenta") {
            for ((label,key) in listOf("Saldo anterior" to "saldo_inicial", "Carreras finalizadas" to "carreras_periodo", "Ajustes a favor" to "ajustes", "Descuentos y cobros" to "deducciones", "Saldo" to "saldo")) {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (key == "saldo") navy else Color(0xFFEAF2FC), contentColor = if (key == "saldo") Color.White else navy)) { Column(Modifier.padding(12.dp)) { Text(label); Text(money(data,key), style = MaterialTheme.typography.titleLarge) } }
            }
        }
        val vouchers = (data["vouchers"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it as? kotlinx.serialization.json.JsonObject }.orEmpty()
        val source = data[if (filter == "Vouchers") "carreras" else "movimientos"] as? kotlinx.serialization.json.JsonArray
        val rows = source?.mapNotNull { it as? kotlinx.serialization.json.JsonObject }?.filter { row ->
            when (filter) {
                "Vouchers" -> field(row,"forma_pago") != "efectivo" && (field(row,"forma_pago") == "mensual_factura" || vouchers.any { field(it,"carrera") == field(row,"id") })
                "Liquidaciones" -> field(row,"clase") == "liquidacion"
                "Anticipos" -> field(row,"clase") == "anticipo"
                "Multas y descuentos" -> field(row,"clase") in listOf("multa","descuento")
                else -> true
            }
        }
        if (source == null) Text("Información no disponible.")
        else if (rows.isNullOrEmpty()) Text("Sin registros en este período.")
        else {
            for (row in rows.take(1000)) {
                val companyNumber = if (filter == "Vouchers") field(row,"numero") else "—"
                val tint = if (companyNumber != "—" && companyNumber.contains("-")) com.movitour.driver.ui.rideCompanyTint(companyNumber) else Color(0xFFF0F4F9)
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = tint, contentColor = navy)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (filter == "Vouchers") field(row,"numero") else field(row,"clase").replace('_',' '), style = MaterialTheme.typography.titleMedium)
                        Text(com.movitour.driver.ui.ecuadorRideDate(financeDisplayDate(field(row,"fecha"))))
                        if (filter == "Vouchers") {
                            Text("Carrera: " + field(row,"estado"))
                            val v = vouchers.firstOrNull { field(it,"carrera") == field(row,"id") && field(it,"estado") != "anulado" } ?: vouchers.firstOrNull { field(it,"carrera") == field(row,"id") }
                            Text("Voucher: " + (v?.let { field(it,"estado") } ?: "Sin validación registrada"))
                        } else Text(field(row,"concepto"))
                        Text(money(row,"valor"))
                    }
                }
            }
            if (rows.size > 1000) Text("Se muestran los primeros 1000 registros.")
        }
    }
}

private fun financeDisplayDate(value: String): String = runCatching {
    java.time.LocalDate.parse(value).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
}.getOrDefault(value)

@Composable
private fun FinanceDateField(label: String, value: String, modifier: Modifier = Modifier, minimum: String = "", maximum: String = "", onSelected: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val navy = Color(0xFF112A49)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = navy, style = MaterialTheme.typography.labelMedium)
        OutlinedButton(
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            onClick = {
                val min = runCatching { java.time.LocalDate.parse(minimum) }.getOrNull()
                val max = runCatching { java.time.LocalDate.parse(maximum) }.getOrNull()
                var initial = runCatching { java.time.LocalDate.parse(value) }.getOrElse { java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil")) }
                if (min != null && initial.isBefore(min)) initial = min
                if (max != null && initial.isAfter(max)) initial = max
                val dialog = android.app.DatePickerDialog(context, { _, year, month, day ->
                    onSelected(java.time.LocalDate.of(year, month + 1, day).toString())
                }, initial.year, initial.monthValue - 1, initial.dayOfMonth)
                fun millis(date: java.time.LocalDate): Long = date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                min?.let { dialog.datePicker.minDate = millis(it) }
                max?.let { dialog.datePicker.maxDate = millis(it) }
                dialog.show()
            }
        ) { Text(if (value.isBlank()) "Elegir fecha" else financeDisplayDate(value), color = navy, maxLines = 1) }
    }
}

@Composable
private fun DriverReferralsPanel() {
    val navy = Color(0xFF112A49)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White, contentColor = navy)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            com.movitour.driver.ui.MovitourLogo()
            Text("Mis referidos", style = MaterialTheme.typography.headlineSmall)
            Text("Programa de referidos Movitour")
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    Text("Ingresa con tu cuenta en el portal de Viper para registrar y consultar referidos.")
    Button(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://viper.moviturs.com/referidos"))) }) {
        Text("Abrir mis referidos")
    }
}
