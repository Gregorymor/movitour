package com.movitour.driver.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import com.movitour.driver.MainActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.movitour.driver.data.DispatchRideRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun FleetSafetyInbox(repo: DispatchRideRepository, driverId: String, sessionReady: Boolean, showBanner: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val notificationManager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val history = remember(context) { context.getSharedPreferences("viper-safety-notices", android.content.Context.MODE_PRIVATE) }
    val scopeKey = "seen:" + driverId
    var alerts by remember(repo) { mutableStateOf(emptySet<String>()) }
    var acknowledged by remember(repo) { mutableStateOf(history.getStringSet(scopeKey, emptySet()).orEmpty().toSet()) }

    LaunchedEffect(repo, lifecycle, sessionReady) {
        if (!sessionReady) {
            alerts = emptySet()
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var notified = emptySet<String>()
            while (isActive) {
                val current = try {
                    repo.fleetSafetyAlerts().toSet()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Never display stale safety notices if delivery cannot be checked.
                    emptySet()
                }
                alerts = current
                val newAlerts = current - acknowledged - notified
                if (newAlerts.isNotEmpty()) {
                    notified = (notified + newAlerts).takeLastSet(128)
                    if (notificationManager.areNotificationsEnabled()) {
                        try {
                            val channel = "viper-fleet-safety"
                            notificationManager.createNotificationChannel(NotificationChannel(
                                channel, "Seguridad de la flota", NotificationManager.IMPORTANCE_DEFAULT
                            ))
                            notificationManager.notify("viper-fleet-safety", 1,
                                Notification.Builder(context, channel)
                                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                                    .setContentTitle("Aviso de seguridad de Viper")
                                    .setContentText("No acudas al lugar. Si observas una emergencia, llama al 911.")
                                    .setContentIntent(PendingIntent.getActivity(context, 73,
                                        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                                        PendingIntent.FLAG_IMMUTABLE))
                                    .setTimeoutAfter(120_000L)
                                    .setAutoCancel(true)
                                    .setOnlyAlertOnce(true)
                                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                                    .build())
                        } catch (_: SecurityException) {
                            // Keep the in-app notice visible without notification permission.
                        }
                    }
                } else if (current.isEmpty()) {
                    notificationManager.cancel("viper-fleet-safety", 1)
                }
                delay(10_000)
            }
        }
    }
    DisposableEffect(repo) {
        onDispose { notificationManager.cancel("viper-fleet-safety", 1) }
    }

    if (showBanner && (alerts - acknowledged).isNotEmpty()) {
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )) {
            Column(Modifier.padding(12.dp)) {
                Text("Aviso de seguridad de Viper", style = MaterialTheme.typography.titleSmall)
                Text("No acudas al lugar. Si observas una emergencia, llama al 911.",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    acknowledged = (acknowledged + alerts).takeLastSet(128)
                    history.edit().putStringSet(scopeKey, acknowledged).apply()
                    notificationManager.cancel("viper-fleet-safety", 1)
                }) { Text("Enterado") }
            }
        }
    }
}

private fun Set<String>.takeLastSet(limit: Int): Set<String> = toList().takeLast(limit).toSet()
