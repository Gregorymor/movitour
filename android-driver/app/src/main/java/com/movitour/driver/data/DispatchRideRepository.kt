package com.movitour.driver.data

import com.movitour.driver.ui.AssignedRide
import com.movitour.driver.ui.RideStatus
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.*
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.Columns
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
    val estado: String,
    @SerialName("numero_servicio") val numero: String? = null
)

data class PortalRide(val number: String, val date: String, val origin: String, val destination: String, val status: String, val fare: String, val passenger: String = "—")

class DispatchRideRepository(private val client: SupabaseClient) {
    private val acceptance = AcceptRideService(client)

    suspend fun assignedRides(driverId: String): List<AssignedRide> {
        // Security: the database must also restrict this filter using RLS.
        checkNotNull(client.auth.currentSessionOrNull()) { "Sesión no disponible" }
        val assigned = client.from("operaciones").select(Columns.list("id", "origen", "destino", "fecha_servicio", "valor_conductor", "estado", "numero_servicio")) {
            filter { eq("conductor_id", driverId) }
            order("fecha_servicio", Order.ASCENDING)
        }.decodeList<OperationRow>().mapNotNull { row ->
            val status = when (row.estado) {
                "asignada" -> RideStatus.PENDING
                "aceptada" -> RideStatus.ACCEPTED
                "en_curso" -> RideStatus.BOARDED
                "finalizada" -> RideStatus.COMPLETED
                "cancelada" -> RideStatus.REJECTED
                else -> return@mapNotNull null
            }
            AssignedRide(
                id = row.id,
                origin = row.origen,
                destination = row.destino,
                requestedTime = row.fechaServicio,
                driverFare = row.valorConductor?.let { "$" + "%.2f".format(java.util.Locale.US, it) } ?: "Por confirmar",
                status = status,
                number = row.numero ?: "Sin número"
            )
        }
        // Use only the already authorized driver portal, matching immutable service numbers.
        if (assigned.isEmpty()) return assigned
        val passengers = try {
            portalHistory().filter { it.number != "—" }.associate { it.number to it.passenger }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) { emptyMap<String, String>() }
        return assigned.map { ride -> ride.copy(passenger = passengers[ride.number] ?: "No disponible") }
    }

    suspend fun portalHistory(from: java.time.LocalDate? = null, to: java.time.LocalDate? = null): List<PortalRide> {
        checkNotNull(client.auth.currentSessionOrNull()) { "Sesión no disponible" }
        val summary = client.postgrest.rpc("movitour_conductor", buildJsonObject {
            put("accion", "resumen")
            put("datos", buildJsonObject { put("modo", "portal"); from?.let { put("desde", it.toString()) }; to?.let { put("hasta", it.toString()) } })
        }).decodeAs<JsonObject>()
        val rows = summary["carreras"] as? JsonArray ?: error("Historial no disponible")
        return rows.map { item ->
            val row = item.jsonObject
            fun field(key: String) = (row[key] as? JsonPrimitive)?.contentOrNull ?: "—"
            PortalRide(field("numero"), field("fecha"), field("origen"), field("destino"), field("estado"), field("valor"), field("usuario"))
        }
    }

    suspend fun rejectRide(rideId: String) {
        client.postgrest.rpc("mv_rechazar_asignacion", buildJsonObject { put("viaje", rideId) })
    }

    suspend fun shareRideLocation(rideId: String, lat: Double, lng: Double, accuracy: Int): Boolean =
        client.postgrest.rpc("mv_compartir_posicion_servicio", buildJsonObject {
            put("p_operacion", rideId)
            put("p_lat", lat)
            put("p_lng", lng)
            put("p_precision", accuracy)
        }).decodeAs<Boolean>()

    suspend fun stopSharingRideLocation(rideId: String): Boolean =
        client.postgrest.rpc("mv_dejar_posicion_servicio", buildJsonObject { put("p_operacion", rideId) }).decodeAs<Boolean>()

    suspend fun advanceRide(rideId: String, action: String): String {
        require(action == "abordar" || action == "terminar")
        return client.postgrest.rpc("mv_avanzar_carrera_conductor", buildJsonObject {
            put("p_operacion_id", rideId)
            put("p_accion", action)
        }).decodeAs<String>()
    }

    suspend fun acceptRide(rideId: String) {
        acceptance.accept(rideId).getOrThrow()
    }
}

