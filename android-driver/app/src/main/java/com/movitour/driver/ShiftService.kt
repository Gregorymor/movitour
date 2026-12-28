package com.movitour.driver

import android.app.*
import android.content.*
import android.os.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.movitour.driver.data.DispatchRideRepository
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

private fun Context.openApp() = PendingIntent.getActivity(this,0,
    Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE)

class ShiftService : Service() {
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("shift","Turno activo",NotificationManager.IMPORTANCE_LOW))
        startForeground(60,Notification.Builder(this,"shift").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Movitour · Avisos de despacho").setContentText("Cierra sesión para finalizar el turno")
            .setContentIntent(openApp()).setOngoing(true).build())
        return START_NOT_STICKY
    }
}

internal const val OPEN_RIDE_ALERT = "com.movitour.driver.OPEN_RIDE_ALERT"
internal data class RideAlertTarget(val id: String, val scheduled: Boolean, val expiresAt: Long, val relaunchEvent: String? = null) {
    companion object {
        fun from(intent: Intent?, allowExpired: Boolean = false): RideAlertTarget? {
            if (intent?.action != OPEN_RIDE_ALERT) return null
            val id = intent.getStringExtra("rideId")?.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,64}")) } ?: return null
            val expires = intent.getLongExtra("expiry", 0)
            val delta = expires - SystemClock.elapsedRealtime()
            if (expires <= 0L || delta > 60_000L || (!allowExpired && delta <= 0L) || delta < -86_400_000L) return null
            val event = intent.getStringExtra("relaunchEvent")?.takeIf { runCatching { java.util.UUID.fromString(it); true }.getOrDefault(false) }
            return RideAlertTarget(id, intent.getBooleanExtra("scheduled", false), expires, event)
        }
    }
}

