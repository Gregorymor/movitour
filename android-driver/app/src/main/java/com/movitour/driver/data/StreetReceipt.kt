package com.movitour.driver.data

import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Immutable receipt from the completed Calle record, never a live GPS estimate. */
internal data class StreetReceipt(
    val id: String, val unit: String, val endedAt: String, val amount: String,
    val distance: String, val minutes: Long, val partial: Boolean
) {
    val dateLabel: String get() = OffsetDateTime.parse(endedAt).atZoneSameInstant(ZoneId.of("America/Guayaquil"))
        .format(DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm:ss", Locale("es", "EC")))
    val reference: String get() = id.take(8).uppercase(Locale.ROOT)
    fun shareText() = listOf(
        "MOVITOUR · VIPER", "RECIBO · CARRERA CALLE", "PRUEBA · NO COBRAR · SIN VALOR FISCAL",
        "N.º $reference", "Fecha: $dateLabel", "Unidad: $unit",
        "Distancia: $distance km", "Espera: $minutes min",
        "Importe de prueba: $"+amount, "Forma de pago prevista: Efectivo",
        if (partial) "Medición parcial" else "Medición registrada"
    ).joinToString("\n")

    companion object {
        fun read(value: JsonElement?): StreetReceipt? {
            if (value == null || value == JsonNull) return null
            val row = value.jsonObject
            val id = UUID.fromString(row.getValue("id").jsonPrimitive.content).toString()
            val unit = row.getValue("unidad").jsonPrimitive.content.take(24)
            val date = row.getValue("fin").jsonPrimitive.content
            OffsetDateTime.parse(date)
            val money = row.getValue("importe_prueba").jsonPrimitive.content.toBigDecimal().setScale(2, RoundingMode.HALF_UP)
            val mm = row.getValue("distancia_mm").jsonPrimitive.long
            val minutes = row.getValue("espera_min").jsonPrimitive.long
            require(money.signum() >= 0 && mm >= 0 && minutes >= 0)
            return StreetReceipt(id,unit,date,money.toPlainString(),BigDecimal.valueOf(mm,6).setScale(3,RoundingMode.HALF_UP).toPlainString(),
                minutes,row.getValue("parcial").jsonPrimitive.boolean)
        }
    }
}
