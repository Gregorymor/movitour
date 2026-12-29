package com.movitour.driver.ui

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.SystemClock
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.RoutePoint
import com.movitour.driver.data.DispatchRideRepository
import com.movitour.driver.data.PlaceOption
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.*
import kotlin.coroutines.resume

internal data class ManualCandidate(val label:String,val point:RoutePoint,val reference:String="",val fromCurrent:Boolean=false)
internal fun currentManualCandidate(fix:Location?,now:Long=SystemClock.elapsedRealtimeNanos()):ManualCandidate? {
    if(fix==null||!fix.hasAccuracy()||!fix.accuracy.isFinite()||fix.accuracy<=0||fix.accuracy>25||now-fix.elapsedRealtimeNanos !in 0L..20_000_000_000L) return null
    val p=RoutePoint(fix.latitude,fix.longitude)
    return if(isEcuadorPoint(p)) ManualCandidate("Mi ubicación actual · ±${kotlin.math.ceil(fix.accuracy).toInt()} m",p,fromCurrent=true) else null
}
internal fun isEcuadorPoint(point:RoutePoint)=point.latitude.isFinite()&&point.longitude.isFinite()&&point.latitude in -5.1..2.0&&point.longitude in -92.2..-74.5
private fun validNativeCandidate(address:Address):ManualCandidate? {
    if(!address.hasLatitude()||!address.hasLongitude()||address.countryCode?.uppercase()?.let{it!="EC"}==true) return null
    val point=RoutePoint(address.latitude,address.longitude)
    if(!isEcuadorPoint(point)) return null
    val label=(0..address.maxAddressLineIndex).mapNotNull{address.getAddressLine(it)?.takeIf{line->line.isNotBlank()}}.joinToString(", ").ifBlank{address.featureName.orEmpty()}
    return label.takeIf{it.isNotBlank()}?.let{ManualCandidate(it,point)}
}
private suspend fun nativeAddressSearch(context:Context,query:String):List<ManualCandidate> {
    check(Geocoder.isPresent())
    val g=Geocoder(context,java.util.Locale("es","EC"))
    val rows=withTimeoutOrNull(10_000L) {
        if(Build.VERSION.SDK_INT>=33) suspendCancellableCoroutine<List<Address>> { cont ->
            g.getFromLocationName(query,5,-5.1,-92.2,2.0,-74.5,object:Geocoder.GeocodeListener {
                override fun onGeocode(addresses:MutableList<Address>) { if(cont.isActive) cont.resume(addresses) }
                override fun onError(errorMessage:String?) { if(cont.isActive) cont.resume(emptyList()) }
            })
        } else withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            g.getFromLocationName(query,5,-5.1,-92.2,2.0,-74.5).orEmpty()
        }
    }.orEmpty()
    return rows.mapNotNull(::validNativeCandidate).distinctBy{it.point}.take(5)
}

