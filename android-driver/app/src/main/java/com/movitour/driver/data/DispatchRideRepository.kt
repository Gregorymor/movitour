package com.movitour.driver.data

import kotlinx.coroutines.sync.withLock

import com.movitour.driver.ui.AssignedRide
import com.movitour.driver.ui.RideStatus
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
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
    @SerialName("gps_origen") val gpsOrigen: String? = null,
    val destino: String,
    @SerialName("referencia_origen") val referenciaOrigen: String? = null,
    @SerialName("referencia_destino") val referenciaDestino: String? = null,
    @SerialName("gps_destino") val gpsDestino: String? = null,
    @SerialName("fecha_servicio") val fechaServicio: String,
    @SerialName("valor_conductor") val valorConductor: Double? = null,
    val estado: String,
    @SerialName("creado_en") val creadoEn: String? = null,
    @SerialName("numero_servicio") val numero: String? = null,
    @SerialName("vehiculo_id") val vehicleId: String? = null
)

@Serializable
data class DriverCheckout(
    @SerialName("forma_pago") val paymentMethod: String? = null,
    @SerialName("directo") val direct: Boolean,
    @SerialName("monto") val amount: Double? = null,
    @SerialName("espera_minutos") val waitMinutes: Int? = null,
    @SerialName("movil_100") val mobile100: Boolean = false
)
@Serializable
data class AssignedPassenger(
    val nombre: String? = null, val telefono: String? = null,
    val origen: String? = null, val referencia: String? = null, val gps: String? = null,
    val destino: String? = null,
    @SerialName("referencia_destino") val referenciaDestino: String? = null,
    @SerialName("gps_destino") val gpsDestino: String? = null
)

@Serializable private data class DriverStage(val id: String, val etapa: String, @SerialName("iniciada_en") val startedAt: String? = null)
@Serializable private data class FleetSafetyAlert(val id: String)
@Serializable private data class PendingCheckout(val id: String, val cobro: DriverCheckout)
@Serializable private data class SharedOffer(
    val id: String,
    val numero: String? = null,
    @SerialName("lanzada_en") val dispatchedAt: String,
    @SerialName("valor_conductor") val driverFare: Double? = null,
    @SerialName("segundos_aviso") val noticeSeconds: Int,
    val origen: String? = null,
    val destino: String? = null,
    @SerialName("referencia_origen") val originReference: String? = null,
    @SerialName("referencia_destino") val destinationReference: String? = null,
    @SerialName("origen_con_gps") val originHasGps: Boolean = false,
    @SerialName("destino_con_gps") val destinationHasGps: Boolean = false
)
@Serializable
internal data class ScheduledDriverOffer(
    val id: String,
    val numero: String? = null,
    @SerialName("fecha_servicio") val fechaServicio: String,
    @SerialName("valor_conductor") val tarifa: Double? = null
)
class RideNoLongerAvailable : IllegalStateException("Esta oferta ya no está disponible.")
data class PortalRide(val number: String, val date: String, val origin: String, val destination: String, val status: String, val fare: String, val passenger: String = "—", val paymentMethod: String? = null)

class DispatchRideRepository(private val client: SupabaseClient) {
    internal suspend fun scheduledOffers(): List<ScheduledDriverOffer> =
        client.postgrest.rpc("viper_ofertas_programadas").decodeList<ScheduledDriverOffer>()

    internal suspend fun reserveScheduledOffer(rideId: String): Boolean =
        client.postgrest.rpc("viper_reservar_oferta_programada", buildJsonObject { put("p_operacion", rideId) }).decodeAs<Boolean>()

    internal suspend fun cancelOwnScheduledRide(rideId: String, reason: String): Boolean =
        client.postgrest.rpc("viper_liberar_mi_programada", buildJsonObject {
            put("p_viaje", rideId)
            put("p_motivo", reason)
        }).decodeAs<Boolean>()

    internal suspend fun releaseActiveAssignment(rideId: String, reason: String): Boolean =
        client.postgrest.rpc("viper_liberar_mi_asignacion_activa", buildJsonObject {
            put("p_viaje", rideId)
            put("p_motivo", reason)
        }).decodeAs<Boolean>()

