package com.movitour.driver.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.movitour.driver.R
import kotlin.math.roundToInt

/** Yellow taxi silhouette with its unit above, matching Viper Despacho, with an independent GPS course arrow. */
internal fun unitTaxiMarker(resources: Resources, unit: String?, heading: Int? = null): Bitmap {
    val size = (72f * resources.displayMetrics.density).roundToInt().coerceAtLeast(72)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(size / 72f, size / 72f)
    // Keep the geographic anchor at the center of the car for every heading.
    canvas.translate(16f, 16f)
    val navy = Color.rgb(17, 42, 73)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    if (heading != null) {
        canvas.save()
        canvas.rotate(heading.toFloat(), 20f, 20f)
        val arrow = Path().apply {
            moveTo(20f, -14f)
            lineTo(27f, -7f)
            lineTo(23f, -7f)
            lineTo(23f, -5f)
            lineTo(17f, -5f)
            lineTo(17f, -7f)
            lineTo(13f, -7f)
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
    p.strokeJoin = Paint.Join.ROUND
    p.textAlign = Paint.Align.CENTER
    p.typeface = Typeface.DEFAULT_BOLD
    p.textSize = 13f
    val label = unit?.take(12).orEmpty()
    val width = p.measureText(label)
    if (width > 48f) p.textScaleX = 48f / width
    val labelBaseline = 3f
    p.color = Color.WHITE
    p.style = Paint.Style.STROKE
    p.strokeWidth = 2.2f
    canvas.drawText(label, 20f, labelBaseline, p)
    p.color = navy
    p.style = Paint.Style.FILL
    canvas.drawText(label, 20f, labelBaseline, p)
    resources.getDrawable(R.drawable.viper_taxi_amarillo, null).apply {
        setBounds(4, 4, 36, 36)
        draw(canvas)
    }
    return bitmap
}
