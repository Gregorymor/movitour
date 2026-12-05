package com.movitour.driver

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository
import com.movitour.driver.ui.DispatchInbox
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
private data class DriverAccess(@SerialName("conductor_id") val driverId: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { DriverApp() } }
    }
}

@Composable
private fun DriverApp() {
    var emailAddress by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    val publicKey = BuildConfig.MOVITOUR_KEY.ifBlank { "sb_publishable_LmiQoEOP9xuBuvcvSZHhIg_xwDYVC61" }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var session by remember { mutableStateOf<Pair<DispatchRideRepository, String>?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val current = session
            if (current != null) {
                DispatchInbox(current.first, current.second)
            } else {
                Text("Movitour Conductores", style = MaterialTheme.typography.headlineSmall)
                Text("Transporte ejecutivo y turismo")
                OutlinedTextField(emailAddress, { emailAddress = it }, label = { Text("Correo") }, singleLine = true)
                OutlinedTextField(secret, { secret = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Ocultar" else "Ver") } })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(enabled = !busy && emailAddress.isNotBlank() && secret.isNotEmpty(), onClick = {
                    busy = true
                    error = null
                    val loginEmail = emailAddress.trim()
                    val loginPassword = secret
                    secret = ""
                    scope.launch {
                        try {
                            val client = createSupabaseClient(
                                supabaseUrl = "https://proqjyarbrwqfzoottng.supabase.co",
                                supabaseKey = publicKey.trim()
                            ) {
                                install(Auth) {
                                    autoLoadFromStorage = false
                                    autoSaveToStorage = false
                                }
                                install(Postgrest)
                            }
                            client.auth.signInWith(Email) {
                                email = loginEmail
                                password = loginPassword
                            }
                            val user = checkNotNull(client.auth.currentUserOrNull())
                            val access = client.from("accesos_conductores")
                                .select(Columns.list("conductor_id")) {
                                    filter {
                                        eq("usuario_id", user.id)
                                        eq("activo", true)
                                    }
                                }.decodeList<DriverAccess>().singleOrNull()
                            if (access == null) {
                                error = "La cuenta necesita un acceso activo de conductor."
                            } else {
                                session = DispatchRideRepository(client) to access.driverId
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "No se pudo abrir la sesión. Revisa tus datos, conexión y acceso de conductor."
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "Ingresando…" else "Ingresar") }
            }
        }
    }
}