    private val relaunchLock = kotlinx.coroutines.sync.Mutex()
    private val handledRelaunch = mutableMapOf<String,String>()
    internal suspend fun consumeRelaunchEvents(eligible:Set<String>): Set<String> = relaunchLock.withLock {
        if(eligible.isEmpty()) return@withLock emptySet()
        if(client.auth.currentSessionOrNull()==null) return@withLock emptySet()
        val events=try { kotlinx.coroutines.withTimeoutOrNull(2000L) {
            client.postgrest.rpc("viper_mis_relanzamientos_v1").decodeAs<JsonArray>()
        } ?: return@withLock emptySet() }
        catch(e:kotlinx.coroutines.CancellationException){throw e} catch(_:Exception){return@withLock emptySet()}
        val fresh=mutableSetOf<String>()
        for(entry in events) {
            val event=entry as? JsonObject ?: continue
            val id=event["id"]?.jsonPrimitive?.contentOrNull ?: continue
            val revision=event["evento"]?.jsonPrimitive?.contentOrNull ?: continue
            if(id in eligible && handledRelaunch[id]!=revision) {handledRelaunch[id]=revision;fresh.add(id)}
        }
        fresh
    }
    private val availabilityLock = kotlinx.coroutines.sync.Mutex()
    var sharedOffersEnabled = false
        private set
    private var shareHeartbeatAt = 0L
    private var passengerLabels = emptyMap<String, String>()
    private var paymentLabels = emptyMap<String, String>()
    private var passengerLabelFetchedFor = emptySet<String>()
    private var passengerLabelsAt = -60_000L