@Composable
internal fun InternalRouteSearch(stage:String,initial:String,search:(suspend(String)->List<ManualCandidate>)?=null,
    repository:DispatchRideRepository?,rideId:String,
    currentFix:Location?=null,onChoosePin:(()->Unit)?=null,
    onConfirm:(ManualCandidate)->Unit,onDismiss:()->Unit) {
    val context=LocalContext.current
    val clipboard=LocalClipboardManager.current
    val scope=rememberCoroutineScope()
    var query by remember(initial){mutableStateOf(initial.takeUnless{it.trim().lowercase(java.util.Locale.ROOT) in setOf("sin dirección","sin origen","sin destino","no disponible","por confirmar","se muestra al aceptar")}.orEmpty().take(2000))}
    var results by remember {mutableStateOf(emptyList<ManualCandidate>())}
    var selected by remember {mutableStateOf<ManualCandidate?>(null)}
    var candidateName by remember {mutableStateOf("")}
    var candidateReference by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf<String?>(null)}
    val parsed=remember(query){parseNavigationInput(query)}
    var options by remember {mutableStateOf(emptyList<PlaceOption>())}
    var token by remember {mutableStateOf(java.util.UUID.randomUUID().toString())}
    var revision by remember {mutableIntStateOf(0)}
    var waiting by remember {mutableStateOf(false)}
    var onlineHint by remember {mutableStateOf("")}
    fun clearOptions() {
        revision++;options=emptyList();waiting=false;onlineHint=""
    }
    fun change(value:String) {clearOptions();query=value.take(2000);results=emptyList();selected=null;message=null}
    LaunchedEffect(query,revision) {
        val q=parsed.target?.address ?: return@LaunchedEffect
        if(repository==null || search!=null || q.length !in 3..150 || selected!=null || results.isNotEmpty() || busy) return@LaunchedEffect
        val stamp=revision
        delay(450)
        if(stamp!=revision)return@LaunchedEffect
        waiting=true
        try{
            val rows=repository.suggestPlaces(rideId,token,q,currentManualCandidate(currentFix)?.point)
            ensureActive()
            if(stamp==revision){
                options=rows.filterNot { differentKilometre(q,it.title) }
                if(options.isEmpty()) onlineHint="Sin coincidencias. Agrega el sector o la ciudad."
            }
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(stamp==revision)onlineHint="Sin sugerencias en línea. Prueba Buscar ubicación o marca el punto en el mapa."}
        finally{if(stamp==revision)waiting=false}
    }
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text("Buscar ${if(stage=="Recogida")"recogida" else "destino"}")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Busca una calle, negocio o sector. El punto solo se usará para navegar.")
            OutlinedTextField(query,{change(it)},modifier=Modifier.fillMaxWidth(),label={Text("Dirección, coordenadas o enlace")},enabled=!busy,maxLines=3)
            if(waiting) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(onlineHint.isNotEmpty()) Text(onlineHint,style=MaterialTheme.typography.bodySmall)
            if(options.isNotEmpty() && repository!=null){
                Text("Google Maps",fontWeight=FontWeight.Bold)
                options.forEach { item ->
                    Surface(enabled=!busy,onClick={
                        val session=token
                        busy=true;message=null
                        scope.launch {
                            try {
                                val point=repository.resolvePlace(rideId,session,item.id)
                                check(isEcuadorPoint(point))
                                val choice=ManualCandidate(item.title,point)
                                clearOptions()
                                candidateName=item.title.take(120);candidateReference=""
                                results=listOf(choice);selected=choice
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){message="No se pudo ubicar ese lugar. Intenta de nuevo o selecciona el punto en el mapa."}
                            finally {busy=false;token=java.util.UUID.randomUUID().toString()}
                        }
                    },modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.medium,
                       color=Color(0xFFE9F2FC),contentColor=Color(0xFF112A49)){
                        Text(item.title,Modifier.padding(12.dp))
                    }
                }
            }
            if(results.size==1 && selected!=null && search==null && !selected!!.fromCurrent){
                Text(selected!!.label,fontWeight=FontWeight.Bold)
                Text("%.6f, %.6f".format(java.util.Locale.US,selected!!.point.latitude,selected!!.point.longitude),style=MaterialTheme.typography.bodySmall)
            }
            TextButton(enabled=!busy,onClick={clipboard.getText()?.text?.let(::change)}){Text("Pegar ubicación")}
            OutlinedButton(enabled=!busy,onClick={
                clearOptions()
                val point=currentManualCandidate(currentFix)
                results=listOfNotNull(point);selected=point;candidateName=initial.take(120);candidateReference=""
                message=if(point==null)"Espera una ubicación GPS reciente y precisa (máximo 25 m)." else null
            },modifier=Modifier.fillMaxWidth()){Text("Usar mi ubicación actual")}
            if(onChoosePin!=null) OutlinedButton(enabled=!busy,onClick=onChoosePin,modifier=Modifier.fillMaxWidth()){Text("Seleccionar punto en el mapa")}
            if(parsed.issue!=null&&query.isNotBlank()) Text(parsed.issue,color=MaterialTheme.colorScheme.error)
            Button(enabled=parsed.target!=null&&!busy,onClick={
                val target=parsed.target?:return@Button
                clearOptions();selected=null;results=emptyList();message=null
                if(target.point) {
                    val point=RoutePoint(target.latitude!!,target.longitude!!)
                    if(isEcuadorPoint(point)) results=listOf(ManualCandidate("Ubicación recibida · "+target.query(),point))
                    else message="La ubicación está fuera del área admitida."
                } else {
                    val q=target.address.orEmpty();busy=true
                    scope.launch {
                        try {
                            results=(search?.invoke(q)?:nativeAddressSearch(context,q)).filter{isEcuadorPoint(it.point) && !differentKilometre(q,it.label)}.take(5)
                            if(results.isEmpty()) message="Sin resultados. Escribe otra dirección o pega las coordenadas del marcador."
                        } catch(e:CancellationException){throw e}
                        catch(_:Exception){message="Buscador no disponible. Pega las coordenadas del marcador."}
                        finally{busy=false}
                    }
                }
            }){Text(if(busy)"Buscando…" else "Buscar ubicación")}
            if(results.size>1 || search!=null || selected==null || selected?.fromCurrent==true) Column(Modifier.selectableGroup()) {
                results.forEach { item ->
                    Row(Modifier.fillMaxWidth().selectable(selected==item,onClick={selected=item;candidateName=if(item.fromCurrent)initial.take(120) else item.label.take(120);candidateReference=""}),verticalAlignment=Alignment.CenterVertically) {
                        RadioButton(selected==item,onClick=null)
                        Column {Text(item.label);if(!item.label.startsWith("Ubicación recibida")) Text("${item.point.latitude}, ${item.point.longitude}",style=MaterialTheme.typography.bodySmall)}
                    }
                }
            }
            if(selected?.fromCurrent==true) {
                OutlinedTextField(candidateName,{candidateName=it.take(120)},label={Text("Nombre del lugar")},singleLine=true,modifier=Modifier.fillMaxWidth())
                OutlinedTextField(candidateReference,{candidateReference=it.take(180)},label={Text("Referencia (opcional)")},singleLine=true,modifier=Modifier.fillMaxWidth())
            }
            message?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        }},
        confirmButton={Button(enabled=selected!=null&&!busy,onClick={selected?.let{onConfirm(it.copy(label=candidateName.trim().ifBlank{it.label},reference=candidateReference.trim()))}}){Text("Confirmar punto")}},
        dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text("Cancelar")}})
}
