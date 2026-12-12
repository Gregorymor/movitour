package com.movitour.driver.ui

import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

/** Una instancia por MapView. Llamar desde el hilo principal. */
class DriverCamera(private val map: MapView) {
    private var latest: GeoPoint? = null

    fun onGpsFix(latitude: Double, longitude: Double) {
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return
        val first = latest == null
        latest = GeoPoint(latitude, longitude)
        if (first) recenter()
    }

    fun recenter() {
        val point = latest ?: return
        map.controller.setZoom(18.0)
        map.controller.setCenter(point)
    }
}
