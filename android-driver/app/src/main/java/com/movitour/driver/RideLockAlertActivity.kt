package com.movitour.driver

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

private fun alertPrefs(context: Context) = context.getSharedPreferences("ride-lock-alerts", Context.MODE_PRIVATE)
private const val ENABLED = "full_screen_opt_in"

internal fun fullScreenRideAlertsRequested(context: Context): Boolean =
    alertPrefs(context).getBoolean(ENABLED, true)

private fun systemAllowsFullScreenRideAlert(manager: NotificationManager): Boolean =
    Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()

internal fun fullScreenRideAlertsAllowed(context: Context, manager: NotificationManager): Boolean =
    fullScreenRideAlertsRequested(context) && systemAllowsFullScreenRideAlert(manager)

internal fun rideAlertIntent(context: Context, cls: Class<*>, id: String, scheduled: Boolean, expiry: Long, relaunchEvent: String? = null): Intent =
    Intent(context, cls).setAction(OPEN_RIDE_ALERT)
        .setData(Uri.Builder().scheme("viper-driver").authority("alert").appendPath(id).appendPath(expiry.toString()).build())
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .putExtra("rideId", id).putExtra("scheduled", scheduled).putExtra("expiry", expiry).putExtra("relaunchEvent", relaunchEvent)

/** Only this neutral card may appear over the lock screen. Details stay behind Android authentication. */
class RideLockAlertActivity : ComponentActivity() {
    private var offer by mutableStateOf<RideAlertTarget?>(null)
    private var opening by mutableStateOf(false)
    private var issue by mutableStateOf<String?>(null)

    private fun expired() {
        android.widget.Toast.makeText(this, "Esta oferta ya no está disponible.", android.widget.Toast.LENGTH_LONG).show()
        finish()
    }

    private fun configure(intent: Intent?) {
        offer = RideAlertTarget.from(intent, allowExpired = true)
        opening = false; issue = null
        if (offer == null || !fullScreenRideAlertsAllowed(this, getSystemService(NotificationManager::class.java))) finish()
        else if (offer!!.expiresAt <= SystemClock.elapsedRealtime()) expired()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configure(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configure(intent)
        if (isFinishing) return
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        setContent {
            val alert = offer ?: return@setContent
            LaunchedEffect(alert) {
                delay((alert.expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                expired()
            }
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF112A49))) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (alert.scheduled) "Carrera programada" else "Nueva carrera de Movitour",
                            style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(20.dp))
                        Button(enabled = !opening, onClick = { openAfterUnlock(alert) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (alert.scheduled) "Ver carrera" else "Ver oferta")
                        }
                        issue?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = { finish() }) { Text("Cerrar aviso") }
                    }
                }
            }
        }
    }

    private fun openAfterUnlock(alert: RideAlertTarget) {
        if (opening) return
        if (alert.expiresAt <= SystemClock.elapsedRealtime()) { expired(); return }
        opening = true; issue = null
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) { openOffer(alert); return }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                // The success callback can precede removal of the keyguard window.
                lifecycleScope.launch {
                    repeat(20) {
                        if (!keyguard.isDeviceLocked) { openOffer(alert); return@launch }
                        delay(100)
                    }
                    opening = false; issue = "Desbloquea el teléfono y vuelve a intentar."
                }
            }
            override fun onDismissCancelled() { opening = false; issue = "Desbloquea el teléfono para ver la oferta." }
            override fun onDismissError() { opening = false; issue = "No se pudo desbloquear. Intenta nuevamente." }
        })
    }

    private fun openOffer(alert: RideAlertTarget) {
        if (offer != alert || isFinishing) return
        if (alert.expiresAt <= SystemClock.elapsedRealtime()) { expired(); return }
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked) {
            opening = false; issue = "Desbloquea el teléfono para ver la oferta."; return
        }
        runCatching {
            startActivity(rideAlertIntent(this, MainActivity::class.java, alert.id, alert.scheduled, alert.expiresAt, alert.relaunchEvent))
        }.onSuccess {
            if (alert.scheduled) getSystemService(NotificationManager::class.java).cancel(alert.id.hashCode())
            finish()
        }.onFailure {
            opening = false; issue = "No se pudo abrir la oferta. Vuelve a intentar."
        }
    }
}

@Composable
internal fun RideLockAlertSettings(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { alertPrefs(context) }
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var selected by remember { mutableStateOf(fullScreenRideAlertsRequested(context)) }
    var systemAllowed by remember { mutableStateOf(systemAllowsFullScreenRideAlert(manager)) }
    var channelHigh by remember { mutableStateOf(rideAlertChannel(context, manager).importance >= NotificationManager.IMPORTANCE_HIGH) }
    DisposableEffect(lifecycle, manager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                systemAllowed = systemAllowsFullScreenRideAlert(manager)
                channelHigh = rideAlertChannel(context, manager).importance >= NotificationManager.IMPORTANCE_HIGH
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Aviso con pantalla bloqueada") },
        text = {
            Column {
                Text("Abre un aviso de carrera sin mostrar datos del pasajero. Para ver la oferta debes desbloquear el teléfono.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = selected, onCheckedChange = {
                        selected = it
                        prefs.edit().putBoolean(ENABLED, it).apply()
                    })
                    Spacer(Modifier.width(12.dp))
                    Text("Mostrar sobre el bloqueo")
                }
                if (selected && !channelHigh) TextButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, RIDE_ALERT_CHANNEL))
                    }
                }) { Text("Activar aviso emergente en Android") }
                if (selected && !systemAllowed && Build.VERSION.SDK_INT >= 34) TextButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.fromParts("package", context.packageName, null)))
                    }.onFailure {
                        android.widget.Toast.makeText(context,
                            "Abre Ajustes de Android y busca el acceso a notificaciones de pantalla completa.",
                            android.widget.Toast.LENGTH_LONG).show()
                    }
                }) { Text("Permitir pantalla completa en Android") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } })
}
