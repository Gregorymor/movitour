package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.movitour.driver.data.*
import kotlinx.coroutines.CancellationException

internal data class TripRouteTarget(val label: String, val address: String, val gps: String?, val autoStart: Boolean = false, val sharedText:String?=null)

private fun Location.distance(point: RoutePoint): Float {
    val result = FloatArray(1)
    Location.distanceBetween(latitude, longitude, point.latitude, point.longitude, result)
    return result[0]
}

@Composable
internal fun EmbeddedTripRouteDialog(target: TripRouteTarget, vehicles: List<Vehicle>, rideId: String,
    repository: DispatchRideRepository?, readRoute: (suspend (RoutePoint) -> Directions)? = null,
    readManualRoute: (suspend (RoutePoint,RoutePoint)->Directions)? = null,
    readAddressSearch: (suspend (String)->List<ManualCandidate>)? = null,
    onDismiss: () -> Unit) = key(rideId, target) {
    val officialPoint = remember { (pickupCoordinates(target.gps) ?: pickupCoordinates(target.address))?.let { RoutePoint(it.first, it.second) } }
    var manualPoint by remember { mutableStateOf<ManualCandidate?>(null) }
    var pinPicking by remember { mutableStateOf(false) }
    var pinDraft by remember { mutableStateOf<ManualCandidate?>(null) }
    var pinName by remember { mutableStateOf("") }
    var pinReference by remember { mutableStateOf("") }
    var confirmedHere by remember { mutableStateOf(false) }
    var fix by remember { mutableStateOf<Location?>(null) }
    var directions by remember { mutableStateOf<Directions?>(null) }
    var started by remember { mutableStateOf(target.autoStart) }
    var step by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<String?>(null) }
    var manualSearch by remember { mutableStateOf(target.autoStart && officialPoint == null && (repository != null || readRoute != null || readManualRoute != null)) }
    val canNavigate = repository != null || readRoute != null || readManualRoute != null
    val current = fix
    val route = directions
    val destination = if(pinPicking) pinDraft?.point else route?.road?.points?.lastOrNull() ?: manualPoint?.point ?: officialPoint
    val turn = route?.steps?.getOrNull(step)
    val arrived = started && current != null && destination != null && current.distance(destination) <= 25f
    LaunchedEffect(attempt, current != null, manualPoint,manualSearch,pinPicking,confirmedHere) {
        if (!canNavigate || current == null || directions != null || failure != null || manualSearch || pinPicking || confirmedHere) return@LaunchedEffect
        try {
            val origin = RoutePoint(current.latitude, current.longitude)
            val manual=manualPoint
            directions = if(manual!=null) {
                val result=readManualRoute?.invoke(origin,manual.point) ?: repository!!.routeTo(rideId,target.label=="Recogida",origin,manual.point)
                if(!result.manual) throw RouteFailure(412)
                result
            } else readRoute?.invoke(origin) ?: repository!!.routeTo(rideId, target.label == "Recogida", origin)
        } catch (e: CancellationException) { throw e }
        catch (e: RouteFailure) {
            failure = when (e.status) {
                422 -> "Dirección imprecisa. Busca y confirma el punto para navegar."
                412 -> "La navegación manual en Viper aún no está habilitada. No se cambió la carrera."
                403 -> "Verifica que la carrera siga activa y asignada a tu cuenta."
                429 -> "Espera unos segundos y vuelve a calcular."
                else -> "No se encontró una ruta por calles. Vuelve a intentarlo."
            }
            if (e.status == 422 && officialPoint==null && manualPoint==null) manualSearch = true
        } catch (_: Exception) { failure = "No se pudo calcular la ruta. Revisa tu conexión." }
    }
    LaunchedEffect(current, started, step, turn) {
        if (started && current != null && turn != null && current.distance(turn.end) < 22f) step++
    }
    fun confirmManual(selected:ManualCandidate) {
        manualPoint=selected
        confirmedHere=selected.fromCurrent || currentManualCandidate(fix)?.let { fix!!.distance(selected.point)<=15f }==true
        started=false
        directions=null;failure=null;step=0;attempt++;manualSearch=false;pinPicking=false;pinDraft=null
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = Color.White, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ruta en Viper · ${target.label}", style = MaterialTheme.typography.titleLarge)
                if (target.address.isNotBlank()) Text(target.address, maxLines = 3)
                manualPoint?.let { Text("Punto elegido para navegar · "+it.label+(if(it.reference.isBlank())"" else " · "+it.reference), color=Color(0xFF166546),maxLines=2) }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    IntegratedDriverGps(vehicles, maxHeight, autoRequestLocation = false,
                        destination = destination, road = route?.road.takeUnless{pinPicking}, navigating = started&&!pinPicking,
                        onMapPointSelected=if(pinPicking) ({ point -> if(isEcuadorPoint(point)) pinDraft=ManualCandidate("Punto del mapa",point) }) else null) { fix = it }
                }
                if(pinPicking) {
                    Text("Toca el mapa para marcar el punto exacto. Confirma su nombre y referencia.")
                    pinDraft?.let { Text("${it.point.latitude}, ${it.point.longitude}") }
                    OutlinedTextField(pinName,{pinName=it.take(120)},label={Text("Nombre del lugar")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(pinReference,{pinReference=it.take(180)},label={Text("Referencia (opcional)")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedButton({pinPicking=false;pinDraft=null},Modifier.weight(1f)){Text("Cancelar")}
                        Button({pinDraft?.let{confirmManual(it.copy(label=pinName.trim(),reference=pinReference.trim()))}},Modifier.weight(1f),enabled=pinDraft!=null&&pinName.isNotBlank()){Text("Confirmar punto")}
                    }
                } else {
                when {
                    !canNavigate -> Text("Acepta la carrera para iniciar la navegación.")
                    confirmedHere -> Text("Punto confirmado con tu ubicación actual. No se registró llegada ni se guardó la dirección.",color=Color(0xFF166546))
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
                RouteFooter(showSearch=canNavigate&&officialPoint==null,canNavigate=canNavigate,
                    primaryEnabled=current!=null&&(failure!=null||route!=null||confirmedHere&&manualPoint?.point?.let{current.distance(it)>25f}==true),
                    primaryLabel=if(failure!=null||started)"Recalcular" else "Iniciar ruta",
                    onBack=onDismiss,onSearch={manualSearch=true},onPrimary={
                        if(officialPoint==null && manualPoint==null) manualSearch=true
                        else if(confirmedHere) {
                            confirmedHere=false;started=true;directions=null;failure=null;step=0;attempt++
                        }
                        else if(failure!=null||started) {
                            directions=null;failure=null;step=0;attempt++
                        } else started=true
                    })
                }
            }
        }
    }
    if (manualSearch && officialPoint==null) InternalRouteSearch(target.label, target.sharedText ?: manualPoint?.label ?: target.address,
        search=readAddressSearch,repository=repository,rideId=rideId,currentFix=fix,onChoosePin={
            pinDraft=manualPoint?:currentManualCandidate(fix)
            pinName=(manualPoint?.label?:target.address).take(120)
            pinReference=manualPoint?.reference.orEmpty()
            manualSearch=false;pinPicking=true
        },onConfirm=::confirmManual,
        onDismiss={ manualSearch=false; if(directions==null && failure==null) failure="Busca y confirma el punto para navegar." })
}

