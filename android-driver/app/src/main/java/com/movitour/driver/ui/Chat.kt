package com.movitour.driver.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import com.movitour.driver.ChatAlertTarget
import com.movitour.driver.validChatRoom
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.HeadsetMic
import androidx.compose.material.icons.outlined.Send
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal fun chatConversationTitle(value: String?) =
    value.orEmpty().substringBefore(" · Llegada en ").ifBlank { "Chat" }

@Composable
internal fun TripChat(client: SupabaseClient?, passenger: Boolean, dispatchDraft: String? = null,
                      request: ChatAlertTarget? = null, onRoomVisible: (String?) -> Unit = {},
                      onRequestHandled: () -> Unit = {}, exit: () -> Unit) =
    TripChatScreen(client, passenger, exit, dispatchDraft = dispatchDraft, requestedRoom = request?.room,
        requestId = request?.request, onRoomVisible = onRoomVisible, onRequestHandled = onRequestHandled)

@Composable
internal fun TripChatScreen(
    client: SupabaseClient?,
    passenger: Boolean,
    exit: () -> Unit,
    dispatchDraft: String? = null,
    requestedRoom: String? = null,
    requestId: String? = null,
    onRoomVisible: (String?) -> Unit = {},
    onRequestHandled: () -> Unit = {},
    fixture: (suspend (String?, String?) -> JsonArray)? = null
) {
    var room by remember { mutableStateOf<JsonObject?>(null) }
    var rows by remember { mutableStateOf(emptyList<JsonObject>()) }
    var error by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var unsentDispatchDraft by remember(dispatchDraft) { mutableStateOf(dispatchDraft.takeUnless { passenger }) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val window = remember(context) {
        generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext?.takeUnless { base -> base === it } }
            .filterIsInstance<android.app.Activity>().firstOrNull()?.window
    }
    DisposableEffect(window) {
        val previousMode = window?.attributes?.softInputMode
        previousMode?.let { mode ->
            val adjustMask = android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
            window?.setSoftInputMode((mode and adjustMask.inv()) or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) window?.setHideOverlayWindows(true)
        onDispose {
            previousMode?.let { window?.setSoftInputMode(it) }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) window?.setHideOverlayWindows(false)
        }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val key = room?.label("sala")
    var pendingRoom by remember { mutableStateOf<String?>(null) }
    var requestedUnavailable by remember { mutableStateOf(false) }
    val visibleChanged by rememberUpdatedState(onRoomVisible)
    DisposableEffect(key, passenger) {
        if (!passenger) visibleChanged(key)
        onDispose { if (!passenger) visibleChanged(null) }
    }
    LaunchedEffect(requestId) {
        val target = validChatRoom(requestedRoom)
        if (!passenger && requestId != null && target != null) {
            if (key == target) onRequestHandled()
            else {
                pendingRoom = target
                requestedUnavailable = false
                room = null
                rows = emptyList()
                text = ""
                error = false
                loading = true
            }
        }
    }
    var dictatingRoom by remember { mutableStateOf<String?>(null) }
    var dictationStatus by remember(key) { mutableStateOf<String?>(null) }
    val dictation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val requested = dictatingRoom
        dictatingRoom = null
        if (key != null && key == requested && result.resultCode == Activity.RESULT_OK) {
            val transcribed = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            val draft = combineTripNote(text, transcribed)
            if (transcribed.isBlank()) dictationStatus = "No se reconoció el dictado."
            else if (draft.length > 1000) dictationStatus = "El dictado supera el espacio disponible del mensaje."
            else { text = draft; dictationStatus = null }
        }
    }
    val scope = rememberCoroutineScope()
    val list = androidx.compose.runtime.key(key) { rememberLazyListState() }
    val navy = Color(0xFF112A49)
    fun back() {
        if (sending) return
        if (key == null) exit() else { room = null; rows = emptyList(); text = ""; error = false; loading = true }
    }
    androidx.activity.compose.BackHandler { back() }
    suspend fun rpc(body: String? = null): JsonArray {
        fixture?.let { return it(key, body) }
        if (client == null) return JsonArray(emptyList())
        if (client.auth.currentSessionOrNull() == null) throw IllegalStateException("Sesión sin confirmar")
        return client.postgrest.rpc("mv_chat", buildJsonObject {
            put("modo", if (passenger) "pasajero" else "conductor")
            key?.let { put("sala", it) }
            body?.let { put("texto", it) }
        }).decodeAs<JsonArray>()
    }
    LaunchedEffect(key, retry, pendingRoom) {
        while (isActive) {
            if (lifecycle.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && !sending) {
                try {
                    val data = rpc()
                    ensureActive()
                    if (!sending) {
                        val items = data.map { it.jsonObject }
                        val wanted = pendingRoom
                        if (key == null && wanted != null) {
                            // Notification tap must resolve against authorized rooms before reading one.
                            val authorized = items.singleOrNull { it.label("sala") == wanted }
                            pendingRoom = null
                            onRequestHandled()
                            if (authorized != null) {
                                room = authorized
                                rows = emptyList()
                                error = false
                                loading = true
                                return@LaunchedEffect
                            }
                            requestedUnavailable = true
                        }
                        rows = if (key == null && dispatchDraft != null && !passenger)
                            items.filter { it.label("sala")?.startsWith("d:") == true }
                        else items
                        error = false
                    }
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { error = true }
            }
            loading = false
            delay(if (key == null) 10000L else 5000L)
        }
    }
    val gold = Color(0xFFFFE095)
    val ink = Color(0xFF172E47)
    val muted = Color(0xFF4C6177)
    val canvas = Color(0xFFF1F5FA)
    val dispatchOnly = key?.startsWith("d:") == true
    val subtitle = if (dispatchOnly) "Solo tú y Despacho" else "Cliente, conductor asignado y Despacho"
    fun retryNow() { if (rows.isEmpty()) loading = true; error = false; retry++ }
    Column(Modifier.fillMaxSize().background(canvas).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(navy), contentAlignment = Alignment.Center) {
            Box(Modifier.width(132.dp)) { MovitourLogo() }
            IconButton(onClick = { back() }, enabled = !sending, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(Icons.Filled.ArrowBack, contentDescription = if (key == null) "Volver" else "Conversaciones", tint = Color.White)
            }
        }
        Surface(color = Color.White, tonalElevation = 1.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ChatAvatar(if (dispatchOnly) "Despacho" else "Chat", gold, navy)
                Column(Modifier.weight(1f)) {
                    Text(if (dispatchOnly) "Despacho" else chatConversationTitle(room?.label("titulo")), color = ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (dispatchOnly) {
                        room?.label("titulo")?.let(::chatConversationTitle)?.takeUnless { it.equals("Despacho", true) }?.let {
                            Text(it, color = muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(if (key == null && dispatchDraft != null) "Elige Despacho para revisar tu solicitud" else if (key == null) "Tus conversaciones por carrera" else subtitle, color = muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (requestedUnavailable && key == null) {
            Text("La conversación ya no está disponible en tu cuenta.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = muted, style = MaterialTheme.typography.bodySmall)
        }
        if (error && rows.isNotEmpty()) {
            TextButton(onClick = { retryNow() }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("No se pudo actualizar · Reintentar", color = navy) }
        }
        if (rows.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(26.dp), color = navy, strokeWidth = 2.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("Cargando…", color = muted)
                } else {
                    ChatAvatar("Chat", Color.White, navy)
                    Spacer(Modifier.height(10.dp))
                    Text(if (error && client != null && client.auth.currentSessionOrNull() == null) "Sesión no confirmada. Vuelve a iniciar sesión cuando no tengas una carrera activa." else if (error) "No se pudo cargar el chat" else if (key == null) "Sin conversaciones disponibles" else "Todavía no hay mensajes", color = ink, style = MaterialTheme.typography.titleSmall)
                    if (error) TextButton(onClick = { retryNow() }) { Text("Reintentar", color = navy) }
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = list,
                reverseLayout = key != null,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(rows.size) { index ->
                    val row = rows[index]
                    if (key == null) {
                        val privateRoom = row.label("sala")?.startsWith("d:") == true
                        Surface(onClick = {
                            room = row
                            if (privateRoom) unsentDispatchDraft?.let { text = it }
                            rows = emptyList(); error = false; loading = true
                        }, color = Color.White, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ChatAvatar(if (privateRoom) "Despacho" else "Chat", gold, navy)
                                Column(Modifier.weight(1f)) {
                                    Text(chatConversationTitle(row.label("titulo")), color = ink, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                                    Text(if (privateRoom) "Despacho" else "Chat de la carrera", color = muted, style = MaterialTheme.typography.bodySmall)
                                    row.label("pendientes")?.toIntOrNull()?.takeIf { it > 0 }?.let { Text("$it sin leer", color = navy, style = MaterialTheme.typography.labelMedium) }
                                }
                                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = muted)
                            }
                        }
                    } else {
                        val mine = row.label("propio") == "true"
                        val author = if (mine) "Tú" else row.label("autor").orEmpty().ifBlank { if (dispatchOnly) "Despacho" else "Participante" }
                        val clock = chatClock(row)
                        val older = rows.getOrNull(index + 1)?.let(::chatClock)
                        if (clock.day != null && older?.day != clock.day) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                Surface(shape = CircleShape, color = Color(0xFFDEE8F3)) {
                                    Text(clock.day, Modifier.padding(horizontal = 11.dp, vertical = 4.dp), color = ink, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                            Surface(
                                Modifier.widthIn(max = (maxWidth * 0.82f).coerceAtMost(480.dp)),
                                shape = RoundedCornerShape(16.dp, 16.dp, if (mine) 5.dp else 16.dp, if (mine) 16.dp else 5.dp),
                                color = if (mine) Color(0xFFDCE9FA) else Color.White
                            ) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    if (!mine) Text(author, color = navy, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    Text(row.label("mensaje").orEmpty(), color = ink, style = MaterialTheme.typography.bodyMedium)
                                    if (clock.time.isNotBlank()) Text(clock.time, Modifier.align(Alignment.End).padding(top = 3.dp), color = muted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (key != null) Surface(color = Color.White, shadowElevation = 3.dp) {
            Column {
            dictationStatus?.let { Text(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = muted,
                style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it.take(1000) },
                    modifier = Modifier.weight(1f).widthIn(min = 0.dp), label = { Text("Mensaje") }, enabled = !sending,
                    shape = RoundedCornerShape(18.dp), maxLines = 3)
                if (!passenger) IconButton(modifier = Modifier.size(48.dp),
                    enabled = !sending && dictatingRoom == null && text.length < 1000, onClick = {
                        dictatingRoom = key
                        dictationStatus = null
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-EC")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "Dicta tu mensaje para revisarlo antes de enviar")
                            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                        }
                        try { dictation.launch(intent) }
                        catch (_: android.content.ActivityNotFoundException) {
                            dictatingRoom = null
                            dictationStatus = "Dictado no disponible en este teléfono. Puedes escribir el mensaje."
                        } catch (_: SecurityException) {
                            dictatingRoom = null
                            dictationStatus = "No se pudo abrir el dictado. Revisa la configuración de voz."
                        }
                    }) {
                    Icon(Icons.Outlined.Mic, contentDescription = "Dictar mensaje", tint = if (sending) muted else navy)
                }
                FilledIconButton(
                    modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = navy, contentColor = Color.White),
                    enabled = !sending && text.isNotBlank() && (client != null || fixture != null),
                    onClick = {
                        sending = true
                        scope.launch {
                            try {
                                rows = rpc(text.trim()).map { it.jsonObject }
                                if (dispatchOnly) unsentDispatchDraft = null
                                text = ""; error = false; retry++
                                if (rows.isNotEmpty()) list.scrollToItem(0)
                            } catch (e: CancellationException) { throw e }
                              catch (_: Exception) { android.widget.Toast.makeText(context, "Envío sin confirmar. Revisa el chat antes de repetir.", android.widget.Toast.LENGTH_LONG).show() }
                            finally { sending = false }
                        }
                    }
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = navy)
                    else Icon(Icons.Outlined.Send, contentDescription = "Enviar mensaje")
                }
            }
            }
        }
    }
}

@Composable
private fun ChatAvatar(kind: String, background: Color, ink: Color) {
    Surface(color = background, shape = CircleShape, modifier = Modifier.size(42.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(if (kind == "Despacho") Icons.Outlined.HeadsetMic else Icons.Outlined.ChatBubbleOutline, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        }
    }
}

private data class ChatClock(val day: String?, val time: String)

private fun chatClock(row: JsonObject): ChatClock {
    val time = row.label("hora").orEmpty()
    val timestamp = row.label("creado_en") ?: row.label("created_at") ?: time
    val date = runCatching { OffsetDateTime.parse(timestamp).atZoneSameInstant(ZoneId.of("America/Guayaquil")) }.getOrNull()
    if (date != null) {
        val locale = Locale.forLanguageTag("es-EC")
        return ChatClock(date.format(DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", locale)), date.format(DateTimeFormatter.ofPattern("HH:mm")))
    }
    return ChatClock(row.label("fecha")?.takeIf { it.isNotBlank() }, time)
}
