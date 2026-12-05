package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var acceptingRideId by remember { mutableStateOf<String?>(null) }
    var acceptanceMessage by remember { mutableStateOf<String?>(null) }
    var acceptanceError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(repository, authenticatedDriverId, refresh) {
        loading = true
        error = null
        try {
            rides = repository.assignedRides(authenticatedDriverId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            error = "No se pudieron consultar las carreras. Verifica tu conexión y permisos."
        } finally {
            loading = false
        }
    }

    val navy = Color(0xFF112A49)
    val yellow = Color(0xFFFFCF27)
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = navy), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MOVITOUR", color = yellow, style = MaterialTheme.typography.headlineMedium)
                Text("Transporte ejecutivo y turismo", color = Color.White)
                Text("Panel del conductor", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text("Sesión iniciada · Alfa 0.1", color = Color.White)
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F4F9))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mis servicios asignados", style = MaterialTheme.typography.titleLarge, color = navy)
                Text(if (loading) "Consultando servicios…" else if (error != null) "Consulta no disponible" else "${rides.size} servicios en el listado", color = navy)
                Button(onClick = { refresh++ }, enabled = !loading && acceptingRideId == null, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = navy)) { Text("Actualizar servicios", maxLines = 1) }
            }
        }
        OutlinedButton(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://moviturs.com/conductores.html"))) }, modifier = Modifier.fillMaxWidth()) { Text("Abrir portal web del conductor") }
        Text("Consulta documentos, vouchers y estado de cuenta en el portal web.", style = MaterialTheme.typography.bodySmall)
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        acceptanceMessage?.let { Text(it) }
        acceptanceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        rides.forEach { ride ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Origen: ${ride.origin}")
                    Text("Destino: ${ride.destination}")
                    Text("Hora: ${ride.requestedTime}")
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
        if (!loading && error == null && rides.isEmpty()) Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Sin servicios asignados", style = MaterialTheme.typography.titleMedium); Text("Cuando despacho te asigne un servicio, aparecerá aquí al actualizar el listado.") } }
    }
}
