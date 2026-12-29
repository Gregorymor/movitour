package com.movitour.driver.ui

private val marker=Regex("""(?i)\b(?:kms?|kil[oó]metros?)\.?\s*(\d+(?:[.,]\d+)?)\b""")
internal fun differentKilometre(query:String,address:String):Boolean {
    fun number(text:String)=marker.find(text)?.groupValues?.get(1)?.replace(',','.')?.toDoubleOrNull()
    val wanted=number(query) ?: return false
    val found=number(address) ?: return false
    return wanted!=found
}