fun notifyRide(ctx: Context, id: String, seconds: Int, scheduled: Boolean = false, relaunchEvent: String? = null) {
    val expiry = SystemClock.elapsedRealtime() + seconds * 1000L
    val openOffer = PendingIntent.getActivity(ctx, id.hashCode(),
        rideAlertIntent(ctx, MainActivity::class.java, id, scheduled, expiry, relaunchEvent), PendingIntent.FLAG_IMMUTABLE)
    val nm = ctx.getSystemService(NotificationManager::class.java)
    val channel = rideAlertChannel(ctx, nm)
    val publicNotice = Notification.Builder(ctx, RIDE_ALERT_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("Movitour · Aviso de Central")
        .setContentText("Toca para abrir la carrera")
        .setContentIntent(openOffer)
        .build()
    val notice = Notification.Builder(ctx,RIDE_ALERT_CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(if (scheduled) "Tu carrera programada está próxima" else "Nueva carrera de Movitour")
        .setContentText(if (scheduled) "Toca para abrir la carrera ya asignada a tu unidad" else "Toca para responder o consultar Disponibles")
        // A tap opens the pending offer; only a response, withdrawal or timeout ends it.
        .setTimeoutAfter(seconds*1000L).setContentIntent(openOffer).setAutoCancel(scheduled).setOnlyAlertOnce(true)
        .addAction(Notification.Action.Builder(null, if (scheduled) "Ver carrera" else "Ver oferta", openOffer).build())
        .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicNotice)
    if (channel.importance >= NotificationManager.IMPORTANCE_HIGH && fullScreenRideAlertsRequested(ctx)) {
        val lockedAlert = PendingIntent.getActivity(ctx, id.hashCode(),
            rideAlertIntent(ctx, RideLockAlertActivity::class.java, id, scheduled, expiry, relaunchEvent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE)
        notice.setFullScreenIntent(lockedAlert, true)
    }
    nm.notify(id.hashCode(), notice.build())
}

@Composable
internal fun ShiftAlerts(repo: DispatchRideRepository, driver: String, shown: MutableSet<String>, deadlines: MutableMap<String,Long>,
                paused: Boolean = false, sessionReady: Boolean = true, showPrompt: Boolean = true,
                onAvailabilityError: (String?) -> Unit = {}, relaunchState: com.movitour.driver.data.RelaunchAlertState? = null,
                onlineScreen: Boolean = true,
                readAlerts: suspend () -> DispatchRideRepository.RideAlerts = { repo.rideAlerts(driver) },
                publishPresence: suspend (Boolean) -> Boolean = { repo.sharedOffersOnline(it) }) {
    val ctx = LocalContext.current
    val nm = ctx.getSystemService(NotificationManager::class.java)
    val intent = remember(ctx) { Intent(ctx,ShiftService::class.java) }
    var enabled by remember(repo) { mutableStateOf(nm.areNotificationsEnabled()) }
    var prompt by remember(repo) { mutableStateOf(!nm.areNotificationsEnabled()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enabled = it }
    if (prompt && showPrompt) AlertDialog(onDismissRequest={prompt=false}, title={ Text("Avisos de carreras") },
        text={Text("¿Recibir avisos con sonido al minimizar Movitour? Mantén tu sesión abierta. El turno termina al salir de la cuenta o cerrar la app. Este permiso es solo para avisos y no activa el GPS.")},
        confirmButton={Button(onClick={
            prompt=false
            if(Build.VERSION.SDK_INT>=33 && !nm.areNotificationsEnabled()) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else enabled=nm.areNotificationsEnabled()
        }) { Text("Permitir avisos en segundo plano") }},
        dismissButton={TextButton(onClick={prompt=false}){Text("Solo en pantalla")}})
    DisposableEffect(enabled,repo) {
        if(enabled) runCatching { ctx.startForegroundService(intent) }.onFailure {
            android.widget.Toast.makeText(ctx,"No se pudo activar el turno",1).show()
        }
        onDispose { if(enabled) ctx.stopService(intent) }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(repo) { onDispose { deadlines.keys.forEach { nm.cancel(it.hashCode()) } } }
    val requestedPaused by rememberUpdatedState(paused)
    val requestedReady by rememberUpdatedState(sessionReady)
    val backgroundAllowed by rememberUpdatedState(enabled)
    val reportAvailability by rememberUpdatedState(onAvailabilityError)
    val requestedOnlineScreen by rememberUpdatedState(onlineScreen)
    LaunchedEffect(repo) {
        // Serialize presence changes: an in-flight heartbeat must finish before sending Pause.
        var confirmed: Boolean? = null
        var nextAttempt = 0L
        var lastDesired: Boolean? = null
        var failures = 0
        while (isActive) {
            val desired = requestedReady && !requestedPaused &&
                (backgroundAllowed || lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
            val now = SystemClock.elapsedRealtime()
            if (lastDesired != desired || now >= nextAttempt) {
                lastDesired = desired
                val ok = try {
                    if (!desired && confirmed == false) true
                    else kotlinx.coroutines.withTimeoutOrNull(8_000L) { publishPresence(desired) } == true
                } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                if (ok) confirmed = desired
                else confirmed = null
                failures = if (ok || !requestedReady) 0 else failures + 1
                reportAvailability(when {
                    failures < 3 -> null
                    desired -> "Las ofertas nuevas no están disponibles por ahora."
                    requestedPaused -> "Despacho todavía no ha confirmado la pausa."
                    else -> null
                })
                nextAttempt = SystemClock.elapsedRealtime() + 5000L
            }
            delay(500)
        }
    }
    LaunchedEffect(repo,enabled,paused,sessionReady) {
        if (paused || !sessionReady) {
            deadlines.keys.forEach { nm.cancel(it.hashCode()) }
            deadlines.clear()
            return@LaunchedEffect
        }
        if (!enabled) return@LaunchedEffect
        while(isActive) {
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) || !requestedOnlineScreen) {
                try {
                    val alerts=readAlerts()
                    val pending=alerts.pending
                    ensureActive()
                    val resumed = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                    if (resumed && requestedOnlineScreen) {
                        delay(500)
                        continue
                    }
                    for(id in deadlines.keys.toList()-pending) {
                        nm.cancel(id.hashCode())
                        deadlines.remove(id)
                    }
                    relaunchState?.reconcile(alerts.relaunches.values, shown, deadlines) { id -> nm.cancel(id.hashCode()) }
                    for (id in alerts.reserved) if (!resumed && shown.add("programada:$id")) {
                        notifyRide(ctx, id, 60, scheduled = true)
                    }
                    // Keep the notification as a fallback on devices that disallow background launches.
                    val now = SystemClock.elapsedRealtime()
                    var opening = deadlines.any { (id, end) -> id in pending && end > now && id !in shown }
                    for(id in pending) if(id !in shown && id !in deadlines && relaunchState?.alreadyPresented(id) != true && (!resumed || id in alerts.relaunches)) {
                        val seconds = (alerts.seconds[id] ?: 60).coerceIn(1,60)
                        val end = now + seconds * 1000L
                        deadlines[id] = end
                        val event = relaunchState?.event(id)
                        notifyRide(ctx, id, seconds, relaunchEvent = event)
                        relaunchState?.markPresented(id)
                        if (!resumed && !opening && requestedReady && !requestedPaused &&
                            com.movitour.driver.ui.canShowRide(ctx, driver)) {
                            opening = true
                            runCatching {
                                ctx.startActivity(rideAlertIntent(ctx, MainActivity::class.java, id, false, end, event)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    }
                } catch(e:CancellationException) {throw e}
                  catch(_:Exception) { delay(4000) }
            }
            delay(3000)
        }
    }
}
