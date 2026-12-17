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
    canvas.drawText(label, 20f, 13.7f, p)
    canvas.save()
    canvas.translate(10.5f, 15.2f)
    canvas.scale(.95f, .95f)
    resources.getDrawable(R.drawable.viper_taxi_amarillo, null).apply {
        setBounds(0, 0, 20, 20)
        draw(canvas)
    }
    canvas.restore()
    return bitmap
}
