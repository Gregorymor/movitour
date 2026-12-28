package com.movitour.driver.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class NavigationProvider { GOOGLE, WAZE }
data class NavigationDestination(val latitude:Double?=null,val longitude:Double?=null,val address:String?=null) {
    val point:Boolean get()=latitude!=null && longitude!=null
    fun query():String=if(point) "${latitude},${longitude}" else address.orEmpty()
}
internal data class NavigationInput(val target:NavigationDestination?=null,val issue:String?=null)
private val exactCoordinates=Regex("""^\s*([+-]?\d{1,3}(?:\.\d+)?)\s*,\s*([+-]?\d{1,3}(?:\.\d+)?)\s*$""")
private val shortLinkMessage="Enlace reducido o sin punto exacto. Ábrelo en WhatsApp/Maps y copia la dirección o las coordenadas del marcador."
private fun navigationPoint(text:String):NavigationDestination? {
    val m=exactCoordinates.matchEntire(text)?:return null
    val a=m.groupValues[1].toDoubleOrNull()?:return null
    val b=m.groupValues[2].toDoubleOrNull()?:return null
    return if(a.isFinite()&&b.isFinite()&&a in -90.0..90.0&&b in -180.0..180.0&&(a!=0.0||b!=0.0)) NavigationDestination(a,b) else null
}
private fun plainNavigation(text:String):NavigationInput {
    navigationPoint(text)?.let { return NavigationInput(it) }
    if(text.split(',').size==2 && text.split(',').any { it.trim().lowercase(Locale.ROOT) in setOf("nan","infinity","+infinity","-infinity") }) return NavigationInput(issue="Coordenadas no válidas.")
    if(exactCoordinates.matches(text)||text.matches(Regex("""^[+\-\d.,\s]+$"""))) return NavigationInput(issue="Coordenadas no válidas.")
    if(text.length !in 3..250 || Regex("""(?i)(://|www\.|javascript:|intent:|file:|data:|content:)""").containsMatchIn(text) ||
        text.any { it.isISOControl() }) return NavigationInput(issue="Escribe o pega una dirección válida.")
    return NavigationInput(NavigationDestination(address=text))
}
private fun decodeUrl(value:String)=URLDecoder.decode(value,StandardCharsets.UTF_8.name())
internal fun parseNavigationInput(raw:String):NavigationInput {
    val text=raw.trim().replace(Regex("[\\r\\n\\t]+")," ").trim()
    if(text.isBlank()) return NavigationInput(issue="Pega o escribe una dirección, ubicación o coordenadas.")
    if(text.length>2000 || text.any { it.isISOControl() }) return NavigationInput(issue="Ubicación no válida.")
    val uri=runCatching { URI(text) }.getOrNull()
    val scheme=uri?.scheme?.lowercase(Locale.ROOT)
    if(scheme==null) {
        if(text.contains("://")) return NavigationInput(issue="Enlace no válido.")
        return plainNavigation(text)
    }
    val parsedUri=uri ?: return NavigationInput(issue="Enlace no válido.")
    if(scheme=="geo") {
        val rawPart=parsedUri.rawSchemeSpecificPart.orEmpty()
        val point=navigationPoint(rawPart.substringBefore('?'))
        if(point!=null && !rawPart.contains('?')) return NavigationInput(point)
        // geo:0,0?q= is a search, not a confirmed location. Sanitize the query.
        val q=rawPart.substringAfter('?',"").split('&').singleOrNull()?.takeIf{it.startsWith("q=")}?.substringAfter("q=")
        return if(q!=null) runCatching { plainNavigation(decodeUrl(q)) }.getOrDefault(NavigationInput(issue="Enlace no válido.")) else NavigationInput(issue=shortLinkMessage)
    }
    if(scheme!="https"||parsedUri.host==null||parsedUri.userInfo!=null||parsedUri.port !in setOf(-1,443)||parsedUri.fragment!=null)
        return NavigationInput(issue="Solo enlaces HTTPS de Maps/Waze, coordenadas o texto.")
    val host=parsedUri.host.lowercase(Locale.ROOT)
    val path=parsedUri.path.orEmpty()
    if(host=="maps.app.goo.gl" || host=="goo.gl"&&path.startsWith("/maps") || host=="maps.apple.com"&&path.startsWith("/p/"))
        return NavigationInput(issue=shortLinkMessage)
    val accepted=when(host) {
        "maps.google.com" -> path.isEmpty() || path=="/" || path.startsWith("/maps")
        "google.com","www.google.com" -> path=="/maps"||path.startsWith("/maps/")
        "maps.apple.com" -> path.isEmpty()||path=="/"
        "waze.com","www.waze.com" -> path=="/ul"||path.startsWith("/ul/")||path.startsWith("/live-map")
        else -> false
    }
    if(!accepted) return NavigationInput(issue="Este enlace no pertenece a una ubicación de Maps/Waze.")
    val query=runCatching { parsedUri.rawQuery.orEmpty().split('&').filter { it.isNotBlank() }.map {
        decodeUrl(it.substringBefore('=')) to decodeUrl(it.substringAfter('=',""))
    } }.getOrNull() ?: return NavigationInput(issue="Enlace no válido.")
    val candidates=query.filter{ it.first in setOf("q","query","destination","ll") }
    // Multiple destination parameters are ambiguous; @lat/lon is only the map camera.
    if(candidates.size!=1 || candidates.single().second.isBlank()) return NavigationInput(issue=shortLinkMessage)
    val (name,value)=candidates.single()
    val parsed=plainNavigation(value.trim())
    return if(name=="ll" && parsed.target?.point!=true) NavigationInput(issue="Coordenadas no válidas.") else parsed
}

