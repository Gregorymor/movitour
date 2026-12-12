package com.movitour.driver.ui

import android.location.Location
import android.view.MotionEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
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
}

@Composable
fun DriverStreetMap(fix: Location?, vehicles: List<Vehicle>) {
    var index by remember(vehicles) { mutableIntStateOf(0) }
    val vehicle = vehicles.getOrNull(index) ?: Vehicle()
    var holder by remember { mutableStateOf<StreetState?>(null) }
    if (vehicles.size > 1) {
        TextButton(onClick = { index = (index + 1) % vehicles.size }) {
            Text("Vehículo: " + vehicle.placa + " · Cambiar")
        }
    }
    Box(Modifier.fillMaxWidth().height(360.dp)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                org.osmdroid.config.Configuration.getInstance().userAgentValue = "MovitourConductores/0.2 (https://viper.moviturs.com)"
                MapView(ctx).apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    controller.setZoom(13.0)
                    controller.setCenter(GeoPoint(-2.17, -79.91))
                    setOnTouchListener { v, event ->
                        v.parent?.requestDisallowInterceptTouchEvent(event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL)
                        false
                    }
                    val state = StreetState(this)
                    tag = state
                    holder = state
                    onResume()
                }
            },
            update = { map ->
                val state = map.tag as StreetState
                if (fix == null) map.overlays.remove(state.marker)
                else {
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
            onRelease = { it.onPause(); it.onDetach() }
        )
        FilledTonalButton(onClick = { holder?.camera?.recenter() },enabled = fix != null,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) { Text("Ubicación") }
        Surface(Modifier.align(Alignment.BottomStart)) {
            Text("© OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall)
        }
    }
    Text(if (fix == null) "Vista de Guayaquil · Sin posición GPS" else "Ubicación GPS · " + (vehicle.placa ?: "Sin placa"),
        style = MaterialTheme.typography.bodySmall)
}
