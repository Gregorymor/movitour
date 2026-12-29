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

internal class Street(private val client: SupabaseClient, private val prefs: android.content.SharedPreferences) {
    var id by mutableStateOf("")
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf("")
    private var tariff = JsonObject(emptyMap())
    private var previous = longArrayOf(0,0,0)
    private var lastSave = 0L
    val active get() = id.isNotEmpty()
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
    fun display(): Pair<String,String> {
        val s=sample()
        fun rate(key:String)=tariff.getValue(key).jsonPrimitive.content.toBigDecimal()
        val km=BigDecimal.valueOf(s[0],6)
        val total=(rate("base")+km*rate("precioKm")).max(rate("minima"))+
            rate("precioEspera")*BigDecimal.valueOf(s[1])+rate("recargo")
        val label=String.format(Locale.US,"%.3f km · Espera %d min",km,s[1])+
            (if(s[2]!=0L) " · Parcial" else "")
        return "$"+total.setScale(2,RoundingMode.HALF_UP).toPlainString() to label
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
            val summary=if(closing) display() else null
            val s=if(closing) sample() else longArrayOf(0,0,0)
            val response=withTimeoutOrNull(12000L) {
                client.postgrest.rpc("viper_calle_v1",buildJsonObject {
                    put("accion",action)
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
                tariff=response.getValue("tarifa").jsonObject
                id=next
                begin(context,response["nuevo"]?.jsonPrimitive?.booleanOrNull!=true)
                notice=""
            } else {
                id=""
                if(summary!=null) notice="Calle finalizada · "+summary.first+" de prueba · "+summary.second+" · Despacho avisado"
            }
            return true
        } catch(e:CancellationException){ throw e }
          catch(_:Exception){
            notice="Sin confirmación de Despacho. Verifica tu conexión y vuelve a intentar."
            return false
        } finally { busy=false }
    }
}
