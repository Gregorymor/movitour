package com.movitour.driver.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.Duration
import kotlinx.coroutines.delay
import java.util.Locale

internal fun segundosPausaRestantes(hasta:Instant?,ahora:Instant):Long? = hasta?.let{ ((Duration.between(ahora,it).toMillis().coerceAtLeast(0L)+999L)/1000L) }
internal fun relojPausa(segundos:Long):String=String.format(Locale.US,"%02d:%02d",segundos/60,segundos%60)

@Composable
internal fun DriverPausePicker(paused: Boolean, until: Instant?, busy: Boolean, error: String?,
    onDismiss: () -> Unit, onSubmit: (Int) -> Unit) {
    var selected by remember { mutableStateOf(15) }
    var custom by remember { mutableStateOf("") }
    var editing by remember(paused) { mutableStateOf(!paused) }
    val minutes = if (selected == 0) custom.toIntOrNull()?.takeIf { it in 1..240 } else selected
    val clock = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("America/Guayaquil")) }
    val navy=Color(0xFF112A49)
    val gold=Color(0xFFFFCF27)
    val pausaNaranja=Color(0xFFFFEAD0)
    val pausaTexto=Color(0xFF713C11)
    var ahora by remember(paused,until){mutableStateOf(Instant.now())}
    LaunchedEffect(paused,until){if(paused&&until!=null){while(true){ahora=Instant.now();delay(1000L)}}}
    val restantes=segundosPausaRestantes(until,ahora)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor=Color.White,
        title = { Surface(color=if(paused)pausaNaranja else Color.Transparent,shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth()){Text(if (paused) "EN PAUSA" else "VUELVO",color=if(paused)pausaTexto else navy,fontSize=28.sp,fontWeight=FontWeight.ExtraBold,modifier=Modifier.fillMaxWidth().padding(vertical=10.dp),textAlign=TextAlign.Center)} },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (paused) Surface(color=pausaNaranja,shape=MaterialTheme.shapes.medium,modifier=Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp),horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){Text("TIEMPO RESTANTE",color=pausaTexto,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelLarge);Text(restantes?.let(::relojPausa)?:"—:—",color=pausaTexto,fontSize=38.sp,fontWeight=FontWeight.ExtraBold);if(until!=null)Text(if(restantes==0L)"Confirmando regreso…" else "Regreso previsto: "+clock.format(until),color=pausaTexto,fontWeight=FontWeight.Medium) else Text("Esperando confirmación de Central",color=pausaTexto)} }
                Text("Durante la pausa no recibirás ofertas. Despacho verá tu hora de regreso.")
                if (paused && !editing) {
                    OutlinedButton(onClick = { editing = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min=48.dp),colors=ButtonDefaults.outlinedButtonColors(containerColor=pausaNaranja,contentColor=pausaTexto),border=androidx.compose.foundation.BorderStroke(1.5.dp,Color(0xFFD58A39))) {
                        Text("CAMBIAR DURACIÓN",fontSize=16.sp,fontWeight=FontWeight.ExtraBold)
                    }
                }
                if (editing) {
                    Text(if(paused)"NUEVA DURACIÓN DESDE AHORA (MIN)" else "MINUTOS",color=navy,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelLarge)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val columns=if(maxWidth<240.dp || LocalDensity.current.fontScale>1.3f)2 else 4
                        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf(10,15,20,30).chunked(columns).forEach { row ->
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    row.forEach { n -> FilterChip(selected=selected==n,onClick={selected=n},label={Text(n.toString(),fontSize=22.sp,fontWeight=FontWeight.ExtraBold,modifier=Modifier.fillMaxWidth(),textAlign=TextAlign.Center)},enabled=!busy,modifier=Modifier.weight(1f).heightIn(min=48.dp),colors=FilterChipDefaults.filterChipColors(labelColor=navy,selectedContainerColor=navy,selectedLabelColor=gold)) }
                                }
                            }
                        }
                    }
                    TextButton(onClick = { selected = 0 }, enabled = !busy) { Text("Otro tiempo") }
                    if (selected == 0) OutlinedTextField(value = custom, onValueChange = { custom = it.filter { c -> c in '0'..'9' }.take(3) },
                        label = { Text("Minutos (1 a 240)") }, textStyle=MaterialTheme.typography.titleLarge.copy(fontWeight=FontWeight.Bold,color=navy),enabled = !busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (paused) Button(onClick = { minutes?.let(onSubmit) },
                        enabled = !busy && minutes != null, modifier = Modifier.fillMaxWidth().heightIn(min=48.dp),colors=ButtonDefaults.buttonColors(containerColor=navy,contentColor=Color.White)) {
                        Text("GUARDAR NUEVA DURACIÓN",fontSize=15.sp,fontWeight=FontWeight.Bold)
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
