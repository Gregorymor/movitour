package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository
import com.movitour.driver.data.ScheduledDriverOffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Public to eligible drivers; employee details never come from the offers RPC. */
@Composable
internal fun ScheduledOffersPanel(repository: DispatchRideRepository, onReserved: () -> Unit) {
    val navy = Color(0xFF112A49)
    val scope = rememberCoroutineScope()
    var offers by remember(repository) { mutableStateOf<List<ScheduledDriverOffer>>(emptyList()) }
    var reservedIds by remember(repository) { mutableStateOf(emptySet<String>()) }
    var loading by remember(repository) { mutableStateOf(true) }
    var refreshing by remember(repository) { mutableIntStateOf(0) }
    var error by remember(repository) { mutableStateOf(false) }
    var selected by remember(repository) { mutableStateOf<ScheduledDriverOffer?>(null) }
    var pending by remember(repository) { mutableStateOf<String?>(null) }
    var result by remember(repository) { mutableStateOf<String?>(null) }
    LaunchedEffect(repository, refreshing) {
        while (true) {
            try {
                offers = repository.scheduledOffers().filterNot { it.id in reservedIds }
                error = false
                if (selected?.let { s -> offers.none { it.id == s.id } } == true) {
                    selected = null
                    result = "Esa oferta ya no está libre."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { offers = emptyList(); error = true }
            finally { loading = false }
            delay(6000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Ofertas libres", color = navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        result?.let { Text(it, color = navy) }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            error -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("No se pudieron consultar las ofertas.", Modifier.weight(1f))
                TextButton(onClick = { refreshing++ }) { Text("Reintentar") }
            }
            offers.isEmpty() -> Text("No hay ofertas programadas libres.")
            else -> offers.forEach { offer ->
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF3FC))) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(offer.numero ?: "Oferta programada", color = navy, fontWeight = FontWeight.Bold)
                        Text(ecuadorRideDate(offer.fechaServicio), color = navy)
                        offer.tarifa?.let {
                            Text("Tu tarifa: " + java.text.NumberFormat.getCurrencyInstance(java.util.Locale.US).format(it), color = navy)
                        }
                        Button(enabled = pending == null, onClick = { selected = offer }) { Text("Tomar oferta") }
                    }
                }
            }
        }
    }
    selected?.let { offer ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("Tomar oferta programada") },
            text = { Text((offer.numero ?: "Oferta de Central") + " · " + ecuadorRideDate(offer.fechaServicio)) },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Volver") } },
            confirmButton = {
                Button(enabled = !error && pending == null && offers.any { it.id == offer.id }, onClick = {
                    if (pending != null) return@Button
                    pending = offer.id
                    selected = null
                    scope.launch {
                        try {
                            if (repository.reserveScheduledOffer(offer.id)) {
                                reservedIds = reservedIds + offer.id
                                offers = offers.filterNot { it.id == offer.id }
                                result = "Oferta tomada. Ya está en Mis programadas."
                                onReserved()
                            } else result = "La oferta ya no está libre o no se pudo asignar a tu unidad."
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { result = "No se pudo confirmar. Revisa Mis programadas antes de intentar otra vez." }
                        finally { pending = null; refreshing++ }
                    }
                }) { Text("Confirmar") }
            }
        )
    }
}
