package com.movitour.driver.ui
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository
import kotlinx.coroutines.launch
import android.content.Intent

@Composable
internal fun DriverReferralsScreen(
    repo: DispatchRideRepository,
    onBack: () -> Unit,
    readRecords: suspend () -> List<String> = { repo.referrals() },
    readLinks: suspend () -> List<Pair<String, String>> = { repo.links() },
    saveReferral: suspend (String, String, String) -> Unit = { name, type, contact -> repo.refer(name, type, contact) }
) {
    Button(onClick = onBack) { Text("Volver a En Línea") }
    InlineReferrals(repo, readRecords, readLinks, saveReferral)
    val context = LocalContext.current
    Text("Ingresa con tu cuenta en el portal de Viper para registrar y consultar referidos.")
    Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://viper.moviturs.com/referidos"))) }) {
        Text("Abrir mis referidos")
    }
}

@Composable
fun InlineReferrals(
    repo: DispatchRideRepository,
    readRecords: suspend () -> List<String> = { repo.referrals() },
    readLinks: suspend () -> List<Pair<String, String>> = { repo.links() },
    saveReferral: suspend (String, String, String) -> Unit = { name, type, contact -> repo.refer(name, type, contact) }
) {
    var records by remember { mutableStateOf(listOf<String>()) }
    var links by remember { mutableStateOf(listOf<Pair<String,String>>()) }
    var reload by remember { mutableIntStateOf(0) }
    var name by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("Pasajero") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    LaunchedEffect(repo,reload) {
        failed=false
        try { records = readRecords() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { failed = true }
        try { links = readLinks() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { links = emptyList() }
    }
    val navy = Color(0xFF112A49)
    val soft = Color(0xFFEAF2FB)
    val border = BorderStroke(1.dp, Color(0xFFD8E2EE))
    Card(modifier=Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=navy)) {
        Column(Modifier.padding(14.dp), verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text("Mis referidos",style=MaterialTheme.typography.titleLarge,color=Color.White,fontWeight=FontWeight.Bold)
            Text("Gestiona tus invitaciones y comparte tu enlace.",style=MaterialTheme.typography.bodySmall,color=Color(0xFFD7E7FA))
            links.forEach { (code,token) ->
                Surface(color=Color(0xFF26496B),shape=MaterialTheme.shapes.small) {
                    Text("Tu código: $code",Modifier.padding(horizontal=10.dp,vertical=5.dp),
                        style=MaterialTheme.typography.labelLarge,color=Color.White,fontWeight=FontWeight.SemiBold)
                }
                Button(modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Color.White,contentColor=navy),onClick={
                    val url="https://viper.moviturs.com/referidos#ref="+android.net.Uri.encode(token)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),"Compartir enlace"))
                }) { Text("Compartir enlace") }
            }
        }
    }
    Card(modifier=Modifier.fillMaxWidth(),border=border,colors=CardDefaults.cardColors(containerColor=Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text("Nuevo referido",style=MaterialTheme.typography.titleMedium,color=navy,fontWeight=FontWeight.Bold)
            Text("Registra solo contactos que te autorizaron. Guardar no envía mensajes.",style=MaterialTheme.typography.bodySmall)
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf("Pasajero","Conductor").forEach { t ->
                        FilterChip(type==t,{type=t},{Text(t)},enabled=!busy,modifier=Modifier.weight(1f),
                            colors=FilterChipDefaults.filterChipColors(selectedContainerColor=navy,selectedLabelColor=androidx.compose.ui.graphics.Color.White))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf("Empresa","Directivo").forEach { t ->
                        FilterChip(type==t,{type=t},{Text(t)},enabled=!busy,modifier=Modifier.weight(1f),
                            colors=FilterChipDefaults.filterChipColors(selectedContainerColor=navy,selectedLabelColor=androidx.compose.ui.graphics.Color.White))
                    }
                }
            }
            OutlinedTextField(name,{name=it.take(120)},Modifier.fillMaxWidth(),label={Text("Nombre")},enabled=!busy,singleLine=true)
            OutlinedTextField(contact,{contact=it.trim().take(200)},Modifier.fillMaxWidth(),label={Text("Correo o WhatsApp +593")},enabled=!busy,singleLine=true)
            Button(modifier=Modifier.fillMaxWidth(), colors=ButtonDefaults.buttonColors(containerColor=navy, contentColor=Color.White), enabled=!busy && name.trim().length>=2 && (android.util.Patterns.EMAIL_ADDRESS.matcher(contact).matches() || contact.matches(Regex("[+]5939[0-9]{8}"))),onClick={
                busy=true
                scope.launch {
                    try {
                        saveReferral(name.trim(),type,contact.lowercase())
                        name="";contact="";message="Guardado · Pendiente de revisión";reload++
                    } catch(e:kotlinx.coroutines.CancellationException){ throw e }
                      catch(_:Exception){message="No se confirmó el registro. Actualiza la lista antes de repetir."}
                    finally {busy=false}
                }
            }) { Text("Guardar referido") }
        
            if(message.isNotEmpty()) Text(message)
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Text("Registros recientes (${records.size})",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=navy,fontWeight=FontWeight.Bold)
        TextButton(onClick={reload++}) { Text(if(failed) "Reintentar" else "Actualizar") }
    }
    if (failed) Text("No se pudieron consultar los registros.",style=MaterialTheme.typography.bodySmall)
    if(records.isEmpty() && !failed) Text("Aún no hay referidos para mostrar.")
    records.forEach {
        Card(modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=soft)) {
            Text(it,Modifier.padding(12.dp),color=navy)
        }
    }
}