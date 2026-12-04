package com.movitour.conductores

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Pantallas iniciales del prototipo. No consulta ni modifica carreras reales. */
data class CarreraVista(
    val id: String,
    val origen: String,
    val destino: String,
    val estado: String
)

@Composable
fun MovitourConductoresApp() {
    var correo by remember { mutableStateOf("") }
    var clave by remember { mutableStateOf("") }
    var modoDemostracion by remember { mutableStateOf(false) }
    var aceptadas by remember { mutableStateOf(setOf<String>()) }
    val carreras = remember {
        listOf(
            CarreraVista("DEMO-001", "Oficina corporativa", "Aeropuerto", "Asignada"),
            CarreraVista("DEMO-002", "Centro", "Terminal terrestre", "Asignada")
        )
    }

    MaterialTheme {
        Scaffold(topBar = { }) { padding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Movitour Conductores", style = MaterialTheme.typography.headlineMedium)
                if (!modoDemostracion) {
                    Text("Prototipo visual — todavía sin conexión de autenticación")
                    OutlinedTextField(
                        value = correo,
                        onValueChange = { correo = it },
                        label = { Text("Correo electrónico") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = clave,
                        onValueChange = { clave = it },
                        label = { Text("Contraseña") },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = { clave = ""; modoDemostracion = true }) {
                        Text("Ver demostración")
                    }
                } else {
                    Text("Carreras de ejemplo: no son servicios reales")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(carreras) { carrera ->
                            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(carrera.id, style = MaterialTheme.typography.titleMedium)
                                    Text("Origen: ${carrera.origen}")
                                    Text("Destino: ${carrera.destino}")
                                    val aceptada = carrera.id in aceptadas
                                    Text(if (aceptada) "Estado: Aceptada (demo)" else "Estado: ${carrera.estado}")
                                    Button(onClick = { aceptadas = aceptadas + carrera.id }, enabled = !aceptada) {
                                        Text("Aceptar carrera")
                                    }
                                }
                            }
                        }
                    }
                    TextButton(onClick = { modoDemostracion = false }) { Text("Volver") }
                }
            }
        }
    }
}
