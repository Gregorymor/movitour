package com.movitour.driver.data

import com.movitour.driver.AUTH_HOST
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class Turn(val end: RoutePoint, val instruction: String)
internal data class Directions(val road: RoadRoute, val steps: List<Turn>, val byAddress: Boolean)
internal class RouteFailure(val status: Int) : Exception()

internal suspend fun directions(token: String, ride: String, pickup: Boolean, source: RoutePoint): Directions =
    withContext(Dispatchers.IO) {
        val conn = URL("$AUTH_HOST/functions/v1/movitour-ruta-conductor").openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 18000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            val payload = JSONObject().put("id", ride).put("stop", if (pickup) "pickup" else "dropoff")
                .put("latitude", source.latitude).put("longitude", source.longitude)
            conn.outputStream.use { it.write(payload.toString().toByteArray()) }
            if (conn.responseCode != 200) throw RouteFailure(conn.responseCode)
            decodeDirections(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
        } finally { conn.disconnect() }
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
    return Directions(road, turns, response.getBoolean("byAddress"))
}
