package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** UI contract. Backend must validate driver status, ownership and legal transitions. */
data class AssignedRide(
    val id: String,
    val origin: String,
    val destination: String,
    val requestedTime: String,
    val driverFare: String,
    val status: RideStatus,
    val number: String = "Sin número",
    val passenger: String = "No disponible",
    val broadcast: Boolean = false,
    val noticeSeconds: Int? = null,
    val checkout: com.movitour.driver.data.DriverCheckout? = null,
    val originGps: String? = null,
    val waitingForPassenger: Boolean = false,
    val waitStartedAt: String? = null,
    val scheduledRelease: java.time.Instant? = null,
    val originReference: String? = null,
    val destinationReference: String? = null,
    val originHasGps: Boolean = false,
    val destinationHasGps: Boolean = false,
    val assignedUnit: String? = null,
    val destinationGps: String? = null,
    val paymentMethod: String? = null,
    val announcedAt: String? = null
)

internal fun rideAssignmentLabel(ride:AssignedRide):String = if(ride.broadcast) "OFERTA" else ride.assignedUnit?.trim()?.takeIf{it.isNotEmpty()}?.let{"UNIDAD $it"} ?: "ASIGNADA · UNIDAD SIN CONFIRMAR"

enum class RideStatus { PENDING, ACCEPTED, BOARDED, COMPLETED, REJECTED }

@Composable
fun IncomingRideScreen(
    ride: AssignedRide?,
    isSubmitting: Boolean,
    errorMessage: String?,
    onAccept: (String) -> Unit,
    onReject: (String) -> Unit,
    onBoard: (String) -> Unit,
    onComplete: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Movitour · Carrera asignada", style = MaterialTheme.typography.headlineSmall)
        if (ride == null) {
            Text("No tienes carreras asignadas por el momento.")
            return@Column
        }
        Text("Solicitud: ${ride.number} · ${rideAssignmentLabel(ride)}")
        Text("Pasajero: ${ride.passenger}")
        Text("Origen: ${ride.origin.uppercase(java.util.Locale("es", "EC"))}")
        Text("Destino: ${ride.destination.uppercase(java.util.Locale("es", "EC"))}")
        Text("Fecha y hora: ${ecuadorRideDate(ride.requestedTime)}")
        Text("Tarifa del conductor: ${ride.driverFare}")
        Text("Estado: ${ride.status.toSpanish()}")
        if (errorMessage != null) {
            Text(errorMessage, color = MaterialTheme.colorScheme.error)
        }
        when (ride.status) {
            RideStatus.PENDING -> {
                Button(onClick = { onAccept(ride.id) }, enabled = !isSubmitting) { Text("Aceptar carrera") }
                OutlinedButton(onClick = { onReject(ride.id) }, enabled = !isSubmitting) { Text("Rechazar") }
            }
            RideStatus.ACCEPTED -> Button(onClick = { onBoard(ride.id) }, enabled = !isSubmitting) { Text("Pasajero abordó") }
            RideStatus.BOARDED -> Button(onClick = { onComplete(ride.id) }, enabled = !isSubmitting) { Text("Finalizar carrera") }
            RideStatus.COMPLETED, RideStatus.REJECTED -> Text("Esta carrera ya no admite cambios desde esta pantalla.")
        }
        if (isSubmitting) CircularProgressIndicator()
    }
}

private fun RideStatus.toSpanish(): String = when (this) {
    RideStatus.PENDING -> "Pendiente"
    RideStatus.ACCEPTED -> "Aceptada"
    RideStatus.BOARDED -> "Abordada"
    RideStatus.COMPLETED -> "Terminada"
    RideStatus.REJECTED -> "Rechazada"
}
