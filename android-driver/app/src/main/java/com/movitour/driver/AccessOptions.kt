package com.movitour.driver

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AccessOptions(
    quick: QuickAccess, publicKey: String, busy: Boolean, enroll: Boolean,
    choose: (Boolean) -> Unit, enter: (String?, String?, String?) -> Unit
) {
    var saved by remember { mutableStateOf(quick.exists()) }
    var info by remember { mutableStateOf(!saved && !enroll && quick.supported()) }
    var unavailable by remember { mutableStateOf(false) }
    var whatsapp by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var prompting by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !busy && !prompting, modifier = Modifier.weight(1f),
            onClick = {
                if (!saved) info = true
                else {
                    prompting = true
                    quick.unlock { token ->
                        prompting = false
                        if (token == null) message = "Acceso cancelado o no disponible. Puedes usar tu correo."
                        else enter(token,null,null)
                    }
                }
            }) {
            Icon(Icons.Outlined.Fingerprint, null, Modifier.size(22.dp))
            Text(if (enroll) " Al ingresar" else " Huella")
        }
        OutlinedButton(enabled = !busy && !prompting, modifier = Modifier.weight(1f),
            onClick = { whatsapp = true }) { Text("WhatsApp") }
    }
    if (saved) TextButton(enabled = !busy && !prompting, onClick = {
        quick.clear()
        saved = false
        message = "Acceso rápido eliminado de este teléfono."
    }) { Text("Quitar acceso con huella") }
    if (enroll) Text("Se activará al verificar tu cuenta. Al cerrar sesión se elimina el acceso rápido.")
    if (message.isNotBlank()) Text(message)
    if (info) AlertDialog(
        onDismissRequest = { info = false },
        icon = { Icon(Icons.Outlined.Fingerprint, null, Modifier.size(64.dp)) },
        title = { Text(if (unavailable) "Huella no disponible" else "Ingreso rápido y seguro") },
        text = { Text(if (unavailable) "Configura una huella o biometría fuerte en Ajustes de Android y vuelve a intentarlo."
            else "Primero ingresa con tu cuenta de conductor. Después podrás volver a entrar con la huella o el rostro compatible de este teléfono. Android verifica tu identidad. Movitour no guarda tus datos biométricos.\n\nActívalo solo en tu teléfono personal. Cualquier huella registrada podrá abrir tu sesión.") },
        confirmButton = { Button(onClick = {
            unavailable = !quick.supported()
            if (!unavailable) { choose(true); info = false }
        }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFCF27),contentColor = Color(0xFF112A49))) {
            Text(if (unavailable) "Intentar de nuevo" else "Activar al ingresar")
        } },
        dismissButton = { TextButton(onClick = { choose(false); info = false }) { Text("Omitir") } }
    )
    if (whatsapp) WhatsAppAccess(publicKey, { whatsapp = false }) { phone, code ->
        whatsapp = false
        enter(null,phone,code)
    }
}

@Composable
private fun WhatsAppAccess(key: String, dismiss: () -> Unit, verify: (String,String) -> Unit) {
    val scope = rememberCoroutineScope()
    var phone by remember { mutableStateOf("+593") }
    var code by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var wait by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf("") }
    LaunchedEffect(wait) { if (wait > 0) { kotlinx.coroutines.delay(1000); wait-- } }
    fun send() {
        sending = true
        notice = ""
        scope.launch {
            try {
                if (requestWhatsApp(phone,key)) {
                    wait = 60
                    code = ""
                    sent = true
                } else notice = "WhatsApp aún no está habilitado en Movitour. Ingresa con tu correo."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice = "No se pudo solicitar el código. Revisa el número o usa tu correo." }
            finally { sending = false }
        }
    }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(if (sent) "Ingresa el código" else "Acceso por WhatsApp") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sent) {
                    Text("Revisa el WhatsApp de $phone. Nunca compartas tu código.")
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) },
                        label = { Text("Código de 6 dígitos") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    TextButton(enabled = wait == 0 && !sending, onClick = { send() }) {
                        Text(if (wait > 0) "Reenviar en $wait s" else "Reenviar código")
                    }
                } else {
                    Text("Usa el teléfono verificado de tu cuenta de conductor, con el código de país.")
                    OutlinedTextField(phone, { phone = "+" + it.filter(Char::isDigit).take(15) },
                        enabled = !sending, label = { Text("Teléfono") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                }
                if (notice.isNotBlank()) Text(notice,color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { Button(enabled = !sending && (if (sent) code.length == 6 else phone.length >= 9),
            onClick = { if (sent) verify(phone,code) else send() }) {
            Text(if (sending) "Solicitando…" else if (sent) "Verificar" else "Enviar código")
        } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Volver") } }
    )
}
