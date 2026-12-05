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
                val context = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://moviturs.com/conductores.html"))) }) { Text("Recuperar contraseña / acceso web") }
                Button(enabled = !busy && emailAddress.isNotBlank() && secret.isNotEmpty(), onClick = {
                    busy = true
                    error = null
                    val loginEmail = emailAddress.trim()
                    val loginPassword = secret
                    scope.launch {
                        var authenticated = false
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
                            authenticated = true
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
                                secret = ""
                                session = DispatchRideRepository(client) to access.driverId
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (ex: Exception) {
                            val detail = ex.message.orEmpty().lowercase()
                            error = when {
                                authenticated -> "Contraseña aceptada, pero no se pudo verificar el acceso de conductor. Contacta al administrador."
                                "invalid_credentials" in detail || "invalid login credentials" in detail -> "Correo o contraseña incorrectos."
                                "email_not_confirmed" in detail || "email not confirmed" in detail -> "Confirma tu correo antes de ingresar."
                                else -> "No se pudo autenticar. Comprueba la conexión o intenta ingresar en el portal web."
                            }
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "Ingresando…" else "Ingresar") }
            }
        }
    }
}
