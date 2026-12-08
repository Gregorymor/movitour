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
    var showHistory by remember { mutableStateOf(false) }
    var historyLoading by remember { mutableStateOf(true) }
    var historyRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(repository, showHistory, historyRefresh) {
        if (showHistory) {
            historyError = false
            historyLoading = true
            try { history = repository.portalHistory() }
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

    val activeRides = rides.filter { it.status == RideStatus.PENDING || it.status == RideStatus.ACCEPTED || it.status == RideStatus.BOARDED }
    val historicalRides = history.filter { it.status.lowercase() in setOf("finalizada", "cancelada", "anulada", "terminada", "rechazada") }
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
        Button(onClick = { showHistory = !showHistory }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text(if (showHistory) "Ocultar historial" else "Mis carreras · Historial") }
        if (showHistory) {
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
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        acceptanceMessage?.let { Text(it) }
        acceptanceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        activeRides.forEach { ride ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = rideCompanyTint(ride.number))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SERVICIO", style = MaterialTheme.typography.labelSmall, color = navy)
                    Text(ride.number, style = MaterialTheme.typography.titleLarge, color = navy, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text(ecuadorRideDate(ride.requestedTime), color = navy)
                    HorizontalDivider(color = navy.copy(alpha = 0.12f))
                    Text("USUARIO", style = MaterialTheme.typography.labelSmall, color = navy)
                    Text(ride.passenger, color = navy, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text("ORIGEN", style = MaterialTheme.typography.labelSmall, color = navy)
                    Text(ride.origin.uppercase(java.util.Locale("es", "EC")), color = navy)
                    Text("DESTINO", style = MaterialTheme.typography.labelSmall, color = navy)
                    Text(ride.destination.uppercase(java.util.Locale("es", "EC")), color = navy)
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
        if (!loading && error == null && activeRides.isEmpty()) Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Sin servicios activos", style = MaterialTheme.typography.titleMedium); Text("Cuando despacho te asigne un servicio, aparecerá aquí automáticamente mientras el panel esté abierto.") } }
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

private fun rideCompanyTint(number: String): Color {
    val code = number.substringBefore("-").uppercase(java.util.Locale.ROOT)
    val palette = listOf(Color(0xFFEAF2FC), Color(0xFFE8F5ED), Color(0xFFFFF3DE), Color(0xFFF1EAF9), Color(0xFFE6F4F5), Color(0xFFFCEDE8))
    return when (code) {
        "TRI" -> Color(0xFFEAF2FC)
        "VEN" -> Color(0xFFE8F5ED)
        else -> palette[(code.hashCode() and Int.MAX_VALUE) % palette.size]
    }
}
