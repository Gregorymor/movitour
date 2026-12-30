package com.movitour.driver.data

import kotlinx.serialization.Serializable
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** Read-only data from the exact server-confirmed Central closure. Never includes driver tariff. */
@Serializable
data class CentralReceipt(
    val id:String, val numero:String?=null, val fecha:String?=null, val fin:String,
    val pasajero:String?=null, val origen:String?=null, val destino:String?=null,
    val unidad:String?=null, val prueba:Boolean=false, val pago:String, val importe:Double?=null
) {
    val reference:String get()=numero?.trim()?.takeIf { it.isNotBlank() } ?: id.take(8).uppercase(Locale.ROOT)
    val dateLabel:String get()=OffsetDateTime.parse(fin).atZoneSameInstant(ZoneId.of("America/Guayaquil"))
        .format(DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm", Locale("es","EC")))
    val amountLabel:String? get()=importe?.takeIf { it.isFinite() && it>0 && it<=100000 && pago in setOf("efectivo_confirmado","transferencia") }
        ?.let { "$"+BigDecimal.valueOf(it).setScale(2,RoundingMode.HALF_UP).toPlainString() }
    val paymentLabel:String get()=when(pago) {
        "efectivo_confirmado" -> if(prueba) "Efectivo · prueba" else if(amountLabel!=null) "Efectivo recibido" else "Efectivo · sin importe confirmado"
        "transferencia" -> "Transferencia · pago no verificado"
        "corporativo" -> "Voucher corporativo · sin cobro al pasajero"
        else -> "Sin cobro confirmado"
    }
    val amountTitle:String get()=if(prueba) "IMPORTE DE PRUEBA" else if(pago=="efectivo_confirmado" && amountLabel!=null) "PAGO REGISTRADO" else "TARIFA DEL CLIENTE"
    fun validatedFor(rideId:String):CentralReceipt {
        require(id==rideId && runCatching { java.util.UUID.fromString(id).toString()==id }.getOrDefault(false))
        OffsetDateTime.parse(fin)
        require(pago in setOf("efectivo_confirmado","transferencia","corporativo","sin_cobro_confirmado"))
        require(importe==null || amountLabel!=null)
        return this
    }
}