internal fun providerUri(provider:NavigationProvider,target:NavigationDestination):Uri {
    val q=Uri.encode(target.query())
    return when(provider) {
        NavigationProvider.GOOGLE -> Uri.parse(if(target.point) "google.navigation:q="+q else "geo:0,0?q="+q)
        NavigationProvider.WAZE -> Uri.parse(if(target.point) "waze://?ll="+q+"&navigate=yes" else "waze://?q="+q)
    }
}
private fun openNavigation(context:Context,provider:NavigationProvider,target:NavigationDestination):Boolean {
    val app=if(provider==NavigationProvider.GOOGLE) "com.google.android.apps.maps" else "com.waze"
    val opened=runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,providerUri(provider,target)).setPackage(app)) }.isSuccess
    if(opened||provider==NavigationProvider.WAZE) return opened
    // Explicit provider choice only; sanitized destination, never original untrusted URL.
    val q=Uri.encode(target.query())
    val web=if(target.point) "https://www.google.com/maps/dir/?api=1&destination="+q+"&travelmode=driving"
        else "https://www.google.com/maps/search/?api=1&query="+q
    return runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(web))) }.isSuccess
}

@Composable
internal fun NavigationChoiceDialog(stage:String, officialGps:String?, officialAddress:String, sharedText:String?=null,
    launch:((NavigationProvider,NavigationDestination)->Boolean)?=null, onDismiss:()->Unit) {
    val context=LocalContext.current
    val clipboard=LocalClipboardManager.current
    val officialPoint=remember(officialGps,officialAddress) {
        listOfNotNull(officialGps,officialAddress).firstNotNullOfOrNull { parseNavigationInput(it).target?.takeIf { target -> target.point } }
    }
    val initial=sharedText ?: officialPoint?.query() ?: officialAddress.takeUnless{it.trim().lowercase(Locale.ROOT) in setOf("sin dirección","sin origen","sin destino","no disponible","por confirmar","se muestra al aceptar")}.orEmpty()
    var text by remember(sharedText,stage) { mutableStateOf(initial.take(2000)) }
    var error by remember { mutableStateOf<String?>(null) }
    val parsed=remember(text){parseNavigationInput(text)}
    fun launchWith(provider:NavigationProvider) {
        val target=parsed.target?:return
        if(launch?.invoke(provider,target)?:openNavigation(context,provider,target)) onDismiss()
        else error=if(provider==NavigationProvider.WAZE) "Waze no está disponible. Elige Google Maps." else "No se pudo abrir Google Maps."
    }
    AlertDialog(onDismissRequest=onDismiss,title={Text("Navegar · "+stage)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Elige el navegador. Si el cliente te compartió otra ubicación, pégala y confirma el punto. No modifica la carrera ni la tarifa.")
            if(officialAddress.isNotBlank()&&officialAddress.length<=250) Text("Dirección asignada: "+officialAddress)
            OutlinedTextField(text,{text=it.take(2000);error=null},modifier=Modifier.fillMaxWidth(),label={Text("Dirección, coordenadas o enlace")},maxLines=3)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={clipboard.getText()?.text?.let{text=it.take(2000);error=null}}){Text("Pegar ubicación")}
                TextButton(onClick={text=officialPoint?.query()?:officialAddress;error=null}){Text("Usar asignada")}
            }
            if(parsed.target?.point==true) Text("Punto a navegar: "+parsed.target.query())
            else if(parsed.target!=null) Text("Verifica el resultado del buscador antes de iniciar.")
            parsed.issue?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        }
    },confirmButton={
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedButton(modifier=Modifier.weight(1f),enabled=parsed.target!=null,onClick={launchWith(NavigationProvider.WAZE)}){Text("Waze")}
                Button(modifier=Modifier.weight(1f),enabled=parsed.target!=null,onClick={launchWith(NavigationProvider.GOOGLE)}){Text("Google Maps")}
            }
            TextButton(onClick=onDismiss,modifier=Modifier.fillMaxWidth()){Text("Cerrar")}
        }
    })
}
