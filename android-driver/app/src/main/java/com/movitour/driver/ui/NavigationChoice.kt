package com.movitour.driver.ui

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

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

