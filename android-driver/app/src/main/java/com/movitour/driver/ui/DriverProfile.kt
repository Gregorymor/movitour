package com.movitour.driver.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

internal fun JsonObject.label(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

@Composable
internal fun DriverProfileScreen(client: SupabaseClient, driverId: String, back: () -> Unit) {
    var profile by remember(client, driverId) { mutableStateOf<JsonObject?>(null) }
    var portrait by remember(client, driverId) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(client, driverId) { mutableStateOf(false) }
    var retry by remember(client, driverId) { mutableIntStateOf(0) }
    LaunchedEffect(client, driverId, retry) {
        failed = false
        try {
            val summary = client.postgrest.rpc("movitour_conductor", buildJsonObject {
                put("accion", "resumen")
                put("datos", buildJsonObject { put("modo", "portal") })
            }).decodeAs<JsonObject>()
            check(summary.label("id") == driverId)
            profile = summary
            val path = summary.label("foto_perfil")
            if (path != null) portrait = try {
                loadPortrait(client, path)
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { null }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            profile = null
            portrait = null
            failed = true
        }
    }
    val data = profile
    if (data != null) {
        DriverProfileCard(data, portrait)
        DriverProfileContact(client, driverId)
        DriverDocumentsScreen(client, driverId)
    } else {
        Text("Mi perfil", style = MaterialTheme.typography.headlineSmall)
        if (failed) {
            Text("No se pudo consultar tu perfil.", color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { retry++ }) { Text("Reintentar") }
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    OutlinedButton(onClick = back, modifier = Modifier.fillMaxWidth()) {
        Text("← Volver a Carreras en línea")
    }
}

@Composable
internal fun DriverProfileCard(data: JsonObject, portrait: ImageBitmap? = null) {
    val navy = Color(0xFF112A49)
    val kind = when (data.label("categoria")) {
        "socio" -> "Socio"
        "socio_conductor" -> "Socio conductor"
        "conductor" -> "Conductor"
        else -> "Por clasificar"
    }
    Text("Mi perfil", style = MaterialTheme.typography.headlineSmall, color = navy)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F8FC))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (portrait != null) {
                    Image(portrait, contentDescription = "Foto del conductor", contentScale = ContentScale.Crop,
                        modifier = Modifier.size(64.dp).clip(MaterialTheme.shapes.medium))
                } else {
                    Surface(shape = MaterialTheme.shapes.medium, color = Color(0xFFE8F0F8)) {
                        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Person, null, tint = navy)
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(data.label("nombre") ?: "Conductor", color = navy,
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Surface(color = Color(0xFFFFE9A4), shape = MaterialTheme.shapes.small) {
                        Text(kind, color = navy, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
            data.label("tipo_licencia")?.let { Text("Tipo de licencia: " + it) }
            data.label("licencia_vence")?.let { raw ->
                val date = runCatching {
                    java.time.LocalDate.parse(raw.take(10)).format(
                        java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale("es","EC")))
                }.getOrDefault(raw)
                Text("Vence licencia: " + date)
            }
            HorizontalDivider()
            Text("Vehículos asignados", color = navy, fontWeight = FontWeight.SemiBold)
            val vehicles = (data["vehiculos_asignados"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            if (vehicles.isEmpty()) Text("Sin vehículo asignado")
            vehicles.forEach { vehicle ->
                Surface(shape = MaterialTheme.shapes.medium, color = Color(0xFFF0F4F9), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Placa: " + (vehicle.label("placa") ?: "Sin placa"), color = navy, fontWeight = FontWeight.Bold)
                        vehicle.label("unidad")?.let { Text("Unidad " + it, color = navy) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DriverProfileContact(client: SupabaseClient, driverId: String) {
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var email by remember(client,driverId) { mutableStateOf(client.auth.currentUserOrNull()?.email) }
    LaunchedEffect(client,driverId,lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try { email=client.auth.retrieveUserForCurrentSession(updateSession=false).email }
            catch(e:CancellationException){throw e}
            catch(_:Exception){}
        }
    }
    key(client,driverId) {
        DriverPhoneContactCard(driverId,email,
            call={args->client.postgrest.rpc("viper_mi_telefono_conductor_v2",args).decodeAs<JsonObject>()},
            readLegacy={client.postgrest.rpc("viper_mi_telefono_conductor",buildJsonObject{}).decodeAs<JsonObject>()},
            onEmail={next->
                val returned=client.auth.updateUser(redirectUrl="https://viper.moviturs.com/conductores"){this.email=next}
                val current=returned.email
                email=current?:email
                if(current.equals(next,ignoreCase=true)) "Correo actualizado."
                else "Solicitud iniciada. Revisa tus correos para verificar el cambio."
            })
    }
}

/** Same authenticated v2 contract and UI in production and isolated instrumentation. */
@Composable
internal fun DriverPhoneContactCard(driverId:String,email:String?,
    call:suspend(JsonObject)->JsonObject,readLegacy:suspend()->JsonObject,onEmail:suspend(String)->String) {
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val mutex=remember(driverId){Mutex()}
    var number by remember(driverId){mutableStateOf<String?>(null)}
    var phoneAvailable by remember(driverId){mutableStateOf(false)}
    var phonePending by remember(driverId){mutableStateOf<String?>(null)}
    var phoneRequestState by remember(driverId){mutableStateOf<String?>(null)}
    var refresh by remember(driverId){mutableIntStateOf(0)}
    val callCurrent by rememberUpdatedState(call)
    val legacyCurrent by rememberUpdatedState(readLegacy)
    fun applyPhone(result:JsonObject) {
        check(result.label("conductor_id")==driverId)
        val state=result.label("estado")
        val pending=result.label("pendiente")
        check((state=="pendiente")== (pending!=null))
        number=result.label("telefono")
        phonePending=pending
        phoneRequestState=state
    }
    suspend fun readPhone()=mutex.withLock {
        try{
            applyPhone(callCurrent(buildJsonObject{}));phoneAvailable=true
        }catch(e:CancellationException){throw e}
        catch(_:Exception){
            phoneAvailable=false
            // Read-only legacy fallback. Never submit p_telefono to the old RPC.
            try {
                val old=legacyCurrent()
                if(old.label("conductor_id")==driverId) number=old.label("telefono")
            }catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }
    LaunchedEffect(driverId,lifecycle,phonePending!=null,refresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            readPhone()
            while(phonePending!=null) { delay(15_000L);readPhone() }
        }
    }
    DriverContactCard(email,number,phoneAvailable,onEmail=onEmail,onPhone={next->
        mutex.withLock {
            try {
                check(phoneAvailable && phonePending==null)
                val result=callCurrent(buildJsonObject{put("p_telefono",next)})
                applyPhone(result)
                val outcome=result["resultado"] as? JsonObject
                if((outcome?.get("ok") as? JsonPrimitive)?.booleanOrNull!=true ||
                    outcome?.label("estado")!="pendiente" || phonePending!=next)
                    throw IllegalStateException(when(outcome?.label("estado")) {
                        "numero_no_disponible"->"El número no está disponible."
                        "ya_hay_pendiente"->"Ya tienes una solicitud pendiente."
                        "sin_cambio"->"Ese teléfono ya está vigente."
                        else->"No se confirmó la solicitud."
                    })
            } catch(e:CancellationException) {
                phoneAvailable=false;refresh++
                throw e
            } catch(e:Exception) {
                phoneAvailable=false;refresh++
                throw e
            }
        }
    },phonePending=phonePending,phoneRequestState=phoneRequestState)
}

internal suspend fun loadPortrait(client: SupabaseClient, path: String): ImageBitmap? =
                withContext(Dispatchers.IO) {
                    val bytes = client.storage["documentos-conductores"].downloadAuthenticated(path)
                    if (bytes.size > 12_000_000) null else {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 768) sample *= 2
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                            BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                    }
                }
