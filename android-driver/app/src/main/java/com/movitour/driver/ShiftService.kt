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
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.json.*

private fun Context.openApp() = PendingIntent.getActivity(this,0,
    Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE)

/**
 * Memory-only state: never put the driver credentials on an Intent or store them on disk.
 * All mutations happen on the main dispatcher, shared with the in-app offer coordinator.
 */
internal data class RideAlertBrief(val id:String,val number:String,val time:String,val origin:String,val destination:String,val fare:String,val expiresAt:Long) {
    fun text() = listOf(number,time,"Origen: $origin","Destino: $destination","Tu tarifa: $fare").joinToString("\n")
}

internal fun deadlineBackground(existing:Long?,shown:Boolean,seconds:Int,now:Long):Long? {
    if(existing!=null)return existing.takeIf { it>now }
    if(shown||seconds !in 1..60)return null
    return now+seconds*1000L
}

internal data class ShiftAlertSession(
    val repo: DispatchRideRepository,
    val driver: String,
    val shown: MutableSet<String>,
    val deadlines: MutableMap<String, Long>,
    val lifecycle: androidx.lifecycle.Lifecycle,
    val ready: Boolean
)

class ShiftService : Service() {
    companion object {
        internal val session = kotlinx.coroutines.flow.MutableStateFlow<ShiftAlertSession?>(null)
        internal val chatSession = kotlinx.coroutines.flow.MutableStateFlow<ChatAlertSession?>(null)
        internal val briefs = kotlinx.coroutines.flow.MutableStateFlow<Map<String,RideAlertBrief>>(emptyMap())
    }
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var alertsJob: Job? = null
    private var chatAlertsJob: Job? = null
    private val backgroundPosted=mutableSetOf<String>()
    private var currentDriver:String?=null
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("shift","Turno activo",NotificationManager.IMPORTANCE_LOW))
        startForeground(60,Notification.Builder(this,"shift").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Movitour · Avisos de despacho y mensajes").setContentText("Cierra sesión para finalizar el turno")
            .setContentIntent(openApp()).setOngoing(true).build())
        if (chatAlertsJob == null) chatAlertsJob = worker.launch { runDriverChatNotices(this@ShiftService, chatSession) }
        if (alertsJob == null) alertsJob = worker.launch {
            val power = getSystemService(PowerManager::class.java)
            val keyguard = getSystemService(KeyguardManager::class.java)
            session.collectLatest { state ->
                if (state == null || !state.ready || currentDriver!=state.driver) {
                    backgroundPosted.forEach { nm.cancel(it.hashCode()) };backgroundPosted.clear();briefs.value=emptyMap();currentDriver=state?.driver
                }
                if (state == null || !state.ready) return@collectLatest
                while (isActive) {
                    fun visible() = state.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
                        power.isInteractive && !keyguard.isKeyguardLocked
                    if (!visible() && nm.areNotificationsEnabled()) {
                        try {
                            // Preserve the same authenticated online lease when the Compose UI is paused.
                            if(session.value!==state)break
                            withTimeoutOrNull(4_000L){state.repo.sharedOffersOnline(true)}
                            ensureActive();if(session.value!==state)break
                            val alerts = withTimeoutOrNull(6_000L) { state.repo.rideAlerts(state.driver) }
                            ensureActive()
                            if (alerts != null && session.value === state && !visible() && nm.areNotificationsEnabled()) {
                                for (id in state.deadlines.keys.toList() - alerts.pending) {
                                    nm.cancel(id.hashCode())
                                    state.deadlines.remove(id);backgroundPosted.remove(id);briefs.value=briefs.value-id
                                }
                                for (id in alerts.reserved) if (state.shown.add("programada:$id")) {
                                    notifyRide(this@ShiftService, id, 60, scheduled = true)
                                }
                                val fresh=state.repo.consumeRelaunchEvents(alerts.pending)
                                for(id in fresh){state.deadlines.remove(id);state.shown.remove(id);backgroundPosted.remove(id);briefs.value=briefs.value-id;nm.cancel(id.hashCode())}
                                val toDescribe=mutableMapOf<String,Long>()
                                for(id in alerts.pending){
                                    val now=SystemClock.elapsedRealtime()
                                    val end=deadlineBackground(state.deadlines[id],id in state.shown,alerts.pendingSeconds[id]?:60,now)?:continue
                                    state.deadlines[id]=end
                                    if(backgroundPosted.add(id)){
                                        val remaining=((end-now+999)/1000).toInt().coerceIn(1,60)
                                        notifyRide(this@ShiftService,id,remaining,expiryOverride=end)
                                    }
                                    if(briefs.value[id]?.expiresAt!=end)toDescribe[id]=end
                                }
                                if(toDescribe.isNotEmpty()){
                                    val assigned=try { withTimeoutOrNull(3_000L){state.repo.assignedRides(state.driver)}.orEmpty() }
                                      catch(e:CancellationException){throw e} catch(_:Exception){emptyList()}
                                    if(session.value===state&&!visible()){
                                        for(ride in assigned){
                                            val end=toDescribe[ride.id]?:continue
                                            val now=SystemClock.elapsedRealtime()
                                            if(end<=now||ride.status!=com.movitour.driver.ui.RideStatus.PENDING||ride.origin.isBlank()||ride.destination.isBlank())continue
                                            val fecha=runCatching { java.time.OffsetDateTime.parse(ride.requestedTime).atZoneSameInstant(java.time.ZoneId.of("America/Guayaquil")).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm")) }.getOrDefault("")
                                            val brief=RideAlertBrief(ride.id,ride.number+" · "+com.movitour.driver.ui.rideAssignmentLabel(ride),fecha,ride.origin.take(180),ride.destination.take(180),ride.driverFare,end)
                                            briefs.value=briefs.value+(ride.id to brief)
                                            notifyRide(this@ShiftService,ride.id,((end-now+999)/1000).toInt().coerceIn(1,60),brief=brief,expiryOverride=end,updateOnly=true)
                                        }
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            delay(4_000L)
                        }
                    }
                    delay(3_000L)
                }
            }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        worker.cancel();briefs.value=emptyMap();backgroundPosted.forEach { getSystemService(NotificationManager::class.java).cancel(it.hashCode()) };backgroundPosted.clear()
        super.onDestroy()
    }
}

internal const val OPEN_RIDE_ALERT = "com.movitour.driver.OPEN_RIDE_ALERT"
internal data class RideAlertTarget(val id: String, val scheduled: Boolean, val expiresAt: Long) {
    companion object {
        fun from(intent: Intent?): RideAlertTarget? {
            if (intent?.action != OPEN_RIDE_ALERT) return null
            val id = intent.getStringExtra("rideId")?.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,64}")) } ?: return null
            val expires = intent.getLongExtra("expiry", 0)
            if (expires - SystemClock.elapsedRealtime() !in 1L..60_000L) return null
            return RideAlertTarget(id, intent.getBooleanExtra("scheduled", false), expires)
        }
    }
}

internal fun notifyRide(ctx: Context, id: String, seconds: Int, scheduled: Boolean = false, brief:RideAlertBrief?=null, expiryOverride:Long?=null, updateOnly:Boolean=false) {
    val expiry = expiryOverride ?: (SystemClock.elapsedRealtime() + seconds * 1000L)
    val remaining=(expiry-SystemClock.elapsedRealtime()).coerceAtMost(60_000L);if(remaining<=0L)return
    val openOffer = PendingIntent.getActivity(ctx, id.hashCode(),
        rideAlertIntent(ctx, MainActivity::class.java, id, scheduled, expiry), PendingIntent.FLAG_IMMUTABLE)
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
        .setTimeoutAfter(remaining).setContentIntent(openOffer).setAutoCancel(scheduled).setOnlyAlertOnce(true)
        .apply{if(brief!=null&&brief.id==id&&brief.expiresAt==expiry){setContentText("Origen: "+brief.origin+" · "+brief.fare);setStyle(Notification.BigTextStyle().bigText(brief.text()))}}
        .addAction(Notification.Action.Builder(null, if (scheduled) "Ver carrera" else "Ver oferta", openOffer).build())
        .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicNotice)
    if (!updateOnly && channel.importance >= NotificationManager.IMPORTANCE_HIGH && fullScreenRideAlertsRequested(ctx)) {
        val lockedAlert = PendingIntent.getActivity(ctx, id.hashCode(),
            rideAlertIntent(ctx, RideLockAlertActivity::class.java, id, scheduled, expiry).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE)
        notice.setFullScreenIntent(lockedAlert, true)
    }
    nm.notify(id.hashCode(), notice.build())
}

@Composable
fun ShiftAlerts(repo: DispatchRideRepository, driver: String, shown: MutableSet<String>, deadlines: MutableMap<String,Long>,
                paused: Boolean = false, sessionReady: Boolean = true, showPrompt: Boolean = true,
                onAvailabilityError: (String?) -> Unit = {},
                onPresenceConfirmation: (java.time.Instant?) -> Unit = {},
                chatClient: SupabaseClient? = null, visibleChatRoom: String? = null) {
    val ctx = LocalContext.current
    val nm = ctx.getSystemService(NotificationManager::class.java)
    val intent = remember(ctx) { Intent(ctx,ShiftService::class.java) }
    var enabled by remember(repo) { mutableStateOf(nm.areNotificationsEnabled()) }
    var prompt by remember(repo) { mutableStateOf(!nm.areNotificationsEnabled()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enabled = it }
    if (prompt && showPrompt) AlertDialog(onDismissRequest={prompt=false}, title={ Text("Avisos de carreras y mensajes") },
        text={Text("¿Recibir avisos con sonido al minimizar Movitour? Mantén tu sesión abierta. El turno termina al salir de la cuenta o cerrar la app. Este permiso no activa el GPS.")},
        confirmButton={Button(onClick={
            prompt=false
            if(Build.VERSION.SDK_INT>=33 && !nm.areNotificationsEnabled()) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else enabled=nm.areNotificationsEnabled()
        }) { Text("Permitir avisos en segundo plano") }},
        dismissButton={TextButton(onClick={prompt=false}){Text("Solo en pantalla")}})
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(enabled,repo) {
        if(enabled) runCatching { ctx.startForegroundService(intent) }.onFailure {
            android.widget.Toast.makeText(ctx,"No se pudo activar el turno",1).show()
        }
        onDispose {
            if (ShiftService.session.value?.repo === repo) {
                ShiftService.session.value = null
                ShiftService.chatSession.value = null
            }
            if (enabled) ctx.stopService(intent)
        }
    }
    SideEffect {
        if (enabled) {
            ShiftService.session.value =
                ShiftAlertSession(repo, driver, shown, deadlines, lifecycle, sessionReady && !paused)
            // Chat is available even while ride offers are paused.
            val userId = chatClient?.auth?.currentUserOrNull()?.id
            ShiftService.chatSession.value = if (chatClient != null && userId != null)
                ChatAlertSession(chatClient, userId, lifecycle, visibleChatRoom, sessionReady)
            else null
        }
    }
    DisposableEffect(repo) { onDispose { deadlines.keys.forEach { nm.cancel(it.hashCode()) } } }
    val requestedPaused by rememberUpdatedState(paused)
    val requestedReady by rememberUpdatedState(sessionReady)
    val backgroundAllowed by rememberUpdatedState(enabled)
    val reportAvailability by rememberUpdatedState(onAvailabilityError)
    val reportPresence by rememberUpdatedState(onPresenceConfirmation)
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
                    else kotlinx.coroutines.withTimeoutOrNull(8_000L) { repo.sharedOffersOnline(desired) } == true
                } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                reportPresence(if (ok && desired) java.time.Instant.now() else null)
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
    LaunchedEffect(paused, sessionReady) {
        if (paused || !sessionReady) {
            deadlines.keys.forEach { nm.cancel(it.hashCode()) }
            deadlines.clear()
        }
    }
}
