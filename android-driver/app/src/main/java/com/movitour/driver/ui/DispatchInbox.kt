package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movitour.driver.data.DispatchRideRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Wires the incoming ride screen to the real dispatch read repository.
 * Requires the authenticated driver's ID resolved server-side and RLS in Supabase.
 */
@Composable
fun DispatchInbox(
    repository: DispatchRideRepository,
    authenticatedDriverId: String,
    modifier: Modifier = Modifier,
    onReturnToOnline: (() -> Unit)? = null,
    page: DriverDestination = DriverDestination.Online,
    vehicles: List<Vehicle> = emptyList()
) {
    var rides by remember { mutableStateOf<List<AssignedRide>>(emptyList()) }
    var history by remember { mutableStateOf<List<com.movitour.driver.data.PortalRide>>(emptyList()) }
    var historyError by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(page == DriverDestination.History) }
    var period by remember { mutableStateOf("Hoy") }
    var today by remember { mutableStateOf(java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil"))) }
    LaunchedEffect(Unit) { while (true) { today = java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil")); kotlinx.coroutines.delay(30000) } }
    var archiveMonth by remember { mutableStateOf(java.time.YearMonth.now(java.time.ZoneId.of("America/Guayaquil")).minusMonths(1)) }
    var historyLoading by remember { mutableStateOf(true) }
    var historyRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(repository, showHistory, historyRefresh, period, today, archiveMonth) {
        if (showHistory) {
            historyError = false
            historyLoading = true
            try {
                val from = when (period) { "Hoy" -> today; "Esta semana" -> today.with(java.time.DayOfWeek.MONDAY); "Este mes" -> today.withDayOfMonth(1); else -> archiveMonth.atDay(1) }
                val to = if (period == "Historial anterior") archiveMonth.atEndOfMonth() else today
                history = repository.portalHistory(from, to)
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { historyError = true }
            finally { historyLoading = false }
        }
    }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var acceptingRideId by remember { mutableStateOf<String?>(null) }
    var acceptanceMessage by remember { mutableStateOf<String?>(null) }
    var acceptanceError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(repository, authenticatedDriverId, refresh) {
        loading = true
        var knownPending: Set<String>? = null
        while (true) {
            try {
                val latest = repository.assignedRides(authenticatedDriverId)
                val pending = latest.filter { it.status == RideStatus.PENDING }.map { it.id }.toSet()
                if (knownPending != null && (pending - knownPending).isNotEmpty()) {
                    acceptanceMessage = "Nueva carrera asignada."
                    try {
                        val tone = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 80)
                        try {
                            tone.startTone(android.media.ToneGenerator.TONE_PROP_ACK, 500)
                            kotlinx.coroutines.delay(550)
                        } finally {
                            tone.release()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep the visual alert even if audio is unavailable.
                    }
                }
                knownPending = pending
                if (acceptingRideId == null) rides = latest
                error = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                error = "No se pudieron consultar las carreras. Verifica tu conexión y permisos."
            } finally {
                loading = false
            }
            kotlinx.coroutines.delay(10000)
        }
    }

    var now by remember { mutableStateOf(java.time.Instant.now()) }
    LaunchedEffect(Unit) { while (true) { now = java.time.Instant.now(); kotlinx.coroutines.delay(1000) } }
    var showScheduled by remember { mutableStateOf(false) }
    val returnToRides: () -> Unit = {
        showScheduled = false
        onReturnToOnline?.invoke()
    }
    val canReturn = showScheduled || onReturnToOnline != null
    androidx.activity.compose.BackHandler(enabled = canReturn, onBack = returnToRides)
    val scheduledRides = rides.filter { isScheduledRide(it, now) }.sortedBy { it.requestedTime }
    val activeRides = rides.filter { (it.status == RideStatus.PENDING || it.status == RideStatus.ACCEPTED || it.status == RideStatus.BOARDED) && !isScheduledRide(it, now) }
    val visibleRides = if (page == DriverDestination.Alerts) rides.filter { it.status == RideStatus.PENDING } else if (showScheduled) scheduledRides else activeRides
    val periodStart = when (period) { "Hoy" -> today; "Esta semana" -> today.with(java.time.DayOfWeek.MONDAY); "Este mes" -> today.withDayOfMonth(1); else -> archiveMonth.atDay(1) }
    val periodEnd = if (period == "Historial anterior") archiveMonth.atEndOfMonth() else today
    val historicalRides = history.filter { ride ->
        val date = rideLocalDay(ride.date)
        ride.status.lowercase() in setOf("finalizada", "cancelada", "anulada", "terminada", "rechazada") && date != null && !date.isBefore(periodStart) && !date.isAfter(periodEnd)
    }.sortedByDescending { it.date }
    val navy = Color(0xFF112A49)
    val yellow = Color(0xFFFFCF27)
    val fixedGpsPage = page == DriverDestination.Online
    BoxWithConstraints(modifier.fillMaxWidth()) {
    val mapHeight = if (maxHeight == Dp.Infinity) 316.dp else
        minOf(maxHeight * 0.57f, 440.dp, (maxHeight - 220.dp).coerceAtLeast(88.dp)).coerceAtLeast(88.dp)
    Column(modifier = if (fixedGpsPage) Modifier.fillMaxSize() else Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (canReturn && !fixedGpsPage) {
            Button(
                onClick = returnToRides,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = yellow)
            ) {
                Text("← Volver a Carreras en línea")
            }
        }
        if (page != DriverDestination.History) {
        if (page == DriverDestination.Home) {
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MovitourLogo()

                Text("Panel del conductor", color = navy, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F4F9))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mis servicios asignados", style = MaterialTheme.typography.titleLarge, color = navy)
                Text(if (loading) "Consultando servicios…" else if (error != null) "Consulta no disponible" else "${activeRides.size} servicios activos", color = navy)
                Button(onClick = { refresh++; historyRefresh++ }, enabled = !loading && acceptingRideId == null, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = navy)) { Text("Actualizar servicios", maxLines = 1) }
            }
        }
        }
        if (page == DriverDestination.Alerts) {
            Text("Notificaciones", style = MaterialTheme.typography.headlineSmall)
            Text("Servicios pendientes de aceptación")
        } else if (fixedGpsPage) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (!showScheduled) {
                    RideNavButton("En Línea", active = true, modifier = Modifier.weight(1f)) { showScheduled = false }
                }
                RideNavButton("Programadas", active = showScheduled, modifier = Modifier.weight(1f)) { showScheduled = true }
                if (showScheduled) {
                    RideNavButton("Volver", modifier = Modifier.weight(1f), onClick = returnToRides)
                }
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = navy, selectedLabelColor = Color.White)
            FilterChip(selected = !showScheduled, onClick = { showScheduled = false }, label = { Text(if (page == DriverDestination.Online) "Carreras en línea" else "Activas (" + activeRides.size + ")") }, modifier = Modifier.weight(1f), colors = colors)
            FilterChip(selected = showScheduled, onClick = { showScheduled = true }, label = { Text("Programadas (" + scheduledRides.size + ")") }, modifier = Modifier.weight(1f), colors = colors)
        }
        if (!showScheduled && fixedGpsPage) IntegratedDriverGps(vehicles, mapHeight)
        }
        val ridesArea = if (fixedGpsPage) {
            Modifier.weight(1f).clipToBounds().verticalScroll(rememberScrollState())
        } else Modifier
        Column(Modifier.fillMaxWidth().then(ridesArea), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (page != DriverDestination.History) {
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (error != null) {
            Text(error!!, color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { refresh++ }) { Text("Reintentar consulta") }
        }
        acceptanceMessage?.let { Text(it) }
        acceptanceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        visibleRides.forEach { ride ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = rideCompanyTint(ride.number))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SERVICIO", style = MaterialTheme.typography.labelSmall, color = navy)
                    Text(ride.number, style = MaterialTheme.typography.titleLarge, color = navy, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    if (isScheduledRide(ride, now)) Surface(color = Color(0xFFFFF3CD), shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)) {
                        Text("CARRERA PROGRAMADA", modifier = Modifier.padding(8.dp), color = Color(0xFF805012), style = MaterialTheme.typography.labelLarge)
                    }
                    Text(ecuadorRideDate(ride.requestedTime), color = navy)
                    HorizontalDivider(color = navy.copy(alpha = 0.12f))
                    Text("USUARIO", style = MaterialTheme.typography.labelSmall, color = navy)
                    Text(ride.passenger, color = navy, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text("ORIGEN", style = MaterialTheme.typography.labelSmall, color = navy)
                    Text(ride.origin.uppercase(java.util.Locale("es", "EC")), color = navy)
                    Text("DESTINO", style = MaterialTheme.typography.labelSmall, color = navy)
                    Text(ride.destination.uppercase(java.util.Locale("es", "EC")), color = navy)
                    IntegratedRideNavigation(ride)
                    Text("Tarifa conductor: ${ride.driverFare}")
                    val status = when (ride.status) {
                        RideStatus.PENDING -> "Asignada"
                        RideStatus.ACCEPTED -> "Aceptada"
                        RideStatus.BOARDED -> "En curso"
                        RideStatus.COMPLETED -> "Finalizada"
                        RideStatus.REJECTED -> "Cancelada"
                    }
                    Text("Estado: $status")
                    if (ride.status == RideStatus.PENDING) {
                        Button(
                            enabled = !loading && acceptingRideId == null,
                            onClick = {
                                if (acceptingRideId == null) {
                                    acceptingRideId = ride.id
                                    acceptanceError = null
                                    acceptanceMessage = null
                                    scope.launch {
                                        try {
                                            repository.acceptRide(ride.id)
                                            rides = rides.map {
                                                if (it.id == ride.id) it.copy(status = RideStatus.ACCEPTED)
                                                else it
                                            }
                                            acceptanceMessage = "Carrera aceptada."
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (e: Exception) {
                                            acceptanceError = "No se pudo confirmar la aceptación. Actualiza el listado para verificar el estado."
                                        } finally {
                                            acceptingRideId = null
                                        }
                                    }
                                }
                            }
                        ) {
                            Text(if (acceptingRideId == ride.id) "Confirmando…" else "Aceptar carrera")
                        }
                    }
                }
            }
        }
        if (!loading && error == null && visibleRides.isEmpty()) Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(if (page == DriverDestination.Alerts) "Sin notificaciones pendientes" else if (showScheduled) "Sin carreras programadas" else "Sin servicios activos", style = MaterialTheme.typography.titleMedium); Text(if (showScheduled) "Los servicios futuros asignados aparecerán aquí." else "Cuando despacho te asigne un servicio, aparecerá aquí automáticamente mientras el panel esté abierto.") } }
        }
        if (page != DriverDestination.Alerts && page != DriverDestination.History) Button(onClick = { showHistory = !showHistory }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text(if (showHistory) "Ocultar mis carreras" else "Mis carreras · Historial") }
        if (showHistory) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (group in listOf(listOf("Hoy", "Esta semana"), listOf("Este mes", "Historial anterior"))) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { option -> FilterChip(selected = period == option, onClick = { period = option }, label = { Text(option) }, modifier = Modifier.weight(1f), colors = FilterChipDefaults.filterChipColors(selectedContainerColor = navy, selectedLabelColor = Color.White)) }
                    }
                }
            }
            if (period == "Historial anterior") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { archiveMonth = archiveMonth.minusMonths(1) }) { Text("Anterior") }
                    Text(archiveMonth.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale("es", "EC"))), color = navy)
                    TextButton(onClick = { archiveMonth = archiveMonth.plusMonths(1) }, enabled = archiveMonth.isBefore(java.time.YearMonth.from(today).minusMonths(1))) { Text("Siguiente") }
                }
            }
            Text(if (period == "Hoy") "Carreras de hoy" else period, style = MaterialTheme.typography.titleMedium, color = navy)
            if (historyLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            else if (historyError) Text("No se pudo consultar el historial.", color = MaterialTheme.colorScheme.error)
            else if (historicalRides.isEmpty()) Text("Sin carreras finalizadas o canceladas en el período.")
            if (!historyLoading && !historyError) historicalRides.forEach { ride ->
                val tint = rideCompanyTint(ride.number)
                val localDate = ecuadorRideDate(ride.date)
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = tint)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("SERVICIO", style = MaterialTheme.typography.labelSmall, color = navy)
                        Text(ride.number, style = MaterialTheme.typography.titleLarge, color = navy, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text(localDate, style = MaterialTheme.typography.bodySmall, color = navy)
                        HorizontalDivider(color = navy.copy(alpha = 0.12f))
                        Text("USUARIO", style = MaterialTheme.typography.labelSmall, color = navy)
                        Text(ride.passenger, color = navy, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("ORIGEN", style = MaterialTheme.typography.labelSmall, color = navy)
                        Text(ride.origin.uppercase(java.util.Locale("es", "EC")), color = navy)
                        Text("DESTINO", style = MaterialTheme.typography.labelSmall, color = navy)
                        Text(ride.destination.uppercase(java.util.Locale("es", "EC")), color = navy)
                        HorizontalDivider(color = navy.copy(alpha = 0.12f))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(ride.status.replaceFirstChar { it.uppercase() }, color = navy, style = MaterialTheme.typography.labelLarge)
                            Text(ride.fare.toDoubleOrNull()?.let { "$" + "%.2f".format(java.util.Locale.US, it) } ?: ride.fare, color = navy, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                    }
                }
            }
        }
        Text("Sesión iniciada · Alfa 0.3.12", modifier = Modifier.fillMaxWidth(), color = navy, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
    }
    }
}

