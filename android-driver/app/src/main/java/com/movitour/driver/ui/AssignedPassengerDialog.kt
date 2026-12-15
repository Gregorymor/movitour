package com.movitour.driver.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.AssignedPassenger
import kotlinx.coroutines.CancellationException

@Composable
internal fun AssignedPassengerDialog(
    ride: AssignedRide?,
    load: suspend (String) -> AssignedPassenger?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var passenger by remember(ride?.id) { mutableStateOf<AssignedPassenger?>(null) }
    var loading by remember(ride?.id) { mutableStateOf(true) }
    var retry by remember(ride?.id) { mutableIntStateOf(0) }
    var actionError by remember(ride?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(ride?.id, retry) {
        passenger = null
        loading = true
        val id = ride?.id ?: return@LaunchedEffect
        try { passenger = load(id) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { }
        finally { loading = false }
    }
    fun launch(action: String, uri: Uri, message: String) {
        actionError = if (runCatching { context.startActivity(Intent(action, uri)) }.isSuccess) null else message
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        titleContentColor = Color(0xFF112A49),
        textContentColor = Color(0xFF112A49),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Carrera confirmada", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                ride?.let {
                    Surface(color = Color(0xFFE1F3EA), shape = MaterialTheme.shapes.small) {
                        Text(it.number, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = Color(0xFF125D3B), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ride?.let { current ->
                    val info = passenger
                    PassengerDetailBlock(Color(0xFFF2F5FA)) {
                    if (loading) Text("Cargando datos del pasajero…")
                    else if (info == null) {
                        Text("No se pudieron cargar los datos de contacto. Puedes reintentar o consultar a Despacho.")
                        TextButton(onClick = { retry++ }) { Text("Recargar datos") }
                    } else {
                        Text("Pasajero", fontWeight = FontWeight.Bold)
                        Text(info.nombre?.takeIf { it.isNotBlank() } ?: "Nombre no registrado")
                        Text(info.telefono?.takeIf { it.isNotBlank() } ?: "Teléfono no registrado")
                        val phone = info.telefono.orEmpty().filter { it.isDigit() || it == '+' }
                        if (phone.matches(Regex("[+]?[0-9]{7,15}"))) {
                            OutlinedButton(onClick = { launch(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null), "No se pudo abrir el marcador.") }) { Text("Llamar al pasajero") }
                        }
                    }
                    }
                    val origin = info?.origen?.takeIf { it.isNotBlank() } ?: current.origin
                    val gps = info?.gps?.takeIf { it.isNotBlank() } ?: current.originGps
                    val coordinates = pickupCoordinates(gps)
                    val savedMap = gps?.trim()?.let(Uri::parse)?.takeIf {
                        it.scheme == "https" && (it.host in setOf("maps.google.com", "maps.app.goo.gl") ||
                            (it.host in setOf("www.google.com", "google.com") && it.path.orEmpty().startsWith("/maps")))
                    }
                    val map = if (coordinates != null) Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode("${coordinates.first},${coordinates.second}"))
                        else savedMap ?: origin.takeIf { it.isNotBlank() }?.let {
                            Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode("$it, Ecuador"))
                        }
                    PassengerDetailBlock(Color(0xFFEAF3FC)) {
                    Text("Dirección de recogida", fontWeight = FontWeight.Bold)
                    Text(origin)
                    info?.referencia?.takeIf { it.isNotBlank() }?.let { Text("Referencia: $it") }
                    if (map != null) OutlinedButton(onClick = { launch(Intent.ACTION_VIEW, map, "No se pudo abrir el mapa.") }) {
                        Text(if (savedMap != null || coordinates != null) "Ver ubicación" else "Buscar dirección en mapa")
                    }
                    }
                    if (current.destination.isNotBlank()) PassengerDetailBlock(Color(0xFFEAF6EF)) {
                        Text("Destino", fontWeight = FontWeight.Bold)
                        Text(current.destination)
                        OutlinedButton(onClick = {
                            val target = Uri.encode(current.destination + ", Ecuador")
                            val url = "https://www.google.com/maps/search/?api=1&query=" + target
                            launch(Intent.ACTION_VIEW, Uri.parse(url), "No se pudo abrir el destino.")
                        }) { Text("Mapa destino") }
                    }
                    val toPickup = current.status == RideStatus.ACCEPTED
                    val navigationTarget = if (toPickup && coordinates != null) "${coordinates.first},${coordinates.second}"
                        else if (toPickup) origin.takeIf { it.isNotBlank() }?.plus(", Ecuador")
                        else current.destination.takeIf { it.isNotBlank() }?.plus(", Ecuador")
                    if (navigationTarget != null) OutlinedButton(onClick = {
                        val url = "https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=" + Uri.encode(navigationTarget)
                        launch(Intent.ACTION_VIEW, if (toPickup && savedMap != null && coordinates == null) savedMap else Uri.parse(url), "No se pudo abrir la ruta.")
                    }) { Text(if (toPickup) "Navegar hacia recogida" else "Navegar hacia destino") }
                } ?: Text("Cargando la carrera asignada…")
                actionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button(onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF112A49), contentColor = Color.White)) { Text("Continuar carrera") } }
    )
}

@Composable
private fun PassengerDetailBlock(color: Color, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = color, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp), content = content)
    }
}
