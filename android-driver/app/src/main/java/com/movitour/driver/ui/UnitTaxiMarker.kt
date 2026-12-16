package com.movitour.driver.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlin.math.roundToInt

/** Same yellow taxi unit badge as Viper Despacho, with an independent GPS course arrow. */
internal fun unitTaxiMarker(resources: Resources, unit: String?, heading: Int? = null): Bitmap {
    val size = (64f * resources.displayMetrics.density).roundToInt().coerceAtLeast(64)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(size / 64f, size / 64f)
    canvas.translate(12f, 12f)
    val navy = Color.rgb(17, 42, 73)
    val yellow = Color.rgb(255, 207, 39)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    if (heading != null) {
        canvas.save()
        canvas.rotate(heading.toFloat(), 20f, 20f)
        val arrow = Path().apply {
            moveTo(20f, -10f)
            lineTo(27f, -1f)
            lineTo(23f, -1f)
            lineTo(23f, 2f)
            lineTo(17f, 2f)
            lineTo(17f, -1f)
            lineTo(13f, -1f)
            close()
        }
        p.color = Color.WHITE
        p.style = Paint.Style.STROKE
        p.strokeJoin = Paint.Join.ROUND
        p.strokeWidth = 2f
        canvas.drawPath(arrow, p)
        p.style = Paint.Style.FILL
        p.color = navy
        canvas.drawPath(arrow, p)
        canvas.restore()
    }
    p.color = yellow
    canvas.drawCircle(20f, 20f, 18.7f, p)
    p.color = navy
    p.style = Paint.Style.STROKE
    p.strokeWidth = 2f
    canvas.drawCircle(20f, 20f, 18.7f, p)
    p.style = Paint.Style.FILL
    p.textAlign = Paint.Align.CENTER
    p.typeface = Typeface.DEFAULT_BOLD
    p.textSize = 11f
    val label = unit?.take(12).orEmpty()
    val width = p.measureText(label)
    if (width > 25f) p.textScaleX = 25f / width
    canvas.drawText(label, 20f, 16f, p)
    canvas.save()
    canvas.translate(10f, 18f)
    val taxi = Path().apply {
        fillType = Path.FillType.EVEN_ODD
        moveTo(4.2f, 3.3f); lineTo(5.7f, 1f); lineTo(14.3f, 1f); lineTo(15.8f, 3.3f)
        lineTo(17.2f, 6.4f); lineTo(18.7f, 7.8f); lineTo(18.7f, 11.9f)
        lineTo(17.1f, 11.9f); lineTo(17.1f, 9.6f); lineTo(15.8f, 9.6f); lineTo(15.8f, 11.9f)
        lineTo(4.2f, 11.9f); lineTo(4.2f, 9.6f); lineTo(2.9f, 9.6f); lineTo(2.9f, 11.9f)
        lineTo(1.3f, 11.9f); lineTo(1.3f, 7.8f); close()
        moveTo(6.7f, 3f); lineTo(5.4f, 6f); lineTo(14.6f, 6f); lineTo(13.3f, 3f); close()
    }
    canvas.drawPath(taxi, p)
    p.color = yellow
    canvas.drawCircle(4.9f, 9f, 1f, p)
    canvas.drawCircle(15.1f, 9f, 1f, p)
    canvas.restore()
    return bitmap
}
