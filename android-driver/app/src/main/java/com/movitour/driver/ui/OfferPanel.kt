package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.maps.*
import com.google.android.gms.maps.model.*

private val ink = Color(0xFF112A49)
private val gold = Color(0xFFFFCF27)
private val blue = Color(0xFF285DCC)
private val green = Color(0xFF007B50)

private val topShape = RoundedCornerShape(12.dp)
private val topHeight = 48.dp
private fun Modifier.topTabFrame(fill: Color): Modifier = height(topHeight).clip(topShape).background(fill).border(1.dp, ink, topShape)

@Composable
internal fun DriverTopTab(label: String, modifier: Modifier, active: Boolean = false, onClick: () -> Unit) {
    BoxWithConstraints(modifier.topTabFrame(if(active) ink else Color.White).clickable(onClick = onClick).semantics { if(active) selected = true }, contentAlignment = Alignment.Center) {
        val scale = LocalDensity.current.fontScale
        val size = (maxWidth.value / (0.57f * label.length * scale)).coerceIn(10f, 14f)
        Text(label, fontSize = size.sp, fontWeight = FontWeight.Bold, color = if(active) Color.White else ink, maxLines = 1)
    }
}

@Composable
internal fun ShiftSlider(modifier: Modifier, paused: Boolean, busy: Boolean, occupied: Boolean, offline: Boolean, open: ()->Unit, resume: ()->Unit) {
    val interactive = !busy && !occupied
    BoxWithConstraints(modifier.topTabFrame(if(busy||offline||occupied) Color(0xFFE1E6EC) else if(paused) Color(0xFFDFE6EF) else Color(0xFFB9EBCF)), contentAlignment=Alignment.Center) {
        val label = when { busy -> "…"; occupied -> "Ocupado"; paused -> "En pausa"; offline -> "Sin red"; else -> "En línea" }
        val labelSize = ((maxWidth.value - 31f) / (0.57f * label.length.coerceAtLeast(1) * LocalDensity.current.fontScale)).coerceIn(11f,15f)
        val span = (maxWidth-26.dp).coerceAtLeast(1.dp)
        val width = with(LocalDensity.current) { span.toPx() }
        var drag by remember(paused,busy,occupied) { mutableFloatStateOf(0f) }
        val direction = if(paused) 1 else -1
        val slide = rememberDraggableState { delta ->
            if(interactive) drag = (drag+direction*delta).coerceIn(0f,width)
        }
        val knobOnLeft=paused && !occupied
        val trackColor = if(occupied||offline||busy) Color(0xFFD0D8E1) else if(paused) Color(0xFFC3D1E0) else Color(0xFFA1D8B7)
        val knobColor = if(occupied||offline||busy||paused) Color(0xFF52677E) else green
        Box(Modifier.fillMaxSize()
            .semantics { stateDescription=when {
                occupied -> "Ocupado. Finaliza la carrera para cambiar disponibilidad"
                busy -> "Confirmando estado"
                paused -> "En pausa. Desliza a la derecha para volver en línea"
                else -> "En línea. Desliza a la izquierda para pausar"
            }}
            .clickable(enabled=interactive,onClick=open)
            .draggable(slide,Orientation.Horizontal,enabled=interactive,onDragStopped={
                val changed=interactive && drag>=width*0.45f
                drag=0f
                if(changed) { if(paused) resume() else open() }
            }),contentAlignment=Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().padding(horizontal=4.dp).height(30.dp).clip(RoundedCornerShape(15.dp)).background(trackColor))
            Text(label, Modifier.fillMaxWidth().padding(start=if(knobOnLeft) 27.dp else 5.dp,end=if(knobOnLeft) 5.dp else 27.dp),
                textAlign=androidx.compose.ui.text.style.TextAlign.Center,color=ink,fontWeight=FontWeight.Bold,
                fontSize=labelSize.sp,lineHeight=15.sp,maxLines=2)
            Box(Modifier.offset(x=4.dp+span*(if(knobOnLeft) drag/width else 1f-drag/width))
                .size(20.dp).background(knobColor,CircleShape),contentAlignment=Alignment.Center) {
                Text(if(occupied) "•" else if(paused) "›" else "‹",color=Color.White,fontWeight=FontWeight.Bold,fontSize=16.sp,lineHeight=16.sp)
            }
        }
    }
}

