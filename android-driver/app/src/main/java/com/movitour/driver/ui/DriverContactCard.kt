package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal fun normalizeDriverContactPhone(input: String): String? {
    if (input.any { !it.isDigit() && it !in "+()- ." }) return null
    val plain = input.trim().filter { it in "+0123456789" }
    return when {
        plain.matches(Regex("0[2-7][0-9]{7}|09[0-9]{8}")) -> "+593" + plain.drop(1)
        plain.matches(Regex("9[0-9]{8}")) -> "+593" + plain
        plain.matches(Regex("593[0-9]{8,9}")) -> "+" + plain
        plain.matches(Regex("\\+[1-9][0-9]{7,14}")) -> plain
        else -> null
    }
}

@Composable
internal fun DriverContactCard(
    loginEmail: String?,
    contactPhone: String?,
    phoneAvailable: Boolean,
    onEmail: suspend (String) -> String,
    onPhone: suspend (String) -> Unit,
    phonePending: String? = null,
    phoneRequestState: String? = null,
) {
    val scope = rememberCoroutineScope()
    val navy = Color(0xFF112A49)
    var editEmail by remember { mutableStateOf<Boolean?>(null) }
    var value by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    LaunchedEffect(phoneRequestState) {
        if(phoneRequestState in setOf("aprobada","rechazada","obsoleta") && feedback?.startsWith("Solicitud enviada.")==true) feedback=null
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F4F9))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Datos de contacto", color = navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text("Correo de acceso", style = MaterialTheme.typography.labelLarge, color = navy)
            Text(loginEmail ?: "No disponible", style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { editEmail = true; value = ""; feedback = null }, enabled = loginEmail != null) {
                Text("Cambiar correo")
            }
            HorizontalDivider()
            Text("Teléfono de contacto", style = MaterialTheme.typography.labelLarge, color = navy)
            Text(contactPhone ?: if (phoneAvailable) "Sin número registrado" else "No disponible", style = MaterialTheme.typography.bodyLarge)
            if (phonePending != null) {
                Text("Nuevo número pendiente de aprobación: $phonePending", color = navy, fontWeight = FontWeight.Medium)
                Text("Tu teléfono anterior seguirá vigente hasta que Administración confirme.", style = MaterialTheme.typography.bodySmall)
            } else if (phoneRequestState == "aprobada") {
                Text("La última solicitud fue aprobada.", style = MaterialTheme.typography.bodySmall)
            } else if (phoneRequestState == "rechazada" || phoneRequestState == "obsoleta") {
                Text("La última solicitud no fue aprobada.", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = { editEmail = false; value = ""; feedback = null }, enabled = phoneAvailable && phonePending == null) {
                Text("Solicitar cambio de teléfono")
            }
            if (editEmail == null) feedback?.let { Text(it, color = if (feedbackIsError) MaterialTheme.colorScheme.error else navy) }
        }
    }

    val emailMode = editEmail ?: return
    val candidate = value.trim()
    val normalized = if (emailMode) candidate.takeIf {
        it.length <= 254 && android.util.Patterns.EMAIL_ADDRESS.matcher(it).matches() && !it.equals(loginEmail, true)
    } else normalizeDriverContactPhone(candidate)
    AlertDialog(
        onDismissRequest = { if (!sending) editEmail = null },
        title = { Text(if (emailMode) "Cambiar correo de acceso" else "Cambiar teléfono de contacto") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (emailMode) Text("Sigue usando tu correo actual hasta completar la verificación del cambio.")
                else Text("El nuevo teléfono requiere aprobación de Administración. Tu número actual seguirá vigente y no cambia el acceso.")
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(if (emailMode) 254 else 32); feedback = null },
                    label = { Text(if (emailMode) "Nuevo correo" else "Nuevo teléfono") },
                    singleLine = true, enabled = !sending, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (emailMode) KeyboardType.Email else KeyboardType.Phone),
                )
                if (!emailMode && candidate.isNotBlank() && normalized == null) {
                    Text("Ingresa un número ecuatoriano o incluye el código de país.", style = MaterialTheme.typography.bodySmall)
                }
                feedback?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !sending && normalized != null, onClick = {
                val next = normalized ?: return@Button
                if (sending) return@Button
                sending = true
                feedback = null
                scope.launch {
                    try {
                        feedback = withTimeout(10_000L) {
                            if (emailMode) onEmail(next) else {
                                onPhone(next)
                                "Solicitud enviada. Pendiente de aprobación de Administración."
                            }
                        }
                        feedbackIsError = false
                        editEmail = null
                    } catch (_: TimeoutCancellationException) {
                        feedbackIsError = true
                        feedback = "No se confirmó el cambio. Revisa tu cuenta antes de volver a intentar."
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: IllegalStateException) {
                        feedbackIsError = true
                        val allowed = setOf("El número no está disponible.", "Ya tienes una solicitud pendiente.", "Ese teléfono ya está vigente.", "No se confirmó la solicitud.")
                        feedback = if (!emailMode && e.message?.let { it in allowed } == true) e.message else if (emailMode) "No se pudo solicitar el cambio. Verifica el correo e intenta de nuevo." else "No se pudo confirmar la solicitud. Revisa tu cuenta antes de intentar nuevamente."
                    } catch (_: Exception) {
                        feedbackIsError = true
                        feedback = if (emailMode) "No se pudo solicitar el cambio. Verifica el correo e intenta de nuevo."
                            else "No se pudo confirmar la solicitud. Revisa tu cuenta antes de intentar nuevamente."
                    } finally { sending = false }
                }
            }) { Text(if (sending) "Confirmando…" else "Solicitar cambio") }
        },
        dismissButton = { TextButton(enabled = !sending, onClick = { editEmail = null }) { Text("Cancelar") } },
    )
}