@Composable
private fun RideNavButton(label: String, modifier: Modifier = Modifier, active: Boolean = false,
    enabled: Boolean = true, onClick: () -> Unit) {
    val navy = Color(0xFF112A49)
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled, shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (active) navy else Color.Transparent,
            contentColor = if (active) Color.White else navy
        )
    ) {
        Text(label, fontSize = 13.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
fun MovitourLogo() {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.movitour.driver.R.drawable.movitour_horizontal),
        contentDescription = "Movitour · Transporte ejecutivo y turismo",
        modifier = Modifier.fillMaxWidth().aspectRatio(3f),
        contentScale = androidx.compose.ui.layout.ContentScale.Fit
    )
}

internal fun ecuadorRideDate(value: String): String = try {
    java.time.OffsetDateTime.parse(value).atZoneSameInstant(java.time.ZoneId.of("America/Guayaquil"))
        .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm", java.util.Locale("es", "EC")))
} catch (_: Exception) { value }

internal fun rideCompanyTint(number: String): Color {
    val code = number.substringBefore("-").trim().uppercase(java.util.Locale.ROOT)
    val palette = listOf(Color(0xFFEAF2FC), Color(0xFFE8F5ED), Color(0xFFFFF3DE), Color(0xFFF1EAF9), Color(0xFFE6F4F5), Color(0xFFFCEDE8))
    return when (code) {
        "TRI" -> Color(0xFFEAF2FC)
        "VEN" -> Color(0xFFE8F5ED)
        else -> palette[(code.hashCode() and Int.MAX_VALUE) % palette.size]
    }
}

