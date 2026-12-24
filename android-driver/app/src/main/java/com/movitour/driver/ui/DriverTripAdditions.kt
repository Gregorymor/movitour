package com.movitour.driver.ui

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

internal data class TripAdditions(val stops: List<String> = emptyList(), val waitMillis: Long = 0, val startedAt: Long = 0,
    val boardedAt: Long = 0, val pickupWait: Long = 0) {
    fun elapsed(now: Long): Long = (waitMillis + if (startedAt == 0L) 0 else
        (now - startedAt).coerceIn(0L, DAY)).coerceAtMost(DAY)
    fun resume(now: Long): TripAdditions = copy(waitMillis = elapsed(now), startedAt = 0L)
    fun minutes(now: Long): Int = (elapsed(now) / 60_000).toInt()
    fun stopNote(): String = if (stops.isEmpty()) "" else stops.joinToString(" | ", prefix = "Paradas: ")
    companion object { private const val DAY = 86_400_000L }
}

internal class TripAdditionStore(private val prefs: SharedPreferences, private val driver: String) {
    private fun key(id: String) = "$driver:$id"
    fun read(id: String): TripAdditions = runCatching {
        val obj = JSONObject(prefs.getString(key(id), "{}") ?: "{}")
        val stops = obj.optJSONArray("stops") ?: JSONArray()
        TripAdditions(List(stops.length()) { stops.getString(it) }, obj.optLong("wait"), obj.optLong("start"),
            obj.optLong("boarded"), obj.optLong("pickupWait"))
    }.getOrDefault(TripAdditions())
    fun put(id: String, data: TripAdditions) {
        prefs.edit().putString(key(id), JSONObject().put("stops", JSONArray(data.stops))
            .put("wait", data.waitMillis).put("start", data.startedAt)
            .put("boarded", data.boardedAt).put("pickupWait", data.pickupWait).toString()).apply()
    }
    fun clear(id: String) { prefs.edit().remove(key(id)).apply() }
}