private fun point(gps:String?,address:String)=(pickupCoordinates(gps)?:pickupCoordinates(address))?.let { LatLng(it.first,it.second) }

@Composable
private fun OfferMap(ride:AssignedRide,fix:Location?,height:Dp) {
    val a=point(ride.originGps,ride.origin)
    val b=point(ride.destinationGps,ride.destination)
    val here=fix?.takeIf { it.hasAccuracy() && it.accuracy<=75f && android.os.SystemClock.elapsedRealtimeNanos()-it.elapsedRealtimeNanos in 0L..30000000000L }?.let { LatLng(it.latitude,it.longitude) }
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val view=remember { MapView(ctx).apply { onCreate(null);onStart();onResume() } }
    var ready by remember { mutableStateOf<GoogleMap?>(null) }
    DisposableEffect(view) {
        var alive=true
        view.getMapAsync { if(alive) ready=it }
        onDispose { alive=false;view.onPause();view.onStop();view.onDestroy() }
    }
    val density=LocalDensity.current.density
    val w=remember { mutableIntStateOf(0) }
    LaunchedEffect(ready,a,b,here,w.intValue,height) {
        val map=ready?:return@LaunchedEffect
        if(w.intValue==0)return@LaunchedEffect
        map.uiSettings.setAllGesturesEnabled(false)
        map.uiSettings.isMapToolbarEnabled=false
        map.clear()
        fun pin(p:LatLng?,letter:String,color:Color) {
            if(p==null)return
            val size=(36*density).toInt()
            val icon=android.graphics.Bitmap.createBitmap(size,size,android.graphics.Bitmap.Config.ARGB_8888)
            val canvas=android.graphics.Canvas(icon)
            val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            val c=size/2f
            paint.color=android.graphics.Color.WHITE
            canvas.drawCircle(c,c,c,paint)
            paint.color=if(color==blue) 0xff285dcc.toInt() else 0xff007b50.toInt()
            canvas.drawCircle(c,c,c-2*density,paint)
            paint.color=android.graphics.Color.WHITE
            paint.textAlign=android.graphics.Paint.Align.CENTER
            paint.textSize=16*density
            paint.isFakeBoldText=true
            canvas.drawText(letter,c,c-(paint.ascent()+paint.descent())/2,paint)
            map.addMarker(MarkerOptions().position(p).anchor(.5f,.5f).icon(BitmapDescriptorFactory.fromBitmap(icon)))
        }
        here?.let { map.addCircle(CircleOptions().center(it).radius(9.0).strokeWidth(3*density).strokeColor(-1).fillColor(0xff1466ea.toInt())) }
        pin(a,"A",blue);pin(b,"B",green)
        val stops=listOfNotNull(a,b).distinct()
        // A remote fix must not shrink the pickup and destination into a single pin.
        val points=if(stops.size==2) stops else stops.ifEmpty { listOfNotNull(here) }
        val camera=when(points.size) {
            0 -> CameraUpdateFactory.newLatLngZoom(LatLng(-2.19,-79.89),11f)
            1 -> CameraUpdateFactory.newLatLngZoom(points.first(),16f)
            else -> CameraUpdateFactory.newLatLngBounds(LatLngBounds.builder().apply {points.forEach {include(it)}}.build(),
                w.intValue,(height.value*density).toInt(),(31*density).toInt())
        }
        map.moveCamera(camera)
    }
    Box(Modifier.fillMaxWidth().height(height)) {
        AndroidView(factory={view},modifier=Modifier.fillMaxSize().onSizeChanged { w.intValue=it.width })
        if(a==null||b==null) Surface(Modifier.align(Alignment.TopEnd).padding(6.dp),color=Color.White,shape=RoundedCornerShape(12.dp)) {
            Text(when {a!=null->"Solo origen";b!=null->"Solo destino";here!=null->"Tu ubicación";else->"Vista general · Sin puntos GPS"},
                Modifier.padding(7.dp),style=MaterialTheme.typography.labelSmall,color=ink)
        }
    }
}

