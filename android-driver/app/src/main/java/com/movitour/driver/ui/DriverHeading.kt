package com.movitour.driver.ui

import android.location.Location

// GPS course is separate from map position. Do not snap to a roadway or lane.
internal fun estimatedDriverHeading(fix: Location, previous: Location?): Float? {
    if (!fix.hasAccuracy() || !fix.accuracy.isFinite() || fix.accuracy <= 0f || fix.accuracy > 25f) return null
    if (fix.hasSpeed() && (!fix.speed.isFinite() || fix.speed < 2f)) return null
    if (fix.provider == "gps" && fix.hasSpeed() && fix.hasBearing() && fix.bearing.isFinite() &&
        (!fix.hasBearingAccuracy() || (fix.bearingAccuracyDegrees.isFinite() && fix.bearingAccuracyDegrees in 0f..35f))) {
        return (fix.bearing + 360f) % 360f
    }
    if (previous == null || previous.provider != fix.provider || !previous.hasAccuracy() ||
        !previous.accuracy.isFinite() || previous.accuracy <= 0f || previous.accuracy > 25f) return null
    val dt = (fix.elapsedRealtimeNanos - previous.elapsedRealtimeNanos) / 1_000_000_000.0
    if (dt !in 1.0..15.0) return null
    val traveled = previous.distanceTo(fix)
    if (traveled < maxOf(15f, 2f * (fix.accuracy + previous.accuracy)) || traveled / dt !in 2.0..65.0) return null
    return (previous.bearingTo(fix)+360f)%360f
}

// A good recent satellite fix should not flicker between parallel roads when a network fix arrives.
internal fun preferDriverMapFix(candidate: Location, previous: Location?, nowNanos: Long): Boolean {
    if (!candidate.hasAccuracy() || !candidate.accuracy.isFinite() || candidate.accuracy !in 0.01f..75f ||
        nowNanos - candidate.elapsedRealtimeNanos !in 0L..15_000_000_000L) return false
    if (previous == null) return true
    val interval = candidate.elapsedRealtimeNanos - previous.elapsedRealtimeNanos
    if (interval < 0) return false
    if (previous.provider == "gps" && previous.hasAccuracy() && previous.accuracy in 0.01f..15f &&
        candidate.provider != "gps" && nowNanos - previous.elapsedRealtimeNanos in 0L..8_000_000_000L) return false
    return candidate.accuracy <= previous.accuracy * 2 || interval > 12_000_000_000L
}

internal enum class DriverMapOrientation {
    COURSE, NORTH, SOUTH;

    fun next(): DriverMapOrientation = when (this) {
        COURSE -> NORTH
        NORTH -> SOUTH
        SOUTH -> COURSE
    }

    fun bearing(course: Int?, previous: Int): Int = when (this) {
        COURSE -> course ?: previous
        NORTH -> 0
        SOUTH -> 180
    }
}
