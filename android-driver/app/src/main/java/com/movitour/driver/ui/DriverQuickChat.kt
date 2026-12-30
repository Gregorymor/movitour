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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout

internal const val DISPATCH_WHATSAPP_NUMBER = "593981090370"
internal fun openDispatchWhatsApp(context: android.content.Context): Boolean {
    val uri = Uri.Builder().scheme("https").authority("wa.me").appendPath(DISPATCH_WHATSAPP_NUMBER).build()
    return listOf("com.whatsapp","com.whatsapp.w4b").any { pkg ->
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri).setPackage(pkg)) }.isSuccess
    }
}

/** Only a server-confirmed active assignment can supply the destination.
 * The driver reviews and sends in WhatsApp; this app only prepares a local draft. */
internal fun customerWhatsAppUri(number: String, message: String?): Uri {
    require(number.matches(Regex("[1-9][0-9]{7,14}")))
    require(message == null || (message.isNotBlank() && message.length <= 1000))
    return Uri.Builder().scheme("https").authority("wa.me").appendPath(number)
        .apply { if (message != null) appendQueryParameter("text", message) }.build()
}

@Composable
internal fun DriverQuickChat(
    rides: List<AssignedRide>,
    loadContact: suspend (String) -> ActiveWhatsAppContact?,
    onDispatch: () -> Unit,
    onDismiss: () -> Unit,
    openCustomer: ((Uri) -> Boolean)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentRides by rememberUpdatedState(rides)
    var contactNames by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    fun knownName(ride: AssignedRide): String? = ride.passenger.trim().takeIf {
        it.isNotBlank() && !it.equals("No disponible",true) && !it.equals("null",true)
    }
    fun clientName(ride: AssignedRide) = contactNames[ride.id] ?: knownName(ride) ?: "Cliente de "+ride.number
    // The roster already includes the authorized passenger name. Only resolve missing names,
    // concurrently and without blocking selection or composing a message.
    LaunchedEffect(rides.map { it.id to knownName(it) }) {
        val ids = rides.map { it.id }.toSet()
        contactNames = contactNames.filterKeys { it in ids }
        coroutineScope {
            rides.filter { knownName(it) == null && contactNames[it.id] == null }.forEach { ride ->
                launch {
                    try {
                        val name = withTimeout(5_000L) { loadContact(ride.id) }?.nombre?.trim()?.takeIf { it.isNotBlank() }
                        if (name != null && currentRides.any { it.id == ride.id }) contactNames = contactNames + (ride.id to name)
                    } catch (_: TimeoutCancellationException) { /* Selection is still available. */ }
                      catch (e: CancellationException) { throw e }
                      catch (_: Exception) { /* Never use an unverified number. */ }
                }
            }
        }
    }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var drafts by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var loadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val selected = rides.firstOrNull { it.id == selectedId }
    fun close() { loadJob?.cancel(); onDismiss() }
    fun openFor(ride: AssignedRide, message: String?) {
        if (busy != null || (message != null && message.isBlank())) return
        busy = ride.id
        problem = null
        loadJob = scope.launch {
            try {
                // Resolve at the moment of opening; never use a cached phone number.
                val info = withTimeout(8_000L) { loadContact(ride.id) }
                if (currentRides.none { it.id == ride.id && !it.broadcast &&
                        it.status in setOf(RideStatus.ACCEPTED,RideStatus.BOARDED) }) {
                    problem = "La carrera ya no está asignada. Consulta con Despacho."
                    return@launch
                }
                val freshName = info?.nombre?.trim()?.takeIf { it.isNotBlank() }
                val shownName = contactNames[ride.id] ?: knownName(ride)
                if (freshName != null) contactNames = contactNames + (ride.id to freshName)
                fun comparableName(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase()
                if (freshName != null && shownName != null && comparableName(freshName) != comparableName(shownName)) {
                    problem = "El contacto se actualizó. Revisa el destinatario y vuelve a abrir WhatsApp."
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
                // Do not lose punctuation, spaces, line breaks, accents or emoji.
                // The immutable draft is encoded exactly once as WhatsApp's text parameter.
                val uri = customerWhatsAppUri(normalized, message)
                val opened = openCustomer?.invoke(uri) ?: listOf("com.whatsapp","com.whatsapp.w4b").any { pkg ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri).setPackage(pkg)) }.isSuccess
                }
                if (opened) onDismiss()
                else problem = "No se pudo abrir WhatsApp. Tu mensaje se conserva; vuelve a intentar."
            } catch (_: TimeoutCancellationException) { problem = "La conexión demoró demasiado. Tu mensaje se conserva; vuelve a intentar." }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { problem = "No se pudo verificar el contacto. Tu mensaje se conserva; vuelve a intentar." }
            finally { busy = null }
        }
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(if (selected == null) "Chat" else clientName(selected), fontWeight = FontWeight.Bold, color = Color(0xFF112A49)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (selected != null) {
                    Text(selected.number, style = MaterialTheme.typography.bodySmall)
                    val draft = drafts[selected.id].orEmpty()
                    OutlinedTextField(value = draft, onValueChange = { drafts = drafts + (selected.id to it.take(1000)) },
                        enabled = busy == null, modifier = Modifier.fillMaxWidth(), label = { Text("Mensaje para el cliente") },
                        minLines = 2, maxLines = 4)
                    Button(enabled = busy == null && draft.isNotBlank(),
                        onClick = { openFor(selected,draft) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF166546))) {
                        Text(if (busy != null) "Verificando contacto…" else "Abrir WhatsApp con mensaje", fontWeight = FontWeight.SemiBold)
                    }
                    Text("Revisa el mensaje y pulsa Enviar en WhatsApp.", style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = busy == null && draft.isBlank(), onClick = { openFor(selected,null) },
                        modifier = Modifier.fillMaxWidth()) { Text("Abrir chat sin mensaje") }
                } else {
                    Text("Clientes · WhatsApp", fontWeight = FontWeight.Bold)
                    if (rides.isEmpty()) Text("Tendrás acceso al contacto cuando aceptes una carrera.")
                    rides.forEach { ride ->
                        key(ride.id) {
                            Button(enabled = busy == null,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF166546)),
                                onClick = { selectedId = ride.id; problem = null }) {
                                Column {
                                    Text("WhatsApp · "+clientName(ride), fontWeight = FontWeight.SemiBold)
                                    Text(ride.number, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    OutlinedButton(enabled = busy == null, onClick = { if (openDispatchWhatsApp(context)) onDismiss() else problem = "No se pudo abrir WhatsApp. Verifica que esté instalado." }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Despacho · WhatsApp", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(enabled = busy == null, onClick = { onDismiss(); onDispatch() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Despacho · Chat interno", fontWeight = FontWeight.SemiBold)
                    }
                }
                if (selectedId != null && selected == null) Text("La carrera ya no está asignada.", color = MaterialTheme.colorScheme.error)
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }, confirmButton = { TextButton(onClick = {
            if (selectedId != null && busy == null) { selectedId = null; problem = null } else close()
        }) { Text(if (selectedId != null && busy != null) "Cancelar" else "Volver") } }
    )
}
