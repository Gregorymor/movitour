package com.movitour.driver.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.movitour.driver.data.CentralReceipt

@Composable
internal fun CentralReceiptDialog(receipt:CentralReceipt?,loading:Boolean,onRetry:()->Unit,onClose:()->Unit) {
    val context=LocalContext.current
    val navy=Color(0xFF112A49)
    Dialog(onDismissRequest=onClose) {
        Surface(color=Color.White,contentColor=navy,shape=MaterialTheme.shapes.extraLarge) {
            Column(
                Modifier.widthIn(max=360.dp).fillMaxWidth().padding(24.dp),
                horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(12.dp)
            ) {
                if(receipt==null) {
                    Text("Carrera cerrada correctamente.",fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                    if(loading) {
                        CircularProgressIndicator(Modifier.size(28.dp),color=navy)
                        Text("Consultando recibo confirmado…",textAlign=TextAlign.Center)
                    } else {
                        Text("No se pudo cargar el recibo. El cierre ya está confirmado; no vuelvas a cerrar la carrera.",textAlign=TextAlign.Center)
                        TextButton(onClick=onRetry){Text("Reintentar recibo")}
                    }
                }
                Button(
                    enabled=receipt!=null,
                    onClick={
                        if(receipt!=null) try {
                            context.startActivity(Intent.createChooser(centralReceiptShareIntent(context,receipt),"Compartir recibo"))
                        } catch(_:Exception) {
                            android.widget.Toast.makeText(context,"No se pudo compartir. El recibo se conserva.",android.widget.Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier=Modifier.fillMaxWidth().heightIn(min=52.dp),
                    colors=ButtonDefaults.buttonColors(containerColor=navy)
                ){Text("Compartir recibo",fontWeight=FontWeight.SemiBold)}
                OutlinedButton(onClick=onClose,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){
                    Text("Cerrar",color=navy,fontWeight=FontWeight.SemiBold)
                }
            }
        }
    }
}
