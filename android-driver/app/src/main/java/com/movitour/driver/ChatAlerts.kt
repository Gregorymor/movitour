package com.movitour.driver

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.lifecycle.Lifecycle
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.util.UUID

internal const val CHAT_ALERT_CHANNEL = "chat_mensajes_v1"
internal const val OPEN_CHAT_ALERT = "com.movitour.driver.OPEN_CHAT_ALERT"
internal const val CHAT_ALERT_ID = 721
private const val CHAT_TAG_PREFIX = "driver-chat:"

internal fun validChatRoom(room: String?) =
    room?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,20}:[A-Za-z0-9_-]{1,100}")) }
private fun validAccount(account: String?) =
    account?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,100}")) }

internal data class ChatAlertTarget(val account: String, val room: String, val request: String) {
    companion object {
        fun from(intent: Intent?): ChatAlertTarget? {
            if (intent?.action != OPEN_CHAT_ALERT) return null
            val account = validAccount(intent.getStringExtra("account")) ?: return null
            val room = validChatRoom(intent.getStringExtra("room")) ?: return null
            val request = intent.getStringExtra("request")?.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,64}")) } ?: return null
            return ChatAlertTarget(account, room, request)
        }
    }
}
internal fun authorizedChatAlert(target: ChatAlertTarget?, signedIn: String?) =
    target?.takeIf { signedIn != null && signedIn == it.account }

internal fun visibleDriverChatRoom(lifecycle: Lifecycle, power: PowerManager, keyguard: KeyguardManager, room: String?): String? =
    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && power.isInteractive && !keyguard.isKeyguardLocked) room else null

internal fun chatAlertIntent(ctx: Context, account: String, room: String): Intent =
    Intent(ctx, MainActivity::class.java).setAction(OPEN_CHAT_ALERT)
        .setData(Uri.Builder().scheme("movitour").authority("chat-alert").appendPath(account).appendPath(room).build())
        .putExtra("account", account).putExtra("room", room).putExtra("request", UUID.randomUUID().toString())
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

private fun marker(raw: String?) = raw?.takeIf { it.matches(Regex("[0-9]{1,32}")) }
    ?.trimStart('0')?.ifBlank { "0" }
private fun compareMarkers(a: String, b: String): Int =
    if (a.length == b.length) a.compareTo(b) else a.length.compareTo(b.length)

internal data class ChatUnreadRoom(val room: String, val count: Int, val marker: String?)
internal data class ChatSeen(val count: Int, val marker: String?)
internal data class ChatAlertDecision(val seen: ChatSeen, val alert: Boolean)

internal fun decideChatAlert(previous: ChatSeen?, current: ChatUnreadRoom, roomVisible: Boolean): ChatAlertDecision {
    val incoming = marker(current.marker)
    val earlier = marker(previous?.marker)
    val newMessage = when {
        previous == null -> current.count > 0
        incoming != null && earlier != null -> compareMarkers(incoming, earlier) > 0
        // Older servers return only unread counts. Keep compatibility without re-alerting
        // simply because the backend starts returning a marker for the first time.
        else -> current.count > previous.count
    }
    val highWater = when {
        incoming == null -> earlier
        earlier == null || compareMarkers(incoming, earlier) > 0 -> incoming
        else -> earlier
    }
    return ChatAlertDecision(ChatSeen(current.count, highWater), current.count > 0 && newMessage && !roomVisible)
}

