package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.RoutePoint
import com.movitour.driver.data.RoadRoute
import com.movitour.driver.data.RouteService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.cos
import kotlin.math.ceil

/** Diagnostic route geometry, not turn-by-turn guidance or a production navigation system. */
@Composable
fun LiveRoutePreview(location: Location, endpoint: String, target: RoutePoint) {
    var enabled by remember(endpoint, target) { mutableStateOf(false) }
    var route by remember(endpoint, target) { mutableStateOf<RoadRoute?>(null) }
    var message by remember(endpoint, target) { mutableStateOf("Ruta desactivada") }
    val latestLocation by rememberUpdatedState(location)

    LaunchedEffect(enabled, endpoint, target) {
        route = null
        if (!enabled) return@LaunchedEffect
        while (true) {
            message = "Calculando recorrido…"
            try {
                val fix = latestLocation
                val start = RoutePoint(fix.latitude, fix.longitude)
                route = RouteService(endpoint).route(start, target)
                message = "Ruta estimada · sin tráfico en vivo"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                route = null
                message = "Ruta no disponible. Se volverá a consultar."
            }
            delay(30000)
        }
    }

    Text("Navegación interna · diagnóstico", style = MaterialTheme.typography.titleMedium)
    Text("Al activar la ruta se enviarán la posición y el destino al proveedor configurado.", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { enabled = !enabled }) {
        Text(if (enabled) "Detener cálculo de ruta" else "Activar cálculo de ruta")
    }
    if (enabled) {
        Text(message)
        route?.let { result ->
            Text(String.format(Locale.US, "Distancia estimada: %.1f km", result.meters / 1000))
            Text("Duración estimada: ${ceil(result.seconds / 60).toInt()} min")
            RouteGeometry(result, RoutePoint(location.latitude, location.longitude), target)
            Text("Trazado esquemático sin calles. No utilizar como guía de conducción.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun RouteGeometry(route: RoadRoute, position: RoutePoint, target: RoutePoint) {
    val primary = MaterialTheme.colorScheme.primary
    val destinationColor = MaterialTheme.colorScheme.tertiary
    val points = route.points + listOf(position, target)
    val centerLat = points.map { it.latitude }.average()
    val factor = cos(Math.toRadians(centerLat)).coerceAtLeast(0.01)
    val minX = points.minOf { it.longitude * factor }
    val maxX = points.maxOf { it.longitude * factor }
    val minY = points.minOf { it.latitude }
    val maxY = points.maxOf { it.latitude }
    Canvas(Modifier.fillMaxWidth().height(220.dp)) {
        val padding = 18.dp.toPx()
        val scale = minOf((size.width - padding * 2).coerceAtLeast(1f) / (maxX - minX).coerceAtLeast(0.00001),
            (size.height - padding * 2).coerceAtLeast(1f) / (maxY - minY).coerceAtLeast(0.00001))
        fun project(p: RoutePoint): Offset = Offset(
            (size.width / 2 + (p.longitude * factor - (minX + maxX) / 2) * scale).toFloat(),
            (size.height / 2 - (p.latitude - (minY + maxY) / 2) * scale).toFloat()
        )
        val path = Path()
        route.points.forEachIndexed { index, point ->
            val p = project(point)
            if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, primary, style = Stroke(width = 4.dp.toPx()))
        drawCircle(primary, 7.dp.toPx(), project(position))
        drawCircle(destinationColor, 7.dp.toPx(), project(target))
    }
    Text("Azul: vehículo · Color de contraste: destino", style = MaterialTheme.typography.bodySmall)
}
