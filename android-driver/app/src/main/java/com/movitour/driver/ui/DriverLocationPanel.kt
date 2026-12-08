package com.movitour.driver.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Foreground-only, opt-in location. No server upload or background tracking. */
@Composable
fun DriverLocationPanel(modifier: Modifier = Modifier, routeContent: @Composable (Location) -> Unit = {}) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val manager = remember(context) { context.getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    var requested by remember { mutableStateOf(false) }
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var fix by remember { mutableStateOf<Location?>(null) }
    var providerRevision by remember { mutableIntStateOf(0) }
    var nowNanos by remember { mutableLongStateOf(SystemClock.elapsedRealtimeNanos()) }
    LaunchedEffect(requested, foreground) {
        while (requested && foreground) {
            nowNanos = SystemClock.elapsedRealtimeNanos()
            delay(1000)
        }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { providerRevision++ }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION), ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    var message by remember { mutableStateOf("Ubicación desactivada") }
    fun permitted() = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        requested = permitted()
        if (!requested) message = "Permiso de ubicación no concedido."
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!foreground) fix = null
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(manager, requested, foreground, providerRevision) {
        val listener = LocationListener { location ->
            fix = location
            nowNanos = SystemClock.elapsedRealtimeNanos()
            message = "Ubicación recibida"
        }
        fix = null
        if (requested && foreground && permitted()) {
            try {
                val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                val providers = listOfNotNull(
                    LocationManager.GPS_PROVIDER.takeIf { fine && manager.isProviderEnabled(it) },
                    LocationManager.NETWORK_PROVIDER.takeIf { manager.isProviderEnabled(it) }
                )
                message = if (providers.isEmpty()) "Activa la ubicación en los ajustes del teléfono." else "Buscando ubicación…"
                providers.forEach { manager.requestLocationUpdates(it, 5000L, 10f, listener, Looper.getMainLooper()) }
            } catch (_: SecurityException) {
                message = "Permiso de ubicación no disponible."
                requested = false
            } catch (_: IllegalArgumentException) {
                message = "Proveedor de ubicación no disponible."
            }
        }
        onDispose { manager.removeUpdates(listener) }
    }
    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Ubicación del conductor", style = MaterialTheme.typography.titleMedium)
            val fresh = fix?.let { nowNanos - it.elapsedRealtimeNanos in 0L..30_000_000_000L } == true
            Text(if (!requested) "Ubicación desactivada" else if (!foreground) "Ubicación en pausa" else if (fix != null && !fresh) "Señal desactualizada · buscando ubicación" else message)
            StreetMapPreview(if (requested && foreground && fresh) fix else null)
            if (requested && foreground && fresh) fix?.let {
                Text("Precisión aproximada: ${it.accuracy.toInt()} m")
                LocationRadar(it)
                routeContent(it)
            }
            Button(onClick = {
                if (requested) {
                    requested = false
                    fix = null
                } else if (permitted()) {
                    requested = true
                } else {
                    permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
            }) { Text(if (requested) "Desactivar ubicación" else "Activar ubicación") }
            Text("Solo se consulta mientras esta pantalla está activa.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
