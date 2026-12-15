package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal fun chatConversationTitle(value: String?) =
    value.orEmpty().substringBefore(" · Llegada en ").ifBlank { "Chat" }

@Composable
internal fun TripChat(client: SupabaseClient?, passenger: Boolean, exit: () -> Unit) {
    var room by remember { mutableStateOf<JsonObject?>(null) }
    var rows by remember { mutableStateOf(emptyList<JsonObject>()) }
    var error by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val window = remember(context) {
        generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext?.takeUnless { base -> base === it } }
            .filterIsInstance<android.app.Activity>().firstOrNull()?.window
    }
    DisposableEffect(window) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) window?.setHideOverlayWindows(true)
        onDispose {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) window?.setHideOverlayWindows(false)
        }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val key = room?.label("sala")
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val navy = Color(0xFF112A49)
    fun back() {
        if (sending) return
        if (key == null) exit() else { room = null; rows = emptyList(); text = ""; error = false }
    }
    androidx.activity.compose.BackHandler { back() }
    suspend fun rpc(body: String? = null): JsonArray {
        if (client == null) return JsonArray(emptyList())
        return client.postgrest.rpc("mv_chat", buildJsonObject {
            put("modo", if (passenger) "pasajero" else "conductor")
            key?.let { put("sala", it) }
            body?.let { put("texto", it) }
        }).decodeAs<JsonArray>()
    }
    LaunchedEffect(key, retry) {
        while (isActive) {
            if (lifecycle.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && !sending) {
                try {
                    val data = rpc()
                    ensureActive()
                    if (!sending) { rows = data.map { it.jsonObject }; error = false }
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { error = true; rows = emptyList() }
            }
            delay(if (key == null) 10000L else 5000L)
        }
    }
    Column(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { back() }, enabled = !sending) { Text(if (key == null) "← Volver" else "← Conversaciones") }
        Text(chatConversationTitle(room?.label("titulo")), style = MaterialTheme.typography.headlineSmall)
        Text(if (key == null) "Elige una conversación" else if (key.startsWith("d:")) "Solo conductor y Despacho" else "Visible para cliente, conductor asignado y Despacho", style = MaterialTheme.typography.bodySmall)
        if (error) TextButton(onClick = { retry++ }) { Text("No se pudo actualizar · Reintentar") }
        if (rows.isEmpty() && !error) Text(if (key == null) "Sin conversaciones disponibles" else "Todavía no hay mensajes")
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = key != null, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows) { row ->
                if (key == null) {
                    OutlinedButton(onClick = { room = row; rows = emptyList() }, modifier = Modifier.fillMaxWidth()) {
                        Text(chatConversationTitle(row.label("titulo")) + (row.label("pendientes")?.toIntOrNull()?.takeIf { it > 0 }?.let { " · $it sin leer" } ?: ""))
                    }
                } else {
                    val mine = row.label("propio") == "true"
                    Card(Modifier.fillMaxWidth().padding(start = if (mine) 36.dp else 0.dp, end = if (mine) 0.dp else 36.dp),
                        colors = CardDefaults.cardColors(containerColor = if (mine) navy else Color(0xFFE9EFF7), contentColor = if (mine) Color.White else navy)) {
                        Column(Modifier.padding(12.dp)) {
                            Text((if (mine) "Tú" else row.label("autor").orEmpty()) + " · " + row.label("hora").orEmpty(), style = MaterialTheme.typography.labelSmall)
                            Text(row.label("mensaje").orEmpty())
                        }
                    }
                }
            }
        }
        if (key != null) Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedTextField(value = text, onValueChange = { text = it.take(1000) }, modifier = Modifier.weight(1f), label = { Text("Mensaje") }, enabled = !sending, maxLines = 3)
            Button(enabled = !sending && text.isNotBlank() && client != null, onClick = {
                sending = true
                scope.launch {
                    try {
                        rows = rpc(text.trim()).map { it.jsonObject }
                        text = ""; error = false; retry++
                        list.scrollToItem(0)
                    } catch (e: CancellationException) { throw e }
                      catch (_: Exception) { android.widget.Toast.makeText(context, "Envío sin confirmar. Revisa el chat antes de repetir.", android.widget.Toast.LENGTH_LONG).show() }
                    finally { sending = false }
                }
            }) { Text("Enviar") }
        }
    }
}