@Composable
internal fun OfferPanel(ride:AssignedRide,fix:Location?,seconds:Int,eta:Int?,valid:Boolean,
    choose:(Int)->Unit,accept:()->Unit,reject:()->Unit) {
    Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false,usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight(.96f).padding(horizontal=6.dp),shape=RoundedCornerShape(24.dp),color=Color.White,contentColor=ink) {
            BoxWithConstraints {
                val h=(maxHeight*.36f).coerceIn(116.dp,315.dp)
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("Nueva carrera",Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold)
                        Text("Responde en $seconds s",color=if(seconds<=10) Color(0xffa12120) else ink,fontWeight=FontWeight.Bold,fontSize=14.sp)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        OfferMap(ride,fix,h)
                        Column(Modifier.padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                            Text(ride.number+" · "+ecuadorRideDate(ride.requestedTime),style=MaterialTheme.typography.labelMedium)
                            OfferStop("A",blue,"Origen",ride.origin,ride.originReference,pickupDistanceLabel(ride,fix),ride.originHasGps)
                            OfferStop("B",green,"Destino",ride.destination,ride.destinationReference,null,ride.destinationHasGps)
                            Text("Tu tarifa: "+ride.driverFare,fontSize=21.sp,fontWeight=FontWeight.Bold)
                        }
                    }
                    LinearProgressIndicator(progress={seconds.coerceIn(0,60)/60f},modifier=Modifier.fillMaxWidth().height(5.dp),color=if(seconds<=10) Color.Red else green,trackColor=Color(0xffe5edf1))
                    Column(Modifier.padding(horizontal=14.dp,vertical=8.dp)) {
                        ArrivalTimeChoices(eta,valid,choose)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled=valid,onClick=reject,modifier=Modifier.heightIn(min=50.dp),contentPadding=PaddingValues(12.dp)) {Text(if(ride.broadcast) "Omitir" else "Rechazar")}
                            Button(enabled=valid && eta!=null,onClick=accept,modifier=Modifier.weight(1f).heightIn(min=50.dp),
                                colors=ButtonDefaults.buttonColors(containerColor=gold,contentColor=ink,disabledContainerColor=Color(0xFFFFEDB1),disabledContentColor=Color(0xFF685628))) {
                                Text(if(ride.driverFare.startsWith("$")) "Aceptar por "+ride.driverFare else "Aceptar carrera", fontWeight=FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfferStop(letter:String,tint:Color,title:String,address:String,ref:String?,distance:String?,gps:Boolean) {
    Row(verticalAlignment=Alignment.Top) {
        Box(Modifier.size(26.dp).background(tint,CircleShape),contentAlignment=Alignment.Center){Text(letter,color=Color.White,fontWeight=FontWeight.Bold)}
        Column(Modifier.weight(1f).padding(start=10.dp)) {
            Text(if(distance==null) title else "$title · $distance",color=tint,style=MaterialTheme.typography.labelMedium)
            val place=address.trim().takeUnless { it.startsWith("http",true) || it.isBlank() }
            Text(place?:if(gps||address.startsWith("http",true)) "Ubicación GPS" else "Por confirmar",fontWeight=FontWeight.SemiBold)
            if(!ref.isNullOrBlank()) Text("Referencia: $ref",style=MaterialTheme.typography.bodySmall)
        }
    }
}
