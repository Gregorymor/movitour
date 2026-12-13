package com.movitour.driver.ui

import androidx.compose.foundation.background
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
    Logout("Cerrar sesión", Icons.Outlined.Logout)
}

@Composable
internal fun DriverTopBar(current: DriverDestination, onSelect: (DriverDestination) -> Unit) {
    Surface(color = Color(0xFF112A49), contentColor = Color.White) {
        BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)) {
            val logoWidth = minOf(112.dp, maxWidth * 0.28f)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    DriverMenu(current, onSelect)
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
fun DriverMenu(current: DriverDestination, onSelect: (DriverDestination) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val navy = Color(0xFF112A49)
    val gold = Color(0xFFFFCF27)
    Box {
        TextButton(onClick = { open = !open }) {
            Icon(if (open) Icons.Outlined.Close else Icons.Outlined.Menu, null, tint = gold)
            Spacer(Modifier.width(6.dp))
            Text("Menú", color = gold, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(surface = navy, surfaceTint = navy, onSurface = Color.White),
            shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(18.dp))) {
            DropdownMenu(expanded = open, onDismissRequest = { open = false },
                modifier = Modifier.widthIn(max = 296.dp).width(296.dp).background(navy).padding(horizontal = 10.dp)) {
                DriverDestination.values().forEach { item ->
                    val online = item == DriverDestination.Online
                    val exit = item == DriverDestination.Logout
                    val active = item == current
                    val ink = when { online -> navy; exit -> Color(0xFFFFB9B6); else -> Color.White }
                    if (exit) Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(1.dp).background(Color(0xFF38516B)))
                    DropdownMenuItem(
                        modifier = Modifier.padding(vertical = 2.dp).heightIn(min = 50.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(when { online -> gold; active -> Color(0xFF25476C); else -> Color.Transparent })
                            .semantics { selected = active },
                        text = { Text(item.title, color = ink, fontSize = 16.sp,
                            fontWeight = if (online || active) FontWeight.Bold else FontWeight.Medium) },
                        leadingIcon = { Icon(item.symbol, null, tint = if (active && !online) gold else ink) },
                        trailingIcon = {
                            if (active) Icon(Icons.Outlined.Check, null, tint = if (online) navy else gold)
                            else if (online) Icon(Icons.Outlined.ChevronRight, null, tint = navy)
                        },
                        onClick = { open = false; onSelect(item) }
                    )
                }
            }
        }
    }
}
