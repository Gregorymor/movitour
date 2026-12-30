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
import com.movitour.driver.data.CentralReceipt

@Composable
internal fun CentralReceiptDialog(receipt:CentralReceipt?,loading:Boolean,onRetry:()->Unit,onClose:()->Unit) {
    val context=LocalContext.current;val navy=Color(0xFF112A49)
    AlertDialog(onDismissRequest=onClose,containerColor=Color.White,titleContentColor=navy,textContentColor=navy,
        title={Text("Recibo · Carrera Central",fontWeight=FontWeight.Bold)},text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(receipt==null){
                    Text("Carrera cerrada correctamente.",fontWeight=FontWeight.Bold)
                    if(loading){CircularProgressIndicator(Modifier.size(24.dp));Text("Consultando recibo confirmado…")}
                    else {Text("No se pudo cargar el recibo. El cierre ya está confirmado; no vuelvas a cerrar la carrera.");TextButton(onClick=onRetry){Text("Reintentar recibo")}}
                }else{
                    Box(Modifier.fillMaxWidth().height(60.dp),contentAlignment=Alignment.Center){Box(Modifier.width(174.dp)){MovitourLogo()}}
                    Text(receipt.reference,fontWeight=FontWeight.Bold)
                    Text("Pasajero · "+receipt.pasajero.orEmpty().ifBlank{"No disponible"})
                    Text("Cierre · "+receipt.dateLabel)
                    receipt.unidad?.takeIf{it.isNotBlank()}?.let{Text("Unidad · "+it)}
                    Surface(color=Color(0xFFE8F4ED),contentColor=Color(0xFF14553C),shape=MaterialTheme.shapes.medium){
                        Column(Modifier.fillMaxWidth().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Text(if(receipt.amountLabel!=null)receipt.amountTitle else "SERVICIO FINALIZADO",fontWeight=FontWeight.Bold)
                            receipt.amountLabel?.let{Text(it,fontSize=38.sp,fontWeight=FontWeight.ExtraBold)}
                            Text(receipt.paymentLabel,fontWeight=FontWeight.SemiBold)
                        }
                    }
                    Text("ORIGEN",fontWeight=FontWeight.Bold);Text(receipt.origen.orEmpty().ifBlank{"No disponible"})
                    Text("DESTINO",fontWeight=FontWeight.Bold);Text(receipt.destino.orEmpty().ifBlank{"No disponible"})
                    if(receipt.prueba)Text("PRUEBA · NO COBRAR",color=Color(0xFF8E2535),fontWeight=FontWeight.Bold)
                    Text("Constancia de servicio · sin valor fiscal",style=MaterialTheme.typography.labelSmall)
                }
            }
        },dismissButton={TextButton(onClick=onClose){Text("Cerrar")}},confirmButton={
            Button(enabled=receipt!=null,onClick={
                if(receipt!=null) try{context.startActivity(Intent.createChooser(centralReceiptShareIntent(context,receipt),"Compartir recibo"))}
                catch(_:Exception){android.widget.Toast.makeText(context,"No se pudo compartir. El recibo se conserva.",android.widget.Toast.LENGTH_LONG).show()}
            },colors=ButtonDefaults.buttonColors(containerColor=navy)){Text("Compartir recibo")}
        })
}
