package com.movitour.driver.ui
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.movitour.driver.R
import kotlin.math.roundToInt

internal fun driverUnitLabel(unit:String?):String? = unit?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,12}")) }

/** Car stays at GPS anchor. The authentic unit label sits directly above it and does not rotate. */
internal fun unitTaxiMarker(resources: Resources, unit: String?, heading: Int? = null): Bitmap {
    val dp=resources.displayMetrics.density.coerceAtLeast(1f)
    val label=driverUnitLabel(unit)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{typeface=Typeface.DEFAULT_BOLD;textSize=9.5f;textAlign=Paint.Align.CENTER}
    val labelWidth=label?.let{paint.measureText(it)+8f}?:0f
    val widthDp=if(label==null)64f else maxOf(64f,labelWidth+4f)
    val heightDp=if(label==null)64f else 92f
    val width=(widthDp*dp).roundToInt().coerceAtLeast(64)
    val height=(heightDp*dp).roundToInt().coerceAtLeast(64)
    val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    canvas.scale(width/widthDp,height/heightDp)
    val cx=widthDp/2f;val cy=heightDp/2f
    canvas.save()
    canvas.rotate((heading?:0).toFloat(),cx,cy)
    resources.getDrawable(R.drawable.viper_taxi_amarillo,null).apply{
        setBounds((cx-16).roundToInt(),(cy-16).roundToInt(),(cx+16).roundToInt(),(cy+16).roundToInt())
        draw(canvas)
    }
    canvas.restore()
    if(label!=null){
        val left=cx-labelWidth/2f;val right=cx+labelWidth/2f
        val radians=Math.toRadians((heading?:0).toDouble())
        val clearance=17f+4f*kotlin.math.abs(kotlin.math.sin(2*radians)).toFloat()
        val bottom=cy-clearance;val top=bottom-15f
        paint.color=Color.parseColor("#FFD34F")
        paint.style=Paint.Style.FILL
        canvas.drawRoundRect(left,top,right,bottom,4f,4f,paint)
        paint.color=Color.parseColor("#112A49");paint.style=Paint.Style.STROKE;paint.strokeWidth=1f
        canvas.drawRoundRect(left,top,right,bottom,4f,4f,paint)
        paint.style=Paint.Style.FILL
        canvas.drawText(label,cx,(top+bottom)/2f-(paint.ascent()+paint.descent())/2f,paint)
    }
    return bitmap
}
