package com.movitour.driver.ui

import android.location.Location
import com.google.android.gms.maps.*
import androidx.compose.foundation.background
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Serializable
data class Vehicle(val placa: String? = null, val color: String? = null,
    @SerialName("unidad") val unidadValor: JsonElement? = null) {
    val unidad: String? get() = (unidadValor as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
}

@Composable
fun DriverGoogleMap(fix: Location?, vehicles: List<Vehicle>, mapHeight: Dp, foreground: Boolean, hasFreshFix: Boolean,
    locationControlDescription: String = "Centrar en mi ubicación",
    onLocationUnavailable: (() -> Unit)? = null,
    locationStatus: String? = null,
    routePoint: com.movitour.driver.data.RoutePoint? = null,
    roadRoute: com.movitour.driver.data.RoadRoute? = null,
    embeddedRoute: Boolean = false, onPickPoint: ((com.movitour.driver.data.RoutePoint, String?) -> Unit)? = null) {
    var index by remember(vehicles) { mutableIntStateOf(0) }
    val vehicle = vehicles.getOrNull(index) ?: Vehicle()
    var holder by remember { mutableStateOf<DriverCamera?>(null) }
    if (vehicles.size > 1) {
        TextButton(onClick = { index = (index + 1) % vehicles.size }) {
            Text("Vehículo: " + vehicle.placa + " · Cambiar")
        }
    }
    val context=androidx.compose.ui.platform.LocalContext.current
    val view=remember(context) { MapView(context,GoogleMapOptions().liteMode(false)).apply { onCreate(null);onStart() } }
    val configured=remember(context) {
        context.packageManager.getApplicationInfo(context.packageName,android.content.pm.PackageManager.GET_META_DATA).metaData.getString("com.google.android.geo.API_KEY")!="unconfigured"
    }
    var orientation by rememberSaveable { mutableStateOf(DriverMapOrientation.COURSE) }
    var loaded by remember { mutableStateOf(false) }
    var timeout by remember { mutableStateOf(false) }
    LaunchedEffect(view) { kotlinx.coroutines.delay(15000);timeout=true }
    DisposableEffect(view) {
        var alive=true
        view.getMapAsync { map ->
            if(alive) {
                holder=DriverCamera(map,view)
                holder?.orient(orientation)
                view.tag=holder
                map.setOnMapLoadedCallback { if(alive) loaded=true }
            }
        }
        onDispose { alive=false; view.onStop();view.onDestroy() }
    }
    DisposableEffect(foreground,view) {
        if(foreground) view.onResume()
        onDispose { if(foreground) view.onPause() }
    }
    val latestPick by rememberUpdatedState(onPickPoint)
    DisposableEffect(holder, onPickPoint != null) {
        val map = holder?.map
        if (onPickPoint != null && map != null) {
            map.setOnMapClickListener { p -> latestPick?.invoke(com.movitour.driver.data.RoutePoint(p.latitude,p.longitude),null) }
            map.setOnPoiClickListener { p -> latestPick?.invoke(com.movitour.driver.data.RoutePoint(p.latLng.latitude,p.latLng.longitude),p.name) }
        }
        onDispose { if (onPickPoint != null) { map?.setOnMapClickListener(null); map?.setOnPoiClickListener(null) } }
    }
    LaunchedEffect(holder,fix,vehicle,hasFreshFix) { holder?.update(fix,vehicle,hasFreshFix) }
    LaunchedEffect(holder, routePoint, roadRoute, fix != null) {
        val camera = holder ?: return@LaunchedEffect
        if (routePoint == null) return@LaunchedEffect
        val point = com.google.android.gms.maps.model.LatLng(routePoint.latitude, routePoint.longitude)
        val mark = camera.map.addMarker(com.google.android.gms.maps.model.MarkerOptions().position(point).title("Punto de llegada"))
        val line = roadRoute?.let { route ->
            val coords = route.points.map { com.google.android.gms.maps.model.LatLng(it.latitude, it.longitude) }
            camera.map.addPolyline(com.google.android.gms.maps.model.PolylineOptions().addAll(coords).color(0xFF1964BA.toInt()).width(12f))
        }
        camera.previewRoute(point, roadRoute?.points.orEmpty())
        try { kotlinx.coroutines.awaitCancellation() } finally { mark?.remove(); line?.remove() }
    }
    Box(Modifier.fillMaxWidth().height(mapHeight).clip(MaterialTheme.shapes.medium).clipToBounds()) {
        AndroidView(factory={view},modifier=Modifier.matchParentSize())
        Column(Modifier.align(Alignment.TopStart).padding(6.dp)) {
            Surface(onClick = {
                holder?.let { camera ->
                    orientation = orientation.next()
                    camera.orient(orientation)
                }
            }, enabled = holder != null,
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    contentDescription = when (orientation) {
                        DriverMapOrientation.COURSE -> "Orientar al norte"
                        DriverMapOrientation.NORTH -> "Orientar al sur"
                        DriverMapOrientation.SOUTH -> "Seguir rumbo"
                    }
                    stateDescription = when (orientation) {
                        DriverMapOrientation.COURSE -> "Sigue el rumbo GPS cuando está disponible"
                        DriverMapOrientation.NORTH -> "Norte arriba"
                        DriverMapOrientation.SOUTH -> "Sur arriba"
                    }
                },
                shape = CircleShape, color = Color.White, shadowElevation = 2.dp) {
                Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                    Text(when (orientation) {
                        DriverMapOrientation.COURSE -> "↑ Rumbo"
                        DriverMapOrientation.NORTH -> "↑ N"
                        DriverMapOrientation.SOUTH -> "↑ S"
                    }, color = Color(0xFF112A49), style = MaterialTheme.typography.labelMedium)
                }
            }
            val accuracy = fix?.takeIf { it.hasAccuracy() && it.accuracy.isFinite() && it.accuracy > 0f }
                ?.accuracy?.roundToInt()?.coerceAtLeast(1)
            if (accuracy != null) {
                Spacer(Modifier.height(4.dp))
                Surface(shape = CircleShape, color = Color.White, shadowElevation = 2.dp) {
                    Text(if (hasFreshFix) "GPS ±$accuracy m" else "Última ubicación",
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        color = Color(0xFF112A49), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (!loaded && (timeout || !configured) && embeddedRoute) Surface(
            modifier = Modifier.align(Alignment.Center), shape = MaterialTheme.shapes.medium, color = Color.White) {
            Text("Mapa no disponible", Modifier.padding(10.dp))
        }
        if(!embeddedRoute && !loaded && (timeout || !configured)) Button(modifier=Modifier.align(Alignment.Center),onClick={
            val url=if(fix==null) "https://www.google.com/maps" else "https://www.google.com/maps/@?api=1&map_action=map&center="+fix.latitude+","+fix.longitude+"&zoom=18"
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(url))) }
        }) { Text("Abrir Google Maps") }
        Column(Modifier.align(Alignment.TopEnd).padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            DriverMapControl(null, locationControlDescription, state = locationStatus) {
                if (onLocationUnavailable != null) onLocationUnavailable() else holder?.recenter()
            }
            DriverMapControl(Icons.Outlined.Add,"Acercar mapa") { holder?.map?.animateCamera(CameraUpdateFactory.zoomIn()) }
            DriverMapControl(Icons.Outlined.Remove,"Alejar mapa") { holder?.map?.animateCamera(CameraUpdateFactory.zoomOut()) }
        }
    }
}

@Composable
private fun DriverMapControl(icon: ImageVector?, description: String, state: String? = null, action: () -> Unit) {
    IconButton(onClick = action, modifier = Modifier.size(48.dp).semantics {
        contentDescription = description
        if (state != null) stateDescription = state
    }) {
        Surface(shape = CircleShape, color = Color.White, shadowElevation = 2.dp,
            modifier = Modifier.size(32.dp)) {
            Box(contentAlignment = Alignment.Center) {
                if (icon == null) {
                    Box(Modifier.size(9.dp).background(Color(0xFF1664C0), CircleShape))
                } else {
                    Icon(icon, contentDescription = null, tint = Color(0xFF112A49),
                        modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}
