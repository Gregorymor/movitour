package com.movitour.driver.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.movitour.driver.MainActivity
import com.movitour.driver.R
import kotlin.math.abs

@Composable
internal fun DriverBubble(driver: String, settings: Boolean, dismiss: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences("driver_bubble", 0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var enabled by remember(driver) { mutableStateOf(prefs.getBoolean(driver, false) && Settings.canDrawOverlays(ctx)) }
    var requested by remember(driver) { mutableStateOf(false) }
    fun toggle(value: Boolean) {
        prefs.edit().putBoolean(driver, value).apply()
        enabled = value
    }
    DisposableEffect(lifecycle, driver, enabled) {
        val bubble = ReturnButton(ctx.applicationContext)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (enabled && Settings.canDrawOverlays(ctx)) bubble.show()
                Lifecycle.Event.ON_START -> bubble.hide()
                Lifecycle.Event.ON_RESUME -> {
                    val allowed = Settings.canDrawOverlays(ctx)
                    if (requested) {
                        requested = false
                        toggle(allowed)
                        Toast.makeText(ctx, if (allowed) "Botón flotante activado" else "Falta el permiso para mostrar el botón", Toast.LENGTH_SHORT).show()
                    } else if (enabled && !allowed) toggle(false)
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); bubble.hide() }
    }
    if (settings) AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Botón flotante") },
        text = { Text("Al minimizar Movitour verás un taxi que puedes mover o tocar para volver. Con la pantalla desbloqueada, las nuevas carreras se abrirán automáticamente para que puedas responder. Activa Mostrar sobre otras apps en Android.") },
        confirmButton = { Button(onClick = {
            dismiss()
            if (enabled) toggle(false)
            else if (Settings.canDrawOverlays(ctx)) toggle(true)
            else {
                requested = true
                runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
                    .onFailure {
                        requested = false
                        Toast.makeText(ctx, "Activa Mostrar sobre otras apps en Ajustes de Android.", Toast.LENGTH_LONG).show()
                    }
            }
        }) { Text(if (enabled) "Desactivar" else "Activar") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } })
}

internal fun canShowRide(ctx: Context, driver: String): Boolean =
    ctx.getSharedPreferences("driver_bubble", 0).getBoolean(driver, false) &&
        Settings.canDrawOverlays(ctx) && ctx.getSystemService(android.os.PowerManager::class.java).isInteractive &&
        !ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked

private class ReturnButton(private val ctx: Context) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = ctx.getSharedPreferences("driver_bubble_position", 0)
    private var view: ImageButton? = null
    fun hide() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }
    fun show() {
        if (view != null || ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        val dm = ctx.resources.displayMetrics
        val size = (56 * dm.density).toInt()
        val xmax = (dm.widthPixels-size).coerceAtLeast(0)
        val ymax = (dm.heightPixels-2*size).coerceAtLeast(0)
        val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = prefs.getInt("x", xmax).coerceIn(0, xmax)
            y = prefs.getInt("y", ymax/2).coerceIn(0, ymax)
        }
        val button = ImageButton(ctx).apply {
            contentDescription = "Volver a Movitour"
            setImageResource(R.drawable.viper_taxi_amarillo)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            val inset = size / 7
            setPadding(inset,inset,inset,inset)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF112A49.toInt())
                setStroke((2*dm.density).toInt(),0xFFFFCF27.toInt())
            }
            setOnClickListener {
                runCatching { ctx.startActivity(Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)) }
                    .onFailure { Toast.makeText(ctx,"Abre Movitour desde el inicio.",Toast.LENGTH_SHORT).show() }
            }
        }
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var x0 = 0f
        var y0 = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        button.setOnTouchListener { v, e ->
            when(e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX; y0 = e.rawY; startX = params.x; startY = params.y; dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX-x0
                    val dy = e.rawY-y0
                    if (abs(dx)>slop || abs(dy)>slop) dragging = true
                    if (dragging) {
                        params.x = (startX+dx.toInt()).coerceIn(0,xmax)
                        params.y = (startY+dy.toInt()).coerceIn(0,ymax)
                        runCatching { wm.updateViewLayout(v,params) }.onFailure { hide() }
                    }
                }
                MotionEvent.ACTION_UP -> if (dragging) {
                    prefs.edit().putInt("x",params.x).putInt("y",params.y).apply()
                } else v.performClick()
            }
            true
        }
        runCatching { wm.addView(button,params); view = button }
            .onFailure { Toast.makeText(ctx,"No se pudo mostrar el botón flotante.",Toast.LENGTH_SHORT).show() }
    }
}
