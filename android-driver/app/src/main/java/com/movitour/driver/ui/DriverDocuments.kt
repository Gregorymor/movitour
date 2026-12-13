package com.movitour.driver.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

private const val MaxDocumentBytes = 5 * 1024 * 1024
private val photoTypes = arrayOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif")
private val documentTypes = arrayOf("application/pdf", *photoTypes)

internal enum class DriverDocumentSlot(val key: String, val label: String, val photo: Boolean = false) {
    License("licencia", "Licencia"),
    Registration("matricula", "Matrícula"),
    VehiclePhoto("foto_vehiculo", "Foto del vehículo", true),
    DriverPhoto("foto_conductor", "Foto del conductor", true),
    UtilityBill("planilla_servicios", "Planilla de servicios básicos"),
    Resume("curriculum", "Currículum")
}

internal data class DriverDocumentPacket(
    val state: String = "borrador",
    val files: Set<String> = emptySet()
) {
    val editable get() = state == "borrador" || state == "sin_enviar"
    val complete get() = DriverDocumentSlot.entries.all { it.key in files }
}

private class DocumentProblem(message: String) : Exception(message)

private suspend fun readDocument(resolver: ContentResolver, uri: Uri, slot: DriverDocumentSlot): Pair<ByteArray, ContentType> =
    withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw DocumentProblem("Elige un archivo del teléfono.")
        val mime = resolver.getType(uri)?.lowercase(java.util.Locale.ROOT)
        if (mime == null || mime !in (if (slot.photo) photoTypes else documentTypes)) {
            throw DocumentProblem(if (slot.photo) "Elige una foto en JPG, PNG, WebP o HEIC." else "Elige un PDF o una imagen compatible.")
        }
        val output = ByteArrayOutputStream()
        val input = resolver.openInputStream(uri) ?: throw DocumentProblem("No se pudo abrir el archivo.")
        input.use {
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                if (output.size() + count > MaxDocumentBytes) throw DocumentProblem("El archivo supera el límite de 5 MB.")
                output.write(buffer, 0, count)
            }
        }
        val data = output.toByteArray()
        fun prefix(offset: Int, expected: String) = data.size >= offset + expected.length &&
            expected.indices.all { data[offset + it] == expected[it].code.toByte() }
        val actual = when {
            prefix(0, "%PDF-") -> setOf("application/pdf")
            data.size >= 3 && data[0].toInt() == -1 && data[1].toInt() == -40 && data[2].toInt() == -1 -> setOf("image/jpeg")
            data.size >= 8 && data[0].toInt() == -119 && prefix(1, "PNG") -> setOf("image/png")
            prefix(0, "RIFF") && prefix(8, "WEBP") -> setOf("image/webp")
            prefix(4, "ftyp") && listOf("heic","heix","hevc","hevx","mif1","msf1").any { prefix(8,it) } -> setOf("image/heic","image/heif")
            else -> emptySet()
        }
        if (mime !in actual) throw DocumentProblem("El contenido no coincide con el formato del archivo.")
        data to ContentType.parse(mime)
    }

