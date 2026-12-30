package com.movitour.driver.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.movitour.driver.R
import com.movitour.driver.data.StreetReceipt
import java.io.File
import java.util.UUID

/** Render a high-resolution, self-contained receipt using the existing Movitour logo.
 * Only the immutable, confirmed Calle receipt supplies trip data. */
internal fun renderStreetReceipt(context: Context, receipt: StreetReceipt): Bitmap {
    val bitmap=Bitmap.createBitmap(900,1180,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val navy=Color.rgb(17,42,73)
    val muted=Color.rgb(83,101,123)
    val gold=Color.rgb(255,207,39)
    val line=Color.rgb(223,230,238)
    val white=Color.WHITE
    fun box(l:Float,t:Float,r:Float,b:Float,color:Int,radius:Float=0f) {
        p.color=color
        canvas.drawRoundRect(RectF(l,t,r,b),radius,radius,p)
    }
    fun label(value:String,x:Float,y:Float,size:Float,color:Int,bold:Boolean=false,
              align:Paint.Align=Paint.Align.LEFT,maxWidth:Float=772f) {
        p.color=color
        p.typeface=Typeface.create("sans-serif",if(bold) Typeface.BOLD else Typeface.NORMAL)
        p.textAlign=align
        p.textSize=size
        val width=p.measureText(value)
        if(width>maxWidth) p.textSize=size*maxWidth/width
        canvas.drawText(value,x,y,p)
    }
    fun centered(value:String,y:Float,size:Float,color:Int,bold:Boolean=false)=
        label(value,450f,y,size,color,bold,Paint.Align.CENTER)
    fun row(title:String,value:String,y:Float) {
        label(title,78f,y,27f,muted)
        label(value,822f,y,33f,navy,true,Paint.Align.RIGHT,450f)
    }
    canvas.drawColor(Color.rgb(238,242,247))
    box(34f,24f,866f,1156f,white,32f)
    box(34f,24f,866f,37f,gold,6f)
    val logo=BitmapFactory.decodeResource(context.resources,R.drawable.movitour_horizontal)
    try { canvas.drawBitmap(logo,null,RectF(167f,53f,733f,241.67f),null) } finally { logo.recycle() }
    centered("RECIBO · CARRERA CALLE",282f,34f,navy,true)
    centered("N.º "+receipt.reference,325f,24f,muted,true)
    box(62f,353f,838f,579f,navy,22f)
    centered("IMPORTE DE PRUEBA",405f,25f,gold,true)
    centered("$"+receipt.amount,506f,88f,white,true)
    centered("Efectivo · Referencial",550f,28f,white)
    row("Fecha",receipt.dateLabel,634f)
    box(78f,655f,822f,657f,line)
    row("Unidad",receipt.unit,709f)
    box(78f,730f,822f,732f,line)
    row("Distancia",receipt.distance+" km",784f)
    box(78f,805f,822f,807f,line)
    row("Espera",receipt.minutes.toString()+" min",859f)
    box(78f,880f,822f,882f,line)
    box(78f,905f,822f,966f,Color.rgb(232,244,237),12f)
    centered(if(receipt.partial) "Medición parcial" else "Medición registrada",945f,27f,Color.rgb(20,85,60),true)
    box(78f,987f,822f,1063f,Color.rgb(252,236,238),12f)
    centered("PRUEBA · NO COBRAR",1021f,29f,Color.rgb(142,37,53),true)
    centered("SIN VALOR FISCAL",1050f,23f,Color.rgb(142,37,53),true)
    centered("Movitour agradece su preferencia",1111f,27f,navy,true)
    return bitmap
}

/** Share only the generated PNG through a narrowly scoped read-only content URI.
 * The recipient is chosen by the driver in Android; no upload or auto-send. */
internal fun streetReceiptShareIntent(context: Context, receipt: StreetReceipt): Intent {
    val dir=File(context.cacheDir,"street-receipts")
    check(dir.isDirectory || dir.mkdirs())
    // Keep recent shares available to receiving apps, remove stale cached copies.
    val cutoff=System.currentTimeMillis()-24*60*60*1000L
    dir.listFiles()?.filter { it.isFile && it.extension=="png" && it.lastModified()<cutoff }?.forEach { it.delete() }
    val file=File(dir,"Movitour-Calle-"+receipt.reference+"-"+UUID.randomUUID()+".png")
    val bitmap=renderStreetReceipt(context,receipt)
    try {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        val uri=FileProvider.getUriForFile(context,context.packageName+".street.receipts",file)
        return Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM,uri)
            .putExtra(Intent.EXTRA_SUBJECT,"Movitour · Recibo Carrera Calle "+receipt.reference)
            .apply { clipData=ClipData.newRawUri("Recibo Calle",uri) }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (e:Exception) {
        file.delete()
        throw e
    } finally { bitmap.recycle() }
}
