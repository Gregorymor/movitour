package com.movitour.driver.ui
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import com.movitour.driver.R
import kotlin.math.roundToInt
/** Taxi alone, centered on the GPS point and rotated by the observed course. */
internal fun unitTaxiMarker(resources: Resources, unit: String?, heading: Int? = null): Bitmap {
    val size = (64f * resources.displayMetrics.density).roundToInt().coerceAtLeast(64)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(size / 64f, size / 64f)
    canvas.rotate((heading ?: 0).toFloat(), 32f, 32f)
    resources.getDrawable(R.drawable.viper_taxi_amarillo, null).apply {
        setBounds(16,16,48,48)
        draw(canvas)
    }
    return bitmap
}
