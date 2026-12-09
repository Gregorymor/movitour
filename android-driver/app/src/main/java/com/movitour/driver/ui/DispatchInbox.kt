package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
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
    modifier: Modifier = Modifier
) {
    var rides by remember { mutableStateOf<List<AssignedRide>>(emptyList()) }
    var history by remember { mutableStateOf<List<com.movitour.driver.data.PortalRide>>(emptyList()) }
    var historyError by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(true) }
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
    val scheduledRides = rides.filter { isScheduledRide(it, now) }.sortedBy { it.requestedTime }
    val activeRides = rides.filter { (it.status == RideStatus.PENDING || it.status == RideStatus.ACCEPTED || it.status == RideStatus.BOARDED) && !isScheduledRide(it, now) }
    val visibleRides = if (showScheduled) scheduledRides else activeRides
    val periodStart = when (period) { "Hoy" -> today; "Esta semana" -> today.with(java.time.DayOfWeek.MONDAY); "Este mes" -> today.withDayOfMonth(1); else -> archiveMonth.atDay(1) }
    val periodEnd = if (period == "Historial anterior") archiveMonth.atEndOfMonth() else today
    val historicalRides = history.filter { ride ->
        val date = rideLocalDay(ride.date)
        ride.status.lowercase() in setOf("finalizada", "cancelada", "anulada", "terminada", "rechazada") && date != null && !date.isBefore(periodStart) && !date.isAfter(periodEnd)
    }.sortedByDescending { it.date }
    val navy = Color(0xFF112A49)
    val yellow = Color(0xFFFFCF27)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = navy), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MovitourLogo()

                Text("Panel del conductor", color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F4F9))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mis servicios asignados", style = MaterialTheme.typography.titleLarge, color = navy)
                Text(if (loading) "Consultando servicios…" else if (error != null) "Consulta no disponible" else "${activeRides.size} servicios activos", color = navy)
                Button(onClick = { refresh++; historyRefresh++ }, enabled = !loading && acceptingRideId == null, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = navy)) { Text("Actualizar servicios", maxLines = 1) }
            }
        }
        // Do not infer permission to share from the scheduled-rides display window.
        val gpsEligibleRides = if (error == null) rides.filter { ride ->
            ride.status == RideStatus.BOARDED ||
                (ride.status == RideStatus.ACCEPTED &&
                    runCatching {
                        !java.time.OffsetDateTime.parse(ride.requestedTime).toInstant().isAfter(now)
                    }.getOrDefault(false))
        } else emptyList()
        val gpsRide = gpsEligibleRides.singleOrNull()
        key(gpsRide?.id) {
            IntegratedDriverGps()
        }
        Text(
            when {
                error != null -> "Seguimiento de despacho no disponible: no se pudo verificar el servicio."
                gpsEligibleRides.size > 1 -> "Seguimiento de despacho no disponible: hay varios servicios activos."
                gpsRide != null -> "Servicio elegible para seguimiento: ${gpsRide.number}. Envío a despacho aún no habilitado."
                else -> "Sin servicio elegible para seguimiento. Las carreras programadas no activan el envío por anticipado."
            },
            style = MaterialTheme.typography.bodySmall
        )
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        acceptanceMessage?.let { Text(it) }
        acceptanceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = navy, selectedLabelColor = Color.White)
            FilterChip(selected = !showScheduled, onClick = { showScheduled = false }, label = { Text("Activas (" + activeRides.size + ")") }, modifier = Modifier.weight(1f), colors = colors)
            FilterChip(selected = showScheduled, onClick = { showScheduled = true }, label = { Text("Programadas (" + scheduledRides.size + ")") }, modifier = Modifier.weight(1f), colors = colors)
        }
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
        if (!loading && error == null && visibleRides.isEmpty()) Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(if (showScheduled) "Sin carreras programadas" else "Sin servicios activos", style = MaterialTheme.typography.titleMedium); Text(if (showScheduled) "Los servicios futuros asignados aparecerán aquí." else "Cuando despacho te asigne un servicio, aparecerá aquí automáticamente mientras el panel esté abierto.") } }
        Button(onClick = { showHistory = !showHistory }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text(if (showHistory) "Ocultar mis carreras" else "Mis carreras · Historial") }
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
        Text("Sesión iniciada · Alfa 0.1", modifier = Modifier.fillMaxWidth(), color = navy, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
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
private fun IntegratedDriverGps() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val manager = remember(context) { context.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager }
    var active by remember { mutableStateOf(false) }
    var fix by remember { mutableStateOf<android.location.Location?>(null) }
    var message by remember { mutableStateOf("GPS desactivado") }
    fun permitted() = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) {
        active = permitted()
        if (!active) message = "Permiso no concedido"
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ -> foreground = owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(active, foreground, manager) {
        val listener = android.location.LocationListener { location -> fix = location; message = "GPS conectado" }
        fix = null
        if (active && foreground && permitted()) {
            message = "Buscando señal GPS…"
            val providers = listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)
            var started = false
            for (provider in providers) {
                try {
                    if (manager.isProviderEnabled(provider)) {
                        manager.requestLocationUpdates(provider, 5000L, 5f, listener, android.os.Looper.getMainLooper())
                        started = true
                    }
                } catch (_: SecurityException) {} catch (_: IllegalArgumentException) {}
            }
            if (!started) message = "Activa la ubicación del teléfono y verifica los permisos."
        }
        onDispose { manager.removeUpdates(listener) }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("GPS · Ubicación del conductor", style = MaterialTheme.typography.titleMedium)
            Text(if (active && !foreground) "GPS en pausa" else message)
            fix?.let { location ->
                Text("Precisión aproximada: " + location.accuracy.toInt() + " m")
                LiveDriverMap(location)
                OutlinedButton(onClick = {
                    val q = location.latitude.toString() + "," + location.longitude.toString()
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=" + android.net.Uri.encode(q)))) }
                }) { Text("Ver mi ubicación en el mapa") }
            }
            Button(onClick = {
                if (active) { active = false; fix = null; message = "GPS desactivado" }
                else if (permitted()) active = true
                else launcher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
            }, modifier = Modifier.fillMaxWidth()) { Text(if (active) "Desactivar GPS" else "Activar GPS") }
            Text("Ubicación local, únicamente con esta pantalla abierta. No se transmite a Movitour.", style = MaterialTheme.typography.bodySmall)
        }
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
@Composable
private fun LiveDriverMap(location: android.location.Location) {
    var show by remember { mutableStateOf(false) }
    if (!show) {
        OutlinedButton(onClick = { show = true }, modifier = Modifier.fillMaxWidth()) { Text("Mostrar mapa interno") }
        Text("Al abrir el mapa se comparte el área aproximada con OpenStreetMap.", style = MaterialTheme.typography.bodySmall)
        return
    }
    TextButton(onClick = { show = false }) { Text("Cerrar mapa interno") }
    val lat = location.latitude
    val lon = location.longitude
    val delta = 0.008
    val bbox = listOf(lon-delta, lat-delta, lon+delta, lat+delta).joinToString(",")
    val url = "https://www.openstreetmap.org/export/embed.html?bbox=" + android.net.Uri.encode(bbox) + "&layer=mapnik&marker=" + android.net.Uri.encode("$lat,$lon")
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { context -> android.webkit.WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean = request.url.scheme != "https" || request.url.host != "www.openstreetmap.org"
            }
        } },
        modifier = Modifier.fillMaxWidth().height(300.dp),
        update = { view -> if (view.tag != url) { view.tag = url; view.loadUrl(url) } },
        onRelease = { view -> view.stopLoading(); view.destroy() }
    )
    Text("Mapa de OpenStreetMap · requiere internet", style = MaterialTheme.typography.bodySmall)
}
