package com.movitour.driver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri

internal const val RIDE_ALERT_CHANNEL = "dispatch_ride_alert_v5"
private val rideAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    .build()

internal fun rideAlertChannel(context: Context, manager: NotificationManager): NotificationChannel {
    manager.getNotificationChannel(RIDE_ALERT_CHANNEL)?.let { return it }
    val old = manager.getNotificationChannel("dispatch_ride_alert_v4") ?: manager.getNotificationChannel("dispatch_ride_alert_v3") ?: manager.getNotificationChannel("dispatch_ride_alert_v2") ?: manager.getNotificationChannel("dispatch")
    val sound = Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(context.packageName).appendPath("raw").appendPath("aviso_carrera").build()
    val previous = old?.sound
    val channel = NotificationChannel(RIDE_ALERT_CHANNEL, "Ofertas de carrera", old?.importance ?: NotificationManager.IMPORTANCE_HIGH).apply {
        description = "Timbre para las nuevas carreras enviadas por Central"
        setSound(if (old != null && previous == null) null else sound, rideAttributes)
        enableVibration(old?.shouldVibrate() ?: true)
        if (old?.shouldVibrate() == true) old.vibrationPattern?.let { vibrationPattern = it }
    }
    manager.createNotificationChannel(channel)
    return manager.getNotificationChannel(RIDE_ALERT_CHANNEL) ?: channel
}

internal fun playRideAlert(context: Context): Ringtone? = runCatching {
    val manager = context.getSystemService(NotificationManager::class.java)
    val audio = context.getSystemService(AudioManager::class.java)
    if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL ||
        audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0) return null
    if (manager.currentInterruptionFilter !in listOf(
            NotificationManager.INTERRUPTION_FILTER_ALL, NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        )) return null
    val channel = rideAlertChannel(context, manager)
    if (channel.importance < NotificationManager.IMPORTANCE_DEFAULT) return null
    val sound = channel.sound ?: return null
    RingtoneManager.getRingtone(context, sound)?.also {
        it.audioAttributes = rideAttributes
        it.play()
    }
}.getOrNull()
