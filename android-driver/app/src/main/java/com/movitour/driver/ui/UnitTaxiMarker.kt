package com.movitour.driver.ui
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import com.movitour.driver.R
import kotlin.math.roundToInt

/** Rotate only the car around the GPS position. */
internal fun unitTaxiMarker(resources: Resources, heading: Int? = null): Bitmap {
    val side = (64 * resources.displayMetrics.density).roundToInt().coerceAtLeast(64)
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(side / 64f, side / 64f)
    canvas.rotate((heading ?: 0).toFloat(), 32f, 32f)
    resources.getDrawable(R.drawable.viper_taxi_amarillo, null).apply {
        setBounds(16, 16, 48, 48)
        draw(canvas)
    }
    return bitmap
}