private fun rideLocalDay(value: String): java.time.LocalDate? = try {
    java.time.OffsetDateTime.parse(value).atZoneSameInstant(java.time.ZoneId.of("America/Guayaquil")).toLocalDate()
} catch (_: Exception) { try { java.time.LocalDate.parse(value) } catch (_: Exception) { null } }

private fun isScheduledRide(ride: AssignedRide, now: java.time.Instant): Boolean {
    if (ride.status != RideStatus.PENDING && ride.status != RideStatus.ACCEPTED) return false
    return runCatching {
        val time = java.time.OffsetDateTime.parse(ride.requestedTime).toInstant()
        val zone = java.time.ZoneId.of("America/Guayaquil")
        val local = time.atZone(zone)
        if (local.hour == 12 && local.minute == 0 && local.second == 59 && local.nano == 917000000)
            local.toLocalDate().isAfter(now.atZone(zone).toLocalDate())
        else local.toLocalDate().isAfter(now.atZone(zone).toLocalDate()) || java.time.Duration.between(now, time).compareTo(java.time.Duration.ofHours(1)) >= 0
    }.getOrDefault(false)
}

@Composable
internal fun IntegratedDriverGps(vehicles: List<Vehicle>, mapHeight: Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val manager = remember(context) { context.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager }
    var active by remember { mutableStateOf(false) }
    var fix by remember { mutableStateOf<android.location.Location?>(null) }
    var hasFreshFix by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Buscando señal GPS…") }
    fun permitted() = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) {
        active = permitted()
        if (!active) message = "Permiso no concedido"
    }
    LaunchedEffect(Unit) {
        if (permitted()) active = true
        else launcher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            foreground = owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) hasFreshFix = false
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                active = permitted()
                hasFreshFix = false
                if (!active) {
                    fix = null
                    message = "Permiso de ubicación no concedido"
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(active, foreground, manager) {
        val listener = android.location.LocationListener { location ->
            if (!foreground || !active) return@LocationListener
            val age = android.os.SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
            val previous = fix
            if (age in 0L..15000000000L && location.hasAccuracy() && location.accuracy <= 75f &&
                (previous == null || (location.elapsedRealtimeNanos >= previous.elapsedRealtimeNanos &&
                  (location.accuracy <= previous.accuracy * 2 || location.elapsedRealtimeNanos - previous.elapsedRealtimeNanos > 12000000000L)))) {
                fix = location
                hasFreshFix = true
                message = "GPS conectado"
            } else if (previous == null) message = "Activa la ubicación precisa y espera una señal GPS más exacta."
        }
        if (active && foreground && permitted()) {
            message = if (fix == null) "Buscando señal GPS…" else "Actualizando señal GPS…"
            val providers = listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)
            var started = false
            for (provider in providers) {
                try {
                    if (manager.isProviderEnabled(provider)) {
                        manager.requestLocationUpdates(provider, 4000L, 0f, listener, android.os.Looper.getMainLooper())
                        val recent = manager.getLastKnownLocation(provider)
                        if (recent != null && recent.hasAccuracy() && recent.accuracy <= 50f && android.os.SystemClock.elapsedRealtimeNanos() - recent.elapsedRealtimeNanos in 0L..15000000000L &&
                            (fix == null || recent.elapsedRealtimeNanos > (fix?.elapsedRealtimeNanos ?: 0L))) {
                            fix = recent
                            message = "Posición reciente · Actualizando GPS"
                        }
                        started = true
                    }
                } catch (_: SecurityException) {} catch (_: IllegalArgumentException) {}
            }
            if (!started) message = "Activa la ubicación del teléfono y verifica los permisos."
        }
        onDispose { manager.removeUpdates(listener) }
    }
    LaunchedEffect(fix, active, foreground, hasFreshFix) {
        val current = fix
        if (active && foreground && hasFreshFix && current != null) {
            val age = (android.os.SystemClock.elapsedRealtimeNanos() - current.elapsedRealtimeNanos) / 1000000L
            kotlinx.coroutines.delay((30000L - age).coerceAtLeast(0L))
            hasFreshFix = false
            message = "Sin señal reciente. Esperando tu ubicación actual…"
        }
    }
    DriverStreetMap(fix, vehicles, mapHeight, foreground, hasFreshFix)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (active && !foreground) "GPS en pausa" else message)
            if (foreground && !hasFreshFix) {
                TextButton(onClick = {
                    val settings = if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                        android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))
                    else android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                    try { context.startActivity(settings) }
                    catch (_: android.content.ActivityNotFoundException) { message = "Abre Ajustes y revisa la ubicación y los permisos." }
                }) { Text("Revisar ajustes de ubicación") }
            }
            Text("Ubicación local, únicamente con esta pantalla abierta. El mapa consulta la zona visible en OpenStreetMap.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun IntegratedRideNavigation(ride: AssignedRide) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var error by remember(ride.id) { mutableStateOf(false) }
    fun open(target: String, directions: Boolean) {
        val query = android.net.Uri.encode(target + ", Ecuador")
        val url = if (directions) "https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=" + query else "https://www.google.com/maps/search/?api=1&query=" + query
        error = runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }.isFailure
    }
    Text("Mapa y navegación", style = MaterialTheme.typography.titleMedium)
    OutlinedButton(onClick = { open(ride.origin, false) }, enabled = ride.origin.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Ver origen en mapa") }
    OutlinedButton(onClick = { open(ride.destination, false) }, enabled = ride.destination.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Ver destino en mapa") }
    if (ride.status == RideStatus.ACCEPTED || ride.status == RideStatus.BOARDED) {
        val target = if (ride.status == RideStatus.ACCEPTED) ride.origin else ride.destination
        Button(onClick = { open(target, true) }, enabled = target.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(if (ride.status == RideStatus.ACCEPTED) "Navegar hacia recogida" else "Navegar hacia destino") }
    }
    Text("Confirma el punto en Google Maps antes de iniciar el recorrido.", style = MaterialTheme.typography.bodySmall)
    if (error) Text("No se pudo abrir el mapa.", color = MaterialTheme.colorScheme.error)
}


/** Embedded map is opt-in; location is sent to the map provider only after consent. */
