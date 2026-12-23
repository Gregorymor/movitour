package com.movitour.driver
import com.movitour.driver.meter.TripMeter

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.*
import android.os.*
import androidx.compose.runtime.*
import com.movitour.driver.data.DispatchRideRepository
import com.movitour.driver.ui.isUsableDispatchFix
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.ceil

class DispatchLocationService : Service() {
    private class Sharing(val repo: DispatchRideRepository) {
        val shiftId = java.util.UUID.randomUUID().toString()
        var foregroundFix: Location? = null
    }
    companion object {
        private var sharing: Sharing? = null
        var active by mutableStateOf(false)
            private set
        var status by mutableStateOf("")
            private set
        var paused = false
        private val lock = Mutex()
        private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        fun start(context: Context, repo: DispatchRideRepository) {
            if (sharing?.repo === repo) return
            check(sharing == null)
            sharing = Sharing(repo)
            try {
                context.startForegroundService(Intent(context, DispatchLocationService::class.java))
                active = true
                status = "Esperando GPS preciso…"
            } catch (e: Exception) {
                sharing = null
                active = false
                status = "No se inició GPS. Vuelve a abrir Movitour."
            }
        }
        fun offerForegroundFix(repo: DispatchRideRepository, fix: Location) {
            val session = sharing?.takeIf { it.repo === repo } ?: return
            if (isUsableDispatchFix(fix, SystemClock.elapsedRealtimeNanos())) session.foregroundFix = Location(fix)
        }
        suspend fun stop(context: Context, repo: DispatchRideRepository) {
            if (sharing?.repo !== repo) return
            val old = sharing ?: return
            sharing = null
            active = false
            status = ""
            context.stopService(Intent(context, DispatchLocationService::class.java))
            clear(old)
        }
        private suspend fun clear(old: Sharing) {
            val repo = old.repo
            withContext(NonCancellable) { withTimeoutOrNull(2_000) {
                lock.withLock {
                    try { repo.endDispatchGpsHeartbeat(old.shiftId) }
                    catch (c: CancellationException) { throw c }
                    catch (_: Exception) { }
                }
            } }
            withContext(NonCancellable) { withTimeoutOrNull(4_000) {
                lock.withLock {
                    if (sharing?.repo === repo) return@withLock
                    try { repo.clearDispatchGps() }
                    catch (c: CancellationException) { throw c }
                    catch (_: Exception) { }
                }
            } }
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var own: Sharing? = null
    private var fix: Location? = null
    private val freshFix = Channel<Unit>(Channel.CONFLATED)
    private var uploadWakeLock: PowerManager.WakeLock? = null
    private var shiftWakeLock: PowerManager.WakeLock? = null

    private suspend fun sendFreshFix(session: Sharing, location: Location, pause: Boolean): Boolean? {
        val wake = uploadWakeLock
        wake?.acquire(6_000L)
        return try {
            withTimeoutOrNull(5_000L) { lock.withLock {
                if (sharing !== session || checkSelfPermission(ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
                    !isUsableDispatchFix(location, SystemClock.elapsedRealtimeNanos())) return@withLock null
                session.repo.publishDispatchGps(location.latitude, location.longitude, ceil(location.accuracy.toDouble()).toInt(), pause)
            } }
        } finally {
            if (wake?.isHeld == true) wake.release()
        }
    }
    private lateinit var manager: LocationManager
    private val refreshSignals = mutableListOf<CancellationSignal>()
    private var lastRefresh = -15_000L
    private fun refreshWhenFixIsStale(now: Long) {
        if (Build.VERSION.SDK_INT < 30 || now - lastRefresh < 15_000L) return
        lastRefresh = now
        refreshSignals.forEach { it.cancel() }
        refreshSignals.clear()
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (provider !in manager.allProviders || !manager.isProviderEnabled(provider)) continue
            val signal = CancellationSignal()
            try {
                manager.getCurrentLocation(provider, signal, mainExecutor) { location ->
                    if (!signal.isCanceled && location != null) consider(location)
                }
                refreshSignals.add(signal)
            } catch (_: IllegalArgumentException) { }
              catch (_: SecurityException) { }
        }
    }
    private fun consider(location: Location) {
        if (isUsableDispatchFix(location, SystemClock.elapsedRealtimeNanos()) &&
            location.elapsedRealtimeNanos > (fix?.elapsedRealtimeNanos ?: 0L)) {
            fix = Location(location)
            freshFix.trySend(Unit)
        }
    }
    private val listener = LocationListener {
        consider(it)
        if (it.provider == LocationManager.GPS_PROVIDER) TripMeter.record(it)
    }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (own != null) return START_NOT_STICKY
        val session = sharing ?: run { stopSelf(); return START_NOT_STICKY }
        own = session
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("dispatch-gps", "GPS para Despacho", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(this,42,Intent(this,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE)
            val notification = Notification.Builder(this, "dispatch-gps")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Movitour · Ubicación para Despacho")
                .setContentText("GPS compartido durante el turno, incluso en pausa")
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build()
            if (Build.VERSION.SDK_INT >= 29) startForeground(61,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(61,notification)
            manager = getSystemService(LocationManager::class.java)
            uploadWakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Movitour:DispatchGpsUpload").apply { setReferenceCounted(false) }
            // A timed partial wake lock is held only for the explicitly active GPS shift.
            // It is renewed before expiry and released when sharing stops. No screen-on lock.
            shiftWakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Movitour:DispatchGpsShift").apply { setReferenceCounted(false); acquire(90_000L) }
            var registered = false
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (provider !in manager.allProviders) continue
                try {
                    manager.requestLocationUpdates(provider, 3_000L, 0f, listener, Looper.getMainLooper())
                    registered = true
                    manager.getLastKnownLocation(provider)?.let(::consider)
                } catch (_: IllegalArgumentException) { }
            }
            if (!registered) { stopSelf(); return START_NOT_STICKY }
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        // The dispatch heartbeat must not depend on obtaining a fresh coordinate.
        scope.launch {
            var lastPaused: Boolean? = null
            var next = 0L
            var wakeRenewAt = SystemClock.elapsedRealtime() + 45_000L
            while (isActive && sharing === session) {
                if (checkSelfPermission(ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { stopSelf(); break }
                val clock = SystemClock.elapsedRealtime()
                if (clock >= wakeRenewAt) { shiftWakeLock?.acquire(90_000L); wakeRenewAt = clock + 45_000L }
                val pause = paused
                if (clock >= next || lastPaused != pause) {
                    try {
                        withTimeoutOrNull(5_000) { lock.withLock {
                            if (sharing === session && checkSelfPermission(ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
                                session.repo.heartbeatDispatchGps(session.shiftId, pause)
                        } }
                    } catch (c: CancellationException) { throw c }
                      catch (_: Exception) { /* Legacy deployments keep normal GPS updates. */ }
                    lastPaused = pause
                    next = SystemClock.elapsedRealtime() + 16_000L
                }
                delay(1_000)
            }
        }
        scope.launch {
            var last = -15_000L
            var lastSentFix = Long.MIN_VALUE
            var lastPaused: Boolean? = null
            while (isActive && sharing === session) {
                if (checkSelfPermission(ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { stopSelf(); break }
                session.foregroundFix?.let(::consider)
                val current = fix
                val now = SystemClock.elapsedRealtime()
                val pause = paused
                // A foreground service can lose a provider callback with the screen off.
                // Ask for a fresh fix directly; never resend an old position as live.
                if (!isUsableDispatchFix(current, SystemClock.elapsedRealtimeNanos())) refreshWhenFixIsStale(now)
                if (current != null && isUsableDispatchFix(current,SystemClock.elapsedRealtimeNanos()) &&
                    current.elapsedRealtimeNanos > lastSentFix && (now - last >= 12_000L || lastPaused != pause)) {
                    val sent = try {
                        sendFreshFix(session, current, pause)
                    } catch (c: CancellationException) { throw c }
                      catch (_: Exception) { null }
                    if (sharing !== session) break
                    status = when (sent) {
                        true -> "Ubicación compartida con Despacho"
                        false -> "GPS no confirmado · verifica la unidad vinculada"
                        null -> "Sin conexión GPS con Despacho o versión no habilitada"
                    }
                    if (sent == true) lastSentFix = current.elapsedRealtimeNanos
                    last = now
                    lastPaused = pause
                } else if (!isUsableDispatchFix(current,SystemClock.elapsedRealtimeNanos())) status = "Esperando GPS preciso…"
                withTimeoutOrNull(1_000L) { freshFix.receive() }
            }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        TripMeter.reset()
        scope.cancel()
        freshFix.cancel()
        uploadWakeLock?.let { if (it.isHeld) it.release() }
        shiftWakeLock?.let { if (it.isHeld) it.release() }
        refreshSignals.forEach { it.cancel() }
        refreshSignals.clear()
        if (::manager.isInitialized) runCatching { manager.removeUpdates(listener) }
        val old = own
        if (old != null && sharing === old) {
            sharing = null
            active = false
            status = "GPS detenido"
            cleanup.launch { clear(old) }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
