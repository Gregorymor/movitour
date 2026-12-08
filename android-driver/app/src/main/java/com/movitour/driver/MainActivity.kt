package com.movitour.driver

import android.os.Bundle
import androidx.activity.ComponentActivity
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
import com.movitour.driver.ui.DispatchInbox
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.createSupabaseClient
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
private data class DriverAccess(@SerialName("id") val driverId: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF112A49), secondary = Color(0xFFFFCF27), background = Color(0xFFF3F6FA), surface = Color.White)) { DriverApp() } }
    }
}

@Composable
private fun DriverApp() {
    var emailAddress by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val publicKey = BuildConfig.MOVITOUR_KEY.ifBlank { "sb_publishable_LmiQoEOP9xuBuvcvSZHhIg_xwDYVC61" }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var session by remember { mutableStateOf<Pair<DispatchRideRepository, String>?>(null) }
    var accountClient by remember { mutableStateOf<io.github.jan.supabase.SupabaseClient?>(null) }
    var finance by remember { mutableStateOf(false) }
    var referrals by remember { mutableStateOf(false) }
    var logoutAction by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var reconnecting by remember { mutableStateOf(false) }
    LaunchedEffect(accountClient) {
        val activeClient = accountClient ?: return@LaunchedEffect
        activeClient.auth.sessionStatus.collect { status ->
            if (accountClient !== activeClient) return@collect
            reconnecting = status is SessionStatus.RefreshFailure || status is SessionStatus.Initializing
            if (status is SessionStatus.NotAuthenticated) {
                kotlinx.coroutines.delay(1500)
                if (accountClient !== activeClient || activeClient.auth.sessionStatus.value !is SessionStatus.NotAuthenticated) return@collect
                reconnecting = false
                session = null
                accountClient = null
                logoutAction = null
                finance = false
                referrals = false
                error = "Tu sesión terminó. Inicia sesión nuevamente para consultar tus servicios."
            }
        }
    }

    Scaffold(topBar = {
        if (session != null) {
            Surface(color = Color(0xFF112A49), contentColor = Color.White) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Mi cuenta", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { confirmLogout = true }, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFFCF27))) { Text("Cerrar sesión") }
                }
            }
        }
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxWidth().padding(20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val current = session
            if (current != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val navColors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF112A49), selectedLabelColor = Color.White)
                    FilterChip(!finance && !referrals, { finance = false; referrals = false }, { Text("Carreras", style = MaterialTheme.typography.labelMedium) }, modifier = Modifier.weight(1f), colors = navColors)
                    FilterChip(finance && !referrals, { finance = true; referrals = false }, { Text("Mi cuenta", style = MaterialTheme.typography.labelMedium) }, modifier = Modifier.weight(1f), colors = navColors)
                    FilterChip(referrals, { referrals = true; finance = false }, { Text("Mis referidos", style = MaterialTheme.typography.labelMedium) }, modifier = Modifier.weight(1.2f), colors = navColors)
                }
                if (reconnecting) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Reconectando con Movitour. No es necesario cerrar sesión.", color = Color(0xFF52677E))
                }
                if (referrals) DriverReferralsPanel()
                else if (!finance) DispatchInbox(current.first, current.second)
                else accountClient?.let { FinanceScreen(it) }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (confirmLogout) AlertDialog(onDismissRequest = { confirmLogout = false }, containerColor = Color.White, titleContentColor = Color(0xFF112A49), textContentColor = Color(0xFF48566A), icon = { Surface(shape = androidx.compose.foundation.shape.CircleShape, color = Color(0xFFFFF1C0)) { Text("↪", modifier = Modifier.padding(14.dp), color = Color(0xFF112A49), style = MaterialTheme.typography.headlineMedium) } }, title = { Text("¿Cerrar sesión?", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }, text = { Text("Estás a punto de salir de tu cuenta de conductor. Podrás volver a ingresar cuando lo necesites.") }, confirmButton = { Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF112A49), contentColor = Color.White), onClick = { confirmLogout = false; busy = true; error = null; scope.launch { try { logoutAction?.invoke(); session = null; accountClient = null; finance = false; referrals = false; logoutAction = null; secret = "" } catch (cancelled: CancellationException) { throw cancelled } catch (ex: Exception) { error = "No se pudo cerrar la sesión. Intenta nuevamente." } finally { busy = false } } }) { Text("Cerrar sesión") } }, dismissButton = { OutlinedButton(onClick = { confirmLogout = false }) { Text("Cancelar") } })
            } else {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF112A49))) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        com.movitour.driver.ui.MovitourLogo()


                    }
                }
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("ACCESO DE CONDUCTORES", style = MaterialTheme.typography.labelMedium, color = Color(0xFF52677E), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text("Bienvenido a Movitour", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF112A49), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("Ingresa a tu cuenta para gestionar tus servicios.", color = Color(0xFF52677E), style = MaterialTheme.typography.bodyMedium)
                HorizontalDivider(color = Color(0xFFE4EAF1))
                OutlinedTextField(emailAddress, { emailAddress = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Correo electrónico") }, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(secret, { secret = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Contraseña") }, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Ocultar" else "Ver") } })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val context = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://moviturs.com/conductores.html"))) }) { Text("¿Olvidaste tu contraseña?") }
                Button(modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFCF27), contentColor = Color(0xFF112A49), disabledContainerColor = Color(0xFFFFE8A0), disabledContentColor = Color(0xFF48566A)), enabled = !busy && emailAddress.isNotBlank() && secret.isNotEmpty(), onClick = {
                    busy = true
                    error = null
                    val loginEmail = emailAddress.trim()
                    val loginPassword = secret
                    scope.launch {
                        var authenticated = false
                        try {
                            val client = createSupabaseClient(
                                supabaseUrl = "https://proqjyarbrwqfzoottng.supabase.co",
                                supabaseKey = publicKey.trim()
                            ) {
                                install(Auth) {
                                    autoLoadFromStorage = false
                                    autoSaveToStorage = false
                                    alwaysAutoRefresh = true
                                }
                                install(Postgrest)
                            }
                            client.auth.awaitInitialization()
                            client.auth.signInWith(Email) {
                                email = loginEmail
                                password = loginPassword
                            }
                            checkNotNull(client.auth.currentSessionOrNull()) { "Sesión no disponible" }
                            authenticated = true
                            val access = client.postgrest.rpc("movitour_conductor", buildJsonObject {
                                put("accion", "resumen")
                                put("datos", buildJsonObject { put("modo", "portal") })
                            }).decodeAs<DriverAccess>()
                            if (access == null) {
                                error = "La cuenta necesita un acceso activo de conductor."
                            } else {
                                secret = ""
                                logoutAction = { client.auth.signOut() }
                                accountClient = client
                                finance = false
                referrals = false
                                session = DispatchRideRepository(client) to access.driverId
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (ex: Exception) {
                            val detail = ex.message.orEmpty().lowercase()
                            error = when {
                                authenticated -> "Contraseña aceptada, pero no se pudo verificar el acceso de conductor. Contacta al administrador."
                                "invalid_credentials" in detail || "invalid login credentials" in detail -> "Correo o contraseña incorrectos."
                                "email_not_confirmed" in detail || "email not confirmed" in detail -> "Confirma tu correo antes de ingresar."
                                else -> "No se pudo autenticar. Comprueba la conexión o intenta ingresar en el portal web."
                            }
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "Ingresando…" else "Iniciar sesión", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
                    }
                }
                Text("Oficina Digital Segura", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color(0xFF112A49), style = MaterialTheme.typography.labelLarge)
                Text("Movitour · Transporte ejecutivo y turismo", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = Color(0xFF52677E), style = MaterialTheme.typography.labelSmall)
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
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = navy, contentColor = Color.White)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            com.movitour.driver.ui.MovitourLogo()
            Text("Mis referidos", style = MaterialTheme.typography.headlineSmall)
            Text("Programa de referidos Movitour")
        }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3DE), contentColor = navy)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Módulo en preparación", style = MaterialTheme.typography.titleMedium)
            Text("El registro de referidos aún no está habilitado. No se enviarán invitaciones ni se guardarán datos hasta activar el programa.")
        }
    }
    Text("Referir pasajero", style = MaterialTheme.typography.titleMedium, color = navy)
    Text("Referir conductor", style = MaterialTheme.typography.titleMedium, color = navy)
    HorizontalDivider()
    Text("Mi código e historial", style = MaterialTheme.typography.titleMedium, color = navy)
    Text("Disponibles cuando se habilite el servicio.", color = navy)
}