@Composable
internal fun DriverDocumentsScreen(client: SupabaseClient, driverId: String) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var packet by remember(client, driverId) { mutableStateOf<DriverDocumentPacket?>(null) }
    var busy by remember(client, driverId) { mutableStateOf(true) }
    var note by remember(client, driverId) { mutableStateOf<String?>(null) }
    var failed by remember(client, driverId) { mutableStateOf(false) }
    var retry by remember(client, driverId) { mutableIntStateOf(0) }
    var pickedSlot by rememberSaveable(driverId) { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }

    suspend fun readPacket(action: String): DriverDocumentPacket {
        val data = client.postgrest.rpc("movitour_expediente_personal_conductor", buildJsonObject {
            put("p_accion", action)
        }).decodeAs<JsonObject>()
        check((data["conductor_id"] as? JsonPrimitive)?.contentOrNull == driverId)
        val status = (data["estado"] as? JsonPrimitive)?.contentOrNull ?: error("Estado de expediente no disponible")
        val files = (data["archivos"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
        return DriverDocumentPacket(status, files)
    }

    LaunchedEffect(client, driverId, retry) {
        busy = true
        try {
            packet = readPacket("ver")
            if (note == null) failed = false
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true; note = "No se pudo consultar tu expediente." }
        finally { busy = false }
    }

    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val slot = DriverDocumentSlot.entries.firstOrNull { it.key == pickedSlot }
        pickedSlot = null
        if (uri != null && slot != null && !busy && packet?.editable == true) {
            busy = true
            failed = false
            note = null
            scope.launch {
                try {
                    val (bytes,mime) = readDocument(resolver, uri, slot)
                    val draft = readPacket("preparar")
                    packet = draft
                    if (!draft.editable) throw DocumentProblem("El expediente ya está enviado y no se puede cambiar.")
                    client.storage["expedientes-personales-conductores"].upload(driverId + "/" + slot.key, bytes) {
                        contentType = mime
                        upsert = slot.key in draft.files
                    }
                    val saved = readPacket("ver")
                    packet = saved
                    if (slot.key !in saved.files) throw DocumentProblem("No se pudo confirmar el archivo.")
                    note = "Archivo guardado."
                } catch (e: CancellationException) { throw e }
                catch (e: DocumentProblem) { failed = true; note = e.message }
                catch (_: Exception) { failed = true; note = "No se pudo confirmar la carga. Actualiza el expediente antes de reintentar." }
                finally { busy = false }
            }
        }
    }
    DriverDocumentsForm(packet, busy, note, failed,
        onRetry = { failed = false; note = null; retry++ },
        onPick = { slot ->
            pickedSlot = slot.key
            try { chooser.launch(if (slot.photo) photoTypes else documentTypes) }
            catch (_: android.content.ActivityNotFoundException) {
                pickedSlot = null; failed = true; note = "No se encontró una app para elegir el archivo."
            }
        },
        onSend = { confirm = true })
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Enviar a revisión") },
        text = { Text("Administración podrá revisar tus documentos. Después de enviarlos, ya no podrás cambiarlos.") },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        confirmButton = {
            Button(onClick = {
                confirm = false
                if (!busy && packet?.editable == true && packet?.complete == true) {
                    busy = true
                    failed = false
                    note = null
                    scope.launch {
                        try {
                            val submitted = readPacket("enviar")
                            packet = submitted
                            if (submitted.editable) {
                                failed = true; note = "Todavía faltan documentos para enviar el expediente."
                            } else note = "Expediente enviado a revisión."
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed = true; note = "No se pudo confirmar el envío. Actualiza el expediente." }
                        finally { busy = false }
                    }
                }
            }) { Text("Enviar") }
        })
}

@Composable
internal fun DriverDocumentsForm(packet: DriverDocumentPacket?, busy: Boolean, note: String? = null,
    error: Boolean = false, onRetry: () -> Unit, onPick: (DriverDocumentSlot) -> Unit, onSend: () -> Unit) {
    val navy = Color(0xFF112A49)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Mis documentos", style = MaterialTheme.typography.titleLarge, color = navy)
            val received = packet?.files?.size ?: 0
            Text(when (packet?.state) {
                "en_revision" -> "En revisión · Documentos bloqueados"
                "revisado" -> "Revisado · Documentos bloqueados"
                else -> if (packet == null) "Expediente privado" else "$received de 6 documentos · Máximo 5 MB por archivo"
            }, style = MaterialTheme.typography.bodySmall, color = navy)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (packet != null) DriverDocumentSlot.entries.forEach { slot ->
                val saved = slot.key in packet.files
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(slot.label, color = navy, style = MaterialTheme.typography.titleSmall)
                        if (saved) Text("Cargado", style = MaterialTheme.typography.bodySmall, color = Color(0xFF176747))
                    }
                    if (packet.editable) {
                        val action = if (saved) "Reemplazar" else "Subir"
                        OutlinedButton(onClick = { onPick(slot) }, enabled = !busy,
                            modifier = Modifier.semantics { contentDescription = action + " " + slot.label }) { Text(action) }
                    }
                }
            }
            note?.let { Text(it, color = if (error) MaterialTheme.colorScheme.error else navy) }
            if (error) TextButton(enabled = !busy, onClick = onRetry) { Text("Actualizar expediente") }
            if (packet?.editable == true) {
                Button(enabled = !busy && packet.complete, onClick = onSend, modifier = Modifier.fillMaxWidth()) {
                    Text("Enviar a revisión")
                }
            }
        }
    }
}
