package com.movitour.driver.ui

import android.location.Location
import android.net.Uri
import java.util.Locale

private val coordPair = Regex("""^\s*([+-]?\d{1,3}(?:\.\d+)?)\s*,\s*([+-]?\d{1,3}(?:\.\d+)?)\s*$""")

fun pickupCoordinates(value: String?): Pair<Double, Double>? {
    val source = value?.trim().orEmpty()
    if (source.isBlank()) return null
    val uri = Uri.parse(source)
    val candidate = when {
        uri.scheme == "geo" -> uri.schemeSpecificPart.orEmpty().substringBefore('?')
        uri.scheme == "https" && uri.host.orEmpty().lowercase(Locale.ROOT) in setOf("www.google.com", "maps.google.com", "google.com") ->
            uri.getQueryParameter("query") ?: uri.getQueryParameter("q").orEmpty()
        uri.scheme == null -> source
        else -> return null
    }
    val match = coordPair.matchEntire(candidate) ?: return null
    val lat = match.groupValues[1].toDoubleOrNull() ?: return null
    val lon = match.groupValues[2].toDoubleOrNull() ?: return null
    return if (lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)) lat to lon else null
}

fun pickupDistanceLabel(ride: AssignedRide, driverFix: Location?): String? {
    if (ride.broadcast || driverFix == null || !driverFix.hasAccuracy() || driverFix.accuracy > 75f) return null
    val age = android.os.SystemClock.elapsedRealtimeNanos() - driverFix.elapsedRealtimeNanos
    if (age !in 0L..30_000_000_000L) return null
    val pickup = pickupCoordinates(ride.originGps) ?: pickupCoordinates(ride.origin) ?: return null
    val distance = FloatArray(1)
    Location.distanceBetween(driverFix.latitude, driverFix.longitude, pickup.first, pickup.second, distance)
    if (!distance[0].isFinite()) return null
    val formatted = if (distance[0] < 50f) "< 0,1 km" else String.format(Locale.forLanguageTag("es-EC"), "%.1f km", distance[0] / 1000)
    return "$formatted en línea recta"
}
