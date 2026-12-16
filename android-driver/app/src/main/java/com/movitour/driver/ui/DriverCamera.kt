package com.movitour.driver.ui

import android.location.Location
import com.google.android.gms.maps.*
import com.google.android.gms.maps.model.*

class DriverCamera(val map:GoogleMap, private val view:MapView) {
    var marker:Marker?=null
    private var lastVehicle:Vehicle?=null
    private var follow=true
    private var previousFix: Location?=null
    private var shownAngle: Int?=null
    private var orientationDegrees = 0
    private var orientation = DriverMapOrientation.COURSE
    private var lastReliableCourse: Int? = null
    private fun screenAngle(course: Int?) = course?.let { (it - orientationDegrees + 360) % 360 }
    private var precisionCircle: Circle?=null
    init {
        map.uiSettings.isMapToolbarEnabled=false
        map.uiSettings.isCompassEnabled=false
        map.uiSettings.isZoomControlsEnabled=false
        map.uiSettings.isRotateGesturesEnabled=false
        map.uiSettings.isTiltGesturesEnabled=false
        map.setOnCameraMoveStartedListener { if(it==GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) follow=false }
        map.setOnMarkerClickListener { true }
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(-2.19,-79.89),12f))
    }
    fun update(fix: Location?,vehicle: Vehicle, fresh:Boolean) {
        if(fix==null) { marker?.remove(); marker=null;precisionCircle?.remove();precisionCircle=null;previousFix=null;shownAngle=null;lastReliableCourse=null;return }
        val p=LatLng(fix.latitude,fix.longitude)
        val first=marker==null
        val sameFix=previousFix?.elapsedRealtimeNanos==fix.elapsedRealtimeNanos
        val angle=if(!fresh) null else if(sameFix) shownAngle else estimatedDriverHeading(fix,previousFix)?.let { (kotlin.math.round(it/5).toInt()*5)%360 }
        if(fresh && (previousFix==null || fix.elapsedRealtimeNanos>previousFix!!.elapsedRealtimeNanos)) previousFix=Location(fix)
        val radius=fix.accuracy.toDouble().takeIf { fix.hasAccuracy() && it.isFinite() && it>0 }
        if(radius!=null){
            val circle=precisionCircle ?: map.addCircle(CircleOptions().center(p).radius(radius)
                .fillColor(0x203378C6).strokeColor(0xBB3378C6.toInt()).strokeWidth(2.5f)).also { precisionCircle=it }
            circle.center=p;circle.radius=radius
        }else{precisionCircle?.remove();precisionCircle=null}
        val priorOrientation = orientationDegrees
        if (angle != null) lastReliableCourse = angle
        if (follow) orientationDegrees = orientation.bearing(lastReliableCourse, orientationDegrees)
        val changedOrientation = priorOrientation != orientationDegrees
        if(first || lastVehicle!=vehicle || angle!=shownAngle || changedOrientation) {
            val icon=BitmapDescriptorFactory.fromBitmap(unitTaxiMarker(view.resources,vehicle.unidad,screenAngle(angle)))
            if(first) marker=map.addMarker(MarkerOptions().position(p).anchor(0.5f,CAR_ANCHOR_Y).icon(icon))
            else marker?.setIcon(icon)
            lastVehicle=vehicle
        }
        shownAngle=angle
        marker?.alpha=if(fresh) 1f else 0.6f
        val moved = marker?.position != p
        if (moved) marker?.position = p
        if (first) recenter()
        else if (follow && (moved || changedOrientation)) move(p)
    }
    internal fun orient(mode: DriverMapOrientation) {
        orientation = mode
        orientationDegrees = mode.bearing(lastReliableCourse, 0)
        move()
        refreshMarkerHeading()
    }
    fun previewRoute(point: LatLng, route: List<com.movitour.driver.data.RoutePoint>) {
        follow = false
        if (route.size < 2) {
            move(point, 17f)
            return
        }
        val bounds = LatLngBounds.Builder().include(point)
        route.forEach { bounds.include(LatLng(it.latitude, it.longitude)) }
        val extent = bounds.build()
        view.post {
            if (view.isAttachedToWindow && view.width > 96 && view.height > 96)
                map.moveCamera(CameraUpdateFactory.newLatLngBounds(extent, view.width, view.height, 35))
        }
    }
    private fun refreshMarkerHeading() {
        marker?.setIcon(BitmapDescriptorFactory.fromBitmap(
            unitTaxiMarker(view.resources, lastVehicle?.unidad, screenAngle(shownAngle))))
    }
    private fun move(target: LatLng = map.cameraPosition.target, zoom: Float = map.cameraPosition.zoom) {
        map.moveCamera(CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder().target(target).zoom(zoom).bearing(orientationDegrees.toFloat()).tilt(0f).build()))
    }
    fun recenter() {
        follow=true
        orientationDegrees = orientation.bearing(lastReliableCourse, orientationDegrees)
        marker?.let { move(it.position, 18f); refreshMarkerHeading() }
    }
}
