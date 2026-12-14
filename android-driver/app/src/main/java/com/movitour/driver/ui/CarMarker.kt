package com.movitour.driver.ui

import android.content.res.Resources
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import androidx.core.graphics.PathParser
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

private val paints = mapOf(
    "amarillo" to "#FFC116", "amarilla" to "#FFC116", "dorado" to "#CBA056",
    "blanco" to "#FAFCFF", "blanca" to "#FAFCFF", "negro" to "#222A37",
    "negra" to "#222A37", "gris" to "#89939F", "plata" to "#CCD4DF",
    "plateado" to "#CCD4DF", "rojo" to "#E33537", "roja" to "#E33537",
    "azul" to "#2165D9", "celeste" to "#59C5EA", "verde" to "#169765",
    "naranja" to "#F46B23", "anaranjado" to "#F46B23", "cafe" to "#88553B",
    "marron" to "#88553B", "vino" to "#902044", "beige" to "#E7D4AF",
    "morado" to "#764DAA", "turquesa" to "#12BCB7", "plomo" to "#687587"
)
fun vehiclePaint(value: String?): Int {
    val name = Normalizer.normalize(value.orEmpty().trim().lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
    if (name.matches(Regex("#[a-f0-9]{6}"))) return Color.parseColor(name)
    val hex = name.split(Regex("[^a-z]+")).firstNotNullOfOrNull { paints[it] }
    return Color.parseColor(hex ?: "#AAB7C7")
}

// The GPS point is the center of the car, independent of the plate label.
fun carMarker(resources: Resources, vehicleColor: String?): BitmapDrawable {
    val size = (56 * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(size / 100f, size / 100f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val body = vehiclePaint(vehicleColor)
    fun shape(fill: String, path: String, stroke: Float = 0f) {
        val p = requireNotNull(PathParser.createPathFromPathData(path))
        paint.color = if (fill == "body") body else Color.parseColor(fill)
        paint.style = Paint.Style.FILL
        canvas.drawPath(p, paint)
        if (stroke > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.color = Color.parseColor("#10243B")
            canvas.drawPath(p, paint)
        }
    }
    shape("#FFFFFF","M20 23 Q20 3 50 3 Q80 3 80 23 L80 35 Q95 47 80 50 L80 83 Q80 97 50 97 Q20 97 20 83 L20 50 Q5 47 20 35 Z")
    shape("#10243B","M28 35 L15 42 L15 47 L28 44 Z M72 35 L85 42 L85 47 L72 44 Z")
    shape("body","M25 24 Q25 8 50 8 Q75 8 75 24 L75 81 Q75 92 50 92 Q25 92 25 81 Z",3f)
    shape("#FFFFFF","M29 21 Q29 13 42 13 L39 18 Z M71 21 Q71 13 58 13 L61 18 Z",1.5f)
    shape("#10243B","M42 11 H58 L56 14 H44 Z M29 31 Q50 23 71 31 L65 45 Q50 41 35 45 Z M29 39 L34 48 V65 L29 73 Z M71 39 L66 48 V65 L71 73 Z M35 68 Q50 71 65 68 L70 79 Q50 84 30 79 Z")
    shape("#527492","M32 32 Q49 26 62 31 L41 41 L35 42 Z M37 71 L55 73 L42 79 L34 77 Z")
    shape("#65FFFFFF","M37 48 Q50 44 63 48 L39 51 L37 63 Z M31 24 Q50 18 69 24 Q50 21 31 26 Z")
    shape("#E62733","M28 81 L40 84 L40 89 Q28 88 28 81 Z M72 81 L60 84 L60 89 Q72 88 72 81 Z",1.4f)
    shape("#10243B","M42 86 H58 V89 H42 Z")
    return BitmapDrawable(resources, bitmap)
}

const val CAR_ANCHOR_Y = 0.5f

fun carMarker(resources: Resources, vehicleColor: String?, plate: String, heading: Float = 0f): BitmapDrawable {
    val car = carMarker(resources, vehicleColor).bitmap
    val dp = car.width / 56f
    val label = plate.trim().uppercase(Locale.ROOT).ifEmpty { "Sin placa" }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = 11f * dp
    }
    val width = maxOf(car.width, (paint.measureText(label) + 10 * dp).roundToInt())
    val result = Bitmap.createBitmap(width, car.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    canvas.save()
    canvas.rotate(heading, width/2f, car.height/2f)
    canvas.drawBitmap(car, (width-car.width)/2f, 0f, null)
    canvas.restore()
    paint.color = Color.parseColor("#10243B")
    canvas.drawRoundRect(0f, 22*dp, width.toFloat(), 38*dp, 3*dp, 3*dp, paint)
    paint.color = Color.parseColor("#FFCE20")
    canvas.drawRoundRect(dp, 23*dp, width-dp, 37*dp, 2*dp, 2*dp, paint)
    paint.color = Color.parseColor("#10243B")
    canvas.drawText(label, width/2f, 30*dp-(paint.ascent()+paint.descent())/2, paint)
    return BitmapDrawable(resources, result)
}
