package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository

/**
 * Wires the incoming ride screen to the real dispatch read repository.
 * Requires the authenticated driver's ID resolved server-side and RLS in Supabase.
 * Accept/board/complete must wait for an authorized atomic RPC.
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
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(repository, authenticatedDriverId, refresh) {
        loading = true
        error = null
        try {
            rides = repository.assignedRides(authenticatedDriverId)
        } catch (e: Exception) {
            error = "No se pudieron consultar las carreras. Verifica tu conexión y permisos."
        } finally {
            loading = false
        }
    }

    Column(modifier = modifier.padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Carreras de despacho", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = { refresh++ }, enabled = !loading) { Text("Actualizar") }
        }
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        // Read-only until backend RPC validates driver status and ownership.
        rides.forEach { ride ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Origen: ${ride.origin}")
                    Text("Destino: ${ride.destination}")
                    Text("Hora: ${ride.requestedTime}")
                    Text("Tarifa conductor: ${ride.driverFare}")
                    Text("Estado: ${ride.status}")
                    Text("Aceptar carrera: pendiente de validación segura en servidor")
                }
            }
        }
        if (!loading && error == null && rides.isEmpty()) Text("No hay carreras asignadas.")
    }
}
