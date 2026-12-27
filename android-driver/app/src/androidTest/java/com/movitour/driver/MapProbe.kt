package com.movitour.driver

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.movitour.driver.data.DispatchRideRepository
import com.movitour.driver.ui.*
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.serialization.json.*

// Instrumentation only. No credentials or live dispatch data.
class MapProbe : Instrumentation() {
    private var testOffers = false
    private var compactActive = false
    private var testActiveRelease = false
    private var testChat = false
    private var testScheduled = false
    private var testChatNotices = false
    private var testRequestCards = false
    override fun onCreate(arguments: Bundle?) { testRequestCards = arguments?.getString("requestCards") == "yes"; testChatNotices = arguments?.getString("chatNotices") == "yes"; testActiveRelease = arguments?.getString("activeRelease") == "yes"; compactActive = arguments?.getString("compactActive") == "yes"; testOffers = arguments?.getString("offers") == "yes"; testChat = arguments?.getString("chat") == "yes"; testScheduled = arguments?.getString("scheduled") == "yes"; super.onCreate(arguments); start() }
    override fun onStart() {
        val north = android.location.Location("gps").apply {
            latitude=-2.178;longitude=-79.886;accuracy=3f;elapsedRealtimeNanos=1_000_000_000L
        }
        val south = android.location.Location(north).apply { latitude=-2.17835;elapsedRealtimeNanos=5_000_000_000L }
        check(estimatedDriverHeading(south,north)?.let { it in 179f..181f } == true)
        val network = android.location.Location("network").apply { accuracy=4f;elapsedRealtimeNanos=6_000_000_000L }
        check(!com.movitour.driver.ui.preferDriverMapFix(network,south,6_000_000_000L))
        check(com.movitour.driver.ui.preferDriverMapFix(network,south,14_000_000_000L))
        check(com.movitour.driver.ui.preferDriverMapFix(south,north,6_000_000_000L))
        check(!com.movitour.driver.ui.preferDriverMapFix(north,south,6_000_000_000L))
        val mapCourse = com.movitour.driver.ui.DriverMapOrientation.COURSE
        check(mapCourse.bearing(180, 0) == 180)
        check(mapCourse.bearing(90, 180) == 90)
        check(mapCourse.bearing(null, 90) == 90)
        check(mapCourse.next().bearing(270, 90) == 0)
        check(mapCourse.next().next().bearing(270, 90) == 180)
        check(mapCourse.next().next().next() == mapCourse)
        val tiny = android.location.Location(south).apply { latitude=north.latitude-0.00002 }
        check(estimatedDriverHeading(tiny,north)==null)
        val course = android.location.Location(south).apply { speed=10f;bearing=180f;bearingAccuracyDegrees=5f }
        check(estimatedDriverHeading(course,null)==180f)
        course.speed=0f
        check(estimatedDriverHeading(course,north)==null)
        course.speed=10f;course.bearingAccuracyDegrees=95f
        check(estimatedDriverHeading(course,null)==null)
        android.util.Log.i("MapProbe","heading checks passed: south, stationary, noisy GPS")
        fun arrowVisible(bitmap: android.graphics.Bitmap, y: Int) =
            android.graphics.Color.alpha(bitmap.getPixel(bitmap.width / 2, bitmap.height * y / 72)) > 180
        // Sample inside the independent arrow, clear of the label and taxi artwork.
        listOf(null, 0, 180).forEach { heading ->
            unitTaxiMarker(targetContext.resources, "105", heading).let { bitmap ->
                check(arrowVisible(bitmap, 5) == (heading == 0))
                check(arrowVisible(bitmap, 67) == (heading == 180))
                bitmap.recycle()
            }
        }
        android.util.Log.i("MapProbe", "OK marcador muestra flecha norte/sur sin rotar la unidad y la oculta sin rumbo")
        check(isUsableDispatchFix(south,6_000_000_000L))
        check(!isUsableDispatchFix(south,30_000_000_000L))
        check(!isUsableDispatchFix(android.location.Location(south).apply { accuracy=100f },6_000_000_000L))
        android.util.Log.i("MapProbe","dispatch GPS checks passed: recent, stale, low accuracy")

        check(com.movitour.driver.ui.chatConversationTitle("Carrera TEST-001 · Llegada en 10 min desde 08:30") == "Carrera TEST-001")
        check(com.movitour.driver.ui.chatConversationTitle("Despacho") == "Despacho")
        if (android.os.Build.VERSION.SDK_INT >= 31) check(targetContext.packageManager.checkPermission(
            android.Manifest.permission.HIDE_OVERLAY_WINDOWS, targetContext.packageName) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        val activity = startActivitySync(Intent(targetContext,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        if (testChatNotices) {
            val account = "QA-ACCOUNT"
            val room = "d:QA-ROOM"
            val other = "c:QA-OTHER"
            val tag = chatNoticeTag(account, room)
            val otherTag = chatNoticeTag(account, other)
            val manager = targetContext.getSystemService(android.app.NotificationManager::class.java)
            val power = targetContext.getSystemService(android.os.PowerManager::class.java)
            val keyguard = targetContext.getSystemService(android.app.KeyguardManager::class.java)
            val currentRoom = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val fixtureRead = java.util.concurrent.atomic.AtomicBoolean(false)
            val ledger = "synthetic-chat-notices-" + java.util.UUID.randomUUID()
            val controller = DriverChatNoticeController(targetContext, ledger)
            fun active(tag: String) = manager.activeNotifications.firstOrNull { it.tag == tag && it.id == CHAT_ALERT_ID }
            fun await(label: String, predicate: () -> Boolean) {
                repeat(100) { if (predicate()) return; Thread.sleep(300) }
                error("Timeout: " + label)
            }
            fun verifyNotice() : android.app.Notification {
                val notice = checkNotNull(active(tag)).notification
                check(notice.channelId == CHAT_ALERT_CHANNEL && notice.channelId != RIDE_ALERT_CHANNEL)
                check(notice.category == android.app.Notification.CATEGORY_MESSAGE)
                check(notice.fullScreenIntent == null)
                check(notice.visibility == android.app.Notification.VISIBILITY_PRIVATE)
                check(notice.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString() == "Movitour · Despacho")
                check(notice.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString() == "1 mensaje sin leer")
                check(notice.publicVersion.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString() == "Movitour · Mensaje nuevo")
                return notice
            }
            fun scan(marker: String, count: Int = 1, includeOther: Boolean = false) {
                val visible = visibleDriverChatRoom(activity.lifecycle, power, keyguard, currentRoom.get())
                val rows = listOf(ChatUnreadRoom(room, count, marker)) +
                    if (includeOther) listOf(ChatUnreadRoom(other, 1, "1")) else emptyList()
                controller.scan(account, rows, visible)
            }
            runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        val request = authorizedChatAlert(activity.incomingChatAlert, account)
                        TripChatScreen(null, false, exit = {}, requestedRoom = request?.room, requestId = request?.request,
                            onRoomVisible = { currentRoom.set(it) }) { requested, body ->
                            check(body == null) { "Synthetic chat must never send" }
                            if (requested == null) buildJsonArray {
                                add(buildJsonObject { put("sala", room); put("titulo", "Despacho QA dirigido"); put("pendientes", 1) })
                                add(buildJsonObject { put("sala", other); put("titulo", "Otra sala QA"); put("pendientes", 0) })
                            } else {
                                check(requested == room) { "Wrong room opened by notification" }
                                fixtureRead.set(true)
                                buildJsonArray { add(buildJsonObject {
                                    put("mensaje", "Mensaje sintético correcto"); put("autor", "Despacho QA"); put("propio", false)
                                    put("hora", "2026-12-26T12:00:00Z")
                                }) }
                            }
                        }
                    }
                }
            }
            Thread {
                try {
                    await("foreground chat list") { activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
                    check(authorizedChatAlert(ChatAlertTarget(account,room,"qa"), "OTHER-ACCOUNT") == null)
                    val oldServer = decideChatAlert(null, ChatUnreadRoom(room, 2, null), false)
                    check(oldServer.alert && !decideChatAlert(oldServer.seen, ChatUnreadRoom(room, 2, null), false).alert)
                    val upgraded = decideChatAlert(oldServer.seen, ChatUnreadRoom(room, 2, "9007199254740993"), false)
                    check(!upgraded.alert && decideChatAlert(upgraded.seen, ChatUnreadRoom(room, 2, "9007199254740994"), false).alert)
                    check(parseUnreadRooms(buildJsonArray {
                        add(buildJsonObject { put("sala", room); put("pendientes", 1); put("ultimo_entrante_id", "9007199254740993") })
                    }).single().marker == "9007199254740993")
                    scan("100", 0) // own message/read state must not alert
                    check(active(tag) == null)
                    scan("101")
                    await("notification published") { active(tag) != null }
                    verifyNotice()
                    manager.cancel(tag, CHAT_ALERT_ID)
                    await("notification dismissed") { active(tag) == null }
                    scan("101")
                    Thread.sleep(500)
                    check(active(tag) == null) // do not repost the same message after dismissing
                    scan("102") // same count, new immutable inbound marker
                    await("new marker notified") { active(tag) != null }
                    val pending = verifyNotice().contentIntent
                    checkNotNull(pending).send() // exact immutable Activity pending intent used by notification tap
                    await("notification opened the correct authorized room") { fixtureRead.get() && currentRoom.get() == room }
                    scan("103") // currently visible room must not interrupt
                    await("visible room notice cleared") { active(tag) == null }
                    scan("103", includeOther = true)
                    await("other room notified") { active(otherTag) != null }
                    check(active(tag) == null)
                    android.util.Log.i("MapProbe", "PASS chat notices foreground dedup and exact target")
                    await("app in background") { !activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
                    scan("104")
                    await("background chat notification") { active(tag) != null }
                    verifyNotice()
                    android.util.Log.i("MapProbe", "PASS chat notices background")
                    await("screen locked or off") { !power.isInteractive }
                    scan("105")
                    await("locked chat notice") { active(tag) != null }
                    verifyNotice()
                    android.util.Log.i("MapProbe", "PASS chat notices screen locked/off: interactive=${power.isInteractive}, keyguard=${keyguard.isKeyguardLocked}")
                    controller.clearAll()
                    finish(android.app.Activity.RESULT_OK, android.os.Bundle())
                } catch (failure: Throwable) {
                    android.util.Log.e("MapProbe", "FAIL chat notices", failure)
                    controller.clearAll()
                    finish(android.app.Activity.RESULT_CANCELED, android.os.Bundle())
                }
            }.start()
            return
        }
        if (testChat) {
            runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        TripChatScreen(null, false, exit = {}) { room, message ->
                            check(message == null) { "This probe must not send messages" }
                            if (room == null) buildJsonArray { add(buildJsonObject {
                                put("sala", "d:TEST"); put("titulo", "Carrera TEST-CHAT")
                            }) } else buildJsonArray {
                                for ((i, sample) in listOf("Recibido, gracias.", "¿Listo para salir?").withIndex()) {
                                    add(buildJsonObject {
                                        put("mensaje", sample); put("autor", "Despacho"); put("propio", i == 0)
                                        put("hora", "2026-12-14T15:24:00Z")
                                    })
                                }
                            }
                        }
                    }
                }
            }
            return
        }
        val client = createSupabaseClient("https://example.invalid","test") {
            install(Auth) { autoLoadFromStorage=false; autoSaveToStorage=false }
            install(Postgrest)
        }
        val repo = DispatchRideRepository(client)
        if (testRequestCards) {
            val timestamp = java.time.Instant.now()
            val old = AssignedRide("QA-OLD", "Origen anterior", "Destino anterior", timestamp.toString(),
                "\$4.25", RideStatus.PENDING, "QA-OLD", noticeSeconds = 0,
                announcedAt = timestamp.minusSeconds(100).toString(), paymentMethod = "transferencia")
            val free = AssignedRide("QA-NEW-FREE", "Origen libre", "Destino libre", timestamp.toString(),
                "\$6.10", RideStatus.PENDING, "QA-NEW-FREE", broadcast = true, noticeSeconds = 60,
                announcedAt = timestamp.minusSeconds(2).toString(), originHasGps = true, destinationHasGps = true)
            val latest = AssignedRide("QA-LATEST", "Origen nuevo", "Destino nuevo", timestamp.toString(),
                "\$9.75", RideStatus.PENDING, "QA-LATEST", noticeSeconds = 60,
                announcedAt = timestamp.toString(), paymentMethod = "efectivo",
                originGps = "-2.178,-79.886", destinationGps = "-2.210,-79.901")
            check(newestRideRequests(listOf(old, free, latest), mapOf(old.id to 1, free.id to 2, latest.id to 2).mapValues { it.value.toLong() }).first().id == latest.id)
            check(newestRideRequests(listOf(latest, old), mapOf(latest.id to 2L, old.id to 3L)).first().id == old.id)
            check(requestPaymentLabel(latest) == "Forma de pago · Efectivo")
            check(requestPaymentLabel(free.copy(paymentMethod = "efectivo")) == "Forma de pago por confirmar")
            check(authorizedOfferPoints(latest).first != null && authorizedOfferPoints(latest).second != null)
            val points = authorizedOfferPoints(latest)
            val viewport = checkNotNull(offerViewport(points.first,points.second))
            check(kotlin.math.abs(viewport.latitude + 2.194) < 0.001 && kotlin.math.abs(viewport.longitude + 79.8935) < 0.001 && viewport.zoom in 11f..16f)
            check(authorizedOfferPoints(latest.copy(broadcast = true)) == (null to null))
            val released = mutableSetOf<String>()
            var relaunchSent = false
            val flagNew = java.io.File(targetContext.filesDir, "qa-request-new")
            val flagRelaunch = java.io.File(targetContext.filesDir, "qa-request-relaunch")
            flagNew.delete(); flagRelaunch.delete()
            runOnMainSync {
                activity.setContent {
                    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF112A49), secondary = Color(0xFFFFCF27))) {
                        val shown = remember { mutableSetOf(old.id) }
                        val deadlines = remember { mutableMapOf<String,Long>() }
                        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            DispatchInbox(repo, "simulado", modifier = Modifier.weight(1f), offeredRideIds = shown, deadlines = deadlines,
                                readAssignments = {
                                    val available = listOf(old.copy(noticeSeconds = if (flagRelaunch.exists()) 60 else 0)) +
                                        if (flagNew.exists()) listOf(free, latest) else emptyList()
                                    available.filterNot { it.id in released }
                                },
                                readRelaunches = { eligible ->
                                    if (flagRelaunch.exists() && !relaunchSent && old.id in eligible) {
                                        relaunchSent = true
                                        android.util.Log.i("MapProbe", "synthetic offer relaunch consumed once")
                                        setOf(old.id)
                                    } else emptySet()
                                },
                                confirmAssignment = { _, _ -> error("Request-card test must not accept assignments") },
                                confirmBroadcast = { _, _ -> error("Request-card test must not accept offers") },
                                rejectAssignment = { id ->
                                    check(id == latest.id || id == old.id)
                                    check(released.add(id)) { "Duplicate synthetic rejection" }
                                    android.util.Log.i("MapProbe", "synthetic assignment rejected " + id)
                                    true
                                })
                        }
                    }
                }
            }
            return
        }
        if (testScheduled) {
            val now = java.time.Instant.now()
            val requested = now.plusSeconds(53 * 60)
            val release = checkNotNull(com.movitour.driver.data.DispatchSchedule.releaseAt(requested.toString(), now.toString()))
            check(release == requested.minusSeconds(20 * 60))
            check(!com.movitour.driver.data.DispatchSchedule.reminderDue(release, requested.toString(), release.minusSeconds(1)))
            check(com.movitour.driver.data.DispatchSchedule.reminderDue(release, requested.toString(), release))
            check(com.movitour.driver.data.DispatchSchedule.releaseAt(now.plusSeconds(49 * 60).toString(), now.toString()) == null
                || requested.atZone(java.time.ZoneId.of("America/Guayaquil")).toLocalDate() != now.atZone(java.time.ZoneId.of("America/Guayaquil")).toLocalDate())
            val future = AssignedRide("TEST-PROGRAMADA", "Origen ficticio", "Destino ficticio",
                requested.toString(), "7.00", RideStatus.ACCEPTED, "TEST-PROGRAMADA", scheduledRelease = release)
            runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        var released by remember { mutableStateOf(false) }
                        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            DispatchInbox(repo, "simulado", modifier = Modifier.weight(1f),
                                readAssignments = { if (released) emptyList() else listOf(future) },
                                releaseScheduled = { id, reason ->
                                    check(id == future.id && reason == "Cruce con otra carrera")
                                    released = true
                                    android.util.Log.i("MapProbe", "synthetic scheduled assignment released; no network write")
                                    true
                                })
                        }
                    }
                }
            }
            return
        }
        if(testOffers) Thread {
            while (!java.io.File(targetContext.filesDir,"test-alert").exists()) Thread.sleep(500)
            java.io.File(targetContext.filesDir,"test-alert").delete()
            check(RideAlertTarget.from(Intent().setAction(OPEN_RIDE_ALERT).putExtra("rideId", "TEST-002")
                .putExtra("expiry", android.os.SystemClock.elapsedRealtime() + 60_000))?.id == "TEST-002")
            check(RideAlertTarget.from(Intent().setAction(OPEN_RIDE_ALERT).putExtra("rideId", "TEST-002")
                .putExtra("expiry", 0L)) == null)
            val lockExpiry = android.os.SystemClock.elapsedRealtime() + 60_000
            val lockIntent = rideAlertIntent(targetContext, RideLockAlertActivity::class.java, "TEST-002", false, lockExpiry)
            check(lockIntent.component?.className == RideLockAlertActivity::class.java.name)
            check(RideAlertTarget.from(lockIntent)?.id == "TEST-002")
            val systemNotifications = targetContext.getSystemService(android.app.NotificationManager::class.java)
            val alertPrefs = targetContext.getSharedPreferences("ride-lock-alerts", android.content.Context.MODE_PRIVATE)
            val key = "full_screen_opt_in"
            val previous = if (alertPrefs.contains(key)) alertPrefs.getBoolean(key, true) else null
            try {
                check(alertPrefs.edit().remove(key).commit())
                check(fullScreenRideAlertsRequested(targetContext))
                val allowed = android.os.Build.VERSION.SDK_INT < 34 || systemNotifications.canUseFullScreenIntent()
                check(fullScreenRideAlertsAllowed(targetContext, systemNotifications) == allowed)
                check(alertPrefs.edit().putBoolean(key, false).commit())
                check(!fullScreenRideAlertsRequested(targetContext))
                check(!fullScreenRideAlertsAllowed(targetContext, systemNotifications))
            } finally {
                val editor = alertPrefs.edit()
                check((if (previous == null) editor.remove(key) else editor.putBoolean(key, previous)).commit())
            }
            android.util.Log.i("MapProbe", "OK alerta de bloqueo respeta permiso Android y desactivación del conductor")
            notifyRide(targetContext,"TEST-002",60)
            val manager = targetContext.getSystemService(android.app.NotificationManager::class.java)
            val posted = (1..10).firstNotNullOfOrNull {
                manager.activeNotifications.firstOrNull { it.id == "TEST-002".hashCode() }
                    ?: run { Thread.sleep(100); null }
            }
            checkNotNull(posted)
            check(posted.notification.flags and android.app.Notification.FLAG_AUTO_CANCEL == 0)
            android.util.Log.i("MapProbe", "OK abrir la notificación no la cancela automáticamente")
        }.start()
        val fixture = listOf("TEST-001", "TEST-002").map { id ->
            AssignedRide(id, "Parque Centenario", "Malecón 2000", java.time.Instant.now().toString(), "\$8.00", RideStatus.PENDING, id,
                originGps = "https://www.google.com/maps/search/?api=1&query=-2.178%2C-79.886",
                announcedAt = java.time.Instant.now().minusSeconds(if (id == "TEST-001") 1L else 3L).toString(),
                destinationGps = "-2.190,-79.897", paymentMethod = "efectivo")
        }
        if (testOffers) {
            targetContext.resources.openRawResourceFd(com.movitour.driver.R.raw.aviso_carrera).use { source ->
                val media = android.media.MediaMetadataRetriever()
                try {
                    media.setDataSource(source.fileDescriptor, source.startOffset, source.length)
                    val length = media.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull()
                    check(length != null && length in 19800..20200) { "Expected eight official ride sounds: ${length} ms" }
                } finally { media.release() }
            }
            android.util.Log.i("MapProbe", "official tone eight repeats packaged")
            val gps = android.location.Location("prueba").apply {
                latitude = -2.187; longitude = -79.886; accuracy = 8f
                elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
            }
            check(com.movitour.driver.ui.pickupDistanceLabel(fixture.first(), gps)?.endsWith("km en línea recta") == true)
            check(com.movitour.driver.ui.pickupDistanceLabel(fixture.first().copy(broadcast = true), gps) == null)
            check(com.movitour.driver.ui.pickupCoordinates("https://maps.app.goo.gl/no-resolver") == null)
            check(com.movitour.driver.ui.pickupCoordinates("https://www.google.com/maps/search/?api=1&query=-2.178%2C-79.886") == (-2.178 to -79.886))
            android.util.Log.i("MapProbe","pickup distance checks passed")
        }
        val probeNow = java.time.Instant.now()
        check(com.movitour.driver.ui.presenceFresh(probeNow.minusSeconds(5), probeNow))
        check(!com.movitour.driver.ui.presenceFresh(probeNow.minusSeconds(16), probeNow))
        check(!com.movitour.driver.ui.presenceFresh(null, probeNow))
        check(com.movitour.driver.ui.checkoutSameAmount(true, 4.0, "\$4.00"))
        check(!com.movitour.driver.ui.checkoutSameAmount(true, 5.50, "\$8.00"))
        check(!com.movitour.driver.ui.checkoutSameAmount(false, 4.0, "\$4.00"))
        check(!com.movitour.driver.ui.checkoutSameAmount(true, null, "\$4.00"))
        check(com.movitour.driver.ui.combineTripNote("Primera parada.", "  Pasajero esperó cinco minutos. ") == "Primera parada. Pasajero esperó cinco minutos.")
        check(com.movitour.driver.ui.combineTripNote("", "Novedad de prueba") == "Novedad de prueba")
        val firstPause = com.movitour.driver.ui.TripAdditions(startedAt = 10_000L).resume(50_000L)
        val secondPause = firstPause.copy(startedAt = 80_000L).resume(120_000L)
        check(firstPause.waitMillis == 40_000L && secondPause.waitMillis == 80_000L && secondPause.minutes(200_000L) == 1)
        var accepted: String? = if (compactActive || testActiveRelease) "TEST-001" else null
        var progress = if (compactActive) RideStatus.BOARDED else RideStatus.ACCEPTED
        var waiting = false
        var checkout: com.movitour.driver.data.DriverCheckout? = null
        val earlier = AssignedRide("OLD", "Punto anterior ficticio", "Llegada anterior", java.time.Instant.now().minusSeconds(259200).toString(), "6.00", RideStatus.COMPLETED, "TEST-ANTERIOR")
        runOnMainSync {
            activity.setContent {
                MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF112A49), secondary = Color(0xFFFFCF27), background = Color(0xFFF3F6FA), surface = Color.White)) {
                    var released by remember { mutableStateOf<String?>(null) }
                    var paused by remember { mutableStateOf(false) }
                    var pausedUntil by remember { mutableStateOf<java.time.Instant?>(null) }
                    var page by remember { mutableStateOf(DriverDestination.Online) }
                    var returnToMapRequest by remember { mutableIntStateOf(0) }
                    DriverDrawer(page, true, null, null, {
                        if (it == DriverDestination.Home || it == DriverDestination.Online) {
                            page = DriverDestination.Online
                            returnToMapRequest++
                        } else page = it
                    }, dispatchEmergencyDialer = { intent ->
                        check(intent.action == Intent.ACTION_DIAL && intent.dataString == "tel:911")
                        android.util.Log.i("MapProbe", "ECU 911 dialer intent intercepted; no call")
                        throw android.content.ActivityNotFoundException("Synthetic no-dialer test")
                    }, sendFleetSafetyAlert = {
                        android.util.Log.i("MapProbe", "synthetic fleet alert confirmed; no network call")
                        true
                    }) { openMenu ->
                    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                        DriverTopBar(openMenu)
                        key(page) {
                            val pageModifier = if (page == DriverDestination.Online || page == DriverDestination.Chat) Modifier.weight(1f) else Modifier.verticalScroll(rememberScrollState())
                            Column(pageModifier.padding(10.dp)) {
                                if (page == DriverDestination.Referrals) {
                                    // Exact production screen; data and writes stay synthetic/offline.
                                    DriverReferralsScreen(repo, { page = DriverDestination.Online },
                                        readRecords = { listOf("Referido de prueba · Pasajero · Pendiente") },
                                        readLinks = { emptyList() },
                                        saveReferral = { _, _, _ -> error("This probe must not write referrals") })
                                } else if (page == DriverDestination.Chat) {
                                    TripChat(null,false) { page = DriverDestination.Online }
                                } else if (page == DriverDestination.History) {
                                    for (number in listOf("TRI-001-2026","VEN-002-2026")) {
                                        val sample = AssignedRide("test", "Parque Centenario", "Malecón 2000", "", "8.00", RideStatus.ACCEPTED, number)
                                        Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = rideCompanyTint(number))) {
                                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                RideSummary(number, "14/12/2026 · 08:30", "Pasajero de prueba", sample.origin, sample.destination, sample.driverFare)
                                                if (number.startsWith("TRI")) IntegratedRideNavigation(sample)
                                                else Text("Finalizada")
                                            }
                                        }
                                    }
                                } else if (page == DriverDestination.Passenger) PassengerScreen(null, { page = DriverDestination.Online }) else if (page == DriverDestination.Profile) {
                                    DriverProfileCard(Json.parseToJsonElement("""{"nombre":"Conductor de prueba","categoria":"socio_conductor","licencia_vence":"2028-01-15","vehiculos_asignados":[{"placa":"ABC-0123","unidad":105}]}""").jsonObject)
                                    var testPhone by remember { mutableStateOf("+593900000000") }
                                    DriverContactCard("conductor@example.org", testPhone, true,
                                        onEmail = { next ->
                                            check(next == "nuevo@example.org")
                                            android.util.Log.i("MapProbe", "synthetic email change requested; no mail sent")
                                            "Solicitud iniciada. Revisa tus correos para verificar el cambio."
                                        },
                                        onPhone = { next ->
                                            check(next == "+593987654321")
                                            testPhone = next
                                        })
                                    var packet by remember { mutableStateOf(DriverDocumentPacket()) }
                                    DriverDocumentsForm(packet, false, onRetry = {}, onPick = { slot ->
                                        packet = packet.copy(files = packet.files + slot.key)
                                    }, onSend = { packet = packet.copy(state = "en_revision") })
                                    OutlinedButton(onClick = { page = DriverDestination.Online }) { Text("← Volver a Carreras en línea") }
                                } else DispatchInbox(repo,"simulado",modifier=if(page == DriverDestination.Online) Modifier.weight(1f) else Modifier,page=page,vehicles=listOf(Vehicle("ABC-0123","Amarillo",JsonPrimitive("105"))),showDispatchGpsSharing=true,driverPaused=paused,
                                    timedPauseUntil=pausedUntil, returnToMapRequest=returnToMapRequest, onTimedPause={ minutes ->
                                        paused=minutes>0
                                        pausedUntil=if(paused) java.time.Instant.now().plusSeconds(minutes*60L) else null
                                    },
                                    onRequestActiveCancellation = { draft ->
                                        check("TEST-001" in draft && "Problema con el vehículo" in draft)
                                        check(progress == RideStatus.BOARDED)
                                        android.util.Log.i("MapProbe", "synthetic cancellation draft; no status change and no message sent")
                                    },
                                    releaseActive = { id, reason ->
                                        check(testActiveRelease && id == "TEST-001" && reason == "Carrera equivocada")
                                        accepted = null
                                        android.util.Log.i("MapProbe", "synthetic active assignment released; no network write")
                                        true
                                    },
                                    readAssignments = {
                                        if (testOffers && java.io.File(targetContext.filesDir, "test-poll-unavailable").exists()) {
                                            throw java.io.IOException("Synthetic list refresh failure")
                                        }
                                        if (testActiveRelease) fixture.take(1).filter { accepted != null }.map { it.copy(status = RideStatus.ACCEPTED) }
                                        else if (compactActive) listOf(fixture.first().copy(status = RideStatus.BOARDED))
                                        else if (!testOffers && java.io.File(targetContext.filesDir, "qa-active-map").exists()) listOf(fixture.first().copy(status = RideStatus.ACCEPTED))
                                        else if (!testOffers) emptyList() else fixture.map { if (it.id == accepted) it.copy(status = progress, checkout = checkout, waitingForPassenger = waiting, broadcast = false) else if (it.id == released) it.copy(origin = "https://maps.example/pickup", destination = "Avenida de prueba", passenger = "No disponible", originGps = null, broadcast = true, noticeSeconds = 0, originHasGps = true, originReference = "Puerta azul", destinationReference = "Entrada lateral") else it } + earlier +
                                        fixture.first().copy(id = "LIBRE", number = "TEST-OFERTA", broadcast = true, noticeSeconds = 0,
                                            announcedAt = java.time.Instant.parse(fixture.first().announcedAt!!).minusSeconds(120L).toString()) +
                                        if (progress == RideStatus.COMPLETED) listOf(
                                            earlier.copy(id = "PEND-CIERRE-1", number = "TEST-CIERRE-1", status = RideStatus.ACCEPTED, driverFare = "Por confirmar"),
                                            earlier.copy(id = "PEND-CIERRE-2", number = "TEST-CIERRE-2", status = RideStatus.ACCEPTED)
                                        ) else emptyList() },
                                    readRelaunches = { emptySet() },
                                    confirmAssignment = { id,minutes -> check(minutes==10); check(testOffers); check(accepted == null); accepted = id; android.util.Log.i("MapProbe","mock accepted " + id) },
                                    rejectAssignment = { id -> check(testOffers && id == "TEST-001"); released = id; true },
                                    confirmBroadcast = { id,minutes -> android.util.Log.i("MapProbe","synthetic accept requested $id, released=$released, eta=$minutes, accepted=$accepted"); check(testOffers && released == id && minutes == 10 && accepted == null); accepted = id; android.util.Log.i("MapProbe","mock accepted " + id) },
                                    readPassenger = { id ->
                                        check(testOffers && accepted == id && progress in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED))
                                        com.movitour.driver.data.AssignedPassenger("Pasajero Ejemplo", "0900000000", "Parque Centenario", "Puerta de prueba", "-2.178,-79.886", "Malecón 2000", "Entrada de prueba", "https://maps.google.com/?q=-2.192,-79.878")
                                    },
                                    waitAssignment = { id -> check(testOffers && id == accepted && progress == RideStatus.ACCEPTED); waiting = true; true },
                                    advanceAssignment = { id, action ->
                                        check(testOffers && id == accepted)
                                        when (action) {
                                            "abordar" -> { check(progress == RideStatus.ACCEPTED); waiting = false; progress = RideStatus.BOARDED; "en_curso" }
                                            "terminar" -> { check(progress == RideStatus.BOARDED); progress = RideStatus.COMPLETED; "finalizada" }
                                            else -> error("Acción no prevista")
                                        }
                                    },
                                    arriveAssignment = { id ->
                                        check(testOffers && id == accepted && progress == RideStatus.BOARDED)
                                        com.movitour.driver.data.DriverCheckout("efectivo", true, 5.5).also { checkout = it }
                                    },
                                    closeAssignment = { id, paid, amount, rating ->
                                        check(testOffers && id == accepted && paid && amount == 5.5 && rating == 4)
                                        check(progress == RideStatus.BOARDED && checkout != null)
                                        progress = RideStatus.COMPLETED
                                        checkout = null
                                        android.util.Log.i("MapProbe","mock closed " + id)
                                    },
                                    closeWithDetails = { id, paid, amount, rating, minutes, comment ->
                                        check(testOffers && id == accepted && paid && amount == 5.5 && rating == 4)
                                        check(progress == RideStatus.BOARDED && checkout != null && minutes == 7 && comment == "Paradas: Parada de prueba\nPrueba de cierre")
                                        progress = RideStatus.COMPLETED
                                        checkout = null
                                        android.util.Log.i("MapProbe","mock closed " + id + " with wait and comment")
                                    },
                                    readHistory = { _, _ ->
                                        val date = java.time.Instant.now().toString()
                                        listOf(
                                            com.movitour.driver.data.PortalRide("TEST-REALIZADA", date, "Origen ficticio", "Destino ficticio", "finalizada", "4.00"),
                                            com.movitour.driver.data.PortalRide("TEST-ANULADA", date, "Origen ficticio", "Destino ficticio", "anulada", "4.00"),
                                            com.movitour.driver.data.PortalRide("TEST-PENDIENTE", date, "Origen ficticio", "Destino ficticio", "asignada", "4.00"))
                                    },
                                    onReturnToOnline=if(page==DriverDestination.Online)null else { {page=DriverDestination.Online} })
                            }
                        }
                    }
                }
            }
        }
        }
        fun locate(view: android.view.View): com.google.android.gms.maps.MapView? {
            if (view is com.google.android.gms.maps.MapView) return view
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) {
                locate(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        repeat(600) {
            Thread.sleep(1000)
            runOnMainSync {
                val map = locate(activity.window.decorView) ?: return@runOnMainSync
                val camera = map.tag as? DriverCamera ?: return@runOnMainSync
                val pin = camera.marker ?: return@runOnMainSync
                if (java.io.File(targetContext.filesDir, "test-camera-course").delete()) {
                    val pos = pin.position
                    val vehicle = Vehicle("ABC-0123", "Amarillo", JsonPrimitive("105"))
                    fun sample(course: Float, secondsAgo: Long) = android.location.Location("gps").apply {
                        latitude = pos.latitude; longitude = pos.longitude
                        accuracy = 4f; speed = 8f; bearing = course; bearingAccuracyDegrees = 8f
                        elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() - secondsAgo * 1_000_000_000L
                    }
                    camera.recenter()
                    camera.update(sample(180f, 1), vehicle, true)
                    check(kotlin.math.abs(camera.map.cameraPosition.bearing - 180f) < 0.1f)
                    camera.update(sample(90f, 0), vehicle, true)
                    check(kotlin.math.abs(camera.map.cameraPosition.bearing - 90f) < 0.1f)
                    check(camera.marker?.position == pos)
                    android.util.Log.i("MapProbe", "synthetic camera follows course south and east without displacing marker")
                }
                val center = camera.map.cameraPosition.target
                val screen = IntArray(2)
                map.getLocationOnScreen(screen)
                android.util.Log.i("MapProbe", "mapBounds ${screen[1]} ${screen[1] + map.height}")
                android.util.Log.i("MapProbe", "orientation ${camera.map.cameraPosition.bearing} ${pin.position.latitude} ${pin.position.longitude}")
                android.util.Log.i("MapProbe", "coords ${center.latitude} ${center.longitude} ${pin.position.latitude} ${pin.position.longitude} ${camera.map.cameraPosition.zoom}")
            }
        }
        finish(0, Bundle())
    }
}