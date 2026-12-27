package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.CameraPosition
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.roundToInt
import com.google.android.gms.maps.model.MarkerOptions
import java.time.Instant

private val requestNavy = Color(0xFF112A49)
private val requestGold = Color(0xFFFFCF27)
private val muted = Color(0xFF52677E)

internal fun newestRideRequests(rides: List<AssignedRide>, waves: Map<String, Long>): List<AssignedRide> =
    rides.sortedWith(compareByDescending<AssignedRide> { waves[it.id] ?: 0L }
        .thenByDescending { sequenceOf(it.announcedAt, it.requestedTime).filterNotNull()
            .mapNotNull { stamp -> runCatching { Instant.parse(stamp) }.getOrNull() }.firstOrNull() ?: Instant.MIN }
        .thenBy { it.id })

internal fun requestPaymentLabel(ride: AssignedRide): String {
    if (ride.broadcast) return "Forma de pago por confirmar"
    val method = when (ride.paymentMethod?.trim()?.lowercase(java.util.Locale.ROOT)) {
        "efectivo", "cash" -> "Efectivo"
        "transferencia", "transferencia bancaria", "transfer" -> "Transferencia"
        "corporativo", "crédito", "credito", "voucher", "voucher corporativo", "credito_corporativo",
        "crédito corporativo", "mensual_factura", "factura" -> "Voucher corporativo"
        else -> null
    }
    return method?.let { "Forma de pago · $it" } ?: "Forma de pago por confirmar"
}

internal fun authorizedOfferPoints(ride: AssignedRide): Pair<Pair<Double,Double>?,Pair<Double,Double>?> =
    if (ride.broadcast) null to null else
        (pickupCoordinates(ride.originGps) ?: pickupCoordinates(ride.origin)) to
            (pickupCoordinates(ride.destinationGps) ?: pickupCoordinates(ride.destination))

