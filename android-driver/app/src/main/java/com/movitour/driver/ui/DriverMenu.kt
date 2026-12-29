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
    Assigned("Carreras asignadas", Icons.Outlined.Assignment),
    Completed("Mis carreras", Icons.Outlined.Assignment),
    History("Historial", Icons.Outlined.History),
    Profile("Mi perfil", Icons.Outlined.Badge),
    Account("Mi cuenta", Icons.Outlined.Person),
    Referrals("Mis referidos", Icons.Outlined.GroupAdd),
    Passenger("Modo pasajero", Icons.Outlined.Person),
    Chat("Chat", Icons.Outlined.Chat),
    PassengerChat("Chat de pasajero", Icons.Outlined.Chat),
    Alerts("Notificaciones", Icons.Outlined.Notifications),
    Logout("Cerrar sesión", Icons.Outlined.Logout)
}

@Composable
internal fun DriverTopBar(openMenu: () -> Unit, passenger: Boolean = false) {
    Surface(color = Color.White, contentColor = Color(0xFF112A49)) {
        BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)) {
            val side = 90.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
            val logoWidth = minOf(180.dp, maxWidth * 0.44f, (maxWidth - side * 2f).coerceAtLeast(maxWidth * 0.30f))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    TextButton(onClick = openMenu, contentPadding = PaddingValues(0.dp)) {
                        Icon(Icons.Outlined.Menu, null, tint = Color(0xFF112A49))
                        Spacer(Modifier.width(4.dp))
                        Text("Menú", color = Color(0xFF112A49), fontWeight = FontWeight.Bold)
                    }
                }
                Box(Modifier.width(logoWidth)) {
                    MovitourLogo()
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Text(if (passenger) "Pasajero" else "Conductor", style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun DriverDrawer(current: DriverDestination, enabled: Boolean, client: SupabaseClient?,
                         driverId: String?, onSelect: (DriverDestination) -> Unit,
                         dispatchEmergencyDialer: ((Intent) -> Unit)? = null,
                         sendFleetSafetyAlert: (suspend () -> Boolean)? = null,
                         readStreetReceipt: (suspend () -> com.movitour.driver.data.StreetReceipt?)? = null,
                         content: @Composable (() -> Unit) -> Unit) {
    if (!enabled) { content({}); return }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var showSafety by remember { mutableStateOf(false) }
    var showLockAlertSettings by remember { mutableStateOf(false) }
    var showBubble by remember { mutableStateOf(false) }
    if (driverId != null) DriverBubble(driverId, showBubble) { showBubble = false }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val navy = Color(0xFF112A49)
    var showReceipt by remember(driverId) { mutableStateOf(false) }
    var receiptLoading by remember(driverId) { mutableStateOf(false) }
    var receiptError by remember(driverId) { mutableStateOf(false) }
    var receipt by remember(driverId) { mutableStateOf<com.movitour.driver.data.StreetReceipt?>(null) }
    if (showReceipt && driverId != null && readStreetReceipt != null) {
        LaunchedEffect(driverId,showReceipt) {
            receiptLoading=true; receiptError=false; receipt=null
            try { receipt=readStreetReceipt() }
            catch (e:kotlinx.coroutines.CancellationException) { throw e }
            catch (_:Exception) { receiptError=true }
            finally { receiptLoading=false }
        }
        val saved=receipt
        if(saved!=null) StreetReceiptDialog(saved) { showReceipt=false;receipt=null }
        else AlertDialog(onDismissRequest={ showReceipt=false },containerColor=Color.White,
            title={ Text("Último recibo · Calle",color=navy) },
            text={ if(receiptLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else Text(if(receiptError) "No se pudo consultar el recibo. Comprueba tu conexión y vuelve a intentar." else "No tienes carreras Calle finalizadas.") },
            confirmButton={ TextButton(onClick={showReceipt=false}){Text("Cerrar")} })
    }
    var showMeter by remember(driverId) { mutableStateOf(false) }
    if (showMeter && driverId != null) {
        var info by remember { mutableStateOf("") }
        LaunchedEffect(driverId) {
            while (true) {
                val count = context.getSharedPreferences("meter_viper_"+driverId,0).all.size
                val ack = context.getSharedPreferences("viper_ack_"+driverId,0).getLong("last",0L)
                val stamp = if (ack==0L) "Sin confirmación" else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(ack))
                info = com.movitour.driver.meter.TripMeter.diagnostics()+"\n\nEnvíos pendientes: $count\nÚltima recepción confirmada por la central\n$stamp"
                kotlinx.coroutines.delay(1000L)
            }
        }
        AlertDialog(onDismissRequest = { showMeter=false },containerColor=Color.White,
            title = { Text("VIPER · Diagnóstico GPS",color=navy) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Surface(color=Color(0xFFE1F4EF),shape=MaterialTheme.shapes.medium) {
                    Text(info,Modifier.fillMaxWidth().padding(14.dp),color=navy)
                }
                Text("Medición de prueba. No cambia el cobro.",Modifier.padding(top=12.dp))
            } },confirmButton={ TextButton(onClick={showMeter=false}){Text("Cerrar")} })
    }
    val gold = Color(0xFFFFCF27)
    var name by remember(client, driverId) { mutableStateOf("Conductor") }
    var rating by remember(client, driverId) { mutableStateOf<Pair<Double,Int>?>(if(client==null) 5.0 to 0 else null) }
    var photo by remember(client, driverId) { mutableStateOf<ImageBitmap?>(null) }

    var social by remember(client) { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(client, driverId, drawer.isOpen) {
        if (client == null || !drawer.isOpen) return@LaunchedEffect
        try {
            val meta = client.postgrest.rpc("mv_menu_conductor").decodeAs<JsonObject>()
            social = meta
            val count = meta.label("votos")?.toIntOrNull() ?: 0
            rating = if(count==0) 5.0 to 0 else meta.label("promedio")?.toDoubleOrNull()?.takeIf { it in 1.0..5.0 }?.let { it to count }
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
    ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen,
        scrimColor = navy.copy(alpha = 0.5f), drawerContent = {
        ModalDrawerSheet(drawerContainerColor = Color.White, drawerContentColor = navy,
            modifier = Modifier.fillMaxWidth(0.86f).widthIn(max = 360.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth().semantics { selected = current == DriverDestination.Profile }.clickable { go(DriverDestination.Profile) }
                    .padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    val avatar = Modifier.size(54.dp).clip(CircleShape).background(navy)
                    photo?.let { Image(it, null, avatar, contentScale = ContentScale.Crop) }
                        ?: Box(avatar, contentAlignment = Alignment.Center) { Text(name.take(1).uppercase(), color = gold, fontSize = 24.sp) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(name, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            rating?.let { (stars,votes) ->
                                repeat(5) { i ->
                                    val icon=when {
                                        stars-i >= 0.95 -> Icons.Outlined.Star
                                        stars-i > 0.05 -> Icons.Outlined.StarHalf
                                        else -> Icons.Outlined.StarBorder
                                    }
                                    Icon(icon,null,tint=Color(0xFFE6A300),modifier=Modifier.size(16.dp))
                                }
                                Text("%.1f (%d)".format(java.util.Locale.US,stars,votes),fontSize=13.sp,color=Color(0xFF50647B))
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.ChevronRight, null)
                        Text("Mi perfil", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = navy, maxLines = 1)
                    }
                }
                HorizontalDivider()
                @Composable fun entry(title: String, icon: ImageVector, dest: DriverDestination? = null,
                                      action: () -> Unit = { dest?.let { go(it) } }) {
                    val active = current == dest && dest != DriverDestination.Online ||
                        current == DriverDestination.Online && dest == DriverDestination.Home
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
                entry("Inicio", Icons.Outlined.Home, DriverDestination.Home)
                entry("Ciudad · Carreras en línea", Icons.Outlined.DirectionsCar, DriverDestination.Online)
                entry("Mis carreras · Central", Icons.Outlined.Assignment, DriverDestination.Completed)
                if(driverId!=null && readStreetReceipt!=null) entry("Último recibo · Calle", Icons.Outlined.Description) {
                    scope.launch { drawer.close(); receiptLoading=true; showReceipt=true }
                }
                entry("Cartera · Mi cuenta", Icons.Outlined.AccountBalanceWallet, DriverDestination.Account)
                entry("Chat", Icons.Outlined.Chat, DriverDestination.Chat)
                entry("Notificaciones", Icons.Outlined.Notifications, DriverDestination.Alerts)
                entry("Historial", Icons.Outlined.History, DriverDestination.History)
                entry("Referidos", Icons.Outlined.GroupAdd, DriverDestination.Referrals)
                HorizontalDivider(Modifier.padding(12.dp))
                entry("Seguridad", Icons.Outlined.Security) {
                    showSafety = true
                }
                if (driverId != null) entry("VIPER · Diagnóstico GPS", Icons.Outlined.GpsFixed) { scope.launch { drawer.close() }; showMeter = true }
                if (driverId != null) entry("Botón flotante", Icons.Outlined.DirectionsCar) { scope.launch { drawer.close() }; showBubble = true }
                entry("Configuración", Icons.Outlined.Settings) {
                    launchIntent(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
                }
                entry("Aviso con pantalla bloqueada", Icons.Outlined.Notifications) {
                    showLockAlertSettings = true
                }
                if (showLockAlertSettings) com.movitour.driver.RideLockAlertSettings { showLockAlertSettings = false }
                entry("Soporte", Icons.Outlined.HeadsetMic) {
                    launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://viper.moviturs.com/contacto-movitour.html")))
                }
                entry("Mi oficina digital", Icons.Outlined.Description) {
                    scope.launch {
                        drawer.close()
                        launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://conductor.moviturs.com/"))
                            .addCategory(Intent.CATEGORY_BROWSABLE))
                    }
                }
                entry("Invitar a un amigo · Mis referidos", Icons.Outlined.CardGiftcard, DriverDestination.Referrals)
                entry("Cerrar sesión", Icons.Outlined.Logout, DriverDestination.Logout)
            }
            HorizontalDivider()
            Button(onClick = { go(DriverDestination.Passenger) }, modifier = Modifier.fillMaxWidth().padding(16.dp, 8.dp).heightIn(min = 50.dp),
                shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = gold, contentColor = navy)) {
                Text("Modo pasajero", fontWeight = FontWeight.Bold)
            }
            val networks = listOf("Instagram", "LinkedIn", "YouTube", "TikTok") +
                if (social?.label("facebook") != null) listOf("Facebook") else emptyList()
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                for (network in networks) {
                    val handle = social?.label(network.lowercase())?.takeIf {
                        it.matches(Regex("[A-Za-z0-9._-]{1,100}")) && it != "." && it != ".."
                    }
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable {
                        if (handle == null) {
                            android.widget.Toast.makeText(context, "$network · Enlace pendiente", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            val base = when (network) {
                                "TikTok" -> "https://www.tiktok.com/@"
                                "YouTube" -> "https://www.youtube.com/@"
                                "LinkedIn" -> "https://www.linkedin.com/company/"
                                else -> "https://www." + network.lowercase() + ".com/"
                            }
                            launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse(base + handle)))
                        }
                    }.heightIn(min = 52.dp).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        SocialMark(network)
                        Text(network, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = navy)
                    }
                }
                IconButton(onClick = {
                    launchIntent(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Movitour · Transporte ejecutivo y turismo https://viper.moviturs.com/contacto-movitour.html"), "Compartir Movitour"))
                }) { Icon(Icons.Outlined.Share, "Compartir Movitour", tint = navy) }
            }
        }
    }) {
        content { scope.launch { drawer.open() } }
        androidx.activity.compose.BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
    }

    if (showSafety) DriverSafetyDialog(
        onDismiss = { showSafety = false },
        onContactDispatch = {
            showSafety = false
            go(DriverDestination.Chat)
        },
        launchDialer = dispatchEmergencyDialer ?: { context.startActivity(it) },
        sendFleetSafetyAlert = sendFleetSafetyAlert,
    )
}


@Composable
private fun SocialMark(network: String) {
    val box = Modifier.size(26.dp)
    when (network) {
        "TikTok" -> Box(box.clip(RoundedCornerShape(7.dp)).background(Color.Black),contentAlignment=Alignment.Center) {
            Canvas(Modifier.size(20.dp)) {
                for ((dx,c) in listOf(-1f to Color(0xFF25F4EE),1f to Color(0xFFFE2C55),0f to Color.White)) {
                    val u=size.width/24f
                    fun pt(x:Float,y:Float)=androidx.compose.ui.geometry.Offset((x+dx)*u,(y+dx)*u)
                    drawCircle(c,4*u,pt(8f,17f),style=androidx.compose.ui.graphics.drawscope.Stroke(3.5f*u))
                    drawLine(c,pt(12f,17f),pt(12f,2f),3.5f*u)
                    drawPath(androidx.compose.ui.graphics.Path().apply { moveTo((12+dx)*u,(2+dx)*u);quadraticBezierTo((13+dx)*u,(8+dx)*u,(20+dx)*u,(8+dx)*u) },c,style=androidx.compose.ui.graphics.drawscope.Stroke(3.5f*u))
                }
            }
        }
        "Instagram" -> Box(box.clip(RoundedCornerShape(7.dp)).background(
            androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF6734C5), Color(0xFFD61D73), Color(0xFFFF971B)))
        ), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(18.dp)) {
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(1.7.dp.toPx())
                val radius = 5.dp.toPx()
                drawRoundRect(Color.White, cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius), style = stroke)
                drawCircle(Color.White, 4.dp.toPx(), style = stroke)
                drawCircle(Color.White, 1.15.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width * .78f, size.height * .22f))
            }
        }
        "YouTube" -> Box(box, contentAlignment = Alignment.Center) {
            Box(Modifier.size(26.dp, 19.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFFE60000)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(17.dp))
            }
        }
        else -> Box(box.clip(RoundedCornerShape(4.dp)).background(Color(0xFF0A66C2)), contentAlignment = Alignment.Center) {
            Text(if (network == "LinkedIn") "in" else "f", fontWeight = FontWeight.Black,
                fontSize = 18.sp, lineHeight = 21.sp, color = Color.White)
        }
    }
}
