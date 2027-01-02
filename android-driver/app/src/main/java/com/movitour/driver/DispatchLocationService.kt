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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.ceil

class DispatchLocationService : Service() {
    private class Sharing(val repo: DispatchRideRepository) {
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
            TripMeter.reset()
            sharing = null
            active = false
            status = ""
            context.stopService(Intent(context, DispatchLocationService::class.java))
            clear(repo)
        }
        private suspend fun clear(repo: DispatchRideRepository) {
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
    private lateinit var manager: LocationManager
    private fun consider(location: Location) {
        if (isUsableDispatchFix(location, SystemClock.elapsedRealtimeNanos()) &&
            location.elapsedRealtimeNanos >= (fix?.elapsedRealtimeNanos ?: 0L)) fix = Location(location)
    }
    private val listener = LocationListener {
        if (own != null && sharing === own && it.provider == LocationManager.GPS_PROVIDER) TripMeter.record(it)
        consider(it)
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
            var registered = false
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (provider !in manager.allProviders) continue
                try {
                    manager.requestLocationUpdates(provider, if (provider == LocationManager.GPS_PROVIDER) 1000L else 3000L, 0f, listener, Looper.getMainLooper())
                    registered = true
                    manager.getLastKnownLocation(provider)?.let(::consider)
                } catch (_: IllegalArgumentException) { }
            }
            if (!registered) { stopSelf(); return START_NOT_STICKY }
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Independent of network requests to dispatch.
        scope.launch {
            while (isActive && sharing === session) {
                if (TripMeter.heartbeat()) {
                    try { manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000L,0f,listener,Looper.getMainLooper()) }
                    catch (_: IllegalArgumentException) { }
                    catch (_: SecurityException) { stopSelf(); break }
                }
                delay(1000L)
            }
        }
        scope.launch {
            var last = -15_000L
            var lastPaused: Boolean? = null
            while (isActive && sharing === session) {
                if (checkSelfPermission(ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { stopSelf(); break }
                session.foregroundFix?.let(::consider)
                val current = fix
                val now = SystemClock.elapsedRealtime()
                val pause = paused
                if (current != null && isUsableDispatchFix(current,SystemClock.elapsedRealtimeNanos()) &&
                    (now - last >= 12_000L || lastPaused != pause)) {
                    val sent = try {
                        withTimeoutOrNull(5_000) { lock.withLock {
                            if (sharing !== session) return@withLock false
                            session.repo.publishDispatchGps(current.latitude, current.longitude, ceil(current.accuracy.toDouble()).toInt(), pause)
                        } }
                    } catch (c: CancellationException) { throw c }
                      catch (_: Exception) { null }
                    if (sharing !== session) break
                    status = when (sent) {
                        true -> "Ubicación compartida con Despacho"
                        false -> "GPS no confirmado · verifica la unidad vinculada"
                        null -> "Sin conexión GPS con Despacho o versión no habilitada"
                    }
                    last = now
                    lastPaused = pause
                } else if (!isUsableDispatchFix(current,SystemClock.elapsedRealtimeNanos())) status = "Esperando GPS preciso…"
                delay(1_000)
            }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        scope.cancel()
        if (::manager.isInitialized) runCatching { manager.removeUpdates(listener) }
        val old = own
        if (old != null && sharing === old) {
            TripMeter.reset()
            sharing = null
            active = false
            status = "GPS detenido"
            cleanup.launch { clear(old.repo) }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
