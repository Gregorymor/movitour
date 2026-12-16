package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.movitour.driver.BuildConfig
import com.movitour.driver.data.RoadRoute
import com.movitour.driver.data.RoutePoint
import com.movitour.driver.data.RouteService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class TripRouteTarget(val label: String, val address: String, val gps: String?)

@Composable
internal fun EmbeddedTripRouteDialog(target: TripRouteTarget, current: Location?, vehicles: List<Vehicle>,
    foreground: Boolean, onDismiss: () -> Unit) {
    val point = remember(target) { (pickupCoordinates(target.gps) ?: pickupCoordinates(target.address))?.let { RoutePoint(it.first, it.second) } }
    val source = current?.takeIf {
        it.hasAccuracy() && it.accuracy.isFinite() && it.accuracy in 0.01f..75f &&
            android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos in 0L..30_000_000_000L
    }?.let { RoutePoint(it.latitude, it.longitude) }
    val endpoint = BuildConfig.VIPER_ROUTE_ENDPOINT
    val scope = rememberCoroutineScope()
    var route by remember(target) { mutableStateOf<RoadRoute?>(null) }
    var loading by remember(target) { mutableStateOf(false) }
    var started by remember(target) { mutableStateOf(false) }
    var error by remember(target) { mutableStateOf(false) }
    var request by remember(target) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun dismiss() { request?.cancel(); onDismiss() }
    AlertDialog(onDismissRequest = ::dismiss, title = { Text("Ruta en Viper · ${target.label}") },
        containerColor = Color.White,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (target.address.isNotBlank()) Text(target.address)
                if (point == null) Text("Despacho debe confirmar el punto GPS para mostrarlo con precisión.")
                else BoxWithConstraints(Modifier.fillMaxWidth()) {
                    DriverGoogleMap(current, vehicles, minOf(maxHeight * 0.58f, 340.dp).coerceAtLeast(100.dp),
                        foreground, source != null, routePoint = point, roadRoute = route, embeddedRoute = true)
                }
                when {
                    point == null -> Unit
                    endpoint.isBlank() -> Text("Puedes ver el punto. La ruta por calles no está disponible en esta versión.")
                    loading -> Text("Buscando ruta por calles…")
                    error -> Text("No se pudo obtener la ruta. No se iniciaron indicaciones.")
                    route != null -> {
                        Text(String.format(java.util.Locale.forLanguageTag("es-EC"), "%.1f km por calles", route!!.meters / 1000.0))
                        if (started) Text("Recorrido visible en el mapa. Sin indicaciones giro a giro.")
                    }
                    source == null -> Text("Esperando una ubicación GPS reciente para calcular la ruta.")
                }
            }
        },
        dismissButton = { TextButton(onClick = ::dismiss) { Text("Volver a detalles") } },
        confirmButton = {
            if (point != null && endpoint.isNotBlank()) Button(
                enabled = !loading && !started && (source != null || route != null),
                onClick = {
                    if (route != null) started = true
                    else if (source != null) {
                        loading = true
                        error = false
                        request = scope.launch {
                            try { route = RouteService(endpoint).route(source, point) }
                            catch (e: CancellationException) { throw e }
                            catch (_: Exception) { error = true }
                            finally { loading = false }
                        }
                    }
                }) { Text(if (route == null) "Calcular ruta" else if (started) "Ruta abierta" else "Empezar ruta") }
        })
}