    // A missing endpoint is different from a timeout, expired session, or denied access.
    suspend fun supportsDispatchStep(rpc: String): Boolean? = try {
        client.postgrest.rpc(rpc)
        true
    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
      catch (e: PostgrestRestException) { if (e.code == "PGRST202") false else null }
      catch (_: Exception) { null }

    suspend fun sharedOffersOnline(on: Boolean, force: Boolean = false): Boolean = availabilityLock.withLock {
        if (!on) sharedOffersEnabled = false
        val now = android.os.SystemClock.elapsedRealtime()
        if (on && sharedOffersEnabled && !force && now - shareHeartbeatAt < 25000L) return@withLock true
        val result = client.postgrest.rpc("viper_ofertas_en_linea", buildJsonObject { put("p_activo", on) }).decodeAs<Boolean>()
        sharedOffersEnabled = on && result
        if (sharedOffersEnabled) shareHeartbeatAt = now
        result
    }

    suspend fun heartbeatDispatchGps(shift: String, paused: Boolean): Boolean =
        client.postgrest.rpc("viper_gps_turno_pulso", buildJsonObject {
            put("p_turno", shift); put("p_en_pausa", paused)
        }).decodeAs<Boolean>()

    suspend fun endDispatchGpsHeartbeat(shift: String): Boolean =
        client.postgrest.rpc("viper_gps_turno_finalizar", buildJsonObject { put("p_turno", shift) }).decodeAs<Boolean>()

    suspend fun publishDispatchGps(lat: Double, lng: Double, precisionMeters: Int, paused: Boolean): Boolean =
        client.postgrest.rpc("viper_publicar_gps_unidad_v2", buildJsonObject {
            put("p_lat", lat); put("p_lng", lng); put("p_precision", precisionMeters); put("p_en_pausa", paused)
        }).decodeAs<Boolean>()

    suspend fun timedPause(minutes: Int?): java.time.Instant? {
        val response = client.postgrest.rpc("viper_pausa_conductor", buildJsonObject {
            if (minutes == null) put("p_minutos", JsonNull) else put("p_minutos", minutes)
        })
        if (minutes == 0) {
            // A successful resume can return SQL NULL or an empty body.
            // Read state back so that the UI does not claim to be online prematurely.
            val remainingPause = timedPause(null)
            check(remainingPause == null || !remainingPause.isAfter(java.time.Instant.now()))
            return null
        }
        if (minutes == null && response.data.isBlank()) return null
        val result = response.decodeAs<JsonElement>()
        return (result as? JsonPrimitive)?.contentOrNull?.let { java.time.OffsetDateTime.parse(it.replace(' ', 'T').replace(Regex("([+-]\\d{2})$"), "$1:00")).toInstant() }
    }

    suspend fun sendFleetSafetyAlert(): Boolean =
        client.postgrest.rpc("viper_emitir_aviso_seguridad").decodeAs<Boolean>()

    suspend fun fleetSafetyAlerts(): List<String> =
        client.postgrest.rpc("viper_listar_avisos_seguridad").decodeList<FleetSafetyAlert>().map { it.id }

    suspend fun clearDispatchGps(): Boolean =
        client.postgrest.rpc("viper_dejar_gps_unidad").decodeAs<Boolean>()

    private suspend fun sharedOffers(includeRoute: Boolean = false): List<SharedOffer> {
        if (!sharedOffersEnabled) return emptyList()
        if (includeRoute) {
            try {
                return client.postgrest.rpc("viper_ofertas_disponibles_v2").decodeList<SharedOffer>()
            } catch (e: PostgrestRestException) {
                if (e.code != "PGRST202") throw e
            }
        }
        return client.postgrest.rpc("viper_ofertas_disponibles").decodeList<SharedOffer>()
    }

    suspend fun arriveAtDestination(rideId: String): DriverCheckout =
        client.postgrest.rpc("viper_llegar_destino_v2", buildJsonObject { put("p_viaje", rideId) }).decodeAs<DriverCheckout>()

    suspend fun closeRide(rideId: String, received: Boolean, amount: Double?, rating: Int?) {
        check(client.postgrest.rpc("viper_cobrar_y_cerrar_v2", buildJsonObject {
            put("p_viaje", rideId); put("p_recibido", received)
            put("p_monto", amount?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_calificacion", rating?.let { JsonPrimitive(it) } ?: JsonNull)
        }).decodeAs<Boolean>())
    }

    suspend fun closeRideWithDetails(rideId: String, received: Boolean, amount: Double?, rating: Int?, waitMinutes: Int?, note: String?) {
        check(client.postgrest.rpc("viper_cobrar_y_cerrar_v3", buildJsonObject {
            put("p_viaje", rideId); put("p_recibido", received)
            put("p_monto", amount?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_calificacion", rating?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_espera", waitMinutes?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_novedad", note?.let { JsonPrimitive(it) } ?: JsonNull)
        }).decodeAs<Boolean>())
    }

    suspend fun closeMobile100(rideId: String, received: Boolean, amount: Double?, rating: Int?, waitMinutes: Int?, note: String?, previous: String, method: String) {
        check(client.postgrest.rpc("viper_cierre_movil100", buildJsonObject {
            put("p_anterior",previous); put("p_metodo",method); put("p_viaje", rideId); put("p_recibido", received)
            put("p_monto", amount?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_calificacion", rating?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_espera", waitMinutes?.let { JsonPrimitive(it) } ?: JsonNull)
            put("p_novedad", note?.let { JsonPrimitive(it) } ?: JsonNull)
        }).decodeAs<Boolean>())
    }

    suspend fun assignedPassenger(rideId: String): AssignedPassenger? {
        val args = buildJsonObject { put("p_viaje", rideId) }
        val response = try {
            client.postgrest.rpc("viper_pasajero_carrera_activa_v2", args).decodeAs<JsonElement>()
        } catch (e: PostgrestRestException) {
            if (e.code != "PGRST202") throw e
            client.postgrest.rpc("viper_pasajero_carrera_activa", args).decodeAs<JsonElement>()
        }
        return if (response == JsonNull) null else Json.decodeFromJsonElement<AssignedPassenger>(response)
    }

    suspend fun assignedRides(driverId: String): List<AssignedRide> {
        // Security: the database must also restrict this filter using RLS.
        checkNotNull(client.auth.currentSessionOrNull()) { "Sesión no disponible" }
        val rowsAssigned = client.from("operaciones").select(Columns.list("id", "origen", "gps_origen", "destino", "referencia_origen", "referencia_destino", "gps_destino", "fecha_servicio", "valor_conductor", "estado", "numero_servicio", "creado_en","vehiculo_id")) {
            filter { eq("conductor_id", driverId) }
            order("fecha_servicio", Order.ASCENDING)
        }.decodeList<OperationRow>()
        val assignedUnits=try { kotlinx.coroutines.withTimeoutOrNull(1500L){rowsAssigned.mapNotNull{it.vehicleId}.distinct().chunked(70).flatMap{ids->client.from("vehiculos").select(Columns.list("id","numero_unidad")){filter{isIn("id",ids)}}.decodeAs<JsonArray>().mapNotNull{entry->val o=entry.jsonObject;val id=o["id"]?.jsonPrimitive?.contentOrNull;val unit=o["numero_unidad"]?.jsonPrimitive?.contentOrNull;if(id!=null&&!unit.isNullOrBlank())id to unit else null}}.toMap()}.orEmpty() } catch(e:kotlinx.coroutines.CancellationException){throw e} catch(_:Exception){emptyMap()}
        val assigned=rowsAssigned.mapNotNull { row ->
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
                originGps = row.gpsOrigen,
                destination = row.destino,
                destinationGps = row.gpsDestino,
                announcedAt = row.creadoEn,
                originReference = row.referenciaOrigen,
                destinationReference = row.referenciaDestino,
                originHasGps = !row.gpsOrigen.isNullOrBlank(),
                destinationHasGps = !row.gpsDestino.isNullOrBlank(),
                requestedTime = row.fechaServicio,
                driverFare = row.valorConductor?.let { "$" + "%.2f".format(java.util.Locale.US, it) } ?: "Por confirmar",
                status = status,
                number = row.numero ?: "Sin número",
                assignedUnit = row.vehicleId?.let(assignedUnits::get),
                scheduledRelease = DispatchSchedule.releaseAt(row.fechaServicio, row.creadoEn)
            )
        }
        val offers = try { kotlinx.coroutines.withTimeoutOrNull(1_500L) { sharedOffers(includeRoute = true) }.orEmpty() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        val proposals = offers.map { offer ->
            AssignedRide(offer.id, offer.origen.orEmpty(), offer.destino.orEmpty(), offer.dispatchedAt,
                offer.driverFare?.let { "$" + "%.2f".format(java.util.Locale.US, it) } ?: "Por confirmar",
                RideStatus.PENDING, offer.numero ?: "Oferta de Central", broadcast = true, noticeSeconds = offer.noticeSeconds,
                originReference = offer.originReference, destinationReference = offer.destinationReference,
                originHasGps = offer.originHasGps, destinationHasGps = offer.destinationHasGps, announcedAt = offer.dispatchedAt)
        }
        val waitingStages = try {
            kotlinx.coroutines.withTimeoutOrNull(1_500L) {
                assigned.filter { it.status == RideStatus.ACCEPTED }.map { it.id }.chunked(70).flatMap { ids ->
                    client.postgrest.rpc("viper_etapas_carreras", buildJsonObject { put("p_ids", JsonArray(ids.map { JsonPrimitive(it) })) })
                        .decodeList<DriverStage>()
                }.filter { it.etapa == "en_espera" }.associateBy { it.id }
            }.orEmpty()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyMap() }
        val checkouts = if (assigned.any { it.status == RideStatus.BOARDED }) {
            try { kotlinx.coroutines.withTimeoutOrNull(1_500L) {
                client.postgrest.rpc("viper_cierres_pendientes_v2").decodeList<PendingCheckout>().associate { it.id to it.cobro }
            }.orEmpty() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyMap() }
        } else emptyMap()
        // Use only the already authorized driver portal, matching immutable service numbers.
        if (assigned.isEmpty()) return proposals
        val activeNumbers=assigned.filter { it.status == RideStatus.PENDING || it.status == RideStatus.ACCEPTED || it.status == RideStatus.BOARDED }.map { it.number }.toSet()
        val now=android.os.SystemClock.elapsedRealtime()
        if(activeNumbers.isNotEmpty() && (now-passengerLabelsAt>=60_000L || !passengerLabelFetchedFor.containsAll(activeNumbers))) {
            passengerLabelsAt=now
            passengerLabelFetchedFor=activeNumbers
            try {
                kotlinx.coroutines.withTimeoutOrNull(1_500L) { portalHistory().filter { it.number != "—" } }
                    ?.let { authorized ->
                        passengerLabels = authorized.associate { it.number to it.passenger }
                        paymentLabels = authorized.mapNotNull { row -> row.paymentMethod?.let { row.number to it } }.toMap()
                    }
            }
            catch(e:kotlinx.coroutines.CancellationException) { throw e }
            catch(_:Exception) {}
        }
        return assigned.map { ride -> ride.copy(passenger = passengerLabels[ride.number] ?: "No disponible",
            paymentMethod = paymentLabels[ride.number], checkout = checkouts[ride.id],
            waitingForPassenger = ride.id in waitingStages, waitStartedAt = waitingStages[ride.id]?.startedAt) } + proposals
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
            PortalRide(field("numero"), field("fecha"), field("origen"), field("destino"), field("estado"), field("valor"), field("usuario"),
                (row["forma_pago"] as? JsonPrimitive)?.contentOrNull)
        }
    }


    private suspend fun registerStage(rideId: String, stage: String): String =
        client.postgrest.rpc("viper_registrar_etapa_conductor", buildJsonObject {
            put("p_viaje", rideId); put("p_etapa", stage)
        }).decodeAs<String>()

    // This RPC is idempotent for the same accepted ride and conductor; the
    // server retains the initial timestamp. No local waiting is billed on failure.
    suspend fun reportMeasurement(id: String, sample: LongArray) {
        client.postgrest.rpc("viper_prueba_guardar", buildJsonObject {
            put("viaje", id)
            put("mm", sample[0])
            put("minutos", sample[1])
            put("parcial", sample[2] != 0L)
        })
    }

    suspend fun markWaiting(rideId: String): Boolean =
        retryDispatchConnection { registerStage(rideId, "en_espera") == "en_espera" }

    suspend fun advanceRide(rideId: String, action: String): String {
        require(action == "abordar" || action == "terminar")
        if (action == "abordar") {
            try { return registerStage(rideId, "a_bordo") }
            catch (e: PostgrestRestException) { if (e.code != "PGRST202") throw e }
        }
        return client.postgrest.rpc("mv_avanzar_carrera_conductor", buildJsonObject {
            put("p_operacion_id", rideId)
            put("p_accion", action)
        }).decodeAs<String>()
    }

    suspend fun releaseAssignmentAsOffer(rideId: String): Boolean =
        client.postgrest.rpc("viper_rechazar_asignacion_a_oferta", buildJsonObject {
            put("p_operacion", rideId)
        }).decodeAs<Boolean>()

    suspend fun acceptRide(rideId: String, minutes:Int, broadcast: Boolean = false) {
        if (broadcast) {
            if (!client.postgrest.rpc("viper_tomar_oferta", buildJsonObject { put("p_operacion",rideId); put("p_minutos",minutes) }).decodeAs<Boolean>())
                throw RideNoLongerAvailable()
            return
        }
        check(client.postgrest.rpc("mv_aceptar_eta",buildJsonObject { put("viaje",rideId); put("minutos",minutes) }).decodeAs<Boolean>())
    }
    internal data class RideAlerts(val pending: Set<String>, val reserved: Set<String>,val pendingSeconds:Map<String,Int> = emptyMap())

    internal suspend fun rideAlerts(driver: String): RideAlerts {
        val rows = client.from("operaciones").select(Columns.list("id","estado","fecha_servicio","creado_en")) {
            filter { eq("conductor_id",driver); isIn("estado",listOf("asignada","aceptada","en_curso")) }
        }.decodeAs<JsonArray>().map { it.jsonObject }
        val now = java.time.Instant.now()
        fun field(row: JsonObject, name: String) = row[name]?.jsonPrimitive?.contentOrNull
        fun release(row: JsonObject) = DispatchSchedule.releaseAt(field(row,"fecha_servicio").orEmpty(), field(row,"creado_en"))
        val reserved = rows.filter { field(it,"estado") == "aceptada" &&
            DispatchSchedule.reminderDue(release(it), field(it,"fecha_servicio").orEmpty(), now) }
            .mapNotNull { field(it,"id") }.toSet()
        val active = rows.any { field(it,"estado") == "en_curso" ||
            (field(it,"estado") == "aceptada" && release(it)?.isAfter(now) != true) }
        val alertsOffers=if(active) emptyList() else try { sharedOffers().filter{it.noticeSeconds>0} } catch(e:kotlinx.coroutines.CancellationException){throw e} catch(_:Exception){emptyList()}
        val pending = if (active) emptySet() else (rows.filter {
            field(it,"estado") == "asignada" && release(it)?.isAfter(now) != true && runCatching { java.time.OffsetDateTime.parse(field(it,"fecha_servicio").orEmpty()).atZoneSameInstant(java.time.ZoneId.of("America/Guayaquil")).toLocalDate()==now.atZone(java.time.ZoneId.of("America/Guayaquil")).toLocalDate() }.getOrDefault(false)
        }.mapNotNull { field(it,"id") } + alertsOffers.map { it.id }).toSet()
        return RideAlerts(pending, reserved, alertsOffers.associate { it.id to it.noticeSeconds.coerceIn(1,60) })
    }
    suspend fun referrals():List<String> {
        val user=checkNotNull(client.auth.currentUserOrNull()).id
        return client.from("referidos").select(Columns.list("nombre","tipo","estado")) {
            filter { eq("usuario_id",user) }
            order("creado_en",Order.DESCENDING)
            limit(50)
        }.decodeAs<JsonArray>().map { row -> listOf("nombre","tipo","estado").joinToString(" · ") { row.jsonObject.getValue(it).jsonPrimitive.content } }
    }
    suspend fun links()=client.postgrest.rpc("movitour_mis_enlaces_referentes").decodeAs<JsonArray>().map {
        it.jsonObject.getValue("codigo").jsonPrimitive.content to it.jsonObject.getValue("token").jsonPrimitive.content
    }
    suspend fun refer(name:String, type:String, contact:String) {
        client.from("referidos").insert(buildJsonObject { put("nombre",name); put("tipo",type); put("contacto",contact) })
    }
}