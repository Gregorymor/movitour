package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Wires the incoming ride screen to the real dispatch read repository.
 * Requires the authenticated driver's ID resolved server-side and RLS in Supabase.
 */
@Composable
fun DispatchInbox(
    repository: DispatchRideRepository,
    authenticatedDriverId: String,
    modifier: Modifier = Modifier
) {
    var rides by remember { mutableStateOf<List<AssignedRide>>(emptyList()) }
    var history by remember { mutableStateOf<List<com.movitour.driver.data.PortalRide>>(emptyList()) }
    var historyError by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    LaunchedEffect(repository, showHistory) {
        if (showHistory) {
            historyError = false
            try { history = repository.portalHistory() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { historyError = true }
        }
    }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var acceptingRideId by remember { mutableStateOf<String?>(null) }
    var acceptanceMessage by remember { mutableStateOf<String?>(null) }
    var acceptanceError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }

    LaunchedEffect(repository, authenticatedDriverId, refresh) {
        loading = true
        error = null
        try {
            rides = repository.assignedRides(authenticatedDriverId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            error = "No se pudieron consultar las carreras. Verifica tu conexión y permisos."
        } finally {
            loading = false
        }
    }

    val navy = Color(0xFF112A49)
    val yellow = Color(0xFFFFCF27)
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = navy), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MovitourLogo()
                Text("Transporte ejecutivo y turismo", color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                Text("Panel del conductor", color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
                Text("Sesión iniciada · Alfa 0.1", color = Color(0xFFFFCF27), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F4F9))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mis servicios asignados", style = MaterialTheme.typography.titleLarge, color = navy)
                Text(if (loading) "Consultando servicios…" else if (error != null) "Consulta no disponible" else "${rides.size} servicios en el listado", color = navy)
                Button(onClick = { refresh++ }, enabled = !loading && acceptingRideId == null, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = navy)) { Text("Actualizar servicios", maxLines = 1) }
            }
        }
        Button(onClick = { showHistory = !showHistory }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text(if (showHistory) "Ocultar historial" else "Mis carreras · Historial") }
        if (showHistory) {
            if (historyError) Text("No se pudo consultar el historial.", color = MaterialTheme.colorScheme.error)
            else if (history.isEmpty()) Text("Sin carreras en el período del portal.")
            history.forEach { ride -> Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) { Text("Servicio ${ride.number}", style = MaterialTheme.typography.titleMedium); Text(ride.date); Text("${ride.origin} → ${ride.destination}"); Text("${ride.status} · Valor: ${ride.fare}") } } }
        }
        Button(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://moviturs.com/conductores.html"))) }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text("Abrir portal web del conductor") }
        Text("Consulta documentos, vouchers y estado de cuenta en el portal web.", style = MaterialTheme.typography.bodySmall)
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        acceptanceMessage?.let { Text(it) }
        acceptanceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        rides.forEach { ride ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Origen: ${ride.origin}")
                    Text("Destino: ${ride.destination}")
                    Text("Hora: ${ride.requestedTime}")
                    Text("Tarifa conductor: ${ride.driverFare}")
                    val status = when (ride.status) {
                        RideStatus.PENDING -> "Asignada"
                        RideStatus.ACCEPTED -> "Aceptada"
                        RideStatus.BOARDED -> "En curso"
                        RideStatus.COMPLETED -> "Finalizada"
                        RideStatus.REJECTED -> "Cancelada"
                    }
                    Text("Estado: $status")
                    if (ride.status == RideStatus.PENDING) {
                        Button(
                            enabled = !loading && acceptingRideId == null,
                            onClick = {
                                if (acceptingRideId == null) {
                                    acceptingRideId = ride.id
                                    acceptanceError = null
                                    acceptanceMessage = null
                                    scope.launch {
                                        try {
                                            repository.acceptRide(ride.id)
                                            rides = rides.map {
                                                if (it.id == ride.id) it.copy(status = RideStatus.ACCEPTED)
                                                else it
                                            }
                                            acceptanceMessage = "Carrera aceptada."
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (e: Exception) {
                                            acceptanceError = "No se pudo confirmar la aceptación. Actualiza el listado para verificar el estado."
                                        } finally {
                                            acceptingRideId = null
                                        }
                                    }
                                }
                            }
                        ) {
                            Text(if (acceptingRideId == ride.id) "Confirmando…" else "Aceptar carrera")
                        }
                    }
                }
            }
        }
        if (!loading && error == null && rides.isEmpty()) Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("Sin servicios asignados", style = MaterialTheme.typography.titleMedium); Text("Cuando despacho te asigne un servicio, aparecerá aquí al actualizar el listado.") } }
    }
}

@Composable
fun MovitourLogo() {
    val mark = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString("M152,242L145,259L147,279L155,292L187,320L193,352L192,472L186,562L180,591L154,607L141,626L141,648L152,665L188,678L258,680L294,675L319,661L327,643L325,624L313,608L291,594L287,584L286,504L291,474L305,496L366,638L391,667L408,667L429,643L489,508L507,479L514,491L511,571L504,589L486,602L475,623L478,647L491,663L512,673L539,678L629,680L686,672L713,655L720,639L720,622L712,605L686,583L678,495L678,386L683,328L691,304L713,287L721,264L714,241L703,230L679,220L649,216L558,219L511,213L485,218L474,225L468,240L472,250L485,258L484,271L459,335L449,347L438,338L411,265L423,254L426,236L418,224L407,218L367,213L332,215L311,222L263,216L216,217L174,226Z M701,250L704,272L681,291L671,311L662,406L663,508L669,578L675,596L692,607L705,626L704,639L693,652L650,663L576,665L530,661L500,650L492,640L491,623L522,589L529,544L527,478L516,465L502,464L482,486L428,612L411,642L398,653L384,638L364,599L315,480L295,458L280,462L273,477L271,580L279,604L308,625L312,635L309,648L302,655L281,662L218,665L174,659L157,647L155,634L159,624L189,605L195,595L202,559L207,485L207,333L198,308L173,288L161,272L161,258L173,244L222,232L296,235L298,255L314,263L327,284L396,462L411,484L426,492L442,487L454,472L529,288L542,264L565,251L570,233L663,233L687,239Z M448,121L434,124L419,135L413,158L450,233L483,167L486,148L474,129Z M447,134L458,136L468,148L466,162L452,172L438,168L431,157L435,141Z").toPath().apply { fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd } }
    androidx.compose.foundation.Canvas(Modifier.size(96.dp)) {
        val factor = size.width / 888f
        withTransform({ scale(factor, factor, pivot = androidx.compose.ui.geometry.Offset.Zero) }) {
            drawCircle(Color(0xFFFFED00), radius = 425f, center = androidx.compose.ui.geometry.Offset(444f,444f))
            drawPath(mark, Color(0xFFB71018))
        }
    }
}
