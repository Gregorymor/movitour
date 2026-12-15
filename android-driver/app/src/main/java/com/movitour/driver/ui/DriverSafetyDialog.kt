package com.movitour.driver.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

@Composable
internal fun DriverSafetyDialog(
    onDismiss: () -> Unit,
    onContactDispatch: () -> Unit,
    launchDialer: (Intent) -> Unit,
    sendFleetSafetyAlert: (suspend () -> Boolean)? = null,
) {
    var dialerUnavailable by remember { mutableStateOf(false) }
    var confirmFleet by remember { mutableStateOf(false) }
    var sendingFleet by remember { mutableStateOf(false) }
    var fleetStatus by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!sendingFleet) onDismiss() },
        title = { Text("Seguridad y emergencias") },
        icon = { Icon(Icons.Outlined.Security, contentDescription = null) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Si hay peligro inmediato o necesitas a la Policía, llama al ECU 911.")
                Button(
                    onClick = {
                        dialerUnavailable = try {
                            // Prefill Android's dialer. Viper never places the call itself.
                            launchDialer(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", "911", null)))
                            false
                        } catch (_: ActivityNotFoundException) {
                            true
                        } catch (_: SecurityException) {
                            true
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Outlined.Phone, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Llamar al 911", fontWeight = FontWeight.Bold)
                }
                if (dialerUnavailable) {
                    Text("No se pudo abrir el teléfono. Marca 911 manualmente o usa otro teléfono.",
                        color = MaterialTheme.colorScheme.error)
                } else {
                    Text("Se abre el teléfono con el 911 listo para marcar.", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                OutlinedButton(
                    onClick = onContactDispatch,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Chat, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Avisar a Despacho")
                }
                Text("Abre el chat interno. No notifica al ECU 911.", style = MaterialTheme.typography.bodySmall)
                if (sendFleetSafetyAlert != null) {
                    HorizontalDivider()
                    if (!confirmFleet) {
                        OutlinedButton(onClick = { confirmFleet = true; fleetStatus = null },
                            enabled = !sendingFleet, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text("Avisar a la flota") }
                    } else {
                        Text("Envía un aviso sin tu nombre ni ubicación a los conductores que tienen Viper abierto. No sustituye la llamada al 911.",
                            style = MaterialTheme.typography.bodySmall)
                        Button(onClick = {
                            if (!sendingFleet) {
                                sendingFleet = true
                                fleetStatus = null
                                scope.launch {
                                    try {
                                        val created = withTimeout(9_000L) { sendFleetSafetyAlert() }
                                        confirmFleet = false
                                        fleetStatus = if (created) "Aviso publicado. Viper no confirma quién lo recibió."
                                            else "Ya publicaste un aviso hace poco. No se envió otro."
                                    } catch (_: TimeoutCancellationException) {
                                        fleetStatus = "Viper no confirmó el aviso. Puedes volver a intentar."
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                      catch (_: Exception) {
                                        fleetStatus = "No se pudo confirmar el aviso a la flota. En una emergencia, llama al 911."
                                    } finally { sendingFleet = false }
                                }
                            }
                        }, enabled = !sendingFleet, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text(if (sendingFleet) "Confirmando…" else "Confirmar aviso") }
                        TextButton(onClick = { confirmFleet = false }, enabled = !sendingFleet) { Text("No enviar") }
                    }
                    fleetStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !sendingFleet) { Text("Cerrar") } },
    )
}
