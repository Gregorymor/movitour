package com.movitour.driver.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movitour.driver.data.StreetReceipt

internal fun streetReceiptShareIntent(receipt: StreetReceipt): Intent =
    Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT,"Movitour · Recibo Carrera Calle "+receipt.reference)
        .putExtra(Intent.EXTRA_TEXT,receipt.shareText())

@Composable
internal fun StreetReceiptDialog(receipt: StreetReceipt, onClose: () -> Unit) {
    val context=LocalContext.current
    val navy=Color(0xFF112A49)
    AlertDialog(onDismissRequest=onClose,containerColor=Color.White,titleContentColor=navy,textContentColor=navy,
        title={ Text("Recibo · Carrera Calle",fontWeight=FontWeight.Bold) },
        text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Surface(color=navy,contentColor=Color.White,shape=MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text("MOVITOUR · VIPER",fontWeight=FontWeight.Bold)
                        Text("CARRERA CALLE",color=Color(0xFFFFCF27),fontWeight=FontWeight.Bold)
                        Text("N.º "+receipt.reference,style=MaterialTheme.typography.labelMedium)
                    }
                }
                Text(receipt.dateLabel,fontWeight=FontWeight.Medium)
                Text("Unidad · "+receipt.unit)
                Surface(color=Color(0xFFE8F4ED),contentColor=Color(0xFF14553C),shape=MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Text("IMPORTE DE PRUEBA",fontWeight=FontWeight.Bold)
                        Text("$"+receipt.amount,fontSize=38.sp,fontWeight=FontWeight.ExtraBold)
                        Text("Efectivo · Referencial")
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("Distancia"); Text(receipt.distance+" km",fontWeight=FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("Espera"); Text(receipt.minutes.toString()+" min",fontWeight=FontWeight.Bold)
                }
                Text(if(receipt.partial) "Medición parcial" else "Medición registrada",style=MaterialTheme.typography.labelMedium)
                HorizontalDivider()
                Text("PRUEBA · NO COBRAR · SIN VALOR FISCAL",color=Color(0xFF8E2535),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelSmall)
            }
        },dismissButton={ TextButton(onClick=onClose){Text("Cerrar")} },
        confirmButton={ Button(onClick={
            try { context.startActivity(Intent.createChooser(streetReceiptShareIntent(receipt),"Compartir recibo")) }
            catch (_:android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(context,"No hay una aplicación para compartir.",android.widget.Toast.LENGTH_SHORT).show()
            }
        },colors=ButtonDefaults.buttonColors(containerColor=navy)){Text("Compartir recibo")} })
}