internal fun parseUnreadRooms(rows: JsonArray): List<ChatUnreadRoom> =
    rows.mapNotNull { value ->
        val row = value as? JsonObject ?: return@mapNotNull null
        val room = validChatRoom((row["sala"] as? JsonPrimitive)?.contentOrNull) ?: return@mapNotNull null
        val count = (row["pendientes"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
        ChatUnreadRoom(room, count, marker((row["ultimo_entrante_id"] as? JsonPrimitive)?.contentOrNull))
    }.distinctBy { it.room }

private fun digest(s: String): String =
    MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
internal fun chatNoticeTag(account: String, room: String) = CHAT_TAG_PREFIX + digest(account) + ":" + digest(room)

internal class DriverChatNoticeController(private val ctx: Context, prefsName: String = "driver-chat-seen-v1") {
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val prefs = ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    fun clearAll() {
        nm.activeNotifications.filter { it.tag?.startsWith(CHAT_TAG_PREFIX) == true }.forEach { nm.cancel(it.tag, it.id) }
    }
    private fun channel(): NotificationChannel = NotificationChannel(
        CHAT_ALERT_CHANNEL, "Mensajes de chat", NotificationManager.IMPORTANCE_HIGH
    ).apply {
        description = "Nuevos mensajes de Despacho y conversaciones de carreras"
        setShowBadge(true)
        lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        nm.createNotificationChannel(this)
    }
    fun scan(account: String, rooms: List<ChatUnreadRoom>, visibleRoom: String?) {
        if (validAccount(account) == null || !nm.areNotificationsEnabled()) return
        channel()
        if (nm.getNotificationChannel(CHAT_ALERT_CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return
        val authorizedTags = rooms.map { chatNoticeTag(account, it.room) }.toSet()
        nm.activeNotifications.filter { it.tag?.startsWith(CHAT_TAG_PREFIX) == true && it.tag !in authorizedTags }
            .forEach { nm.cancel(it.tag, it.id) }
        for (current in rooms) {
            if (validChatRoom(current.room) == null || current.count < 0) continue
            val tag = chatNoticeTag(account, current.room)
            val countKey = "$tag:count"
            val markerKey = "$tag:marker"
            val previous = if (prefs.contains(countKey)) ChatSeen(prefs.getInt(countKey, 0), prefs.getString(markerKey, null)) else null
            val decision = decideChatAlert(previous, current, visibleRoom == current.room)
            // Persist only a per-account conversation digest, unread count and opaque marker.
            // No sender, text, ride address or message bodies are stored.
            val edit = prefs.edit().putInt(countKey, decision.seen.count)
            if (decision.seen.marker == null) edit.remove(markerKey) else edit.putString(markerKey, decision.seen.marker)
            edit.apply()
            if (visibleRoom == current.room || current.count == 0) {
                nm.cancel(tag, CHAT_ALERT_ID)
                continue
            }
            val posted = nm.activeNotifications.any { it.tag == tag && it.id == CHAT_ALERT_ID }
            if (decision.alert || (posted && previous?.count != current.count)) {
                post(account, current, tag, decision.alert)
            }
        }
    }
    private fun post(account: String, current: ChatUnreadRoom, tag: String, fresh: Boolean) {
        val open = PendingIntent.getActivity(ctx, 0, chatAlertIntent(ctx, account, current.room),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val publicNotice = Notification.Builder(ctx, CHAT_ALERT_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Movitour · Mensaje nuevo")
            .setContentText("Desbloquea para consultar el chat")
            .setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(open).build()
        val label = if (current.room.startsWith("d:")) "Despacho" else "Chat de carrera"
        val message = if (current.count == 1) "1 mensaje sin leer" else "${current.count} mensajes sin leer"
        val notice = Notification.Builder(ctx, CHAT_ALERT_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Movitour · $label").setContentText(message)
            .setNumber(current.count).setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicNotice)
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(!fresh).build()
        nm.notify(tag, CHAT_ALERT_ID, notice)
    }
}

internal data class ChatAlertSession(
    val client: SupabaseClient, val account: String, val lifecycle: Lifecycle,
    val visibleRoom: String?, val ready: Boolean
)

internal suspend fun runDriverChatNotices(ctx: Context, sessions: MutableStateFlow<ChatAlertSession?>) {
    val controller = DriverChatNoticeController(ctx)
    val nm = ctx.getSystemService(NotificationManager::class.java)
    val power = ctx.getSystemService(PowerManager::class.java)
    val keyguard = ctx.getSystemService(KeyguardManager::class.java)
    var account: String? = null
    try {
        sessions.collectLatest { state ->
            if (state?.account != account) { controller.clearAll(); account = state?.account }
            if (state == null || !state.ready) return@collectLatest
            while (coroutineContext.isActive) {
                if (nm.areNotificationsEnabled() && state.client.auth.currentUserOrNull()?.id == state.account
                    && state.client.auth.currentSessionOrNull() != null) {
                    try {
                        // List ONLY: opening a specific room marks it read in the existing API.
                        val rows = withTimeoutOrNull(6_000L) {
                            state.client.postgrest.rpc("mv_chat", buildJsonObject { put("modo", "conductor") }).decodeAs<JsonArray>()
                        }
                        coroutineContext.ensureActive()
                        if (rows != null && sessions.value === state && state.client.auth.currentUserOrNull()?.id == state.account) {
                            val visible = visibleDriverChatRoom(state.lifecycle, power, keyguard, state.visibleRoom)
                            controller.scan(state.account, parseUnreadRooms(rows), visible)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Keep unread state on transient errors; retry without marking anything read. */ }
                }
                delay(4_000L)
            }
        }
    } finally { controller.clearAll() }
}
