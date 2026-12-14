package com.movitour.driver.ui

import android.location.Location
import com.google.android.gms.maps.*
import com.google.android.gms.maps.model.*

class DriverCamera(val map:GoogleMap, private val view:MapView) {
    var marker:Marker?=null
    private var lastVehicle:Vehicle?=null
    private var follow=true
    init {
        map.uiSettings.isMapToolbarEnabled=false
        map.uiSettings.isZoomControlsEnabled=false
        map.setOnCameraMoveStartedListener { if(it==GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) follow=false }
        map.setOnMarkerClickListener { true }
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-2.19,-79.89),12f))
    }
    fun update(fix: Location?,vehicle: Vehicle, fresh:Boolean) {
        if(fix==null) { marker?.remove(); marker=null;return }
        val p=LatLng(fix.latitude,fix.longitude)
        val first=marker==null
        if(first || lastVehicle!=vehicle) {
            val icon=BitmapDescriptorFactory.fromBitmap(carMarker(view.resources,vehicle.color,vehicle.placa.orEmpty()).bitmap)
            if(first) marker=map.addMarker(MarkerOptions().position(p).anchor(0.5f,CAR_ANCHOR_Y).icon(icon))
            else marker?.setIcon(icon)
            lastVehicle=vehicle
        }
        marker?.alpha=if(fresh) 1f else 0.6f
        if(first) recenter()
        else if(marker?.position!=p) {
            marker?.position=p
            if(follow) map.moveCamera(CameraUpdateFactory.newLatLng(p))
        }
    }
    fun recenter() {
        follow=true
        marker?.let { map.moveCamera(CameraUpdateFactory.newLatLngZoom(it.position,18f)) }
    }
}
