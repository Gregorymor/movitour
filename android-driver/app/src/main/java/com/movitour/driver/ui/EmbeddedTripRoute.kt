package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.movitour.driver.data.*
import kotlinx.coroutines.CancellationException

internal data class TripRouteTarget(val label: String, val address: String, val gps: String?, val autoStart: Boolean = false)

private fun Location.distance(point: RoutePoint): Float {
    val result = FloatArray(1)
    Location.distanceBetween(latitude, longitude, point.latitude, point.longitude, result)
    return result[0]
}

@Composable
internal fun EmbeddedTripRouteDialog(target: TripRouteTarget, vehicles: List<Vehicle>, rideId: String,
    repository: DispatchRideRepository?, readRoute: (suspend (RoutePoint) -> Directions)? = null,
    launchManualSearch: ((String) -> Boolean)? = null, onDismiss: () -> Unit) = key(rideId, target) {
    val point = remember { (pickupCoordinates(target.gps) ?: pickupCoordinates(target.address))?.let { RoutePoint(it.first, it.second) } }
    var fix by remember { mutableStateOf<Location?>(null) }
    var directions by remember { mutableStateOf<Directions?>(null) }
    var started by remember { mutableStateOf(target.autoStart) }
    var step by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var manualSearch by remember { mutableStateOf(target.autoStart && point == null && (repository != null || readRoute != null)) }
    val canNavigate = repository != null || readRoute != null
    val current = fix
    val route = directions
    val destination = route?.road?.points?.lastOrNull() ?: point
    val turn = route?.steps?.getOrNull(step)
    val arrived = started && current != null && destination != null && current.distance(destination) <= 25f
    LaunchedEffect(attempt, current != null) {
        if (!canNavigate || current == null || directions != null || failure != null || manualSearch) return@LaunchedEffect
        try {
            val origin = RoutePoint(current.latitude, current.longitude)
            directions = readRoute?.invoke(origin) ?: repository!!.routeTo(rideId, target.label == "Recogida", origin)
        } catch (e: CancellationException) { throw e }
        catch (e: RouteFailure) {
            failure = when (e.status) {
                422 -> "Dirección imprecisa. Busca y confirma el punto para navegar."
                403 -> "Verifica que la carrera siga activa y asignada a tu cuenta."
                429 -> "Espera unos segundos y vuelve a calcular."
                else -> "No se encontró una ruta por calles. Vuelve a intentarlo."
            }
            if (e.status == 422) manualSearch = true
        } catch (_: Exception) { failure = "No se pudo calcular la ruta. Revisa tu conexión." }
    }
    LaunchedEffect(current, started, step) {
        if (started && current != null && turn != null && current.distance(turn.end) < 22f) step++
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.White, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ruta en Viper · ${target.label}", style = MaterialTheme.typography.titleLarge)
                if (target.address.isNotBlank()) Text(target.address, maxLines = 3)
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    IntegratedDriverGps(vehicles.take(1), maxHeight, autoRequestLocation = false,
                        destination = destination, road = route?.road, navigating = started) { fix = it }
                }
                when {
                    !canNavigate -> Text("Acepta la carrera para iniciar la navegación.")
                    current == null -> Text("Esperando ubicación. Revisa el GPS y los permisos de Movitour.")
                    failure != null -> Text(failure!!, color = MaterialTheme.colorScheme.error)
                    route == null -> Text(if (started) "Recalculando ruta por calles…" else "Calculando la ruta por calles…")
                    arrived -> Text("Estás cerca del punto. Confirma la ubicación.")
                    started -> {
                        Text("NAVEGACIÓN ACTIVA", color = Color(0xFF166546), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text(turn?.instruction?.ifBlank { "Sigue el trazado azul" } ?: "Continúa hasta el punto marcado",
                            style = MaterialTheme.typography.titleMedium, maxLines = 4)
                        if (turn != null) Text("${current.distance(turn.end).toInt()} m en línea recta al próximo punto")
                    }
                    else -> {
                        Text(String.format(java.util.Locale.forLanguageTag("es-EC"), "%.1f km · %.0f min", route.road.meters / 1000, route.road.seconds / 60))
                        if (route.byAddress) Text("Ubicación por dirección. Verifica el marcador antes de iniciar.")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDismiss) { Text("Volver a detalles") }
                    if (canNavigate && (point == null || failure?.startsWith("Dirección imprecisa")==true)) TextButton(onClick = { manualSearch = true }) { Text("Buscar dirección") }
                    if (canNavigate) Button(enabled = current != null && (failure != null || route != null), onClick = {
                        if (failure != null || started) {
                            // A recalculation must never deactivate an already started navigation.
                            directions = null
                            failure = null
                            step = 0
                            attempt++
                        } else started = true
                    }) { Text(if (failure != null || started) "Recalcular" else "Iniciar ruta") }
                }
            }
        }
    }
    if (manualSearch) ManualDestinationNavigation(label=target.label, initialAddress=target.address, launchSearch=launchManualSearch,
        onDismiss={ manualSearch = false; if (point == null && directions == null && failure == null) failure = "Busca y confirma el punto para navegar." },
        onLaunched={manualSearch=false;onDismiss()})
}

@Composable
internal fun ManualDestinationNavigation(label: String = "Destino", initialAddress: String = "", launchSearch: ((String)->Boolean)? = null,
    onLaunched: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var address by remember(label,initialAddress) { mutableStateOf(initialAddress.takeUnless { it.trim().lowercase(java.util.Locale.ROOT) in setOf("sin dirección","sin origen","sin destino","no disponible","por confirmar","se muestra al aceptar") }.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Buscar ${if(label=="Recogida") "recogida" else "destino"} para navegar") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Busca la dirección y confirma el punto correcto en Maps antes de iniciar. Solo para navegación; no cambiará la dirección oficial ni la tarifa de la carrera.")
            OutlinedTextField(address,{address=it.take(180)},modifier=Modifier.fillMaxWidth(),label={Text("Dirección o lugar")})
            error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        } },
        dismissButton = { TextButton(onClick=onDismiss) { Text("Cancelar") } },
        confirmButton = { Button(enabled=address.isNotBlank(),onClick={
            val query=android.net.Uri.encode(address.trim())
            val uri=android.net.Uri.parse("geo:0,0?q="+query)
            val launched=launchSearch?.invoke(address.trim()) ?: run {
                val maps=runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,uri).setPackage("com.google.android.apps.maps")) }.isSuccess
                maps || runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query="+query))) }.isSuccess
            }
            if (launched) (onLaunched ?: onDismiss).invoke() else error="No se pudo abrir el buscador de Maps."
        }) { Text("Buscar en Maps") } })
}
