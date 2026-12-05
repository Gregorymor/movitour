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
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository
import com.movitour.driver.ui.DispatchInbox
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
private data class DriverAccess(@SerialName("id") val driverId: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF112A49), secondary = Color(0xFFFFCF27), background = Color(0xFFF3F6FA), surface = Color.White)) { DriverApp() } }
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
    var logoutAction by remember { mutableStateOf<(suspend () -> Unit)?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(topBar = {
        if (session != null) {
            Surface(color = Color(0xFF112A49), contentColor = Color.White) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Mi cuenta", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { confirmLogout = true }, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFFFCF27))) { Text("Cerrar sesión") }
                }
            }
        }
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxWidth().padding(20.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val current = session
            if (current != null) {
                DispatchInbox(current.first, current.second)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (confirmLogout) AlertDialog(onDismissRequest = { confirmLogout = false }, title = { Text("Cerrar sesión") }, text = { Text("Confirma que deseas salir de tu cuenta.") }, confirmButton = { TextButton(onClick = { confirmLogout = false; busy = true; error = null; scope.launch { try { logoutAction?.invoke(); session = null; logoutAction = null; secret = "" } catch (cancelled: CancellationException) { throw cancelled } catch (ex: Exception) { error = "No se pudo cerrar la sesión. Intenta nuevamente." } finally { busy = false } } }) { Text("Cerrar sesión") } }, dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Cancelar") } })
            } else {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF112A49))) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        com.movitour.driver.ui.MovitourLogo()
                        Text("Transporte ejecutivo y turismo", color = Color.White, textAlign = TextAlign.Center)
                        Text("OPTIMUSTRANS S. A.", color = Color(0xFFFFCF27), style = MaterialTheme.typography.labelLarge)
                    }
                }
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Bienvenido", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF112A49))
                Text("Ingresa a tu portal de conductor.")
                OutlinedTextField(emailAddress, { emailAddress = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Correo electrónico") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(secret, { secret = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Contraseña") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), visualTransformation = if (showPassword) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Ocultar" else "Ver") } })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val context = androidx.compose.ui.platform.LocalContext.current
                TextButton(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://moviturs.com/conductores.html"))) }) { Text("Recuperar contraseña / acceso web") }
                Button(modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFCF27), contentColor = Color(0xFF112A49), disabledContainerColor = Color(0xFFFFE8A0), disabledContentColor = Color(0xFF48566A)), enabled = !busy && emailAddress.isNotBlank() && secret.isNotEmpty(), onClick = {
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
                            val access = client.postgrest.rpc("movitour_conductor", buildJsonObject {
                                put("accion", "resumen")
                                put("datos", buildJsonObject { put("modo", "portal") })
                            }).decodeAs<DriverAccess>()
                            if (access == null) {
                                error = "La cuenta necesita un acceso activo de conductor."
                            } else {
                                secret = ""
                                logoutAction = { client.auth.signOut() }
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
                }) { Text(if (busy) "Ingresando…" else "Iniciar sesión", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
                    }
                }
                Text("Acceso seguro · Alfa 0.1", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
