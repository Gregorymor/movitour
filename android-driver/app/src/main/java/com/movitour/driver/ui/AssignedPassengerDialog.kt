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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.movitour.driver.R
import com.movitour.driver.data.AssignedPassenger
import kotlinx.coroutines.CancellationException

@Composable
internal fun AssignedPassengerDialog(
    ride: AssignedRide?,
    load: suspend (String) -> AssignedPassenger?,
    onRoute: (TripRouteTarget) -> Unit,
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
                    val scheduled = remember(current.requestedTime) {
                        runCatching { java.time.OffsetDateTime.parse(current.requestedTime).toInstant() }.getOrNull()
                    }
                    var instant by remember { mutableStateOf(java.time.Instant.now()) }
                    LaunchedEffect(current.id) {
                        while (true) { instant = java.time.Instant.now(); kotlinx.coroutines.delay(1000) }
                    }
                    PassengerDetailBlock(Color(0xFFE8F1FB)) {
                        Text("HORA DE ABORDAJE", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        if (scheduled == null) Text("Por confirmar con Central") else {
                            val local = scheduled.atZone(java.time.ZoneId.of("America/Guayaquil"))
                            Text(local.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
                            val delta = scheduled.epochSecond / 60 - instant.epochSecond / 60
                            val note = when {
                                current.status == RideStatus.BOARDED -> "A bordo"
                                delta > 0 -> "Faltan $delta min"
                                delta < 0 -> "Hora prevista superada por ${-delta} min"
                                else -> "Es la hora de abordar"
                            }
                            Text(local.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + " · " + note,
                                color = if (delta < 0 && current.status == RideStatus.ACCEPTED) Color(0xFFA63824) else Color(0xFF125D3B))
                        }
                    }
                    // This is the assigned driver amount, never the passenger fare or checkout total.
                    PassengerDetailBlock(Color(0xFFFFF2CB)) {
                        Text("Tu tarifa: ${current.driverFare.ifBlank { "Por confirmar" }}",
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    val info = passenger
                    PassengerDetailBlock(Color(0xFFF2F5FA)) {
                    if (loading) Text("Cargando datos del pasajero…")
                    else if (info == null) {
                        Text("No se pudieron cargar los datos de contacto. Puedes reintentar o consultar a Despacho.")
                        TextButton(onClick = { retry++ }) { Text("Recargar datos") }
                    } else {
                        Text("Cliente", style = MaterialTheme.typography.labelLarge, color = Color(0xFF314D69), fontWeight = FontWeight.SemiBold)
                        Text(info.nombre?.trim()?.takeIf { it.isNotBlank() } ?: "Nombre no registrado",
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color(0xFF112A49))
                        val phone = info.telefono.orEmpty().filter { it.isDigit() || it == '+' }
                        val whatsapp = normalizeDriverContactPhone(info.telefono.orEmpty())?.removePrefix("+")
                        if (!phone.matches(Regex("[+]?[0-9]{7,15}"))) Text("Contacto no disponible. Consulta a Despacho.", style = MaterialTheme.typography.bodySmall)
                        if (phone.matches(Regex("[+]?[0-9]{7,15}"))) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = { launch(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null), "No se pudo abrir el marcador.") },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF166546), contentColor = Color.White)
                                ) {
                                    Text("Llamar al pasajero", fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                                }
                                if (whatsapp != null) OutlinedButton(
                                    onClick = {
                                        val uri = Uri.Builder().scheme("https").authority("wa.me").appendPath(whatsapp).build()
                                        val opened = listOf("com.whatsapp", "com.whatsapp.w4b").any { pkg ->
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(pkg)) }.isSuccess
                                        }
                                        actionError = if (opened) null else "No se pudo abrir WhatsApp. Puedes llamar al pasajero."
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF166546))
                                ) {
                                    Icon(painterResource(R.drawable.ic_whatsapp_contact), contentDescription = null, tint = Color.Unspecified, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("Escribir al cliente", fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                                }
                            }
                        }
                        actionError?.takeIf { it.startsWith("No se pudo abrir WhatsApp") }?.let {
                            Text(it, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    }
                    val origin = info?.origen?.takeIf { it.isNotBlank() } ?: current.origin.takeUnless { current.broadcast || it == "Se muestra al aceptar" }.orEmpty()
                    val destination = info?.destino?.takeIf { it.isNotBlank() } ?: current.destination.takeUnless { current.broadcast || it == "Se muestra al aceptar" }.orEmpty()
                    val originGps = info?.gps?.takeIf { it.isNotBlank() } ?: current.originGps
                    val destinationGps = info?.gpsDestino
                    val pickup = TripRouteTarget("Recogida", origin, originGps)
                    val dropoff = TripRouteTarget("Destino", destination, destinationGps)
                    RideRouteLocation("Origen", origin, info?.referencia, originGps, Color(0xFFEAF3FC)) { onRoute(pickup) }
                    RideRouteLocation("Destino", destination, info?.referenciaDestino, destinationGps, Color(0xFFEAF6EF)) { onRoute(dropoff) }
                    val toPickup = current.status == RideStatus.ACCEPTED
                    val target = if (toPickup) pickup else dropoff
                    if (target.address.isNotBlank() || !target.gps.isNullOrBlank()) OutlinedButton(onClick = { onRoute(target) }) {
                        Text(if (toPickup) "Navegar hacia recogida" else "Navegar hacia destino")
                    }
                } ?: Text("Cargando la carrera asignada…")
                actionError?.takeUnless { it.startsWith("No se pudo abrir WhatsApp") }?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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


@Composable
private fun RideRouteLocation(label: String, address: String, reference: String?, gps: String?, tint: Color, open: () -> Unit) {
    PassengerDetailBlock(tint) {
        Text(label, fontWeight = FontWeight.Bold)
        Text(address.ifBlank { "Dirección no disponible" })
        reference?.takeIf(String::isNotBlank)?.let { Text("Referencia: $it") }
        if (address.isNotBlank() || !gps.isNullOrBlank()) OutlinedButton(onClick = open) {
            Text(if (!gps.isNullOrBlank()) "GPS $label" else "Buscar ${label.lowercase()} en el mapa")
        }
    }
}
