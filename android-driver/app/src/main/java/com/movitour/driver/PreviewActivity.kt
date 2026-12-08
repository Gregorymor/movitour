package com.movitour.driver

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.movitour.driver.ui.DriverLocationPanel

/** Separate diagnostic application. It does not replace the production driver app. */
class PreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF164B79))) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.safeDrawingPadding().padding(20.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text("Movitour", style = MaterialTheme.typography.headlineLarge)
                        Text("Transporte ejecutivo y turismo")
                        HorizontalDivider()
                        Text("Prueba técnica · GPS", style = MaterialTheme.typography.titleLarge)
                        Text("Esta versión de diagnóstico no recibe carreras reales ni transmite ubicaciones.")
                        DriverLocationPanel()
                    }
                }
            }
        }
    }
}
