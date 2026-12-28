package com.movitour.driver.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.ActiveWhatsAppContact
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal const val DISPATCH_WHATSAPP_NUMBER = "593981090370"
internal fun openDispatchWhatsApp(context: android.content.Context): Boolean {
    val uri = Uri.Builder().scheme("https").authority("wa.me").appendPath(DISPATCH_WHATSAPP_NUMBER).build()
    return listOf("com.whatsapp","com.whatsapp.w4b").any { pkg ->
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri).setPackage(pkg)) }.isSuccess
    }
}

/** Only an active, confirmed assignment may resolve its authorized number.
 * WhatsApp maintains the conversation history; Movitour never sends a message here. */
@Composable
internal fun DriverQuickChat(
    rides: List<AssignedRide>,
    loadContact: suspend (String) -> ActiveWhatsAppContact?,
    onDispatch: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentRides by rememberUpdatedState(rides)
    var contactNames by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    LaunchedEffect(rides.map { it.id }) {
        contactNames = emptyMap()
        for (ride in rides) {
            try {
                val name = withTimeout(6_000L) { loadContact(ride.id) }?.nombre?.trim()?.takeIf { it.isNotBlank() }
                if (name != null) contactNames = contactNames + (ride.id to name)
            } catch (_: TimeoutCancellationException) { /* Nombre pendiente; tap retries exact contact. */ }
              catch (e: CancellationException) { throw e }
              catch (_: Exception) { /* Never use unverified number. */ }
        }
    }
    var busy by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var loadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun close() { loadJob?.cancel(); onDismiss() }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("Chat", fontWeight = FontWeight.Bold, color = Color(0xFF112A49)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Clientes · WhatsApp", fontWeight = FontWeight.Bold)
                if (rides.isEmpty()) Text("Tendrás acceso al contacto cuando aceptes una carrera.")
                rides.forEach { ride ->
                    key(ride.id) {
                        Button(enabled = busy == null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF166546)),
                            onClick = {
                                if (busy != null) return@Button
                                busy = ride.id
                                problem = null
                                loadJob = scope.launch {
                                    try {
                                        // Read at the moment of tapping from the authenticated server.
                                        val info = withTimeout(8_000L) { loadContact(ride.id) }
                                        if (currentRides.none { it.id == ride.id && !it.broadcast &&
                                                it.status in setOf(RideStatus.ACCEPTED,RideStatus.BOARDED) }) {
                                            problem = "La carrera ya no está asignada. Consulta con Despacho."
                                            return@launch
                                        }
                                        val raw = info?.telefono.orEmpty()
                                        val normalized = raw.takeIf { value -> value.all { it in "+0123456789()- ." } }
                                            ?.let(::normalizeDriverContactPhone)?.removePrefix("+")
                                            ?.takeIf { it.matches(Regex("[1-9][0-9]{7,14}")) }
                                        if (normalized == null) {
                                            problem = "No hay un número de WhatsApp confirmado para este cliente. Consulta con Despacho."
                                            return@launch
                                        }
                                        val uri = Uri.Builder().scheme("https").authority("wa.me").appendPath(normalized).build()
                                        val opened = listOf("com.whatsapp","com.whatsapp.w4b").any { pkg ->
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri).setPackage(pkg)) }.isSuccess
                                        }
                                        if (opened) onDismiss() else problem = "No se pudo abrir WhatsApp. Verifica que esté instalado."
                                    } catch (_: TimeoutCancellationException) { problem = "No se pudo verificar el contacto. Vuelve a intentar." }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { problem = "No se pudo verificar el contacto. Intenta otra vez o consulta con Despacho." }
                                    finally { busy = null }
                                }
                            }) { Text(if (busy == ride.id) "Abriendo WhatsApp…" else "WhatsApp · "+(contactNames[ride.id] ?: "Cliente de "+ride.number),
                                fontWeight = FontWeight.SemiBold) }
                    }
                }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                HorizontalDivider()
                OutlinedButton(enabled = busy == null, onClick = { if (openDispatchWhatsApp(context)) onDismiss() else problem = "No se pudo abrir WhatsApp. Verifica que esté instalado." }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Despacho · WhatsApp", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(enabled = busy == null, onClick = { onDismiss(); onDispatch() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Despacho · Chat interno", fontWeight = FontWeight.SemiBold)
                }
            }
        }, confirmButton = { TextButton(onClick=::close) { Text("Volver") } }
    )
}
