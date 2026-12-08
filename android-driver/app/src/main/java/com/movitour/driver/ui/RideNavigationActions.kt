package com.movitour.driver.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Opens external mapping only on explicit user action. No location sent automatically. */
@Composable
fun RideNavigationActions(ride: AssignedRide) {
    val context = LocalContext.current
    var error by remember(ride.id) { mutableStateOf<String?>(null) }
    fun open(uri: Uri) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            error = null
        } catch (_: ActivityNotFoundException) {
            error = "No hay una aplicación compatible para abrir el mapa."
        }
    }
    if (ride.status == RideStatus.COMPLETED || ride.status == RideStatus.REJECTED) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Mapa y navegación", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = {
            open(Uri.parse("geo:0,0?q=" + Uri.encode(ride.origin)))
        }, enabled = ride.origin.isNotBlank()) { Text("Ver origen") }
        OutlinedButton(onClick = {
            open(Uri.parse("geo:0,0?q=" + Uri.encode(ride.destination)))
        }, enabled = ride.destination.isNotBlank()) { Text("Ver destino") }
        if (ride.status == RideStatus.ACCEPTED || ride.status == RideStatus.BOARDED) {
            val target = if (ride.status == RideStatus.ACCEPTED) ride.origin else ride.destination
            Button(enabled = target.isNotBlank(), onClick = {
                open(Uri.parse("https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=" + Uri.encode(target)))
            }) { Text(if (ride.status == RideStatus.ACCEPTED) "Ruta hacia recogida" else "Ruta hacia destino") }
        }
        Text("Al abrir el mapa, la dirección se comparte con la aplicación elegida. Confirma la dirección antes de iniciar el recorrido.", style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
