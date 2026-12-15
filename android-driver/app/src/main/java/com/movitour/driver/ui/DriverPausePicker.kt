package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun DriverPausePicker(paused: Boolean, until: Instant?, busy: Boolean, error: String?,
    onDismiss: () -> Unit, onSubmit: (Int) -> Unit) {
    var selected by remember { mutableStateOf(15) }
    var custom by remember { mutableStateOf("") }
    var editing by remember(paused) { mutableStateOf(!paused) }
    val minutes = if (selected == 0) custom.toIntOrNull()?.takeIf { it in 1..240 } else selected
    val clock = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("America/Guayaquil")) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (paused) "En pausa" else "Vuelvo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (paused && until != null) Text("Hora de regreso: " + clock.format(until))
                Text("Durante la pausa no recibirás ofertas. Despacho verá tu hora de regreso.")
                if (paused && !editing) {
                    OutlinedButton(onClick = { editing = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Cambiar duración")
                    }
                }
                if (editing) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(10, 15, 20, 30).forEach { n ->
                            FilterChip(selected = selected == n, onClick = { selected = n }, label = { Text(n.toString()) }, enabled = !busy, modifier = Modifier.weight(1f))
                        }
                    }
                    TextButton(onClick = { selected = 0 }, enabled = !busy) { Text("Otro tiempo") }
                    if (selected == 0) OutlinedTextField(value = custom, onValueChange = { custom = it.filter { c -> c in '0'..'9' }.take(3) },
                        label = { Text("Minutos (1 a 240)") }, enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (paused) OutlinedButton(onClick = { minutes?.let(onSubmit) },
                        enabled = !busy && minutes != null, modifier = Modifier.fillMaxWidth()) {
                        Text("Guardar duración")
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button(
            onClick = { if (paused) onSubmit(0) else minutes?.let(onSubmit) },
            enabled = !busy && (paused || minutes != null)
        ) {
            Text(if (busy) "Confirmando…" else if (paused) "Volver en línea ahora" else "Pausar")
        } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(if (paused) "Seguir en pausa" else "Cancelar") } }
    )
}
