package com.movitour.driver.ui

import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

/** Una instancia por MapView. Llamar desde el hilo principal. */
class DriverCamera(private val map: MapView) {
    private var latest: GeoPoint? = null

    private var follow = true
    fun pauseFollow() { follow = false }

    fun onGpsFix(latitude: Double, longitude: Double) {
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return
        val first = latest == null
        latest = GeoPoint(latitude, longitude)
        if (first) recenter() else if (follow) map.controller.setCenter(latest!!)
    }

    fun recenter() {
        val point = latest ?: return
        follow = true
        map.controller.setZoom(18.0)
        map.controller.setCenter(point)
    }
}
