package com.movitour.driver.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.Serializable

/**
 * Dispatch acceptance uses the authenticated Supabase session.
 * Never pass driver IDs or mutate operaciones directly from the Android client.
 */
@Serializable
private data class AcceptRideArgs(val p_operacion_id: String)

class AcceptRideService(private val supabase: SupabaseClient) {
    suspend fun accept(rideId: String): Result<Unit> = runCatching {
        require(rideId.isNotBlank()) { "Falta identificador de carrera" }
        supabase.postgrest.rpc(
            function = "aceptar_carrera_conductor",
            parameters = AcceptRideArgs(rideId)
        )
        Unit
    }
}
