package com.movitour.driver.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val scheduledCancellationReasons = listOf(
    "No estaré disponible",
    "Problema con el vehículo",
    "Cruce con otra carrera",
    "Emergencia personal",
    "Otro motivo"
)

@Composable
internal fun ScheduledRideCancelAction(
    rideId: String,
    serviceNumber: String,
    onCancel: suspend (rideId: String, reason: String) -> Boolean,
    onCancelled: () -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true
) {
    var show by remember(rideId) { mutableStateOf(false) }
    var menu by remember(rideId) { mutableStateOf(false) }
    var reason by remember(rideId) { mutableStateOf<String?>(null) }
    var pending by remember(rideId) { mutableStateOf(false) }
    var error by remember(rideId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun dismiss() { if (!pending) { show = false; menu = false; reason = null; error = null } }

    OutlinedButton(onClick = { show = true }, modifier = modifier, enabled = enabled) {
        Text("Anular mi asignación", color = MaterialTheme.colorScheme.error)
    }
    if (show) AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text("Anular mi asignación") },
        text = {
            Column {
                Text("Dejarás libre la carrera $serviceNumber para que Central la reasigne. La carrera no se cancela.")
                Box {
                    OutlinedButton(onClick = { menu = true }, enabled = !pending, modifier = Modifier.fillMaxWidth()) {
                        Text(reason ?: "Seleccionar motivo ▾")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        scheduledCancellationReasons.forEach { option ->
                            DropdownMenuItem(text = { Text(option) }, onClick = { reason = option; menu = false; error = null })
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        dismissButton = { TextButton(onClick = { dismiss() }, enabled = !pending) { Text("Volver") } },
        confirmButton = {
            TextButton(enabled = reason != null && !pending, onClick = {
                val selected = reason ?: return@TextButton
                pending = true
                error = null
                scope.launch {
                    try {
                        if (onCancel(rideId, selected)) { show = false; onCancelled() }
                        else error = "No se pudo liberar la asignación. Revisa si la carrera sigue programada y asignada a ti."
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = "No se pudo confirmar que la asignación se liberó. Actualiza antes de volver a intentar." }
                    finally { pending = false }
                }
            }) { Text(if (pending) "Liberando…" else "Liberar asignación", color = MaterialTheme.colorScheme.error) }
        }
    )
}
