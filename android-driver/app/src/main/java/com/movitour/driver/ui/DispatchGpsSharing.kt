package com.movitour.driver.ui

import android.location.Location
import android.os.SystemClock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.movitour.driver.data.DispatchRideRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ceil

internal fun isUsableDispatchFix(fix: Location?, now: Long): Boolean = fix != null &&
    fix.hasAccuracy() && fix.accuracy in 0.1f..75f &&
    fix.latitude in -90.0..90.0 && fix.longitude in -180.0..180.0 &&
    now-fix.elapsedRealtimeNanos in 0L..20_000_000_000L

@Composable
internal fun DispatchGpsSharing(repository: DispatchRideRepository, fix: Location?, foreground: Boolean, showControls: Boolean = true) {
    var enabled by remember(repository) { mutableStateOf(false) }
    var ask by remember(repository) { mutableStateOf(false) }
    var status by remember(repository) { mutableStateOf("") }
    val latestFix by rememberUpdatedState(fix)
    LaunchedEffect(repository,enabled,foreground) {
        status=""
        if (!enabled || !foreground) return@LaunchedEffect
        var attempted=false
        try {
            while (true) {
                val current=latestFix
                if (current != null && isUsableDispatchFix(current,SystemClock.elapsedRealtimeNanos())) {
                    attempted=true
                    val result=try { withTimeoutOrNull(5_000) {
                        repository.publishDispatchGps(current.latitude,current.longitude,ceil(current.accuracy.toDouble()).toInt())
                    } } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
                    status=when(result) {
                        true -> "Ubicación compartida con Despacho"
                        false -> "No se pudo compartir · revisa la unidad vinculada"
                        null -> "Sin conexión GPS con Despacho"
                    }
                    delay(12_000)
                } else {
                    status="Esperando GPS preciso…"
                    delay(2_000)
                }
            }
        } finally {
            if(attempted) withContext(NonCancellable) { withTimeoutOrNull(3_000) {
                try { repository.clearDispatchGps() } catch(c:CancellationException) { throw c } catch (_:Exception) {}
            } }
        }
    }
    if (!showControls) return
    TextButton(onClick={ if(enabled) enabled=false else ask=true }) {
        Text(if(enabled) "Dejar de compartir GPS" else "Compartir GPS con Despacho")
    }
    if (enabled && foreground && status.isNotEmpty()) Text(status,style=MaterialTheme.typography.labelSmall)
    if(ask) AlertDialog(onDismissRequest={ask=false}, title={Text("Compartir ubicación con Despacho")},
        text={Text("Solo el personal autorizado de Despacho verá la última ubicación de tu unidad, mientras esta pantalla esté abierta. Puedes detener el envío cuando quieras.")},
        confirmButton={Button(onClick={ask=false;enabled=true}){Text("Compartir")}},
        dismissButton={TextButton(onClick={ask=false}){Text("Cancelar")}})
}
