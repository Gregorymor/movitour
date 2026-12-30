package com.movitour.driver.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.movitour.driver.R
import com.movitour.driver.data.CentralReceipt
import java.io.File
import java.util.UUID

class CentralReceiptFileProvider: FileProvider()

/** Render a customer-facing service receipt, not a tax invoice or driver's settlement. */
internal fun renderCentralReceipt(context:Context, receipt:CentralReceipt):Bitmap {
    val navy=Color.rgb(17,42,73); val gold=Color.rgb(255,207,39); val muted=Color.rgb(83,101,123)
    val white=Color.WHITE; val green=Color.rgb(20,85,60)
    val tp=TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color=navy; textSize=30f; typeface=Typeface.create("sans-serif",Typeface.NORMAL) }
    fun layout(text:String)=StaticLayout.Builder.obtain(text,0,text.length,tp,742).setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false).setLineSpacing(4f,1f).build()
    fun display(raw:String?):String=raw?.trim()?.take(500)?.ifBlank { "No disponible" } ?: "No disponible"
    val origin=layout(display(receipt.origen));val destination=layout(display(receipt.destino))
    val height=(1210+origin.height+destination.height).coerceAtLeast(1320)
    val bitmap=Bitmap.createBitmap(900,height,Bitmap.Config.ARGB_8888)
    val c=Canvas(bitmap);val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    fun box(l:Float,t:Float,r:Float,b:Float,color:Int,radius:Float=0f) {
        p.color=color;c.drawRoundRect(RectF(l,t,r,b),radius,radius,p)
    }
    fun label(value:String,x:Float,y:Float,size:Float,color:Int,bold:Boolean=false,align:Paint.Align=Paint.Align.LEFT,width:Float=742f) {
        p.color=color;p.typeface=Typeface.create("sans-serif",if(bold) Typeface.BOLD else Typeface.NORMAL);p.textAlign=align;p.textSize=size
        val measured=p.measureText(value);if(measured>width)p.textSize=size*width/measured
        c.drawText(value,x,y,p)
    }
    fun center(value:String,y:Float,size:Float,color:Int,bold:Boolean=false)=label(value,450f,y,size,color,bold,Paint.Align.CENTER)
    fun row(title:String,value:String,y:Float) {
        label(title,78f,y,25f,muted);label(value,822f,y,29f,navy,true,Paint.Align.RIGHT,480f)
    }
    c.drawColor(Color.rgb(238,242,247))
    box(34f,24f,866f,height-24f,white,32f);box(34f,24f,866f,37f,gold,6f)
    val logo=BitmapFactory.decodeResource(context.resources,R.drawable.movitour_horizontal)
    try{c.drawBitmap(logo,null,RectF(167f,53f,733f,241.67f),null)}finally{logo.recycle()}
    center("RECIBO · CARRERA CENTRAL",282f,34f,navy,true)
    center("N.º "+receipt.reference,325f,25f,muted,true)
    box(62f,353f,838f,570f,navy,22f)
    center(if(receipt.amountLabel!=null)receipt.amountTitle else "SERVICIO FINALIZADO",407f,25f,gold,true)
    center(receipt.amountLabel ?: if(receipt.pago=="corporativo") "VOUCHER" else "SIN COBRO",486f,if(receipt.amountLabel==null)52f else 82f,white,true)
    center(receipt.paymentLabel,541f,26f,white,true)
    row("Pasajero",display(receipt.pasajero),625f)
    row("Cierre",receipt.dateLabel,685f)
    row("Unidad",display(receipt.unidad),745f)
    box(78f,766f,822f,768f,Color.rgb(223,230,238))
    var y=808f
    label("ORIGEN",78f,y,25f,muted,true);y+=22f
    c.save();c.translate(78f,y);origin.draw(c);c.restore();y+=origin.height+50f
    label("DESTINO",78f,y,25f,muted,true);y+=22f
    c.save();c.translate(78f,y);destination.draw(c);c.restore();y+=destination.height+38f
    box(78f,y,822f,y+55f,Color.rgb(232,244,237),12f)
    center("CARRERA FINALIZADA",y+36f,26f,green,true)
    if(receipt.prueba) center("PRUEBA · NO COBRAR",y+100f,26f,Color.rgb(142,37,53),true)
    center("Constancia de servicio · sin valor fiscal",height-103f,24f,muted)
    center("Movitour agradece su preferencia",height-56f,27f,navy,true)
    return bitmap
}

internal fun centralReceiptShareIntent(context:Context,receipt:CentralReceipt):Intent {
    val dir=File(context.cacheDir,"central-receipts")
    check(dir.isDirectory||dir.mkdirs())
    val cutoff=System.currentTimeMillis()-24*60*60*1000L
    dir.listFiles()?.filter { it.isFile&&it.extension=="png"&&it.lastModified()<cutoff }?.forEach{it.delete()}
    val file=File(dir,"Movitour-Central-"+UUID.randomUUID()+".png")
    val bitmap=renderCentralReceipt(context,receipt)
    try {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        val uri=FileProvider.getUriForFile(context,context.packageName+".central.receipts",file)
        return Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM,uri)
            .putExtra(Intent.EXTRA_SUBJECT,"Movitour · Recibo de carrera central")
            .apply { clipData=ClipData.newRawUri("Recibo Central",uri) }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch(e:Exception){file.delete();throw e} finally{bitmap.recycle()}
}
