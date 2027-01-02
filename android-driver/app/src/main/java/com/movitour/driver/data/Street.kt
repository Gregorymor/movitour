package com.movitour.driver.data

import android.content.Context
import androidx.compose.runtime.*
import com.movitour.driver.DispatchLocationService
import com.movitour.driver.meter.TripMeter
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

internal fun streetFare(tariff: JsonObject, mm: Long, minutes: Long, final: Boolean): BigDecimal {
    fun rate(key: String) = tariff.getValue(key).jsonPrimitive.content.toBigDecimal()
    val km = BigDecimal.valueOf(mm, 6)
    val distance = rate("base") + km * rate("precioKm")
    val waiting = rate("precioEspera") * BigDecimal.valueOf(minutes) + rate("recargo")
    val usesVip = tariff["formula"]?.jsonPrimitive?.contentOrNull == "vip_efectivo_v2"
    val total = if (usesVip) {
        val subtotal = distance + waiting
        if (final) subtotal.max(rate("minima")) else subtotal
    } else distance.max(rate("minima")) + waiting // Preserve the tariff of an existing legacy trial.
    return total.setScale(2, RoundingMode.HALF_UP)
}
private fun streetDistanceLabel(mm: Long, minutes: Long, partial: Boolean) =
    String.format(Locale.US, "%.3f km · Espera %d min", BigDecimal.valueOf(mm, 6), minutes) +
        (if (partial) " · Parcial" else "")

internal class Street(private val client: SupabaseClient, private val prefs: android.content.SharedPreferences) {
    var id by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf("")
    var completedReceipt by mutableStateOf<StreetReceipt?>(null)
        private set
    fun dismissReceipt() { completedReceipt=null }
    suspend fun latestReceipt(): StreetReceipt? {
        val result=withTimeout(12000L) { client.postgrest.rpc("viper_calle_v1",buildJsonObject { put("accion","recibo_vip_v2") }).decodeAs<JsonObject>() }
        check(result["ok"]?.jsonPrimitive?.booleanOrNull==true)
        return StreetReceipt.read(result["recibo"])
    }
    private var tariff = JsonObject(emptyMap())
    private var previous = longArrayOf(0,0,0)
    private var lastSave = 0L
    val active get() = id.isNotEmpty()
    val vipProfile get() = tariff["formula"]?.jsonPrimitive?.contentOrNull == "vip_efectivo_v2"
    private fun sample(): LongArray {
        val live = TripMeter.snapshot(id) ?: longArrayOf(0,0,1)
        return longArrayOf(previous[0]+live[0],previous[1]+live[1],maxOf(previous[2],live[2]))
    }
    private fun begin(context: Context, recovered: Boolean) {
        if(!active || !DispatchLocationService.active || TripMeter.snapshot(id)!=null) return
        previous = prefs.getString("calle:"+id,null)?.split(",")?.mapNotNull { it.toLongOrNull() }
            ?.takeIf { it.size==3 }?.toLongArray() ?: longArrayOf(0,0,0)
        if(recovered) previous[2]=1
        TripMeter.begin(context,id,recovered)
    }
    fun tick(context: Context) {
        if(!active) return
        begin(context,true)
        val now=android.os.SystemClock.elapsedRealtime()
        if(now-lastSave>=5000 && TripMeter.snapshot(id)!=null){
            prefs.edit().putString("calle:"+id,sample().joinToString(",")).apply()
            lastSave=now
        }
    }
    fun display(final: Boolean = false): Pair<String,String> {
        val s=sample()
        return "$"+streetFare(tariff,s[0],s[1],final).toPlainString() to streetDistanceLabel(s[0],s[1],s[2]!=0L)
    }
    suspend fun request(context:Context, action:String):Boolean {
        if(busy) return false
        if(action=="inicio" && !DispatchLocationService.active){
            notice="Activa el GPS preciso de Despacho para iniciar Calle."
            return false
        }
        busy=true
        try {
            val closing=action=="fin"
            if(closing) TripMeter.flush(id)
            val s=if(closing) sample() else longArrayOf(0,0,0)
            val response=withTimeoutOrNull(12000L) {
                client.postgrest.rpc("viper_calle_v1",buildJsonObject {
                    put("accion",action+"_vip_v2")
                    if(closing){
                        put("viaje",id);put("mm",s[0]);put("minutos",s[1]);put("parcial",s[2]!=0L)
                    }
                }).decodeAs<JsonObject>()
            } ?: error("timeout")
            if(response["ok"]?.jsonPrimitive?.booleanOrNull!=true){
                notice=response["aviso"]?.jsonPrimitive?.content ?: "Despacho no confirmó la operación."
                return false
            }
            val next=response["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if(id!=next && active){
                TripMeter.cancel(id)
                prefs.edit().remove("calle:"+id).apply()
            }
            if(next.isNotEmpty()){
                completedReceipt=null
                val incoming=response.getValue("tarifa").jsonObject
                if(response["nuevo"]?.jsonPrimitive?.booleanOrNull==true && incoming["formula"]?.jsonPrimitive?.contentOrNull!="vip_efectivo_v2") error("unexpected tariff")
                tariff=incoming
                id=next
                begin(context,response["nuevo"]?.jsonPrimitive?.booleanOrNull!=true)
                notice=""
            } else {
                id=""
                notice=""
                if(closing) {
                    completedReceipt=runCatching { StreetReceipt.read(response["recibo"]) }.getOrNull()
                    if(completedReceipt==null) {
                        // Older server or receipt temporarily unavailable: do not present an estimate as a receipt.
                        android.widget.Toast.makeText(context,"Carrera Calle finalizada. Consulta el recibo desde Menú.",android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }
            return true
        } catch(e:CancellationException){ throw e }
          catch(_:Exception){
            notice="Sin confirmación de Despacho. Verifica tu conexión y vuelve a intentar."
            return false
        } finally { busy=false }
    }
}
