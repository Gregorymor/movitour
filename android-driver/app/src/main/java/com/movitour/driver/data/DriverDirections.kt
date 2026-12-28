package com.movitour.driver.data

import com.movitour.driver.AUTH_HOST
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class Turn(val end: RoutePoint, val instruction: String)
internal data class Directions(val road: RoadRoute, val steps: List<Turn>, val byAddress: Boolean, val manual: Boolean = false)
internal class RouteFailure(val status: Int) : Exception()

/** Transport's capability probe has no Maps request; legacy server refuses unknown payload before routing. */
internal suspend fun calculateAuthorizedDirections(ride:String,pickup:Boolean,source:RoutePoint,manualDestination:RoutePoint?,
    request:suspend (JSONObject)->Pair<Int,JSONObject?>):Directions {
    if(manualDestination!=null) {
        require(manualDestination.latitude.isFinite()&&manualDestination.longitude.isFinite()&&manualDestination.latitude in -5.1..2.0&&manualDestination.longitude in -92.2..-74.5)
        val (status,cap)=request(JSONObject().put("capability","manual_route_v1"))
        if(status!=200 || cap?.optBoolean("manualRoute",false)!=true) throw RouteFailure(412)
    }
    val payload=JSONObject().put("id",ride).put("stop",if(pickup)"pickup" else "dropoff")
        .put("latitude",source.latitude).put("longitude",source.longitude)
    manualDestination?.let { payload.put("manualDestination",JSONObject().put("latitude",it.latitude).put("longitude",it.longitude)) }
    val (status,result)=request(payload)
    if(status!=200 || result==null) throw RouteFailure(status)
    val decoded=decodeDirections(result)
    if(manualDestination!=null) {
        if(!decoded.manual) throw RouteFailure(412)
        val end=decoded.road.points.last()
        val delta=FloatArray(1)
        android.location.Location.distanceBetween(end.latitude,end.longitude,manualDestination.latitude,manualDestination.longitude,delta)
        if(!delta[0].isFinite()||delta[0]>500f) throw RouteFailure(422)
    }
    return decoded
}
internal suspend fun directions(token:String,ride:String,pickup:Boolean,source:RoutePoint,manualDestination:RoutePoint?=null):Directions =
    withContext(Dispatchers.IO) {
        calculateAuthorizedDirections(ride,pickup,source,manualDestination) { payload ->
            val conn=URL("$AUTH_HOST/functions/v1/movitour-ruta-conductor").openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects=false
                conn.requestMethod="POST"
                conn.connectTimeout=8000
                conn.readTimeout=18000
                conn.setRequestProperty("Authorization","Bearer $token")
                conn.setRequestProperty("Content-Type","application/json")
                conn.doOutput=true
                conn.outputStream.use { it.write(payload.toString().toByteArray()) }
                val code=conn.responseCode
                code to if(code==200) JSONObject(conn.inputStream.bufferedReader().use{it.readText()}) else null
            } finally {conn.disconnect()}
        }
    }

internal fun decodeDirections(response: JSONObject): Directions {
    val route = response.getJSONObject("route")
    val geometry = route.getJSONObject("polyline").getJSONObject("geoJsonLinestring").getJSONArray("coordinates")
    require(geometry.length() in 2..50000)
    val path = List(geometry.length()) { i ->
        val p = geometry.getJSONArray(i)
        RoutePoint(p.getDouble(1), p.getDouble(0))
    }
    val steps = route.getJSONArray("legs").getJSONObject(0).getJSONArray("steps")
    val turns = List(steps.length()) { i ->
        val step = steps.getJSONObject(i)
        val end = step.getJSONObject("endLocation").getJSONObject("latLng")
        Turn(RoutePoint(end.getDouble("latitude"), end.getDouble("longitude")),
            step.optJSONObject("navigationInstruction")?.optString("instructions").orEmpty())
    }
    val road = RoadRoute(path, route.getDouble("distanceMeters"), route.getString("duration").removeSuffix("s").toDouble())
    return Directions(road, turns, response.getBoolean("byAddress"), response.optBoolean("manual",false))
}
