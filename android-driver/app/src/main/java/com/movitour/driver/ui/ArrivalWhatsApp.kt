package com.movitour.driver.ui

import android.net.Uri

/** Only changes the local draft, never identity or destination. */
internal fun arrivalWhatsAppMessage(name:String?):String {
    val first=name?.let { java.text.Normalizer.normalize(it,java.text.Normalizer.Form.NFC) }?.trim()?.takeWhile { !it.isWhitespace() }
        ?.filter { it.isLetter() || it=='-' || it=='\'' || it=='’' }?.trim('-','\'','’')?.take(60)?.takeIf { it.any(Char::isLetter) }
    val greeting=if(first==null) "Hola." else "Hola, $first."
    return "$greeting 🚕\n\n*¡Tu taxi Movitour ha llegado!*\nRecuerda que tienes *10 minutos para abordar la unidad.*\n\nMovitour agradece tu preferencia."
}
internal fun arrivalWhatsAppUri(number:String,message:String):Uri {
    require(number.matches(Regex("[1-9][0-9]{7,14}")))
    return Uri.Builder().scheme("https").authority("wa.me").appendPath(number).appendQueryParameter("text",message).build()
}