/** Same controls in the real route and responsive UI tests. */
@Composable
internal fun RouteFooter(showSearch:Boolean,canNavigate:Boolean,primaryEnabled:Boolean,primaryLabel:String,
    onBack:()->Unit,onSearch:()->Unit,onPrimary:()->Unit,onLabelLayout:((String,TextLayoutResult)->Unit)?=null) {
    val labelText:@Composable (String)->Unit={ label ->
        Text(label,maxLines=2,softWrap=true,overflow=TextOverflow.Clip,textAlign=TextAlign.Center,
            onTextLayout={onLabelLayout?.invoke(label,it)})
    }
    val padding=PaddingValues(horizontal=6.dp,vertical=4.dp)
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(showSearch) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick=onBack,modifier=Modifier.weight(1f).height(56.dp),contentPadding=padding){labelText("Volver a detalles")}
                OutlinedButton(onClick=onSearch,modifier=Modifier.weight(1f).height(56.dp),contentPadding=padding){labelText("Buscar dirección")}
            }
            if(canNavigate) Button(onClick=onPrimary,enabled=primaryEnabled,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),contentPadding=padding){labelText(primaryLabel)}
        } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick=onBack,modifier=Modifier.weight(1f).height(56.dp),contentPadding=padding){labelText("Volver a detalles")}
            if(canNavigate) Button(onClick=onPrimary,enabled=primaryEnabled,modifier=Modifier.weight(1f).height(56.dp),contentPadding=padding){labelText(primaryLabel)}
        }
    }
}
