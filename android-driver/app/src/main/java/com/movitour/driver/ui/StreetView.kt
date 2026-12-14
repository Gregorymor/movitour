package com.movitour.driver.ui

import android.location.Location
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.osmdroid.views.CustomZoomButtonsController
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.util.GeoPoint
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import kotlinx.serialization.Serializable

@Serializable
data class Vehicle(val placa: String? = null, val color: String? = null)

private class StreetState(val map: MapView) {
    val camera = DriverCamera(map)
    val marker = Marker(map).apply {
        setAnchor(Marker.ANCHOR_CENTER, CAR_ANCHOR_Y)
        setOnMarkerClickListener { _, _ -> true }
    }
    var last: Vehicle? = null
    private var resumed = false
    fun setForeground(foreground: Boolean) {
        if (resumed == foreground) return
        resumed = foreground
        if (foreground) map.onResume() else map.onPause()
    }
}

@Composable
fun DriverStreetMap(fix: Location?, vehicles: List<Vehicle>, mapHeight: Dp, foreground: Boolean, hasFreshFix: Boolean) {
    var index by remember(vehicles) { mutableIntStateOf(0) }
    val vehicle = vehicles.getOrNull(index) ?: Vehicle()
    var holder by remember { mutableStateOf<StreetState?>(null) }
    if (vehicles.size > 1) {
        TextButton(onClick = { index = (index + 1) % vehicles.size }) {
            Text("Vehículo: " + vehicle.placa + " · Cambiar")
        }
    }
    if (fix == null) {
        Surface(Modifier.fillMaxWidth().height(mapHeight), shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant) {
            Box(Modifier.padding(18.dp),contentAlignment = Alignment.Center) {
                Text("El mapa se centrará al obtener tu ubicación precisa.")
            }
        }
        return
    }
    Box(Modifier.fillMaxWidth().height(mapHeight).clip(MaterialTheme.shapes.medium).clipToBounds()) {
        AndroidView(
            modifier = Modifier.matchParentSize().clipToBounds(),
            factory = { ctx ->
                org.osmdroid.config.Configuration.getInstance().userAgentValue = "MovitourConductores/0.3.18 (https://viper.moviturs.com)"
                MapView(ctx).apply {
                    clipChildren = true
                    clipToPadding = true
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    controller.setZoom(18.0)
                    controller.setCenter(GeoPoint(fix.latitude, fix.longitude))
                    setOnTouchListener { v, event ->
                        if (event.actionMasked == MotionEvent.ACTION_MOVE) (v.tag as? StreetState)?.camera?.pauseFollow()
                        v.parent?.requestDisallowInterceptTouchEvent(event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL)
                        false
                    }
                    val state = StreetState(this)
                    tag = state
                    holder = state
                }
            },
            update = { map ->
                val state = map.tag as StreetState
                state.setForeground(foreground)
                run {
                    if (state.last != vehicle) {
                        state.marker.icon = carMarker(map.resources, vehicle.color, vehicle.placa.orEmpty())
                        state.last = vehicle
                    }
                    state.marker.position = GeoPoint(fix.latitude, fix.longitude)
                    if (!map.overlays.contains(state.marker)) map.overlays.add(state.marker)
                    if (map.width > 0) state.camera.onGpsFix(fix.latitude,fix.longitude)
                    else map.post {
                        if (map.isAttachedToWindow && map.overlays.contains(state.marker))
                            state.camera.onGpsFix(state.marker.position.latitude, state.marker.position.longitude)
                    }
                }
                map.invalidate()
            },
            onRelease = { (it.tag as? StreetState)?.setForeground(false); it.onDetach() }
        )
        Column(Modifier.align(Alignment.TopEnd).padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            DriverMapControl(null, "Centrar en mi ubicación") { holder?.camera?.recenter() }
            DriverMapControl(Icons.Outlined.Add, "Acercar mapa") { holder?.map?.controller?.zoomIn() }
            DriverMapControl(Icons.Outlined.Remove, "Alejar mapa") { holder?.map?.controller?.zoomOut() }
        }
        Surface(Modifier.align(Alignment.BottomStart).padding(4.dp),
            shape = MaterialTheme.shapes.small, color = Color.White.copy(alpha = 0.94f)) {
            Text("© OpenStreetMap contributors", modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                color = Color(0xFF253D54), style = MaterialTheme.typography.labelSmall)
        }
    }
    Text((if (hasFreshFix) "Ubicación GPS · " else "Ubicación GPS · Última conocida · ") + (vehicle.placa ?: "Sin placa") + " · ±" + fix.accuracy.toInt() + " m",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DriverMapControl(icon: ImageVector?, description: String, action: () -> Unit) {
    IconButton(onClick = action, modifier = Modifier.size(48.dp).semantics {
        contentDescription = description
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
