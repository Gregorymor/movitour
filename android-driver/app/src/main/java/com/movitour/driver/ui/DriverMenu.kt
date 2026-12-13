package com.movitour.driver.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.ImageBitmap
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class DriverDestination(val title: String, val symbol: ImageVector) {
    Online("Carreras en línea", Icons.Outlined.DirectionsCar),
    Home("Inicio", Icons.Outlined.Home),
    Assigned("Mis carreras", Icons.Outlined.Assignment),
    History("Historial", Icons.Outlined.History),
    Profile("Mi perfil", Icons.Outlined.Badge),
    Account("Mi cuenta", Icons.Outlined.Person),
    Referrals("Mis referidos", Icons.Outlined.GroupAdd),
    Alerts("Notificaciones", Icons.Outlined.Notifications),
    Logout("Cerrar sesión", Icons.Outlined.Logout)
}

@Composable
internal fun DriverTopBar(openMenu: () -> Unit) {
    Surface(color = Color(0xFF112A49), contentColor = Color.White) {
        BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)) {
            val logoWidth = minOf(112.dp, maxWidth * 0.28f)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    TextButton(onClick = openMenu, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Outlined.Menu, null, tint = Color(0xFFFFCF27))
                        Spacer(Modifier.width(4.dp))
                        Text("Menú", color = Color(0xFFFFCF27), fontWeight = FontWeight.Bold)
                    }
                }
                Box(Modifier.width(logoWidth).padding(horizontal = 3.dp)) {
                    MovitourLogo()
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Text("Conductor", style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun DriverDrawer(current: DriverDestination, enabled: Boolean, client: SupabaseClient?,
                         driverId: String?, onSelect: (DriverDestination) -> Unit,
                         content: @Composable (() -> Unit) -> Unit) {
    if (!enabled) { content({}); return }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val navy = Color(0xFF112A49)
    val gold = Color(0xFFFFCF27)
    var name by remember(client, driverId) { mutableStateOf("Conductor") }
    var rating by remember(client, driverId) { mutableStateOf<String?>(null) }
    var photo by remember(client, driverId) { mutableStateOf<ImageBitmap?>(null) }
    var request by remember { mutableStateOf<String?>(null) }
    var social by remember(client) { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(client, driverId, drawer.isOpen) {
        if (client == null || !drawer.isOpen) return@LaunchedEffect
        try {
            val meta = client.postgrest.rpc("mv_menu_conductor").decodeAs<JsonObject>()
            social = meta
            val count = meta.label("votos")?.toIntOrNull() ?: 0
            rating = meta.label("promedio")?.toDoubleOrNull()?.takeIf { count > 0 && it in 1.0..5.0 }
                ?.let { "%.1f".format(it) + " ($count)" }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
          catch (_: Exception) { /* Leave the menu usable offline. */ }
    }
    LaunchedEffect(client, driverId) {
        if (client == null || driverId == null) return@LaunchedEffect
        try {
            val data = client.postgrest.rpc("movitour_conductor", buildJsonObject {
                put("accion", "resumen")
                put("datos", buildJsonObject { put("modo", "portal") })
            }).decodeAs<JsonObject>()
            if (data.label("id") != driverId) return@LaunchedEffect
            name = data.label("nombre") ?: name
            data.label("foto_perfil")?.let { photo = loadPortrait(client, it) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
          catch (_: Exception) { /* Profile remains accessible for retry. */ }
    }
    fun go(dest: DriverDestination) {
        scope.launch { drawer.close(); onSelect(dest) }
    }
    fun launchIntent(intent: Intent) {
        try { context.startActivity(intent) }
        catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "Sin aplicación compatible. Contacta a cmovitour@gmail.com", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    request?.let { service ->
        var detail by remember(service) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { request = null }, title = { Text(service) }, text = {
            Column {
                Text("Consulta por correo a Movitour. Podrás revisar el mensaje antes de enviarlo. La reserva requiere confirmación.")
                OutlinedTextField(value = detail, onValueChange = { detail = it.take(500) },
                    label = { Text("Origen, destino y fecha") }, maxLines = 4)
            }
        }, confirmButton = {
            TextButton(onClick = {
                launchIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:cmovitour@gmail.com?subject=" +
                    Uri.encode("Consulta · " + service) + "&body=" + Uri.encode(detail))))
            }) { Text("Preparar correo") }
        }, dismissButton = { TextButton(onClick = { request = null }) { Text("Volver") } })
    }
    ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen,
        scrimColor = navy.copy(alpha = 0.5f), drawerContent = {
        ModalDrawerSheet(drawerContainerColor = Color.White, drawerContentColor = navy,
            modifier = Modifier.fillMaxWidth(0.86f).widthIn(max = 360.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().clickable { go(DriverDestination.Profile) }
                    .padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    val avatar = Modifier.size(54.dp).clip(CircleShape).background(navy)
                    photo?.let { Image(it, null, avatar, contentScale = ContentScale.Crop) }
                        ?: Box(avatar, contentAlignment = Alignment.Center) { Text(name.take(1).uppercase(), color = gold, fontSize = 24.sp) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Star, null, tint = Color(0xFFE6A300), modifier = Modifier.size(17.dp))
                            Text(rating ?: if (social == null) "Mi perfil" else "Sin calificaciones", fontSize = 13.sp, color = Color(0xFF50647B))
                        }
                    }
                    Icon(Icons.Outlined.ChevronRight, "Ver perfil")
                }
                HorizontalDivider()
                @Composable fun entry(title: String, icon: ImageVector, dest: DriverDestination? = null,
                                      action: () -> Unit = { dest?.let { go(it) } }) {
                    val active = current == dest
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(12.dp)).background(if (active) navy else Color.White)
                        .semantics { selected = active }.clickable(onClick = action)
                        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, tint = if (active) gold else Color(0xFF586D86))
                        Spacer(Modifier.width(16.dp))
                        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (active) gold else navy)
                    }
                }
                entry("Ciudad · Carreras en línea", Icons.Outlined.DirectionsCar, DriverDestination.Online)
                entry("Mis carreras", Icons.Outlined.Assignment, DriverDestination.Assigned)
                entry("Mi perfil", Icons.Outlined.Badge, DriverDestination.Profile)
                entry("Cartera · Mi cuenta", Icons.Outlined.AccountBalanceWallet, DriverDestination.Account)
                entry("Notificaciones", Icons.Outlined.Notifications, DriverDestination.Alerts)
                entry("Historial", Icons.Outlined.History, DriverDestination.History)
                entry("Inicio", Icons.Outlined.Home, DriverDestination.Home)
                HorizontalDivider(Modifier.padding(12.dp))
                entry("Seguridad", Icons.Outlined.Security) {
                    launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://viper.moviturs.com/conductores.html")))
                }
                entry("Configuración", Icons.Outlined.Settings) {
                    launchIntent(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
                }
                entry("Soporte", Icons.Outlined.HeadsetMic) {
                    launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://viper.moviturs.com/contacto-movitour.html")))
                }
                entry("Registro en línea", Icons.Outlined.Description) { go(DriverDestination.Profile) }
                entry("Invitar a un amigo · Mis referidos", Icons.Outlined.CardGiftcard, DriverDestination.Referrals)
                entry("Cerrar sesión", Icons.Outlined.Logout, DriverDestination.Logout)
            }
            HorizontalDivider()
            Button(onClick = { request = "Modo pasajero" }, modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp).heightIn(min = 50.dp),
                shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = gold, contentColor = navy)) {
                Text("Modo pasajero · Consultar", fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            for (network in listOf("Facebook","Instagram")) {
                val handle = social?.label(network.lowercase())?.takeIf { it.matches(Regex("[A-Za-z0-9._]{1,60}")) && it != "." && it != ".." }
                if (handle != null) TextButton(onClick = {
                    launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://www." + network.lowercase() + ".com/" + handle + "/")))
                }) { Text(network, color = navy) }
            }
            TextButton(onClick = {
                launchIntent(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "Movitour · Transporte ejecutivo y turismo https://viper.moviturs.com/contacto-movitour.html"), "Compartir Movitour"))
            }) {
                Icon(Icons.Outlined.Share, "Compartir Movitour", tint = navy)
                if (social?.label("facebook") == null && social?.label("instagram") == null) Text("  Compartir en redes", color = navy)
            }
            }
        }
    }) {
        content { scope.launch { drawer.open() } }
        androidx.activity.compose.BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
    }
}
