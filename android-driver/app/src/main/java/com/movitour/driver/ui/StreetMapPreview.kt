package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import java.util.Locale

/** Diagnostic map only. The map provider receives the requested geographic area. */
@Composable
fun StreetMapPreview(location: Location) {
    var enabled by remember { mutableStateOf(false) }
    Text("Mapa de calles · prueba", style = MaterialTheme.typography.titleMedium)
    Text("Al activar el mapa, OpenStreetMap recibe el área aproximada de consulta. No se envían datos del pasajero.", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { enabled = !enabled }) {
        Text(if (enabled) "Cerrar mapa" else "Mostrar mapa de calles")
    }
    if (!enabled) return
    val lat = location.latitude.coerceIn(-85.0, 85.0)
    val lon = location.longitude.coerceIn(-179.99, 179.99)
    val url = remember(lat, lon) {
        String.format(Locale.US, "https://www.openstreetmap.org/export/embed.html?bbox=%.5f%%2C%.5f%%2C%.5f%%2C%.5f&layer=mapnik&marker=%.5f%%2C%.5f", lon - .004, lat - .004, lon + .004, lat + .004, lat, lon)
    }
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(300.dp),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                }
                tag = url
                loadUrl(url)
            }
        },
        update = { view ->
            if (view.tag != url) {
                view.tag = url
                view.loadUrl(url)
            }
        },
        onRelease = { view -> view.stopLoading(); view.destroy() }
    )
    Text("© OpenStreetMap contributors · vista experimental, no usar como guía de conducción.", style = MaterialTheme.typography.bodySmall)
}