@Composable
internal fun RideRequestCard(ride: AssignedRide, driverFix: Location?, newest: Boolean = false,
    compact: Boolean = false, onOpen: (() -> Unit)? = null) {
    val details: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(if (compact) 9.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                if (onOpen != null) TextButton(onClick = onOpen, modifier = Modifier.weight(1f).semantics { contentDescription = "Abrir solicitud ${ride.number}" }, contentPadding = PaddingValues(0.dp)) {
                    Text(ride.number, color = requestNavy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                } else Text(ride.number, color = requestNavy, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (newest) Surface(color = requestGold, shape = RoundedCornerShape(50)) {
                    Text("ÚLTIMA SOLICITUD", Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        color = requestNavy, fontWeight = FontWeight.Bold, fontSize = 10.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("TU TARIFA", color = muted, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Text(ride.driverFare, color = requestNavy, fontWeight = FontWeight.ExtraBold,
                        fontSize = if (ride.driverFare.length < 12) (if (compact) 27.sp else 32.sp) else 22.sp)
                }
                Surface(modifier = Modifier.widthIn(max = 132.dp), color = if (ride.broadcast) Color(0xFFFFF2CB) else Color(0xFFEAF3FC),
                    shape = RoundedCornerShape(10.dp)) {
                    Text(if (!ride.broadcast && ride.assignedUnit.isNullOrBlank()) "ASIGNADA" else rideAssignmentLabel(ride), Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        color = requestNavy, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }
            RequestLocation("A", "Origen", ride.origin, ride.originReference, ride.originHasGps,
                pickupDistanceLabel(ride, driverFix), requestNavy, compact)
            RequestLocation("B", "Destino", ride.destination, ride.destinationReference, ride.destinationHasGps,
                null, Color(0xFF166546), compact)
            Surface(color = Color(0xFFEAF3FC), shape = RoundedCornerShape(50)) {
                Text(requestPaymentLabel(ride), Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    color = requestNavy, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelMedium)
            }
            Text((if(ride.broadcast) "Enviada" else "Fecha y hora") + ": " + ecuadorRideDate(ride.requestedTime),
                color = muted, style = MaterialTheme.typography.labelSmall)
        }
    }
    val shape = RoundedCornerShape(16.dp)
    val border = BorderStroke(if (newest) 2.dp else 1.dp, if (newest) requestGold else Color(0xFFD9E3EE))
    if (onOpen != null) Surface(onClick = onOpen, modifier = Modifier.fillMaxWidth(), color = Color.White,
        shape = shape, border = border) { details() }
    else Surface(modifier = Modifier.fillMaxWidth(), color = Color.White, shape = shape, border = border) { details() }
}

@Composable
private fun RequestLocation(letter: String, label: String, address: String, reference: String?,
    hasGps: Boolean, distance: String?, color: Color, compact: Boolean) {
    val place = address.trim()
    val link = place.startsWith("https://", true) || place.startsWith("http://", true)
    val description = if (link) "" else place
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(if (compact) 23.dp else 27.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Text(letter, fontWeight = FontWeight.Bold, color = Color.White, fontSize = 14.sp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (distance == null) label else "$label · $distance", color = muted,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(description.ifBlank { if (hasGps || link) "Ubicación GPS" else "Por confirmar" },
                color = requestNavy, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            reference?.trim()?.takeIf { it.isNotEmpty() }?.let {
                Text("Referencia: $it", color = muted, style = MaterialTheme.typography.bodySmall)
            }
            if (reference.isNullOrBlank() && (hasGps || link) && description.isBlank())
                Text("Sin referencia registrada", color = muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal data class RequestViewport(val latitude: Double, val longitude: Double, val zoom: Float)
internal fun offerViewport(pickup: Pair<Double,Double>?, dropoff: Pair<Double,Double>?): RequestViewport? {
    val a = pickup ?: dropoff ?: return null
    val b = dropoff ?: a
    // Fit confirmed pair independently of the lite map View's measured dimensions.
    val deltaLon = ((b.second - a.second + 540.0) % 360.0) - 180.0
    val centerLon = ((a.second + deltaLon / 2.0 + 540.0) % 360.0) - 180.0
    val extent = max(abs(a.first - b.first), abs(deltaLon))
    val zoom = if (extent < 0.00005) 16.5f else log2(90.0 / extent).coerceIn(2.0, 16.5).toFloat()
    return RequestViewport((a.first + b.first) / 2.0, centerLon, zoom)
}
private fun requestMarker(context: android.content.Context, letter: String, color: Int): android.graphics.Bitmap {
    val size = (28 * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(28)
    val bitmap = android.graphics.Bitmap.createBitmap(size,size,android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val c = size / 2f
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(c,c,c-1f,paint)
    paint.color = color
    canvas.drawCircle(c,c,c-3f,paint)
    paint.color = android.graphics.Color.WHITE
    paint.typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
    paint.textSize = size*0.52f
    paint.textAlign = android.graphics.Paint.Align.CENTER
    canvas.drawText(letter,c,c-(paint.ascent()+paint.descent())/2f,paint)
    return bitmap
}

/** Only a confirmed, already authorized point is rendered. No address geocoding, new
 * route calls or artificial line/ETA. Free offers deliberately disclose no coordinates. */
@Composable
internal fun RequestMapPreview(ride: AssignedRide) {
    val (pickup, dropoff) = authorizedOfferPoints(ride)
    if (pickup == null && dropoff == null) {
        Text("Mapa pendiente de puntos GPS autorizados", color = muted, style = MaterialTheme.typography.labelMedium)
        return
    }
    val context = LocalContext.current
    val configured = remember(context) {
        runCatching { context.packageManager.getApplicationInfo(context.packageName,
            android.content.pm.PackageManager.GET_META_DATA).metaData?.getString("com.google.android.geo.API_KEY") }
            .getOrNull()?.let { it.isNotBlank() && it != "unconfigured" } == true
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Mapa de solicitud", color = requestNavy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        if (configured) {
            val viewport = checkNotNull(offerViewport(pickup,dropoff))
            val center = LatLng(viewport.latitude,viewport.longitude)
            val view = remember(context, pickup, dropoff) { MapView(context, GoogleMapOptions().liteMode(true)
                .camera(CameraPosition.Builder().target(center).zoom(viewport.zoom).build())).apply {
                onCreate(null); onStart(); onResume()
            } }
            DisposableEffect(view) {
                var alive = true
                view.getMapAsync { map ->
                    if (alive) {
                        map.uiSettings.isMapToolbarEnabled = false
                        map.moveCamera(CameraUpdateFactory.newLatLngZoom(center,viewport.zoom))
                        pickup?.let { map.addMarker(MarkerOptions().position(LatLng(it.first,it.second)).title("A · Origen")
                            .anchor(0.5f,0.5f).icon(BitmapDescriptorFactory.fromBitmap(requestMarker(context,"A",0xFF112A49.toInt())))) }
                        dropoff?.let { map.addMarker(MarkerOptions().position(LatLng(it.first,it.second)).title("B · Destino")
                            .anchor(0.5f,0.5f).icon(BitmapDescriptorFactory.fromBitmap(requestMarker(context,"B",0xFF166546.toInt())))) }
                        view.post { if (alive) map.moveCamera(CameraUpdateFactory.newLatLngZoom(center,viewport.zoom)) }
                    }
                }
                onDispose { alive = false; view.onPause(); view.onStop(); view.onDestroy() }
            }
            AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp))
                .semantics { contentDescription = "Mapa de puntos GPS de solicitud" })
        } else Text("Mapa no disponible en esta instalación", color = muted, style = MaterialTheme.typography.labelSmall)
        Text(if (pickup != null && dropoff != null) "A y B · Puntos GPS confirmados; ruta por calles no calculada"
            else if (pickup != null) "A · Origen confirmado; destino GPS por confirmar"
            else "B · Destino confirmado; origen GPS por confirmar", color = muted, style = MaterialTheme.typography.labelSmall)
    }
}
