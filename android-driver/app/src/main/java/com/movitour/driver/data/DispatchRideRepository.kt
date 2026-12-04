package com.movitour.driver.data

import com.movitour.driver.ui.AssignedRide
import com.movitour.driver.ui.RideStatus
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Reads the SAME public.operaciones table used by dispatch.
 * Supabase must enforce RLS by auth.uid() -> accesos_conductores -> conductor_id.
 * Never pass an arbitrary conductor ID from a UI input.
 */
@Serializable
private data class OperationRow(
    val id: String,
    val origen: String,
    val destino: String,
    @SerialName("fecha_servicio") val fechaServicio: String,
    @SerialName("valor_conductor") val valorConductor: Double? = null,
    val estado: String
)

class DispatchRideRepository(private val client: SupabaseClient) {
    suspend fun assignedRides(driverId: String): List<AssignedRide> {
        // Security: the database must also restrict this filter using RLS.
        return client.from("operaciones").select {
            filter { eq("conductor_id", driverId) }
            order("fecha_servicio", Order.ASCENDING)
        }.decodeList<OperationRow>().map { row ->
            AssignedRide(
                id = row.id,
                origin = row.origen,
                destination = row.destino,
                requestedTime = row.fechaServicio,
                driverFare = row.valorConductor?.let { "$" + "%.2f".format(java.util.Locale.US, it) } ?: "Por confirmar",
                status = when (row.estado.lowercase()) {
                    "aceptada", "aceptado" -> RideStatus.ACCEPTED
                    "abordada", "abordado" -> RideStatus.BOARDED
                    "terminada", "terminado", "finalizada" -> RideStatus.COMPLETED
                    "rechazada", "rechazado" -> RideStatus.REJECTED
                    else -> RideStatus.PENDING
                }
            )
        }
    }

    /**
     * State transitions MUST be implemented as an authenticated server-side RPC
     * with ownership, suspension and previous-state checks in one transaction.
     * Do not issue an unrestricted client-side UPDATE to operaciones.
     */
    suspend fun acceptRide(rideId: String): Nothing =
        error("Pendiente: RPC segura de aceptación para operación $rideId")
}
