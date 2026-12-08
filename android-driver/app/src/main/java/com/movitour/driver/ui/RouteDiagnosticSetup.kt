package com.movitour.driver.ui

import android.location.Location
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.movitour.driver.data.RoutePoint
import com.movitour.driver.data.RouteService

/** No default routing provider or real passenger data. Configure an authorized test endpoint. */
@Composable
fun RouteDiagnosticSetup(fix: Location) {
    var endpoint by remember { mutableStateOf("") }
    var latitude by remember { mutableStateOf("") }
    var longitude by remember { mutableStateOf("") }
    var config by remember { mutableStateOf<Pair<String, RoutePoint>?>(null) }
    var error by remember { mutableStateOf(false) }
    Text("Configuración de ruta de prueba", style = MaterialTheme.typography.titleMedium)
    if (config == null) {
        OutlinedTextField(endpoint, { endpoint = it; error = false }, label = { Text("Proveedor HTTPS autorizado") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(latitude, { latitude = it; error = false }, label = { Text("Latitud de prueba") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(longitude, { longitude = it; error = false }, label = { Text("Longitud de prueba") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            config = runCatching {
                val url = endpoint.trim()
                RouteService(url)
                url to RoutePoint(latitude.toDouble(), longitude.toDouble())
            }.getOrNull()
            error = config == null
        }) { Text("Preparar ruta de prueba") }
        if (error) Text("Verifica el proveedor HTTPS y las coordenadas.", color = MaterialTheme.colorScheme.error)
    } else {
        OutlinedButton(onClick = { config = null }) { Text("Cambiar configuración") }
        config?.let { LiveRoutePreview(fix, it.first, it.second) }
    }
}
