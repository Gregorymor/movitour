package com.movitour.driver.ui

import android.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.movitour.driver.data.RoadRoute
import com.movitour.driver.data.RoutePoint
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

private class RouteMapState(val map: MapView) {
    val line = Polyline(map)
    val vehicle = Marker(map)
    val destination = Marker(map)
    var previous: RoadRoute? = null
}

@Composable
fun RouteStreetMap(route: RoadRoute, position: RoutePoint, target: RoutePoint) {
    var show by remember { mutableStateOf(false) }
    Text("El mapa de prueba consulta teselas de OpenStreetMap. El área visible se comparte con ese servicio.", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { show = !show }) { Text(if (show) "Cerrar mapa de ruta" else "Mostrar ruta sobre calles") }
    if (!show) return
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(340.dp),
        factory = { context ->
            Configuration.getInstance().userAgentValue = context.packageName + "/0.1 (https://github.com/Gregorymor/movitour)"
            MapView(context).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                controller.setZoom(15.0)
                controller.setCenter(GeoPoint(position.latitude, position.longitude))
                val state = RouteMapState(this)
                state.line.outlinePaint.color = Color.rgb(22,75,121)
                state.line.outlinePaint.strokeWidth = 10f
                state.vehicle.title = "Vehículo"
                state.destination.title = "Destino"
                state.vehicle.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                state.destination.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                overlays.add(state.line)
                overlays.add(state.destination)
                overlays.add(state.vehicle)
                tag = state
                onResume()
            }
        },
        update = { map ->
            val state = map.tag as RouteMapState
            state.vehicle.position = GeoPoint(position.latitude, position.longitude)
            state.destination.position = GeoPoint(target.latitude, target.longitude)
            if (state.previous != route) {
                val points = route.points.map { GeoPoint(it.latitude, it.longitude) }
                state.line.setPoints(points)
                state.previous = route
                val all = points + listOf(state.vehicle.position, state.destination.position)
                map.post {
                    if (map.isAttachedToWindow && state.previous == route) {
                        map.zoomToBoundingBox(BoundingBox.fromGeoPoints(all), false, 64)
                    }
                }
            }
            map.invalidate()
        },
        onRelease = { map -> map.onPause(); map.onDetach() }
    )
    Text("© OpenStreetMap contributors · Diagnóstico, no utilizar como guía de conducción.", style = MaterialTheme.typography.bodySmall)
}
