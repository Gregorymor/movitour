package com.movitour.driver.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.util.Locale

data class RoutePoint(val latitude: Double, val longitude: Double) {
    init { require(latitude.isFinite() && latitude in -90.0..90.0 && longitude.isFinite() && longitude in -180.0..180.0) }
}
data class RoadRoute(val points: List<RoutePoint>, val meters: Double, val seconds: Double)

/** OSRM-compatible provider, configured by the app owner. No default public server. */
class RouteService(private val endpoint: String) {
    init {
        val url = URL(endpoint)
        require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null && url.query == null && url.ref == null)
    }

    suspend fun route(start: RoutePoint, end: RoutePoint): RoadRoute = withContext(Dispatchers.IO) {
        val coords = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", start.longitude, start.latitude, end.longitude, end.latitude)
        val connection = URL(endpoint.trimEnd('/') + "/route/v1/driving/" + coords + "?overview=full&geometries=geojson&steps=false").openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            require(connection.responseCode == 200) { "Servicio de rutas no disponible" }
            val payload = connection.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(8192)
                val output = StringBuilder()
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    require(output.length + count <= 2_000_000) { "Respuesta demasiado grande" }
                    output.append(buffer, 0, count)
                }
                output.toString()
            }
            val json = JSONObject(payload)
            require(json.getString("code") == "Ok") { "No existe una ruta disponible" }
            val route = json.getJSONArray("routes").getJSONObject(0)
            val geometry = route.getJSONObject("geometry").getJSONArray("coordinates")
            require(geometry.length() in 2..50000)
            val points = List(geometry.length()) { i ->
                val point = geometry.getJSONArray(i)
                RoutePoint(point.getDouble(1), point.getDouble(0))
            }
            val meters = route.getDouble("distance")
            val seconds = route.getDouble("duration")
            require(meters.isFinite() && meters >= 0 && seconds.isFinite() && seconds >= 0)
            RoadRoute(points, meters, seconds)
        } finally { connection.disconnect() }
    }
}
