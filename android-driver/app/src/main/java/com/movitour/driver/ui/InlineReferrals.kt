package com.movitour.driver.ui
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository
import kotlinx.coroutines.launch
import android.content.Intent

@Composable
fun InlineReferrals(repo:DispatchRideRepository) {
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
        runCatching { repo.referrals() }.onSuccess { records=it }.onFailure { failed=true }
        links=runCatching { repo.links() }.getOrDefault(emptyList())
    }
    Text("Mis referidos",style=MaterialTheme.typography.titleLarge)
    links.forEach { (code,token) ->
        OutlinedButton(onClick={
            val url="https://viper.moviturs.com/referidos#ref="+android.net.Uri.encode(token)
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),"Compartir enlace"))
        }) { Text("Compartir enlace · $code") }
    }
    Text("Registra solo contactos que te autorizaron. Guardar no envía mensajes.")
    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        listOf("Pasajero","Conductor","Empresa").forEach { t ->
            FilterChip(type==t,{type=t},{Text(t,style=MaterialTheme.typography.labelSmall)},enabled=!busy)
        }
    }
    OutlinedTextField(name,{name=it.take(120)},Modifier.fillMaxWidth(),label={Text("Nombre")},enabled=!busy,singleLine=true)
    OutlinedTextField(contact,{contact=it.trim().take(200)},Modifier.fillMaxWidth(),label={Text("Correo o WhatsApp +593")},enabled=!busy,singleLine=true)
    Button(enabled=!busy && name.trim().length>=2 && (android.util.Patterns.EMAIL_ADDRESS.matcher(contact).matches() || contact.matches(Regex("[+]5939[0-9]{8}"))),onClick={
        busy=true
        scope.launch {
            try {
                repo.refer(name.trim(),type,contact.lowercase())
                name="";contact="";message="Guardado · Pendiente de revisión";reload++
            } catch(e:kotlinx.coroutines.CancellationException){ throw e }
              catch(_:Exception){message="No se confirmó el registro. Actualiza la lista antes de repetir."}
            finally {busy=false}
        }
    }) { Text("Guardar referido") }
    if(message.isNotEmpty()) Text(message)
    TextButton(onClick={reload++}) {Text(if(failed) "No se pudo consultar · Reintentar" else "Actualizar últimos registros")}
    records.forEach { Text(it);HorizontalDivider() }
}
