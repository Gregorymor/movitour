package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun PassengerScreen(client: SupabaseClient?, back: () -> Unit, chat: () -> Unit = {}) {
    var origin by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var ticket by remember { mutableStateOf<JsonObject?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun send(action: String) {
        if (busy || client == null) return
        busy = true
        scope.launch {
            try {
                ticket = client.postgrest.rpc("mv_pasajero", buildJsonObject {
                    put("accion", action)
                    if (action == "crear") {
                        put("origen", origin.trim())
                        put("destino", destination.trim())
                        put("telefono", phone.trim())
                    }
                    if (action == "cancelar") put("solicitud", ticket?.label("id"))
                }).decodeAs<JsonObject>()
                loaded = true
                notice = ""
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) {
                loaded = false
                notice = "No se pudo confirmar el estado. Actualiza antes de volver a solicitar."
            } finally { busy = false }
        }
    }
    LaunchedEffect(client) { send("ver") }
    OutlinedButton(onClick = back) { Text("← Volver al modo conductor") }
    Text("Modo pasajero", style = MaterialTheme.typography.headlineSmall)
    OutlinedButton(onClick = chat) { Text("Chat con Despacho y conductor") }
    Text("Solicita una carrera en la ciudad. Despacho recibirá tu teléfono y recorrido para confirmar disponibilidad y precio.")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (notice.isNotEmpty()) Text(notice, color = MaterialTheme.colorScheme.error)
    val status = ticket?.label("estado")
    if (status != null) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Última solicitud · " + status, style = MaterialTheme.typography.titleMedium)
                Text(ticket?.label("origen").orEmpty() + " → " + ticket?.label("destino").orEmpty())
                if (status == "pendiente") TextButton(enabled = loaded && !busy, onClick = { send("cancelar") }) { Text("Cancelar solicitud") }
            }
        }
    }
    if (status != "pendiente" && status != "en revisión") {
        OutlinedTextField(origin, { origin = it.take(180) }, Modifier.fillMaxWidth(), label = { Text("Origen") }, singleLine = true)
        OutlinedTextField(destination, { destination = it.take(180) }, Modifier.fillMaxWidth(), label = { Text("Destino") }, singleLine = true)
        OutlinedTextField(phone, { phone = it.trim().take(13) }, Modifier.fillMaxWidth(), label = { Text("Teléfono · 09XXXXXXXX") }, singleLine = true)
        Button(enabled = loaded && !busy && origin.trim().length >= 3 && destination.trim().length >= 3 &&
            !origin.trim().equals(destination.trim(), true) && phone.matches(Regex("(09|[+]5939)[0-9]{8}")),
            onClick = { send("crear") }, modifier = Modifier.fillMaxWidth()) { Text("Solicitar a despacho") }
    }
    TextButton(enabled = !busy, onClick = { send("ver") }) { Text("Actualizar estado") }
}
