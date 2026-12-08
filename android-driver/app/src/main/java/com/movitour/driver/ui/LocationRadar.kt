package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Local diagnostic view, not a street map or navigation route. */
@Composable
fun LocationRadar(location: Location) {
    var radiusMeters by remember { mutableFloatStateOf(100f) }
    val primary = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Text("Posición GPS · vista de diagnóstico", style = MaterialTheme.typography.titleSmall)
    Canvas(Modifier.fillMaxWidth().height(200.dp)) {
        val center = Offset(size.width / 2, size.height / 2)
        val scale = size.minDimension / 2.4f / radiusMeters
        for (i in -4..4) {
            val dx = i * size.width / 8
            val dy = i * size.height / 8
            drawLine(grid, Offset(center.x + dx, 0f), Offset(center.x + dx, size.height))
            drawLine(grid, Offset(0f, center.y + dy), Offset(size.width, center.y + dy))
        }
        drawCircle(primary.copy(alpha = 0.10f), (location.accuracy * scale).coerceIn(0f, size.minDimension / 2), center)
        drawCircle(primary, (location.accuracy * scale).coerceIn(0f, size.minDimension / 2), center, style = Stroke(2.dp.toPx()))
        drawCircle(primary, 6.dp.toPx(), center)
        drawCircle(Color.White, 2.dp.toPx(), center)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { radiusMeters = (radiusMeters / 2).coerceAtLeast(25f) }) { Text("Acercar") }
        OutlinedButton(onClick = { radiusMeters = (radiusMeters * 2).coerceAtMost(1600f) }) { Text("Alejar") }
    }
    Text("Escala: ±${radiusMeters.toInt()} m · Sin cartografía vial", style = MaterialTheme.typography.bodySmall)
}
