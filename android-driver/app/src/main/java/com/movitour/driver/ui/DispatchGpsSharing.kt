package com.movitour.driver.ui

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.movitour.driver.DispatchLocationService
import com.movitour.driver.data.DispatchRideRepository

internal fun isUsableDispatchFix(fix: Location?, now: Long): Boolean = fix != null &&
    fix.hasAccuracy() && fix.accuracy in 0.1f..75f &&
    fix.latitude in -90.0..90.0 && fix.longitude in -180.0..180.0 &&
    now-fix.elapsedRealtimeNanos in 0L..20_000_000_000L

@Composable
internal fun DispatchGpsConsent(repository: DispatchRideRepository, driver: String, paused: Boolean, ready: Boolean): Boolean {
    val context = LocalContext.current
    StreetLifecycle(repository,ready)
    val prefs = remember(context) { context.getSharedPreferences("location-disclosure-v2",Context.MODE_PRIVATE) }
    fun hasFine() = context.checkSelfPermission(ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    var consent by remember(repository) { mutableStateOf(prefs.getBoolean(driver,false)) }
    var ask by remember(repository) { mutableStateOf(!consent || !hasFine()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var precise by remember(repository) { mutableStateOf(hasFine()) }
    var permissionPending by remember(repository) { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        precise = hasFine()
        permissionPending = false
    }
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver { _,_ ->
            resumed=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (resumed) precise=hasFine()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    SideEffect { DispatchLocationService.paused = paused }
    LaunchedEffect(repository, ready, resumed, precise, consent) {
        if (ready && resumed && precise && consent) DispatchLocationService.start(context,repository)
    }
    if (ready && resumed && ask) AlertDialog(onDismissRequest={ask=false}, title={Text("Activar GPS para Despacho")},
        text={Text("Al activar el GPS, el personal autorizado de Despacho verá la última ubicación de tu taxi durante la sesión, aun en segundo plano o en pausa. Android indicará que Movitour usa el GPS. Para detener el envío, cierra sesión o revoca el permiso de ubicación.")},
        confirmButton={Button(onClick={
            ask=false
            consent=true
            prefs.edit().putBoolean(driver,true).apply()
            if(!hasFine()) {
                permissionPending = true
                launcher.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
            }
        }){Text("Activar GPS")}},
        dismissButton={TextButton(onClick={ask=false}){Text("Ahora no")}})
    if (ready && resumed && !ask && !permissionPending && (!consent || !precise) && !DispatchLocationService.active)
        TextButton(onClick={ask=true}) { Text(if(consent) "Permitir ubicación precisa" else "Activar GPS") }
    return ready && (ask || permissionPending)
}

@Composable
private fun StreetLifecycle(repository:DispatchRideRepository,ready:Boolean) {
    val app=LocalContext.current.applicationContext
    LaunchedEffect(repository,ready) {
        if(!ready) return@LaunchedEffect
        val street=repository.street
        while(!street.request(app,"estado")) kotlinx.coroutines.delay(15000L)
        while(true) {
            street.tick(app)
            kotlinx.coroutines.delay(1000L)
        }
    }
}
