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

fun notifyRide(ctx: Context, id: Int, seconds: Int, scheduled: Boolean = false) {
    val nm = ctx.getSystemService(NotificationManager::class.java)
    rideAlertChannel(ctx, nm)
    nm.notify(id, Notification.Builder(ctx,RIDE_ALERT_CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(if (scheduled) "Tu carrera programada está próxima" else "Nueva carrera de Movitour")
        .setContentText(if (scheduled) "Toca para abrir la carrera ya asignada a tu unidad" else "Toca para responder o consultar Disponibles")
        .setTimeoutAfter(seconds*1000L).setContentIntent(ctx.openApp()).setAutoCancel(true).setOnlyAlertOnce(true)
        .setVisibility(Notification.VISIBILITY_PRIVATE).build())
}

@Composable
fun ShiftAlerts(repo: DispatchRideRepository, driver: String, shown: MutableSet<String>, deadlines: MutableMap<String,Long>,
                paused: Boolean = false, sessionReady: Boolean = true, showPrompt: Boolean = true,
                onAvailabilityError: (String?) -> Unit = {}) {
    val ctx = LocalContext.current
    val nm = ctx.getSystemService(NotificationManager::class.java)
    val intent = remember(ctx) { Intent(ctx,ShiftService::class.java) }
    var enabled by remember(repo) { mutableStateOf(false) }
    var prompt by remember(repo) { mutableStateOf(true) }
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
    LaunchedEffect(repo) {
        // Serialize presence changes: an in-flight heartbeat must finish before sending Pause.
        var confirmed: Boolean? = null
        var nextAttempt = 0L
        var lastDesired: Boolean? = null
        while (isActive) {
            val desired = requestedReady && !requestedPaused &&
                (backgroundAllowed || lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
            val now = SystemClock.elapsedRealtime()
            if (lastDesired != desired || now >= nextAttempt) {
                lastDesired = desired
                val ok = try {
                    if (!desired && confirmed == false) true else repo.sharedOffersOnline(desired)
                } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                if (ok) confirmed = desired
                else confirmed = null
                reportAvailability(when {
                    ok || !requestedReady -> null
                    desired -> "No se pudo conectar a Despacho. Reintentando…"
                    requestedPaused -> "La pausa aún no se confirma en Despacho. Reintentando…"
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
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                try {
                    val alerts=repo.rideAlerts(driver)
                    val pending=alerts.pending
                    ensureActive()
                    for(id in deadlines.keys.toList()-pending) {
                        nm.cancel(id.hashCode())
                        deadlines.remove(id)
                    }
                    for (id in alerts.reserved) if (shown.add("programada:$id")) {
                        notifyRide(ctx, id.hashCode(), 60, scheduled = true)
                    }
                    for(id in pending) if(id !in shown && id !in deadlines) {
                        notifyRide(ctx,id.hashCode(),60)
                        deadlines[id]=SystemClock.elapsedRealtime()+60000L
                    }
                } catch(e:CancellationException) {throw e}
                  catch(_:Exception) { delay(4000) }
            }
            delay(3000)
        }
    }
}
