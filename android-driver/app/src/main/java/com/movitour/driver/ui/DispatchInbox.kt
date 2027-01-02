package com.movitour.driver.ui
import com.movitour.driver.meter.TripMeter
import com.movitour.driver.DispatchLocationService

import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.movitour.driver.data.DispatchRideRepository
import com.movitour.driver.data.DriverCheckout
import com.movitour.driver.data.Directions
import com.movitour.driver.data.RoutePoint
import com.movitour.driver.data.RideNoLongerAvailable
import com.movitour.driver.playRideAlert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import android.os.SystemClock
import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager

private const val OFFER_WINDOW_SECONDS = 60
private data class CheckedRideAlert(val id: String?, val expiry: Long, val rides: List<AssignedRide>, val checkedAt: Long)

/**
 * Wires the incoming ride screen to the real dispatch read repository.
 * Requires the authenticated driver's ID resolved server-side and RLS in Supabase.
 */
@Composable
internal fun DispatchInbox(
    repository: DispatchRideRepository,
    authenticatedDriverId: String,
    modifier: Modifier = Modifier,
    onReturnToOnline: (() -> Unit)? = null,
    acceptedFromAnotherScreen: String? = null,
    onAcceptedFromAnotherScreen: ((String) -> Unit)? = null,
    onAcceptanceHandoffShown: (() -> Unit)? = null,
    page: DriverDestination = DriverDestination.Online,
    vehicles: List<Vehicle> = emptyList(),
    deadlines: MutableMap<String,Long>? = null,
    offeredRideIds: MutableSet<String>? = null,
    readAssignments: suspend () -> List<AssignedRide> = { repository.assignedRides(authenticatedDriverId) },
    confirmAssignment: suspend (String,Int) -> Unit = { id,m -> repository.acceptRide(id,m) },
    rejectAssignment: suspend (String) -> Boolean = repository::releaseAssignmentAsOffer,
    confirmBroadcast: suspend (String,Int) -> Unit = { id,m -> repository.acceptRide(id,m,broadcast=true) },
    advanceAssignment: suspend (String, String) -> String = { id, action -> repository.advanceRide(id, action) },
    waitAssignment: suspend (String) -> Boolean = { id -> repository.markWaiting(id) },
    driverPaused: Boolean = false,
    offersSyncError: String? = null,
    onTogglePause: (() -> Unit)? = null,
    onDispatchChat: (() -> Unit)? = null,
    readActiveWhatsAppContact: suspend (String) -> com.movitour.driver.data.ActiveWhatsAppContact? = repository::activeWhatsAppContact,
    openArrivalWhatsApp: ((String, String) -> Boolean)? = null,
    openCustomerWhatsApp: ((android.net.Uri) -> Boolean)? = null,
    launchCheckoutDictation: ((Intent, (androidx.activity.result.ActivityResult) -> Unit) -> Unit)? = null,
    launchCheckoutNativeDictation: ((Intent, (String?) -> Unit) -> Unit)? = null,
    onTimedPause: ((Int) -> Unit)? = null,
    timedPauseUntil: java.time.Instant? = null,
    timedPauseBusy: Boolean = false,
    returnToMapRequest: Int = 0,
    alertRideId: String? = null,
    alertExpiry: Long = 0L,
    alertWasScheduled: Boolean = false,
    alertRelaunchEvent: String? = null,
    relaunchState: com.movitour.driver.data.RelaunchAlertState? = null,
    onAlertHandled: () -> Unit = {},
    onAlertDecision: ((String)->Unit)? = null,
    sharedNavigationText: String? = null,
    onSharedNavigationHandled: () -> Unit = {},
    readNavigationRoute: (suspend (RoutePoint)->Directions)? = null,
    readNavigationManualRoute: (suspend (RoutePoint,RoutePoint)->Directions)? = null,
    readNavigationSearch: (suspend (String)->List<ManualCandidate>)? = null,
    timedPauseError: String? = null,
    checkoutSupported: Boolean? = true,
    showDispatchGpsSharing: Boolean = false,
    locationConsentManaged: Boolean = false,
    arriveAssignment: suspend (String) -> DriverCheckout = { repository.arriveAtDestination(it) },
    readCentralReceipt: suspend (String) -> com.movitour.driver.data.CentralReceipt? = repository::centralReceipt,
    closeAssignment: suspend (String, Boolean, Double?, Int?) -> Unit = { id, paid, amount, rating -> repository.closeRide(id, paid, amount, rating) },
    readPassenger: suspend (String) -> com.movitour.driver.data.AssignedPassenger? = repository::assignedPassenger,
    closeWithDetails: suspend (String, Boolean, Double?, Int?, Int?, String?) -> Unit = repository::closeRideWithDetails,
    onRequestActiveCancellation: ((String) -> Unit)? = null,
    releaseActive: suspend (String, String) -> Boolean = repository::releaseActiveAssignment,
    releaseScheduled: suspend (String, String) -> Boolean = repository::cancelOwnScheduledRide,
    meterGpsActive: Boolean = DispatchLocationService.active,
    readHistory: suspend (java.time.LocalDate, java.time.LocalDate) -> List<com.movitour.driver.data.PortalRide> = { from, to -> repository.portalHistory(from, to) }
) {
    val completedOnly = page == DriverDestination.Completed
    val historyOnly = page == DriverDestination.History || completedOnly
    var rides by remember { mutableStateOf<List<AssignedRide>>(emptyList()) }
    var showHistory by remember(page) { mutableStateOf(historyOnly) }
    var today by remember { mutableStateOf(java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil"))) }
    LaunchedEffect(Unit) { while (true) { today = java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil")); kotlinx.coroutines.delay(30000) } }
    var historyRefresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var assignmentsLoaded by remember(repository, authenticatedDriverId) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var acceptingRideId by remember { mutableStateOf<String?>(null) }
    var acceptanceMessage by remember { mutableStateOf<String?>(null) }
    var releasedAssignmentNotice by remember { mutableStateOf(false) }
    var acceptanceError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }

    val currentAssignmentsReader by rememberUpdatedState(readAssignments)
    val offeredIds = offeredRideIds ?: remember(repository, authenticatedDriverId) { mutableSetOf<String>() }
    var offer by remember(repository, authenticatedDriverId) { mutableStateOf<Pair<String, Long>?>(null) }
    var secondsLeft by remember { mutableIntStateOf(OFFER_WINDOW_SECONDS) }
    var offerSoundInForeground by remember { mutableStateOf(false) }
    // Keep a user-opened native alert through transient Activity pause/resume (notification shade).
    var explicitNativeOffer by remember(repository,authenticatedDriverId) { mutableStateOf(false) }
    val context = LocalContext.current
    val pendingMeter = remember(authenticatedDriverId) {
        context.getSharedPreferences("meter_viper_"+authenticatedDriverId, android.content.Context.MODE_PRIVATE)
    }
    var sendRevision by remember(pendingMeter) { mutableIntStateOf(0) }
    fun finishMeter(id: String) {
        TripMeter.flush(id)
        val result = TripMeter.snapshot(id) ?: return
        // Preserve a single immutable result until Central acknowledges it. Do not
        // discard the running meter if the durable queue could not be written.
        if (!pendingMeter.contains(id) && !pendingMeter.edit().putString(id,result.joinToString(",")).commit()) {
            acceptanceError = "No se pudo guardar la medición VIPER. Revisa el espacio y vuelve a intentarlo."
            return
        }
        TripMeter.end(id)
        sendRevision++
    }
    LaunchedEffect(repository,authenticatedDriverId,sendRevision) {
        var retryDelay = 15000L
        while (true) {
            for ((id,raw) in pendingMeter.all) {
                val data = (raw as? String)?.split(",")?.mapNotNull { it.toLongOrNull() } ?: continue
                if (data.size != 3) continue
                try {
                    kotlinx.coroutines.withTimeoutOrNull(6000L) {
                        if (repository.reportMeasurement(id,data.toLongArray())) {
                            pendingMeter.edit().remove(id).apply()
                            context.getSharedPreferences("viper_ack_"+authenticatedDriverId,0)
                                .edit().putLong("last",System.currentTimeMillis()).apply()
                        }
                    }
                } catch (e: CancellationException) { throw e }
                  catch (_: Exception) { continue }
            }
            kotlinx.coroutines.delay(retryDelay)
            retryDelay = (retryDelay*2).coerceAtMost(300000L)
        }
    }
    val relaunches = relaunchState ?: remember(repository, authenticatedDriverId) {
        com.movitour.driver.data.RelaunchAlertState(context.getSharedPreferences("driver-relaunch-alerts", android.content.Context.MODE_PRIVATE), authenticatedDriverId)
    }
    val tripExtras = remember(context, authenticatedDriverId) {
        TripAdditionStore(context.getSharedPreferences("trip_additions", android.content.Context.MODE_PRIVATE), authenticatedDriverId)
    }
    var extrasRevision by remember(tripExtras) { mutableIntStateOf(0) }
    fun additions(id: String): TripAdditions {
        @Suppress("UNUSED_VARIABLE") val revision = extrasRevision
        return tripExtras.read(id)
    }
    fun saveAdditions(id: String, value: TripAdditions) { tripExtras.put(id, value); extrasRevision++ }
    var extraStopRide by remember { mutableStateOf<String?>(null) }
    var extraStopText by remember { mutableStateOf("") }
    var driverOfferFix by remember(authenticatedDriverId) { mutableStateOf<android.location.Location?>(null) }
    val owner = remember(context) {
        generateSequence(context) { ctx -> (ctx as? android.content.ContextWrapper)?.baseContext?.takeUnless { it === ctx } }
            .filterIsInstance<LifecycleOwner>().firstOrNull()
    }
    var foreground by remember(owner) { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) }
    DisposableEffect(owner) {
        val listener = LifecycleEventObserver { source, _ ->
            foreground = source.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!foreground && !explicitNativeOffer) offer = null
        }
        owner?.lifecycle?.addObserver(listener)
        onDispose { owner?.lifecycle?.removeObserver(listener) }
    }
    // An intent can arrive before the first post-resume fetch. Never dismiss it using the old list.
    var checkedAlert by remember(repository) { mutableStateOf<CheckedRideAlert?>(null) }
    val handoffStartedAt = remember(alertRideId,alertExpiry) { SystemClock.elapsedRealtime() }
    LaunchedEffect(repository, authenticatedDriverId, refresh, foreground, alertRideId, alertExpiry) {
        if (!foreground) return@LaunchedEffect
        checkedAlert = null
        var consecutiveFailures = 0
        while (true) {
            loading = !assignmentsLoaded
            try {
                val startedRefresh = refresh
                val latest = kotlinx.coroutines.withTimeout(12_000L) { currentAssignmentsReader() }
                if (acceptingRideId == null && refresh == startedRefresh) {
                    val changed = relaunches.reconcile(latest.mapNotNull { it.relaunch }, offeredIds, deadlines) { id ->
                        context.getSystemService(android.app.NotificationManager::class.java).cancel(id.hashCode())
                    }
                    if (offer?.first?.let { it in changed } == true) { offer = null; explicitNativeOffer = false }
                    val previous = rides.associateBy { it.id }
                    rides = latest.map { next ->
                        val old = previous[next.id]?.takeIf { !it.broadcast && !next.broadcast && it.status == next.status }
                        if (old == null) next else next.copy(
                            checkout = next.checkout ?: old.checkout,
                            waitingForPassenger = next.waitingForPassenger || old.waitingForPassenger,
                            waitStartedAt = next.waitStartedAt ?: old.waitStartedAt)
                    }
                    // Pair the intent identity and its actual read in one immutable snapshot.
                    checkedAlert = CheckedRideAlert(alertRideId,alertExpiry,latest.toList(),SystemClock.elapsedRealtime())
                    assignmentsLoaded = true
                }
                consecutiveFailures = 0
                error = null
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                consecutiveFailures++
                error = "No pudimos consultar las carreras de Despacho."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                consecutiveFailures++
                error = "No pudimos consultar las carreras de Despacho."
            } finally {
                loading = false
            }
            kotlinx.coroutines.delay(when {
                consecutiveFailures >= 3 -> 12_000L
                consecutiveFailures > 0 -> 4_000L
                page in listOf(DriverDestination.Online, DriverDestination.Alerts) -> 3_000L
                else -> 10_000L
            })
        }
    }

    var focusedRideId by remember(repository, authenticatedDriverId) { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(java.time.Instant.now()) }
    LaunchedEffect(Unit) { while (true) { now = java.time.Instant.now(); kotlinx.coroutines.delay(1000) } }
    var localWaitStarted by remember(repository, authenticatedDriverId) { mutableStateOf<Pair<String, java.time.Instant>?>(null) }
    var detailsForId by remember(repository, authenticatedDriverId) { mutableStateOf<String?>(null) }
    var showScheduled by remember { mutableStateOf(false) }
    LaunchedEffect(returnToMapRequest) {
        if (returnToMapRequest != 0) {
            showScheduled = false
        }
    }
    LaunchedEffect(acceptedFromAnotherScreen, rides) {
        val id = acceptedFromAnotherScreen ?: return@LaunchedEffect
        if (rides.any { it.id == id && !it.broadcast && it.status in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED) && !isScheduledRide(it, now) }) {
            showScheduled = false
            focusedRideId = id
            detailsForId = id
            onAcceptanceHandoffShown?.invoke()
        }
    }
    val returnToRides: () -> Unit = {
        showScheduled = false
        onReturnToOnline?.invoke()
    }
    val canReturn = showScheduled || onReturnToOnline != null
    androidx.activity.compose.BackHandler(enabled = canReturn, onBack = returnToRides)
    val scheduledRides = rides.filter { isScheduledRide(it, now) }.sortedBy { it.requestedTime }
    val activeRides = rides.filter { (it.status == RideStatus.PENDING || it.status == RideStatus.ACCEPTED || it.status == RideStatus.BOARDED) && !isScheduledRide(it, now) }
    val started = activeRides.filter { it.status == RideStatus.ACCEPTED || it.status == RideStatus.BOARDED }
    val currentInProgress = started.firstOrNull { it.id == focusedRideId && (it.status == RideStatus.BOARDED || it.waitingForPassenger) }
        ?: started.firstOrNull { it.status == RideStatus.BOARDED }
        ?: started.firstOrNull { it.waitingForPassenger }
    val street = repository.street
    // A confirmed arrival starts VIPER; boarding continues the same ride meter.
    val meterCandidates = activeRides.filter {
        !it.broadcast && it.status == RideStatus.BOARDED
    }
    val measured = meterCandidates.firstOrNull { TripMeter.isMeasuring(it.id) }
        ?: meterCandidates.singleOrNull()
    LaunchedEffect(street.active,street.busy,assignmentsLoaded, meterCandidates.map { it.id }, measured?.id, measured?.checkout, meterGpsActive) {
        if (assignmentsLoaded && !street.active && !street.busy) {
            if (meterCandidates.isEmpty()) TripMeter.reset()
            else if (measured != null) {
                if (measured.checkout != null) finishMeter(measured.id)
                else if (meterGpsActive) TripMeter.begin(context,measured.id,true)
            }
        }
    }
    val featuredRide = if(street.active) null else currentInProgress ?: started.firstOrNull { it.id == focusedRideId }
        ?: started.firstOrNull { it.advanced }
        ?: started.filter { rideLocalDay(it.requestedTime) == today ||
            com.movitour.driver.data.DispatchSchedule.reminderDue(it.scheduledRelease, it.requestedTime, now) }
            .maxWithOrNull(compareBy<AssignedRide> { it.status == RideStatus.BOARDED }.thenBy { it.requestedTime })
    // Keep Android's normal lock behavior for offers, reservations and completed rides.
    // No background wake lock, and a manual lock still works.
    val keepTripScreenOn = featuredRide != null || street.active
    val tripWindow = remember(context) {
        generateSequence(context) { ctx -> (ctx as? ContextWrapper)?.baseContext?.takeUnless { it === ctx } }
            .filterIsInstance<Activity>().firstOrNull()?.window
    }
    DisposableEffect(tripWindow, keepTripScreenOn) {
        if (keepTripScreenOn) tripWindow?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (keepTripScreenOn) tripWindow?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    val visibleRides = when {
        page == DriverDestination.Alerts -> activeRides.filter { it.status == RideStatus.PENDING }
        showScheduled -> scheduledRides
        page == DriverDestination.Online -> listOfNotNull(featuredRide)
        else -> activeRides
    }
    val reservedDue = started.filter { it.status == RideStatus.ACCEPTED && !it.waitingForPassenger &&
        com.movitour.driver.data.DispatchSchedule.reminderDue(it.scheduledRelease, it.requestedTime, now)
    }.map { it.id }
    var scheduledNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(foreground, driverPaused, page, loading, error, reservedDue, scheduledNotice, currentInProgress?.id) {
        if (!foreground || driverPaused || page != DriverDestination.Online || loading || error != null ||
            scheduledNotice != null || currentInProgress != null) return@LaunchedEffect
        scheduledNotice = reservedDue.firstOrNull { offeredIds.add("programada:$it") }
    }
    val scheduledNoticeId = scheduledNotice
    if (scheduledNoticeId != null) {
        LaunchedEffect(scheduledNoticeId, foreground, driverPaused) {
            if (!foreground || driverPaused) { scheduledNotice = null; return@LaunchedEffect }
            val tone = playRideAlert(context)
            try { kotlinx.coroutines.delay(60_000); scheduledNotice = null }
            finally { runCatching { tone?.stop() } }
        }
        AlertDialog(onDismissRequest = { scheduledNotice = null },
            title = { Text("Tu carrera programada está próxima") },
            text = { Text("Ya está reservada para ti. Ábrela para ver los datos del pasajero y la ruta.") },
            confirmButton = { Button(onClick = {
                scheduledNotice = null
                showScheduled = false
                focusedRideId = scheduledNoticeId
                detailsForId = scheduledNoticeId
            }) { Text("Ver carrera") } },
            dismissButton = { TextButton(onClick = { scheduledNotice = null }) { Text("Cerrar aviso") } })
    }
    val navy = Color(0xFF112A49)
    val yellow = Color(0xFFFFCF27)
    val pendingRides = rides.filter { it.status == RideStatus.PENDING && !isScheduledRide(it, now) && (!driverPaused || !it.broadcast) }
    val occupied = street.active || street.busy || rides.any { !it.broadcast && it.status in setOf(RideStatus.ACCEPTED,RideStatus.BOARDED) && !isScheduledRide(it, now) }
    // A street ride can preview offers but must never accept them while occupied.
    val streetPreview = street.active && !driverPaused
    val queuedAssignments = pendingRides.filterNot { it.broadcast }.sortedBy { it.requestedTime }
    val freeOffers = pendingRides.filter { it.broadcast }
    var offersTab by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<String?>(null) }
    var lastPresentedId by remember { mutableStateOf<String?>(null) }
    var eta by remember { mutableStateOf<Int?>(null) }
    var inlineEta by remember(picker, offersTab) { mutableStateOf<Pair<String, Int>?>(null) }
    var confirmedEta by remember { mutableStateOf(mapOf<String, Int>()) }
    LaunchedEffect(driverPaused) {
        if (driverPaused) {
            explicitNativeOffer = false
            offer = null
        }
    }
    LaunchedEffect(driverPaused, foreground, page, showScheduled, pendingRides.map { Triple(it.id,it.noticeSeconds,it.relaunch?.evento) }, loading, error, picker, acceptingRideId, offer, detailsForId, occupied, streetPreview, scheduledNotice, alertRideId) {
        if (alertRideId != null) return@LaunchedEffect
        if (driverPaused || !foreground || page != DriverDestination.Online || (occupied && !streetPreview) || loading || error != null || detailsForId != null || scheduledNotice != null ||
            picker != null || acceptingRideId != null || offer != null) return@LaunchedEffect
        val ride = pendingRides.firstOrNull { it.id !in offeredIds && (!relaunches.alreadyPresented(it.id) || deadlines?.containsKey(it.id)==true) && (it.noticeSeconds ?: 60) > 0 && (deadlines?.get(it.id) ?: Long.MAX_VALUE)>SystemClock.elapsedRealtime() && !isScheduledRide(it, java.time.Instant.now()) && (it.scheduledRelease != null || rideLocalDay(it.requestedTime) == today) } ?: return@LaunchedEffect
        offeredIds.add(ride.id)
        relaunches.markPresented(ride.id)
        lastPresentedId = ride.id
        explicitNativeOffer = false
        offerSoundInForeground = deadlines?.containsKey(ride.id) != true
        eta = null
        secondsLeft = OFFER_WINDOW_SECONDS
        val expiry = SystemClock.elapsedRealtime() + (ride.noticeSeconds ?: OFFER_WINDOW_SECONDS) * 1000L
        val end = minOf(deadlines?.getOrPut(ride.id) { expiry } ?: expiry, expiry)
        // If Android already posted the alert, leave it and its sound running.
        if(end>SystemClock.elapsedRealtime()) offer=ride.id to end
    }
    LaunchedEffect(alertRideId, alertExpiry, alertRelaunchEvent, checkedAlert, foreground, page, loading, assignmentsLoaded, error, driverPaused, acceptingRideId, streetPreview, street.busy) {
        val id = alertRideId ?: return@LaunchedEffect
        val verified = checkedAlert?.takeIf { it.id == id && it.expiry == alertExpiry } ?: return@LaunchedEffect
        if (!foreground || page != DriverDestination.Online || loading || !assignmentsLoaded || error != null || acceptingRideId != null) return@LaunchedEffect
        val nowMs = SystemClock.elapsedRealtime()
        val instant = java.time.Instant.now()
        val target = verified.rides.firstOrNull { it.id == id }
        val pending = target?.takeIf { it.status == RideStatus.PENDING && !isScheduledRide(it,instant) && (!driverPaused || !it.broadcast) }
        if (street.busy && !street.active) return@LaunchedEffect
        val verifiedOccupied = verified.rides.any { !it.broadcast && it.status in setOf(RideStatus.ACCEPTED,RideStatus.BOARDED) && !isScheduledRide(it,instant) }
        // A real relaunch can reach the native alert before a foreground read has converged.
        // Never consume or mark unavailable on that initial absence; recheck briefly.
        val eventMissing = alertRelaunchEvent != null && relaunches.event(id) == null
        if (!alertWasScheduled && alertRelaunchEvent != null && (pending == null || eventMissing) && !driverPaused && (!verifiedOccupied || streetPreview) &&
            nowMs < minOf(alertExpiry, handoffStartedAt + 9_000L)) {
            onAlertDecision?.invoke("waiting_snapshot rows=${verified.rides.size} target=${target!=null}")
            return@LaunchedEffect
        }
        if (alertExpiry > nowMs && !driverPaused) {
            if (alertWasScheduled && target != null && !target.broadcast && target.status == RideStatus.ACCEPTED &&
                !isScheduledRide(target, java.time.Instant.now())) {
                scheduledNotice = null
                offer = null
                showScheduled = false
                // If another trip is active, view the reservation without replacing it.
                if ((!street.active && !verifiedOccupied) || featuredRide?.id == id) focusedRideId = id
                detailsForId = id
                onAlertHandled()
                return@LaunchedEffect
            }
            if (!alertWasScheduled && pending != null && (!verifiedOccupied || streetPreview) && (pending.noticeSeconds ?: 60) > 0 && alertRelaunchEvent == relaunches.event(id)) {
                val end = minOf(alertExpiry, deadlines?.get(id) ?: alertExpiry,
                    nowMs + (pending.noticeSeconds ?: OFFER_WINDOW_SECONDS) * 1000L)
                if (end > nowMs) {
                    // Render the same server-authorized offer we just validated, not an earlier UI list.
                    if (rides.none { it.id == id && it.status == RideStatus.PENDING }) rides = verified.rides
                    scheduledNotice = null
                    showScheduled = false
                    detailsForId = null
                    picker = null
                    offeredIds.add(id)
                    relaunches.markPresented(id)
                    lastPresentedId = id
                    offerSoundInForeground = false
                    explicitNativeOffer = true
                    eta = null
                    secondsLeft = ((end - nowMs + 999) / 1000).toInt()
                    offer = id to end
                    onAlertDecision?.invoke("open_exact")
                    onAlertHandled()
                    return@LaunchedEffect
                }
            }
        }
        onAlertDecision?.invoke(when { alertExpiry <= nowMs -> "expired"; driverPaused -> "paused"; verifiedOccupied -> "occupied"; pending == null -> "not_pending"; alertRelaunchEvent != relaunches.event(id) -> "event_mismatch"; else -> "unavailable" })
        // A notification from an older launch cannot consume the new event.
        if (alertWasScheduled || alertRelaunchEvent == relaunches.event(id)) offeredIds.add(id)
        android.widget.Toast.makeText(context, if (driverPaused) "Estás en pausa."
            else if (verifiedOccupied && pending != null) "Ya tienes una carrera activa. Consulta Disponibles."
            else "Esta oferta ya no está disponible.", android.widget.Toast.LENGTH_SHORT).show()
        onAlertHandled()
    }
    LaunchedEffect(offer) {
        val active = offer ?: return@LaunchedEffect
        val tone = if (offerSoundInForeground) playRideAlert(context) else null
        try {
            while (offer == active) {
                val remaining = active.second - SystemClock.elapsedRealtime()
                if (remaining <= 0L) { offer = null; explicitNativeOffer = false; break }
                secondsLeft = ((remaining + 999L) / 1000L).toInt()
                kotlinx.coroutines.delay(minOf(remaining, 200L))
            }
        } finally { runCatching { tone?.stop() } }
    }
    fun rejectRide(ride: AssignedRide) {
        if (acceptingRideId != null) return
        offer = null
        explicitNativeOffer = false
        offeredIds.add(ride.id)
        relaunches.markPresented(ride.id)
        context.getSystemService(android.app.NotificationManager::class.java).cancel(ride.id.hashCode())
        if (ride.broadcast) return
        acceptingRideId = ride.id
        scope.launch {
            try {
                if (rejectAssignment(ride.id)) {
                    // Do not carry the driver's old private assignment data into a public offer.
                    rides = rides.map { if (it.id == ride.id) it.copy(origin = "", destination = "",
                        passenger = "No disponible", originGps = null, destinationGps = null, originReference = null, destinationReference = null, noticeSeconds = 0, broadcast = true) else it }
                } else {
                    android.widget.Toast.makeText(context, "No se liberó la carrera. Verifica la asignación con Central.", android.widget.Toast.LENGTH_LONG).show()
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) {
                android.widget.Toast.makeText(context, "No se pudo confirmar el rechazo. Verifica la asignación con Central.", android.widget.Toast.LENGTH_LONG).show()
              } finally { acceptingRideId = null; refresh++ }
        }
    }
    var earlyId by remember(authenticatedDriverId) { mutableStateOf<String?>(null) }
    fun commitAccept(ride: AssignedRide, minutes: Int, early: Boolean = false) {
        val eligible = if (early) scheduledRides.filterNot { it.broadcast } else pendingRides
        if ((minutes !in listOf(10, 15, 20) && !(early && minutes == 5)) || acceptingRideId != null || occupied ||
            loading || error != null || eligible.none { it.id == ride.id && it.status == ride.status }) return
        picker = null
        offer = null
        offeredIds.add(ride.id)
        relaunches.markPresented(ride.id)
        context.getSystemService(android.app.NotificationManager::class.java).cancel(ride.id.hashCode())
       acceptingRideId = ride.id
       acceptanceError = null
       acceptanceMessage = null
       releasedAssignmentNotice = false
       scope.launch {
           try {
               if (ride.broadcast) confirmBroadcast(ride.id, minutes) else confirmAssignment(ride.id, minutes)
               if (early) repository.markAdvanced(authenticatedDriverId, ride)
               showScheduled = false
               focusedRideId = ride.id
               confirmedEta = confirmedEta + (ride.id to minutes)
               rides = rides.map { if (it.id == ride.id) it.copy(status = RideStatus.ACCEPTED, broadcast = false, advanced = early, scheduledRelease = null) else it }
               detailsForId = ride.id
               acceptanceMessage = "Carrera aceptada · ${minutes} min para llegar al origen."
               onAcceptedFromAnotherScreen?.invoke(ride.id)
           } catch (e: CancellationException) { throw e }
             catch (e: RideNoLongerAvailable) { rides = rides.filterNot { it.id == ride.id }; acceptanceError = e.message }
             catch (_: Exception) { acceptanceError = "No se pudo confirmar la aceptación. Revisa el estado antes de repetir." }
           finally { acceptingRideId = null; refresh++ }
       }
    }
    earlyId?.let { id ->
        val ride = scheduledRides.firstOrNull { it.id == id && !it.broadcast }
        if (ride == null || occupied || !showScheduled) {
            LaunchedEffect(id) { earlyId = null }
        } else {
            var choice by remember(id) { mutableStateOf<Int?>(null) }
            val ready = !loading && error == null && acceptingRideId == null
            AlertDialog(onDismissRequest = { earlyId = null },
                title = { Text("Aceptar ahora · ${ride.number}") },
                text = { Column {
                    Text("La carrera pasará a En camino antes de la hora prevista.")
                    Text("Minutos para llegar al origen", fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(5, 10, 15, 20).forEach { minutes ->
                            RideNavButton("$minutes", Modifier.weight(1f), active = choice == minutes,
                                enabled = ready) { choice = minutes }
                        }
                    }
                } },
                confirmButton = { Button(enabled = ready && choice != null, onClick = {
                    choice?.let { commitAccept(ride, it, early = true) }
                    earlyId = null
                }) { Text("Confirmar aceptación") } },
                dismissButton = { TextButton(onClick = { earlyId = null }) { Text("Cancelar") } })
        }
    }
    picker?.let { action ->
        AlertDialog(onDismissRequest = { picker = null }, containerColor = Color.White, titleContentColor = navy, textContentColor = navy,
            title = { Text(if (action == "Aceptar") "Carreras para aceptar" else action, fontWeight = FontWeight.Bold) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RideNavButton("Asignadas", Modifier.weight(1f), active = !offersTab) { offersTab=false }
                    RideNavButton("En espera", Modifier.weight(1f), active = offersTab) { offersTab=true }
                }
                val list = if (offersTab) freeOffers else queuedAssignments
                if (occupied) Text("Termina tu carrera actual antes de aceptar otra.", fontWeight = FontWeight.SemiBold)
                val resumable = if (!street.active && offersTab && action != "Rechazar") started
                    .filter { !it.broadcast && (rideLocalDay(it.requestedTime) != today || it.id != featuredRide?.id) }
                    .sortedBy { it.requestedTime } else emptyList()
                if (error == null && resumable.isNotEmpty()) {
                    Text("Tus carreras por cerrar (${resumable.size})", fontWeight = FontWeight.Bold)
                    Text(if (currentInProgress == null) "Ya fueron aceptadas. Retoma una a la vez."
                         else "Termina el servicio que estás atendiendo antes de retomar otro.")
                    resumable.forEach { ride ->
                        Text(ride.number + " · " + ecuadorRideDate(ride.requestedTime), fontWeight = FontWeight.Bold)
                        Text(if (ride.status == RideStatus.BOARDED) "A bordo" else if (ride.waitingForPassenger) "En espera de pasajero" else "Aceptada")
                        Text(ride.origin + " → " + ride.destination, style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = (currentInProgress == null || currentInProgress.id == ride.id) && acceptingRideId == null, onClick = {
                            focusedRideId = ride.id
                            picker = null
                        }) { Text("Retomar " + ride.number) }
                        HorizontalDivider()
                    }
                    Text("Ofertas libres", fontWeight = FontWeight.Bold)
                }
                if (error != null) Text("No se pudo consultar la lista. Vuelve a intentarlo.")
                else if (list.isEmpty()) Text(if (loading) "Consultando…" else if (offersTab) "No hay ofertas libres en espera." else "No tienes asignaciones pendientes.")
                else list.forEach { ride ->
                    if (occupied && !ride.broadcast) Text("En cola", fontWeight = FontWeight.Bold)
                    RideOfferDetails(ride, navy, driverOfferFix)
                    val choice = inlineEta?.takeIf { it.first == ride.id }?.second ?: 10
                    val available = !occupied && !loading && acceptingRideId == null
                    if (action != "Rechazar" && !occupied) ArrivalTimeChoices(choice, available) { inlineEta = ride.id to it }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!street.active && action != "Rechazar") Button(enabled = available,
                            onClick = { commitAccept(ride, choice) },
                            colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text("Aceptar carrera") }
                        if (!street.active && action != "Aceptar") TextButton(onClick = { rejectRide(ride) }) { Text("Rechazar") }
                    }
                    HorizontalDivider()
                }
            }
        }, confirmButton = { TextButton(onClick = { picker = null }) { Text("Cerrar") } })
    }
    val offerSnapshot = offer
    val offeredRide = offerSnapshot?.let { active -> pendingRides.firstOrNull { it.id == active.first } }
    LaunchedEffect(offerSnapshot, offeredRide?.id,foreground,assignmentsLoaded,loading,error) {
        // A previous dialog's cleanup must not clear the next offer queued by another effect.
        if (offerSnapshot != null && offeredRide == null && offer == offerSnapshot && foreground && assignmentsLoaded && !loading && error == null) { offer = null; explicitNativeOffer = false }
    }
    if (!street.active) offeredRide?.let { ride ->
        val active = offer?.takeIf { it.first == ride.id }
        val valid = pendingRides.any { it.id == ride.id } && error == null && !loading && acceptingRideId == null && !occupied
        key(ride.id) {
            OfferPanel(ride,driverOfferFix,secondsLeft,eta,valid && active!=null,
                choose={ eta=it },
                accept={ if(active!=null && SystemClock.elapsedRealtime()<active.second) commitAccept(ride,eta ?: 10) },
                reject={ if(active!=null && SystemClock.elapsedRealtime()<active.second) rejectRide(ride) })
        }
    }
    var quickChat by remember { mutableStateOf(false) }
    if (quickChat) DriverQuickChat(rides.filter { !it.broadcast && it.status in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED) }, readActiveWhatsAppContact,
        onDispatch = { onDispatchChat?.invoke() }, onDismiss = { quickChat = false }, openCustomer = openCustomerWhatsApp)
    var routeTarget by remember(authenticatedDriverId) { mutableStateOf<TripRouteTarget?>(null) }
    // Explicit share from WhatsApp can supply a search only when no official GPS exists.
    LaunchedEffect(sharedNavigationText,page,foreground,assignmentsLoaded,rides,loading,error) {
        val incoming=sharedNavigationText ?: return@LaunchedEffect
        if(page!=DriverDestination.Online||!foreground||!assignmentsLoaded||loading||error!=null) return@LaunchedEffect
        val active=rides.filter{!it.broadcast&&it.checkout==null&&it.status in setOf(RideStatus.ACCEPTED,RideStatus.BOARDED)&&!isScheduledRide(it,java.time.Instant.now())}.singleOrNull()
        if(active!=null) {
            val pickup=active.status==RideStatus.ACCEPTED
            val gps=if(pickup)active.originGps else active.destinationGps
            val address=if(pickup)active.origin else active.destination
            if(pickupCoordinates(gps)!=null||pickupCoordinates(address)!=null) {
                android.widget.Toast.makeText(context,"La carrera tiene GPS asignado. Se conserva el punto oficial.",android.widget.Toast.LENGTH_LONG).show()
                detailsForId=active.id
                routeTarget=TripRouteTarget(if(pickup)"Recogida" else "Destino",address,gps,autoStart=true)
            } else {
                detailsForId=active.id
                routeTarget=TripRouteTarget(if(pickup)"Recogida" else "Destino",address,gps,autoStart=true,sharedText=incoming)
            }
        } else android.widget.Toast.makeText(context,"No hay una carrera activa. No se guardó la ubicación.",android.widget.Toast.LENGTH_LONG).show()
        onSharedNavigationHandled()
    }
    detailsForId?.let { id ->
        val confirmedRide = rides.firstOrNull { it.id == id && !it.broadcast && it.status in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED) }
        val target = routeTarget
        if (target != null && confirmedRide != null) {
            EmbeddedTripRouteDialog(target, vehicles, confirmedRide.id, repository,readRoute=readNavigationRoute,
                readManualRoute=readNavigationManualRoute,readAddressSearch=readNavigationSearch,
                onDismiss = { routeTarget = null })
        } else {
            AssignedPassengerDialog(confirmedRide, readPassenger, onRoute = { routeTarget = it },
                onDismiss = { detailsForId = null; routeTarget = null })
        }
    }
    // Keep the last verified active ride usable during a read failure. The
    // mutation RPCs still verify assignment and state; no optimistic completion.
    fun canProgressRide(ride: AssignedRide): Boolean =
        acceptingRideId == null && rides.any { it.id == ride.id && it.status == ride.status && !it.broadcast } &&
            (error == null || ride.status == RideStatus.ACCEPTED ||
                (ride.status == RideStatus.BOARDED && (ride.checkout != null || checkoutSupported != false)))

    // The recognizer temporarily leaves this Activity. Keep the launcher registered at
    // inbox scope and retain only the exact authenticated ride/draft in saved UI state.
    var checkoutRideId by rememberSaveable(authenticatedDriverId) { mutableStateOf<String?>(null) }
    var checkoutDraftId by rememberSaveable(authenticatedDriverId) { mutableStateOf<String?>(null) }
    var checkoutNote by rememberSaveable(authenticatedDriverId) { mutableStateOf("") }
    var dictatingRideId by rememberSaveable(authenticatedDriverId) { mutableStateOf<String?>(null) }
    var dictationLimit by rememberSaveable(authenticatedDriverId) { mutableIntStateOf(500) }
    var dictationNotice by rememberSaveable(authenticatedDriverId) { mutableStateOf<String?>(null) }
    val checkoutRide = rides.firstOrNull {
        it.id == checkoutRideId && !it.broadcast && it.status == RideStatus.BOARDED && it.checkout != null
    }
    LaunchedEffect(assignmentsLoaded, loading, error, acceptingRideId, checkoutRideId, rides) {
        val id = checkoutRideId ?: return@LaunchedEffect
        if (assignmentsLoaded && !loading && error == null && acceptingRideId == null &&
            rides.none { it.id == id && !it.broadcast && it.status == RideStatus.BOARDED }) {
            checkoutRideId = null; checkoutDraftId = null; checkoutNote = ""; dictatingRideId = null; dictationNotice = null
        }
    }
    fun openCheckout(ride: AssignedRide) {
        if (checkoutDraftId != ride.id) {
            checkoutDraftId = ride.id; checkoutNote = ""; dictationNotice = null; dictatingRideId = null
        }
        checkoutRideId = ride.id
    }
    // Some Android phones expose a recognition service but cannot start the
    // external recognition Activity. Use the system speech service as a fallback,
    // only after a driver explicitly taps the microphone and grants permission.
    val noteFocus = remember { FocusRequester() }
    val noteKeyboard = LocalSoftwareKeyboardController.current
    var keyboardFallback by remember { mutableIntStateOf(0) }
    var nativeActive by remember { mutableStateOf(false) }
    var nativePending by remember { mutableStateOf<String?>(null) }
    var nativeMode by rememberSaveable(authenticatedDriverId) { mutableStateOf(false) }
    val recognizerHolder = remember { arrayOfNulls<SpeechRecognizer>(1) }
    fun releaseNative() {
        val old = recognizerHolder[0]
        recognizerHolder[0] = null
        nativeActive = false
        if (old != null) {
            runCatching { old.cancel() }
            runCatching { old.destroy() }
        }
    }
    DisposableEffect(authenticatedDriverId) {
        onDispose {
            val old = recognizerHolder[0]
            recognizerHolder[0] = null
            if (old != null) { runCatching { old.cancel() }; runCatching { old.destroy() } }
        }
    }
    fun finishDictation(requestedId: String, spoken: String?, failure: String? = null) {
        if (dictatingRideId != requestedId) return
        dictatingRideId = null
        nativePending = null
        nativeMode = false
        releaseNative()
        if (requestedId != checkoutRideId || requestedId != checkoutDraftId) return
        if (failure != null) { dictationNotice = failure; return }
        if (spoken.isNullOrBlank()) { dictationNotice = "No se reconoció el dictado. Puedes intentar de nuevo."; return }
        val combined = combineTripNote(checkoutNote, spoken)
        if (combined.length > dictationLimit) dictationNotice = "El dictado supera el espacio disponible. Tu comentario se conserva."
        else { checkoutNote = combined; dictationNotice = null }
    }
    LaunchedEffect(Unit) {
        // A restored native session has no live recognition service after Activity recreation.
        val restored = dictatingRideId
        if (nativeMode && restored != null && recognizerHolder[0] == null && nativePending == null)
            finishDictation(restored, null, "Dictado interrumpido. Tu comentario se conserva.")
    }
    fun keyboardDictation(requestedId: String, reason: String) {
        finishDictation(requestedId, null, reason + " Tu comentario se conserva. Usa el micrófono del teclado si está disponible.")
        if (checkoutRideId == requestedId && checkoutDraftId == requestedId) keyboardFallback++
    }
    LaunchedEffect(keyboardFallback) {
        if (keyboardFallback > 0) {
            kotlinx.coroutines.delay(120)
            runCatching { noteFocus.requestFocus(); noteKeyboard?.show() }
        }
    }
    fun speechIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-EC")
        putExtra(RecognizerIntent.EXTRA_PROMPT, "Dicta las novedades de la carrera")
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
    fun handleCheckoutDictation(result: androidx.activity.result.ActivityResult) {
        val requestedId = dictatingRideId ?: return
        if (nativeMode) return
        if (result.resultCode != Activity.RESULT_OK) {
            finishDictation(requestedId, null, "Dictado cancelado. Tu comentario se conserva.")
            return
        }
        val spoken = try { result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() }
            catch (_: RuntimeException) { null }
        finishDictation(requestedId, spoken)
    }
    val checkoutDictation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult(), ::handleCheckoutDictation)
    fun startNativeSpeech(requestedId: String) {
        if (dictatingRideId != requestedId || checkoutRideId != requestedId || checkoutDraftId != requestedId) return
        if (nativeActive) return
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                keyboardDictation(requestedId, "El teléfono no tiene un servicio de voz activo.")
                return
            }
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizerHolder[0] = sr
            nativeActive = true
            sr.setRecognitionListener(object : RecognitionListener {
                private fun current() = recognizerHolder[0] === sr && dictatingRideId == requestedId
                override fun onReadyForSpeech(params: Bundle?) { if (current()) dictationNotice = "Escuchando… Habla ahora." }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { if (current()) dictationNotice = "Procesando dictado…" }
                override fun onError(error: Int) {
                    if (!current()) return
                    val message = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "No está habilitado el permiso del micrófono."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No se reconoció tu voz. Intenta nuevamente."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "El servicio de voz no tiene conexión."
                        else -> "El servicio de voz del teléfono no pudo reconocer el comentario."
                    }
                    keyboardDictation(requestedId, message)
                }
                override fun onResults(results: Bundle?) {
                    if (current()) finishDictation(requestedId, results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            dictationNotice = "Preparando micrófono…"
            sr.startListening(speechIntent())
        } catch (_: RuntimeException) {
            keyboardDictation(requestedId, "No se pudo iniciar el servicio de voz.")
        }
    }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requestedId = dictatingRideId
        if (requestedId != null && nativeMode) {
            if (granted) nativePending = requestedId
            else keyboardDictation(requestedId, "Permiso de micrófono no concedido.")
        }
    }
    LaunchedEffect(nativePending, foreground) {
        val requestedId = nativePending ?: return@LaunchedEffect
        if (!foreground) return@LaunchedEffect
        nativePending = null
        startNativeSpeech(requestedId)
    }
    LaunchedEffect(nativeActive, foreground, dictatingRideId, checkoutRideId) {
        if (!nativeActive) return@LaunchedEffect
        val requestedId = dictatingRideId
        if (!foreground || requestedId == null || requestedId != checkoutRideId) {
            if (requestedId != null) finishDictation(requestedId, null, "Dictado cancelado. Tu comentario se conserva.")
            else releaseNative()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(30_000L)
        if (recognizerHolder[0] != null && dictatingRideId == requestedId)
            keyboardDictation(requestedId, "El dictado no respondió a tiempo.")
    }
    fun startCheckoutDictation(rideId: String, limit: Int) {
        if (dictatingRideId != null || checkoutRideId != rideId || checkoutDraftId != rideId || checkoutNote.length >= limit) return
        dictatingRideId = rideId
        dictationLimit = limit
        dictationNotice = null
        try {
            if (launchCheckoutDictation != null) launchCheckoutDictation(speechIntent(), ::handleCheckoutDictation)
            else checkoutDictation.launch(speechIntent())
        } catch (_: RuntimeException) {
            nativeMode = true
            val mockNative = launchCheckoutNativeDictation
            if (mockNative != null) {
                mockNative(speechIntent()) { spoken ->
                    if (spoken == null) finishDictation(rideId, null, "No se pudo abrir el dictado. Tu comentario se conserva; puedes escribirlo o intentar otra vez.")
                    else finishDictation(rideId, spoken)
                }
            } else if (launchCheckoutDictation != null) {
                finishDictation(rideId, null, "No se pudo abrir el dictado. Tu comentario se conserva; puedes escribirlo o intentar otra vez.")
            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                nativePending = rideId
            } else {
                try { microphonePermission.launch(Manifest.permission.RECORD_AUDIO) }
                catch (_: RuntimeException) { keyboardDictation(rideId, "No se pudo solicitar el permiso de micrófono.") }
            }
        }
    }
    var centralReceiptId by rememberSaveable(authenticatedDriverId) { mutableStateOf<String?>(null) }
    var centralReceiptRetry by remember { mutableIntStateOf(0) }
    var centralReceipt by remember(authenticatedDriverId,centralReceiptId) { mutableStateOf<com.movitour.driver.data.CentralReceipt?>(null) }
    var centralReceiptLoading by remember(authenticatedDriverId,centralReceiptId) { mutableStateOf(false) }
    LaunchedEffect(centralReceiptId,centralReceiptRetry,authenticatedDriverId) {
        val id=centralReceiptId ?: return@LaunchedEffect
        centralReceiptLoading=true
        try {
            val receipt=kotlinx.coroutines.withTimeoutOrNull(8_000L){ readCentralReceipt(id) }
            if(centralReceiptId==id) centralReceipt=receipt?.validatedFor(id)
        } catch(e:CancellationException){throw e} catch(_:Exception){ centralReceipt=null }
        finally{centralReceiptLoading=false}
    }
    if(centralReceiptId!=null) CentralReceiptDialog(centralReceipt,centralReceiptLoading,
        onRetry={centralReceiptRetry++},onClose={centralReceiptId=null})
    var progressRide by remember { mutableStateOf<AssignedRide?>(null) }
    var cancellationForId by remember { mutableStateOf<String?>(null) }
    cancellationForId?.let { id ->
        val ride = rides.firstOrNull {
            it.id == id && !it.broadcast && it.checkout == null &&
                it.status in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED)
        }
        if (ride != null) {
            val canReleaseNow = ride.status == RideStatus.ACCEPTED
            ActiveCancellationDialog(ride.number, canReleaseNow, acceptingRideId == id,
                onDismiss = { cancellationForId = null }) { reason ->
                if (!canReleaseNow) {
                    cancellationForId = null
                    onRequestActiveCancellation?.invoke("Solicito que liberen mi asignación de la carrera ${ride.number}. Motivo: $reason.")
                } else if (acceptingRideId == null) {
                    acceptingRideId = id
                    acceptanceError = null
                    scope.launch {
                        try {
                            if (releaseActive(id, reason)) {
                                TripMeter.cancel(id)
                                offeredIds.add(id)
                                relaunches.markPresented(id)
                                if (offer?.first == id) offer = null
                                context.getSystemService(android.app.NotificationManager::class.java).cancel(id.hashCode())
                                rides = rides.filterNot { it.id == id }
                                if (focusedRideId == id) focusedRideId = null
                                if (detailsForId == id) detailsForId = null
                                if (localWaitStarted?.first == id) localWaitStarted = null
                                cancellationForId = null
                                releasedAssignmentNotice = true
                            } else {
                                cancellationForId = null
                                acceptanceError = "No se liberó tu asignación. Comprueba el estado de la carrera."
                            }
                        } catch (e: CancellationException) { throw e }
                          catch (e: io.github.jan.supabase.postgrest.exception.PostgrestRestException) {
                            cancellationForId = null
                            if(e.code in listOf("PGRST202","42883")) {
                                acceptanceError = "Central no dispone todavía de liberación activa. La carrera sigue asignada; solicita apoyo por Despacho."
                                android.widget.Toast.makeText(context,acceptanceError.orEmpty(),android.widget.Toast.LENGTH_LONG).show()
                            } else acceptanceError = "No se pudo confirmar la liberación. La carrera sigue asignada. Consulta Despacho."
                          } catch (_: Exception) {
                            cancellationForId = null
                            acceptanceError = "No se pudo confirmar la liberación. Revisa la conexión y el estado de la carrera."
                          } finally { acceptingRideId = null; refresh++ }
                    }
                }
            }
        } else SideEffect { cancellationForId = null }
    }
    progressRide?.let { ride ->
        val boarding = ride.status == RideStatus.ACCEPTED
        val legacyClose = !boarding && checkoutSupported == false && ride.checkout == null
        val action = if (boarding) "abordar" else "terminar"
        val expected = if (boarding) "en_curso" else "finalizada"
        val next = if (boarding) RideStatus.BOARDED else RideStatus.COMPLETED
        AlertDialog(onDismissRequest = { progressRide = null },
            title = { Text(if (boarding) "Confirmar abordaje" else "Confirmar fin de la carrera") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!boarding) {
                    Text("Pasajero · "+ride.passenger, fontWeight = FontWeight.Bold)
                    Text("Servicio · "+ecuadorRideDate(ride.requestedTime))
                    Text("Taxímetro Viper · "+TripMeter.status(ride.id), color = navy)
                    Text("Medición de prueba sin efecto en el cobro", style = MaterialTheme.typography.labelSmall)
                    Surface(color = Color(0xFFE8F4ED), contentColor = Color(0xFF14553C), shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(ride.number, fontWeight = FontWeight.Bold); Text("Tu tarifa asignada"); Text(ride.driverFare, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp) }
                    }
                    Text("ORIGEN", fontWeight = FontWeight.Bold, color = navy); Text(ride.origin)
                    ride.originReference?.let { Text(it) }
                    HorizontalDivider()
                    Text("DESTINO ASIGNADO", fontWeight = FontWeight.Bold, color = navy); Text(ride.destination)
                    ride.destinationReference?.let { Text(it) }
                } else Text(ride.number, fontWeight = FontWeight.SemiBold)
                Text(when {
                    boarding -> if (meterGpsActive && !street.active && !street.busy && TripMeter.canBegin(ride.id))
                        "Confirma con el pasajero a bordo para iniciar el taxímetro de prueba y navegar al destino."
                    else "El taxímetro no está disponible. Revisa el GPS de Despacho y los viajes activos antes de confirmar el abordaje."
                    legacyClose -> "Se registra el fin del viaje. Si hay un cobro, confirma el total con Central; aquí no se registra el pago."
                    else -> "Confirma que llegaste al destino. A continuación verás el total indicado por Central."
                })
            } },
            dismissButton = { TextButton(onClick = { progressRide = null }) { Text("Cancelar") } },
            confirmButton = { Button(enabled = canProgressRide(ride), onClick = {
                progressRide = null
                if (acceptingRideId != null) return@Button
                acceptingRideId = ride.id
                acceptanceMessage = null
                acceptanceError = null
                scope.launch {
                    try {
                        if (!boarding && !legacyClose) {
                            val summary = kotlinx.coroutines.withTimeout(12_000L) { arriveAssignment(ride.id) }
                            finishMeter(ride.id)
                            val extras = additions(ride.id)
                            if (extras.startedAt != 0L) saveAdditions(ride.id, extras.resume(System.currentTimeMillis()))
                            val arrived = ride.copy(checkout = summary)
                            rides = rides.map { if (it.id == ride.id) arrived else it }
                            openCheckout(arrived)
                            acceptanceMessage = ride.number + ": Llegada registrada"
                            return@launch
                        }
                        when (kotlinx.coroutines.withTimeout(12_000L) { advanceAssignment(ride.id, action) }) {
                            expected -> {
                                if (!boarding) finishMeter(ride.id)
                                else {
                                    if (meterGpsActive && !street.active && !street.busy && TripMeter.canBegin(ride.id)) {
                                        TripMeter.begin(context,ride.id,false)
                                    } else {
                                        android.widget.Toast.makeText(context,"Taxímetro sin iniciar. Revisa el GPS de Despacho y los viajes activos.",android.widget.Toast.LENGTH_LONG).show()
                                    }
                                    detailsForId = ride.id
                                    routeTarget = TripRouteTarget("Destino",ride.destination,ride.destinationGps,autoStart=true)
                                }
                                rides = rides.map { if (it.id == ride.id) it.copy(status = next, waitingForPassenger = false) else it }
                                acceptanceMessage = ride.number + if (boarding) ": Abordado" else ": Terminada"
                                historyRefresh++
                            }
                            "avisos_pendientes" -> acceptanceError = "Central debe confirmar los avisos al conductor y al cliente antes de terminar la carrera."
                            else -> acceptanceError = "No se pudo cambiar el estado. Verifica la asignación con Central."
                        }
                    } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                        acceptanceError = "Despacho no confirmó el cambio. Revisa el estado antes de repetir."
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { acceptanceError = "No se pudo confirmar el cambio. Revisa la carrera antes de repetir." }
                    finally { acceptingRideId = null; refresh++ }
                }
            }) { Text("Confirmar") } })
    }
    extraStopRide?.let { id ->
        val stops = additions(id)
        val address = extraStopText.trim()
        val proposed = stops.copy(stops = stops.stops + address)
        val fits = proposed.stopNote().length <= 380 && proposed.stops.size <= 8
        val writable = rides.any { it.id == id && it.status == RideStatus.BOARDED && it.checkout == null }
        AlertDialog(onDismissRequest = { extraStopRide = null }, title = { Text("Direcciones adicionales") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stops.stops.forEachIndexed { index, stop -> Text("${index + 1}. $stop") }
                OutlinedTextField(extraStopText, { extraStopText = it.take(120) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Nueva dirección o parada") }, minLines = 1, maxLines = 2)
                Text("Se guarda en esta carrera y se envía a Central al cerrarla.")
                if (!fits) Text("Llegaste al límite de direcciones de esta carrera.", color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = { Button(enabled = address.isNotEmpty() && fits && writable, onClick = {
                saveAdditions(id, proposed)
                extraStopRide = null
            }) { Text("Agregar dirección") } },
            dismissButton = { TextButton(onClick = { extraStopRide = null }) { Text("Volver") } })
    }
    checkoutRide?.let { ride ->
        val checkout = ride.checkout
        if (checkout != null) {
            var rating by remember(ride.id) { mutableIntStateOf(0) }
            var received by remember(ride.id) { mutableStateOf(false) }
            val extras = additions(ride.id)
            val extraMinutes = extras.minutes(System.currentTimeMillis())
            val totalMinutes = if (extraMinutes > 0) ((checkout.waitMinutes ?: 0) + extraMinutes).coerceAtMost(1440) else checkout.waitMinutes
            val stopNote = extras.stopNote()
            val noteLimit = (if (stopNote.isEmpty()) 500 else 499 - stopNote.length).coerceAtLeast(0)
            var waitText by remember(ride.id) { mutableStateOf(totalMinutes?.toString().orEmpty()) }
            val note = checkoutNote
            val dictating = dictatingRideId == ride.id
            val noteValid = note.length <= noteLimit
            var closeError by remember(ride.id) { mutableStateOf<String?>(null) }
            val waitEdited = waitText.isNotEmpty() && waitText != checkout.waitMinutes?.toString()
            val waitValue = waitText.toIntOrNull()
            val waitValid = waitText.isEmpty() || (waitValue != null && waitValue in 0..1440)
            val closing = acceptingRideId == ride.id
            val amountReady = !checkout.direct || (checkout.amount?.let { it.isFinite() && it > 0 && it <= 100_000 } == true)
            AlertDialog(onDismissRequest = { if (!closing && !dictating) checkoutRideId = null }, containerColor = Color.White,
                titleContentColor = navy, textContentColor = navy,
                title = { Text(if (checkout.direct && amountReady) "Cobrar y cerrar" else "Cerrar carrera", fontWeight = FontWeight.Bold) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(ride.number, fontWeight = FontWeight.SemiBold)
                        Text("Pasajero · "+ride.passenger, fontWeight = FontWeight.Bold)
                        Text("Servicio · "+ecuadorRideDate(ride.requestedTime))
                        val fare = ride.driverFare.trim().ifBlank { "Por confirmar" }
                        val fareValue = fare.removePrefix("$").replace(",", "").trim().toBigDecimalOrNull()
                        val same = checkout.direct && amountReady && fareValue != null &&
                            java.math.BigDecimal.valueOf(checkout.amount!!).setScale(2, java.math.RoundingMode.HALF_UP)
                                .compareTo(fareValue.setScale(2, java.math.RoundingMode.HALF_UP)) == 0
                        Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                            color = Color(0xFFE8F4ED), contentColor = Color(0xFF14553C)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                if (checkout.direct) {
                                    Text("TARIFA A COBRAR", fontWeight = FontWeight.Bold)
                                    Text(if (amountReady) java.text.NumberFormat.getCurrencyInstance(java.util.Locale.US).format(checkout.amount!!) else "Importe sin confirmar",
                                        fontSize = if(amountReady) 40.sp else 24.sp, fontWeight = FontWeight.ExtraBold)
                                } else Text("No cobres al pasajero.", fontWeight = FontWeight.Bold)
                                Text("FORMA DE PAGO", fontWeight = FontWeight.Bold)
                                Text(if (!checkout.direct) "VOUCHER CORPORATIVO" else when(checkout.paymentMethod) {
                                    "transferencia" -> "TRANSFERENCIA"; "efectivo" -> "EFECTIVO"; else -> "POR CONFIRMAR"
                                }, fontWeight = FontWeight.Bold)
                                if (!same) { HorizontalDivider(); Text("TU TARIFA", fontWeight = FontWeight.Bold); Text(fare, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold) }
                            }
                        }
                        if (checkout.direct && amountReady) Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = received, onCheckedChange = { received = it })
                            Text("Confirma que recibiste el pago")
                        } else if (checkout.direct) Text("Central no registró un precio al pasajero. Si cierras, no se registrará ningún cobro.")
                        Text("Califica al pasajero (opcional)", fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth().selectableGroup()) {
                            for (n in 1..5) {
                                val filled = n <= rating
                                Box(Modifier.weight(1f).heightIn(min = 48.dp)
                                    .selectable(selected = rating == n, enabled = !closing, role = Role.RadioButton,
                                        onClick = { rating = if (rating == n) 0 else n })
                                    .semantics { contentDescription = if (n == 1) "1 estrella" else "$n estrellas" },
                                    contentAlignment = Alignment.Center) {
                                    Icon(if (filled) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                        contentDescription = null, modifier = Modifier.size(31.dp),
                                        tint = if (filled) Color(0xFFA76800) else Color(0xFF657183))
                                }
                            }
                        }
                        OutlinedTextField(waitText, { if (it.length <= 4 && it.all { c -> c in '0'..'9' }) waitText = it },
                            modifier = Modifier.fillMaxWidth(), enabled = !closing, singleLine = true, isError = !waitValid,
                            label = { Text("Tiempo de espera (minutos)") },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                            supportingText = { if (!waitValid) Text("Ingresa entre 0 y 1440 minutos.") })
                        if (stopNote.isNotEmpty()) Text(stopNote, style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(note, { if (it.length <= noteLimit || it.length < note.length) checkoutNote = it }, modifier = Modifier.fillMaxWidth().focusRequester(noteFocus),
                            enabled = !closing && !dictating, minLines = 2, maxLines = 4, label = { Text("Comentario o novedades") },
                            isError = !noteValid,
                            supportingText = { Text("${note.length}/$noteLimit") },
                            trailingIcon = {
                                IconButton(enabled = !closing && !dictating && note.length < noteLimit, onClick = {
                                    startCheckoutDictation(ride.id,noteLimit)
                                }) { Icon(Icons.Outlined.Mic, contentDescription = "Dictar comentario") }
                            })
                        if (dictating) {
                            Text("Esperando el dictado…", style = MaterialTheme.typography.bodySmall)
                            if (foreground) TextButton(onClick = {
                                finishDictation(ride.id, null, "Dictado cancelado. Tu comentario se conserva.")
                            }) { Text("Cancelar dictado") }
                        }
                        dictationNotice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        closeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                },
                dismissButton = { TextButton(onClick = { checkoutRideId = null }, enabled = !closing && !dictating) { Text("Volver") } },
                confirmButton = {
                    Button(enabled = waitValid && noteValid && !dictating && (!checkout.direct || !amountReady || received) && acceptingRideId == null, onClick = {
                        if (acceptingRideId != null) return@Button
                        acceptingRideId = ride.id
                        acceptanceError = null
                        scope.launch {
                            try {
                                val collectDirect = checkout.direct && amountReady
                                closeError = null
                                val amount = checkout.amount.takeIf { collectDirect }
                                val stars = rating.takeIf { it > 0 }
                                val detail = listOf(stopNote, note.trim()).filter { it.isNotBlank() }.joinToString("\n").ifEmpty { null }
                                if (waitEdited || detail != null)
                                    closeWithDetails(ride.id, collectDirect && received, amount, stars, waitValue.takeIf { waitEdited }, detail)
                                else closeAssignment(ride.id, collectDirect && received, amount, stars)
                                // Receipt fetching is separate from the confirmed close: never retry the charge
                                // or write a second closure just because a receipt cannot be loaded.
                                centralReceiptId = ride.id
                                tripExtras.clear(ride.id)
                                extrasRevision++
                                checkoutRideId = null
                                checkoutDraftId = null
                                checkoutNote = ""
                                dictationNotice = null
                                rides = rides.map { if (it.id == ride.id) it.copy(status = RideStatus.COMPLETED, checkout = null) else it }
                                acceptanceMessage = ride.number + ": Terminada"
                                historyRefresh++
                            } catch (e: CancellationException) { throw e }
                              catch (_: Exception) { closeError = "No se confirmó el cierre. Tus datos siguen aquí para revisar o reintentar." }
                            finally { acceptingRideId = null; refresh++ }
                        }
                    }) { Text(when {
                        checkout.direct && amountReady -> "Cobrar y cerrar"
                        checkout.direct -> "Cerrar sin registrar cobro"
                        else -> "Cerrar carrera"
                    }) }
                })
        }
    }
    val fixedGpsPage = page == DriverDestination.Online
    var showPausePicker by remember { mutableStateOf(false) }
    var submittedPauseMinutes by remember { mutableStateOf<Int?>(null) }
    val pauseActionConfirmed = submittedPauseMinutes?.let { requested ->
        !timedPauseBusy && timedPauseError == null &&
            (if (requested == 0) !driverPaused else driverPaused && timedPauseUntil != null)
    } == true
    LaunchedEffect(submittedPauseMinutes, timedPauseBusy, pauseActionConfirmed) {
        if (submittedPauseMinutes != null && !timedPauseBusy) {
            if (pauseActionConfirmed) {
                showPausePicker = false
                showScheduled = false
            }
            submittedPauseMinutes = null
        }
    }
    LaunchedEffect(occupied) { if(occupied) showPausePicker = false }
    if (showPausePicker && !occupied && !pauseActionConfirmed && onTimedPause != null) {
        DriverPausePicker(driverPaused, timedPauseUntil, timedPauseBusy, timedPauseError,
            onDismiss = { showPausePicker = false }, onSubmit = { requested ->
                if (!occupied) { submittedPauseMinutes = requested; onTimedPause(requested) }
            })
    }
    Column(modifier = if (fixedGpsPage) modifier.fillMaxSize()
        .padding(bottom = if (showScheduled) 0.dp else 18.dp) else modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if(fixedGpsPage) 6.dp else 12.dp)) {
        val bodySpace=if(fixedGpsPage) Modifier.weight(1f).fillMaxWidth().clipToBounds() else Modifier.fillMaxWidth()
        BoxWithConstraints(bodySpace) {
        // bodySpace already excludes the measured bottom trip card. Do not reserve its height twice.
        val activeMapFill = fixedGpsPage && !showScheduled && (featuredRide != null || street.active)
        val mapHeight = if(maxHeight == Dp.Infinity) 400.dp else (maxHeight - 60.dp).coerceAtLeast(56.dp)
        Column(Modifier.fillMaxWidth().then(if(activeMapFill) Modifier.fillMaxHeight() else Modifier), verticalArrangement = Arrangement.spacedBy(if(fixedGpsPage) 6.dp else 12.dp)) {
        if (canReturn && (historyOnly || page == DriverDestination.Alerts)) {
            Button(
                onClick = returnToRides,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = yellow)
            ) {
                Text("← Volver a Carreras en línea")
            }
        }
        if (!historyOnly) {
        if (page == DriverDestination.Assigned) {
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MovitourLogo()

                Text("Panel del conductor", color = navy, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0F4F9))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mis servicios asignados", style = MaterialTheme.typography.titleLarge, color = navy)
                Text(if (loading) "Consultando servicios…" else if (error != null) "Consulta no disponible" else "${activeRides.size} servicios activos", color = navy)
                Button(onClick = { refresh++; historyRefresh++ }, enabled = !loading && acceptingRideId == null, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = yellow, contentColor = navy)) { Text("Actualizar servicios", maxLines = 1) }
            }
        }
        }
        if (page == DriverDestination.Alerts) {
            Text("Notificaciones", style = MaterialTheme.typography.headlineSmall)
            Text("Servicios pendientes de aceptación")
        } else if (fixedGpsPage) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (onDispatchChat != null) DriverTopTab("Chat", modifier = Modifier.weight(1f)) { quickChat = true }
                DriverTopTab("Programadas", active = showScheduled, modifier = Modifier.weight(1f)) {
                    showScheduled = !showScheduled
                }
                if (onTimedPause != null || onTogglePause != null) {
                    if(street.active) Text("EN CALLE",Modifier.weight(1f),color=navy,textAlign=TextAlign.Center,fontWeight=FontWeight.Bold) else ShiftSlider(Modifier.weight(1f),driverPaused,timedPauseBusy, occupied, offersSyncError!=null,
                        open={ if(onTimedPause!=null) showPausePicker=true else onTogglePause?.invoke() },
                        resume={
                            showScheduled=false
                            if(onTimedPause!=null) onTimedPause(0) else onTogglePause?.invoke()
                        })
                }
            }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            RideNavButton("← En línea", modifier = Modifier.weight(0.85f), onClick = returnToRides)
            RideNavButton("Activas (${activeRides.size})", active = !showScheduled, modifier = Modifier.weight(1f)) { showScheduled = false }
            RideNavButton("Programadas (${scheduledRides.size})", active = showScheduled, modifier = Modifier.weight(1.42f)) { showScheduled = true }
        }
        if (fixedGpsPage && !showPausePicker && timedPauseError != null) Text(timedPauseError,
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
        if (fixedGpsPage && !showPausePicker && timedPauseBusy) Text("Confirmando disponibilidad…",
            style = MaterialTheme.typography.labelMedium)
        if (fixedGpsPage && featuredRide == null && error == null && offersSyncError != null)
            Text(offersSyncError, color = Color(0xFF52677E), style = MaterialTheme.typography.labelMedium)
        if (fixedGpsPage && !showScheduled && featuredRide != null) {
            val boarding = featuredRide.status == RideStatus.ACCEPTED
            val waiting = boarding && featuredRide.waitingForPassenger
            val phase = if (featuredRide.checkout != null) "En destino" else if (waiting) "En espera" else if (boarding) "En camino" else "A bordo"
            val start = featuredRide.waitStartedAt?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() }
                ?: localWaitStarted?.takeIf { it.first == featuredRide.id }?.second
            val onboardWait = additions(featuredRide.id)
            val elapsed = if (waiting && start != null) java.time.Duration.between(start, now).seconds.coerceAtLeast(0L)
                else onboardWait.elapsed(now.toEpochMilli()).takeIf { it > 0 || onboardWait.startedAt != 0L }?.div(1000L)
            val clock = elapsed?.let { String.format(java.util.Locale.ROOT, " · %02d:%02d", it / 60, it % 60) }.orEmpty()
            val phaseInfo = when {
                !boarding && clock.isNotEmpty() -> " · Espera" + clock
                !boarding && featuredRide.checkout == null -> clock + " · VIPER " + TripMeter.status(featuredRide.id)
                else -> clock
            }
            Text(phase + phaseInfo, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                textAlign = TextAlign.Center, color = navy, fontWeight = FontWeight.SemiBold)
        }
        if (fixedGpsPage) {
            if (!showScheduled) {
                if (error != null && !assignmentsLoaded) {
                    Text("Las carreras aún no están disponibles.", color = Color(0xFF52677E),
                        style = MaterialTheme.typography.labelMedium)
                }
                if (releasedAssignmentNotice && featuredRide == null) {
                    Text("Asignación liberada. La carrera sigue en Despacho.", color = navy)
                }
                acceptanceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val gpsPane: @Composable (Dp)->Unit = { availableHeight ->
                    IntegratedDriverGps(vehicles, availableHeight, autoRequestLocation = !locationConsentManaged) { fix ->
                        driverOfferFix = fix
                        if (showDispatchGpsSharing && fix != null) {
                            com.movitour.driver.DispatchLocationService.offerForegroundFix(repository, fix)
                        }
                    }
                }
                if(activeMapFill) BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    gpsPane(maxHeight.coerceAtLeast(1.dp))
                } else gpsPane(mapHeight)
            }
        }
        }
        val panelScroll=rememberScrollState()
        LaunchedEffect(showScheduled) { panelScroll.scrollTo(0) }
        val ridesArea = if (fixedGpsPage) {
            Modifier.weight(1f).clipToBounds().verticalScroll(panelScroll)
        } else Modifier
        // An active map has no list underneath; omit the empty weighted panel that created white space.
        if(!activeMapFill || showHistory) Column(Modifier.fillMaxWidth().then(ridesArea), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!historyOnly) {
        if (!fixedGpsPage || showScheduled) {
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (error != null) {
            Text(error!!, color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { refresh++ }) { Text("Reintentar consulta") }
        }
        if (!showScheduled) acceptanceMessage?.let { Text(it) }
        acceptanceError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (showScheduled) {
            ScheduledOffersPanel(repository, onReserved = { refresh++ })
            Text("Mis programadas", color = navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }
        if (!fixedGpsPage || showScheduled) visibleRides.filterNot { showScheduled && it.broadcast }.forEach { ride ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = rideCompanyTint(ride.number))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isScheduledRide(ride, now)) Text("PROGRAMADA", fontWeight = FontWeight.Bold, color = navy)
                    RideSummary(ride.number, ecuadorRideDate(ride.requestedTime), ride.passenger, ride.origin, ride.destination, ride.driverFare)
                    if (!showScheduled) IntegratedRideNavigation(ride, repository,vehicles)
                    val status = when (ride.status) {
                        RideStatus.PENDING -> if (showScheduled) "Programada" else "Asignada"
                        RideStatus.ACCEPTED -> if (showScheduled) "Reservada" else "En camino"
                        RideStatus.BOARDED -> "Abordado"
                        RideStatus.COMPLETED -> "Terminada"
                        RideStatus.REJECTED -> "Cancelada"
                    }
                    Text("Estado: $status")
                    if (showScheduled && isScheduledRide(ride, now)) {
                        val ready = !occupied && !loading && error == null && acceptingRideId == null
                        RideNavButton(if (acceptingRideId == ride.id) "Aceptando…" else "Aceptar",
                            Modifier.fillMaxWidth(), active = ready, enabled = ready) { earlyId = ride.id }
                        if (occupied) Text("Termina la carrera activa para aceptar esta.")
                        if (acceptingRideId == null) ScheduledRideCancelAction(ride.id, ride.number,
                            onCancel = releaseScheduled,
                            onCancelled = {
                                rides = rides.filterNot { it.id == ride.id }
                                refresh++
                            })
                    }
                    if (!showScheduled && (!fixedGpsPage || ride.id != featuredRide?.id) && ride.status in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED)) {
                        RideNavButton(if (ride.status == RideStatus.ACCEPTED) "Marcar abordado" else "Terminar carrera", enabled = canProgressRide(ride)) { progressRide = ride }
                    }
                    if (ride.status == RideStatus.ACCEPTED) confirmedEta[ride.id]?.let { Text("Llegada al origen: $it min") }
                    if (!showScheduled && ride.status == RideStatus.PENDING && !fixedGpsPage) {
                        val choice = inlineEta?.takeIf { it.first == ride.id }?.second ?: 10
                        val available = !occupied && !loading && acceptingRideId == null && error == null
                        if (!occupied) ArrivalTimeChoices(choice, available) { inlineEta = ride.id to it }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RideNavButton("Aceptar carrera", Modifier.weight(1f), active = available,
                                enabled = available) { commitAccept(ride, choice) }
                            RideNavButton("Rechazar", Modifier.weight(1f)) { rejectRide(ride) }
                        }
                    }
                }
            }
        }
        if ((!fixedGpsPage || showScheduled) && !loading && error == null && visibleRides.isEmpty()) Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(if (page == DriverDestination.Alerts) "Sin notificaciones pendientes" else if (showScheduled) "Sin carreras programadas" else "Sin servicios activos", style = MaterialTheme.typography.titleMedium); Text(if (showScheduled) "Los servicios futuros asignados aparecerán aquí." else "Cuando despacho te asigne un servicio, aparecerá aquí automáticamente mientras el panel esté abierto.") } }
        }
        if (!fixedGpsPage && page != DriverDestination.Alerts && !historyOnly) Button(onClick = { showHistory = !showHistory }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text(if (showHistory) "Ocultar mis carreras" else "Mis carreras · Historial") }
        if (showHistory) DriverHistorySection(repository,completedOnly,today,historyRefresh,readHistory)
        }
        if (!fixedGpsPage) Text("Sesión iniciada · Alfa " + com.movitour.driver.BuildConfig.VERSION_NAME, modifier = Modifier.fillMaxWidth(), color = navy, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
        }
        if (fixedGpsPage && !showScheduled && featuredRide != null) {
        val ride = featuredRide
        val boarding = ride.status == RideStatus.ACCEPTED
        val waiting = boarding && ride.waitingForPassenger
        val actionEnabled = canProgressRide(ride)
        var arrivalDraft by remember(ride.id){mutableStateOf(ArrivalDraftState())}
        ArrivalDraftDialog(arrivalDraft,boarding) { arrivalDraft=arrivalDraft.copy(visible=false) }
        val extra = additions(ride.id)
        val showTripExtras = checkoutSupported == true && ride.status == RideStatus.BOARDED && ride.checkout == null
        val nextLabel = when {
            boarding -> "Iniciar viaje"
            ride.checkout?.let { it.direct && it.amount != null } == true -> "Cobrar y cerrar"
            ride.checkout != null -> "Cerrar carrera"
            else -> "Terminar carrera"
        }
        val stage: @Composable (Modifier) -> Unit = { size ->
            if (boarding) {
                TripAction(if (waiting) "✓ Notificar llegada" else "Notificar llegada", size,
                    active = waiting, enabled = actionEnabled) {
                  if (acceptingRideId == null) {
                      val id = ride.id
                      acceptingRideId = id
                      acceptanceError = null
                      scope.launch {
                          try {
                              if (!waiting) {
                                  if (!waitAssignment(id)) { acceptanceError = "Central no confirmó la llegada. No se abrió WhatsApp."; return@launch }
                                  localWaitStarted = id to java.time.Instant.now()
                                  rides = rides.map { if (it.id == id) it.copy(waitingForPassenger = true) else it }
                              }
                              val contact = try { kotlinx.coroutines.withTimeoutOrNull(8_000L) { readActiveWhatsAppContact(id) } }
                                  catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                              val number = contact?.telefono?.takeIf { raw -> raw.all { it in "+0123456789()- ." } }
                                  ?.let(::normalizeDriverContactPhone)?.removePrefix("+")?.takeIf { it.matches(Regex("[1-9][0-9]{7,14}")) }
                              val message = arrivalWhatsAppMessage(contact?.nombre)
                              arrivalDraft=ArrivalDraftState(message)
                              val opened = number?.let { n ->
                                  openArrivalWhatsApp?.invoke(n, message) ?: launchArrival(context,n,message)
                              } == true
                              val notice = if (opened) "Llegada registrada. Revisa y envía el mensaje en WhatsApp." else "Llegada registrada. No se abrió WhatsApp: no hay contacto confirmado o no está disponible. El mensaje no se envió."
                              android.widget.Toast.makeText(context,notice,android.widget.Toast.LENGTH_LONG).show()
                              if (!opened) { acceptanceError = notice; arrivalDraft=arrivalDraft.copy(visible=true) }
                          } catch (e: CancellationException) { throw e }
                            catch (e: io.github.jan.supabase.postgrest.exception.PostgrestRestException) {
                                acceptanceError = if (e.code == "PGRST202") "Central aún no tiene habilitado el estado En espera." else "No se pudo sincronizar llegada. Revisa la conexión."
                            } catch (_: Exception) { acceptanceError = "No se confirmó la llegada. Revisa la carrera antes de repetir." }
                          finally { acceptingRideId = null; refresh++ }
                      }
                  }
                }
            } else {
                TripAction(if (ride.checkout != null) "✓ En destino" else "✓ A bordo",
                    size, active = true, enabled = false) {}
            }
        }
        val advance: @Composable (Modifier) -> Unit = { size ->
            TripAction(nextLabel, size, tone = Color(0xFF0D615B), enabled = actionEnabled) {
                if (ride.checkout != null) openCheckout(ride) else progressRide = ride
            }
        }
        val details: @Composable (Modifier) -> Unit = { size ->
            TripAction("Detalles de la carrera", size) { detailsForId = ride.id }
        }
        val cancel: @Composable (Modifier) -> Unit = { size ->
            TripAction("Anular mi asignación", size, tone = Color(0xFF9A283B), enabled = actionEnabled) {
                cancellationForId = ride.id
            }
        }
        val canRequestCancellation = ride.checkout == null &&
            (ride.status == RideStatus.ACCEPTED || onRequestActiveCancellation != null)
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            color = Color(0xFFF1F5FA),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCCD9E7))
        ) {
            Column(Modifier.fillMaxWidth()) {
            if (arrivalDraft.message!=null && boarding) TextButton(onClick={arrivalDraft=arrivalDraft.copy(visible=true)},modifier=Modifier.fillMaxWidth()){
                Text("Ver o copiar mensaje de llegada")
            }
            if (ride.checkout == null) Button(enabled = actionEnabled, onClick = {
                detailsForId=ride.id
                routeTarget=if(boarding)TripRouteTarget("Recogida",ride.origin,ride.originGps,autoStart=true) else TripRouteTarget("Destino",ride.destination,ride.destinationGps,autoStart=true)
            }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) { Text("Navegar", fontWeight = FontWeight.Bold) }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(8.dp)) {
                val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                val threeColumns = maxWidth.value >= 310f * fontScale
                val oneColumn = maxWidth.value < 155f * fontScale
                val actions = buildList<@Composable (Modifier) -> Unit> {
                    add(stage); add(advance); add(details)
                    if (showTripExtras) {
                        add { size ->
                            TripAction(if (extra.stops.isEmpty()) "+ Direcciones" else "+ Direcciones (${extra.stops.size})", size) {
                                extraStopText = ""
                                extraStopRide = ride.id
                            }
                        }
                        add { size ->
                            TripAction(if (extra.startedAt == 0L) "Espera" else "Reanudar viaje", size,
                                active = extra.startedAt != 0L, enabled = acceptingRideId == null) {
                                val time = System.currentTimeMillis()
                                val value = additions(ride.id)
                                saveAdditions(ride.id, if (value.startedAt == 0L) value.copy(startedAt = time) else value.resume(time))
                            }
                        }
                    }
                    if (canRequestCancellation) add(cancel)
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val columns = if (threeColumns) 3 else if (oneColumn) 1 else 2
                    actions.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            row.forEach { action -> action(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
    }

    // Completion is a one-time receipt dialog, not residual text over the next assignment.
    val centralTakesPriority = featuredRide != null || started.isNotEmpty() || pendingRides.isNotEmpty()
    LaunchedEffect(centralTakesPriority,street.completedReceipt) {
        if (centralTakesPriority) { street.dismissReceipt(); street.notice="" }
    }
    if (fixedGpsPage && !showScheduled && !centralTakesPriority && !street.active)
        street.completedReceipt?.let { StreetReceiptDialog(it,street::dismissReceipt) }
    if (fixedGpsPage && !showScheduled && !centralTakesPriority && street.notice.isNotEmpty()) {
        TextButton(onClick={street.notice=""}) { Text(street.notice,color=navy) }
    }
    if (fixedGpsPage && !showScheduled && street.active) {
        StreetPanel(street, now, streetPreview && error==null, pendingRides, offeredRide, driverOfferFix,
            onPreview={ broadcast ->
                offersTab=broadcast
                picker="Disponibles"
                offer=null
                explicitNativeOffer=false
            }, onFinished={
                offer=null
                explicitNativeOffer=false
                refresh++
            })
    } else if (fixedGpsPage && !showScheduled && occupied && featuredRide == null && !street.busy) {
            Text("Tienes carreras aceptadas por cerrar. Ve a Disponibles → En espera para retomarlas.",color=navy,style=MaterialTheme.typography.labelMedium)
        }
        if (fixedGpsPage && !showScheduled && featuredRide == null && !street.active) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if(pendingRides.isEmpty() && !occupied && !driverPaused){
                DriverBottomAction("Calle",Modifier.weight(1f),tone=Color(0xFF0D704F),active=true,enabled=assignmentsLoaded && !loading && error==null && acceptingRideId==null) {
                    scope.launch { street.request(context,"inicio") }
                }
            } else {
            val ready = pendingRides.isNotEmpty() && acceptingRideId == null && error == null && !loading
            DriverBottomAction("Aceptar", Modifier.weight(1f), tone = Color(0xFF166546), active = picker == "Aceptar", enabled = ready && !occupied) {
                offersTab = queuedAssignments.isEmpty()
                picker = "Aceptar"
            }
            val rejectTarget = pendingRides.firstOrNull { it.id == lastPresentedId } ?: pendingRides.singleOrNull()
            DriverBottomAction("Rechazar", Modifier.weight(1f), tone = Color(0xFF912C39),
                active = false, enabled = ready && rejectTarget != null) { rejectTarget?.let(::rejectRide) }
            }
            DriverBottomAction("Disponibles", Modifier.weight(1.15f), tone = navy, active = picker == "Disponibles" || picker == null, enabled = acceptingRideId == null) { offersTab = queuedAssignments.isEmpty(); picker = "Disponibles" }
        }
    }
}

internal fun combineTripNote(existing: String, spoken: String): String =
    listOf(existing.trimEnd(), spoken.trim()).filter { it.isNotBlank() }.joinToString(" ")

@Composable
private fun TripAction(label: String, modifier: Modifier, tone: Color = Color(0xFF112A49),
    enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, tone.copy(alpha = if (enabled || active) 0.65f else 0.25f)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (active) tone else Color.White,
            contentColor = if (active) Color.White else tone,
            disabledContainerColor = if (active) tone else Color(0xFFE9EFF5),
            disabledContentColor = if (active) Color.White else Color(0xFF52677E)),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Text(label, textAlign = TextAlign.Center, fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold, lineHeight = 15.sp)
    }
}

@Composable
private fun ActiveCancellationDialog(number: String, canReleaseNow: Boolean, busy: Boolean,
    onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var reason by remember(number) { mutableStateOf<String?>(null) }
    var detail by remember(number) { mutableStateOf("") }
    val ink = Color(0xFF112A49)
    val reasons = listOf("Pasajero no se presentó", "Problema con el vehículo",
        "Emergencia personal", "El pasajero pidió cancelar", "Carrera equivocada", "Otro motivo")
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, containerColor = Color.White, titleContentColor = ink, textContentColor = ink,
        title = { Text("Anular mi asignación", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(number, fontWeight = FontWeight.Bold)
                Text(if (canReleaseNow) "Se solicita liberar tu asignación. La carrera no se cancela y queda en Despacho cuando Central lo confirma."
                    else "Envía el motivo a Despacho. La carrera sigue activa hasta que Central confirme el cambio.")
                Text("Seleccionar motivo", fontWeight = FontWeight.Bold)
                Column(Modifier.selectableGroup()) {
                    reasons.forEach { option ->
                        Row(Modifier.fillMaxWidth().heightIn(min=44.dp).selectable(selected = reason == option, enabled = !busy, role = Role.RadioButton,
                            onClick = { reason = option }), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = reason == option, onClick = null, enabled = !busy,
                                colors = RadioButtonDefaults.colors(selectedColor = ink))
                            Text(option, fontWeight = if(reason==option) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                if (reason == "Otro motivo") OutlinedTextField(detail,{detail=it.take(160)}, modifier=Modifier.fillMaxWidth(), enabled=!busy,
                    label={Text("Describe el motivo")}, minLines=2)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Volver") } },
        confirmButton = {
            Button(enabled = reason != null && (reason != "Otro motivo" || detail.trim().isNotBlank()) && !busy,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF912C39), contentColor=Color.White),
                onClick = { reason?.let { onConfirm(if (it == "Otro motivo") "$it: ${detail.trim()}" else it) } }) {
                Text(if (busy) "Liberando…" else if (canReleaseNow) "Confirmar liberación" else "Abrir chat de Despacho")
            }
        })
}

@Composable
internal fun ArrivalTimeChoices(selected: Int?, enabled: Boolean, onChoose: (Int) -> Unit) {
    val navy = Color(0xFF112A49)
    Text("Llegada: ${selected ?: 10} min" + if (selected == null || selected == 10) " · por defecto" else "", fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(15, 20).forEach { minutes ->
            FilterChip(selected = selected == minutes, onClick = { onChoose(if (selected == minutes) 10 else minutes) }, enabled = enabled,
                modifier = Modifier.weight(1f),
                colors = FilterChipDefaults.filterChipColors(
                    labelColor = navy, selectedContainerColor = navy, selectedLabelColor = Color.White),
                label = { Text("$minutes", fontWeight = FontWeight.Bold, maxLines = 1) })
        }
    }
}

@Composable
private fun DriverBottomAction(label: String, modifier: Modifier, tone: Color,
                               enabled: Boolean, active: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp).semantics { selected = active },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (enabled) tone else Color(0xFFD6DFE8)),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (active) tone else Color.White,
            contentColor = if (active) Color.White else tone,
            disabledContainerColor = Color(0xFFF0F3F6),
            disabledContentColor = Color(0xFF5A697A)
        ),
        contentPadding = PaddingValues(horizontal = 3.dp, vertical = 5.dp)
    ) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val fit = maxWidth.value / (if (label == "Disponibles") 6.2f else 5.1f)
            Text(label, maxLines = 1, fontWeight = FontWeight.Bold, fontSize = minOf(14f, fit / scale).sp)
        }
    }
}

@Composable
private fun RideNavButton(label: String, modifier: Modifier = Modifier, active: Boolean = false,
    enabled: Boolean = true, maxLines: Int = 1, onClick: () -> Unit) {
    val navy = Color(0xFF112A49)
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp).semantics { if (active) selected = true },
        enabled = enabled, shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (active) navy else Color.Transparent,
            contentColor = if (active) Color.White else navy,
            disabledContainerColor = if (active) navy else Color.Transparent,
            disabledContentColor = if (active) Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
    ) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val size = (maxWidth.value * maxLines / (0.57f * label.length * scale)).coerceIn(10f, 13f)
            Text(label, fontSize = size.sp, maxLines = maxLines, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun MovitourLogo() {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.movitour.driver.R.drawable.movitour_horizontal),
        contentDescription = "Movitour · Transporte ejecutivo y turismo",
        modifier = Modifier.fillMaxWidth().aspectRatio(3f),
        contentScale = androidx.compose.ui.layout.ContentScale.Fit
    )
}

internal fun ecuadorRideDate(value: String): String = try {
    java.time.OffsetDateTime.parse(value).atZoneSameInstant(java.time.ZoneId.of("America/Guayaquil"))
        .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm", java.util.Locale("es", "EC")))
} catch (_: Exception) { value }

// Same company codes and foreground/background colors as MovitourColors.company in Viper.
private val companyColors = mapOf(
    "ATM" to (Color(0xFFD9E0E8) to Color(0xFF41556B)),
    "CHE" to (Color(0xFFFADBC5) to Color(0xFF9C4E29)),
    "DIV" to (Color(0xFFF5D4E7) to Color(0xFF94385D)),
    "INA" to (Color(0xFFD5E7FC) to Color(0xFF24598F)),
    "LOG" to (Color(0xFFD4F2EC) to Color(0xFF176D60)),
    "MET" to (Color(0xFFFFE8C2) to Color(0xFF985710)),
    "MOV" to (Color(0xFFFFF6B5) to Color(0xFF857000)),
    "SUP" to (Color(0xFFE5D9FA) to Color(0xFF69429B)),
    "TER" to (Color(0xFFE7E0D5) to Color(0xFF675B47)),
    "TRI" to (Color(0xFFDAE0F8) to Color(0xFF414E99)),
    "VEN" to (Color(0xFFD9EDC9) to Color(0xFF476B27)),
    "VIP" to (Color(0xFFF8D5D2) to Color(0xFF99423B)),
)
private fun companyColorsFor(number: String) =
    companyColors[number.substringBefore("-").trim().uppercase(java.util.Locale.ROOT)]
        ?: (Color(0xFFEEF1F4) to Color(0xFF46586B))

internal fun rideCompanyTint(number: String) = companyColorsFor(number).first


private data class ArrivalDraftState(val message:String?=null,val visible:Boolean=false)
@Composable
private fun ArrivalDraftDialog(draft:ArrivalDraftState,boarding:Boolean,onClose:()->Unit) {
    val message=draft.message ?: return
    if(!draft.visible || !boarding)return
    val context=LocalContext.current
    AlertDialog(onDismissRequest=onClose,title={Text("Mensaje de llegada")},text={Text(message)},
        confirmButton={TextButton(onClick={
            context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Llegada",message))
            onClose()
            android.widget.Toast.makeText(context,"Mensaje copiado",android.widget.Toast.LENGTH_SHORT).show()
        }){Text("Copiar mensaje")}},dismissButton={TextButton(onClick=onClose){Text("Cerrar")}})
}

@Composable
private fun DriverHistorySection(repository: DispatchRideRepository, completedOnly:Boolean, today:java.time.LocalDate, historyRefresh:Int, readHistory:suspend(java.time.LocalDate,java.time.LocalDate)->List<com.movitour.driver.data.PortalRide>) {
    val navy = Color(0xFF112A49)
    var history by remember { mutableStateOf<List<com.movitour.driver.data.PortalRide>>(emptyList()) }
    var historyError by remember { mutableStateOf(false) }
    var loadedHistoryRange by remember { mutableStateOf<Pair<java.time.LocalDate,java.time.LocalDate>?>(null) }
    var period by remember(completedOnly) { mutableStateOf(if (completedOnly) "Este mes" else "Hoy") }
    var archiveMonth by remember { mutableStateOf(java.time.YearMonth.from(today).minusMonths(1)) }
    var historyLoading by remember { mutableStateOf(true) }
    val reader by rememberUpdatedState(readHistory)
    LaunchedEffect(repository, historyRefresh, period, today, archiveMonth) {
        historyError = false
        historyLoading = true
        loadedHistoryRange = null
        try {
            val from = when (period) { "Hoy" -> today; "Esta semana" -> today.with(java.time.DayOfWeek.MONDAY); "Este mes" -> today.withDayOfMonth(1); else -> archiveMonth.atDay(1) }
            val to = if (period == "Historial anterior") archiveMonth.atEndOfMonth() else today
            history = reader(from,to)
            loadedHistoryRange = from to to
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (_: Exception) { historyError = true }
          finally { historyLoading = false }
    }
    val periodStart = when (period) { "Hoy" -> today; "Esta semana" -> today.with(java.time.DayOfWeek.MONDAY); "Este mes" -> today.withDayOfMonth(1); else -> archiveMonth.atDay(1) }
    val periodEnd = if (period == "Historial anterior") archiveMonth.atEndOfMonth() else today
    val historyReady = !historyLoading && !historyError && loadedHistoryRange == (periodStart to periodEnd)
    val historicalRides = orderDriverHistory(history.filter { ride ->
        val date = rideLocalDay(ride.date)
        val estados = if (completedOnly) setOf("finalizada", "terminada", "completada") else setOf("finalizada", "cancelada", "anulada", "terminada", "rechazada")
        ride.status.trim().lowercase() in estados && date != null && !date.isBefore(periodStart) && !date.isAfter(periodEnd)
    })
    if (completedOnly) Text("Mis carreras realizadas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = navy)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (group in listOf(listOf("Hoy", "Esta semana"), listOf("Este mes", "Historial anterior"))) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEach { option -> FilterChip(selected = period == option, onClick = { period = option }, label = { Text(option) }, modifier = Modifier.weight(1f), colors = FilterChipDefaults.filterChipColors(selectedContainerColor = navy, selectedLabelColor = Color.White)) }
            }
        }
    }
    if (period == "Historial anterior") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { archiveMonth = archiveMonth.minusMonths(1) }) { Text("Anterior") }
            Text(archiveMonth.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale("es", "EC"))), color = navy)
            TextButton(onClick = { archiveMonth = archiveMonth.plusMonths(1) }, enabled = archiveMonth.isBefore(java.time.YearMonth.from(today).minusMonths(1))) { Text("Siguiente") }
        }
    }
    Text(if (period == "Hoy") "Carreras de hoy" else period, style = MaterialTheme.typography.titleMedium, color = navy)
    if (historyError) Text("No se pudo consultar el historial. No se muestra un total incompleto.", color = MaterialTheme.colorScheme.error)
    else if (!historyReady) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    else {
        DriverHistoryTotalCard(summarizeDriverHistory(historicalRides))
        if (historicalRides.isEmpty()) Text(if (completedOnly) "No tienes carreras realizadas en este período." else "Sin carreras finalizadas o canceladas en el período.")
    }
    if (historyReady) historicalRides.forEach { ride ->
        val tint = rideCompanyTint(ride.number)
        val localDate = ecuadorRideDate(ride.date)
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = tint)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RideSummary(ride.number, localDate, ride.passenger, ride.origin, ride.destination, ride.fare)
                Text(ride.status.replaceFirstChar { it.uppercase() }, color = navy, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

internal fun orderDriverHistory(rides: List<com.movitour.driver.data.PortalRide>): List<com.movitour.driver.data.PortalRide> {
    fun instant(value: String?): java.time.Instant? = value?.let { raw ->
        runCatching { java.time.OffsetDateTime.parse(raw.replace(' ', 'T')).toInstant() }.getOrNull()
            ?: runCatching { java.time.LocalDate.parse(raw).atStartOfDay(java.time.ZoneId.of("America/Guayaquil")).toInstant() }.getOrNull()
    }
    return rides.sortedWith(compareByDescending<com.movitour.driver.data.PortalRide> { rideLocalDay(it.date) }
        .thenBy { instant(it.launchOrder) ?: instant(it.date) ?: java.time.Instant.MAX }
        .thenBy { instant(it.date) ?: java.time.Instant.MAX })
}

internal data class DriverHistoryTotals(val count: Int, val total: java.math.BigDecimal, val missing: Int) {
    val amountLabel: String get() = "$" + total.setScale(2).toPlainString()
}
internal fun summarizeDriverHistory(rides: List<com.movitour.driver.data.PortalRide>): DriverHistoryTotals {
    var total = java.math.BigDecimal.ZERO.setScale(2)
    var count = 0
    var missing = 0
    for (ride in rides) {
        if (ride.status.trim().lowercase(java.util.Locale.ROOT) !in setOf("finalizada", "terminada", "completada")) continue
        count++
        val amount = runCatching {
            java.math.BigDecimal(ride.fare.trim().removePrefix("$").trim()).setScale(2, java.math.RoundingMode.UNNECESSARY)
        }.getOrNull()?.takeIf { it.signum() >= 0 }
        if (amount == null) missing++ else total = total.add(amount)
    }
    return DriverHistoryTotals(count, total, missing)
}

@Composable
private fun DriverHistoryTotalCard(summary: DriverHistoryTotals) {
    val navy = Color(0xFF112A49)
    val gold = Color(0xFFFFCF27)
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = navy, contentColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Total tarifa conductor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(summary.amountLabel, color = gold, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(if (summary.count == 1) "1 carrera finalizada" else "${summary.count} carreras finalizadas", style = MaterialTheme.typography.bodyMedium)
            if (summary.missing > 0) Text(if (summary.missing == 1) "1 sin tarifa registrada" else "${summary.missing} sin tarifa registrada", color = gold, style = MaterialTheme.typography.bodySmall)
            Text("Importe bruto de las carreras finalizadas del período; no es saldo por pagar.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun RideSummary(number: String, date: String, passenger: String, origin: String, destination: String, fare: String) {
    val ink = Color(0xFF112A49)
    val accent = companyColorsFor(number).second
    val amount = fare.trim().removePrefix("$").trim().toDoubleOrNull()?.let { "$" + "%.2f".format(java.util.Locale.US, it) } ?: "Por confirmar"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(number, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ink)
            Text(date, style = MaterialTheme.typography.bodySmall, color = ink)
        }
        Surface(shape = MaterialTheme.shapes.small, color = accent, contentColor = Color.White, modifier = Modifier.widthIn(max = 128.dp)) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.End) {
                Text("Tarifa conductor", style = MaterialTheme.typography.labelSmall)
                Text(amount, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
    HorizontalDivider(color = accent.copy(alpha = 0.35f))
    Text("USUARIO", style = MaterialTheme.typography.labelSmall, color = ink)
    Text(passenger, fontWeight = FontWeight.SemiBold, color = ink)
    for ((label, address) in listOf("ORIGEN" to origin, "DESTINO" to destination)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = ink, fontWeight = FontWeight.Bold)
        Text(address.uppercase(java.util.Locale("es", "EC")), color = ink, fontWeight = FontWeight.Bold)
    }
}

private fun rideLocalDay(value: String): java.time.LocalDate? = try {
    java.time.OffsetDateTime.parse(value).atZoneSameInstant(java.time.ZoneId.of("America/Guayaquil")).toLocalDate()
} catch (_: Exception) { try { java.time.LocalDate.parse(value) } catch (_: Exception) { null } }

private fun isScheduledRide(ride: AssignedRide, now: java.time.Instant): Boolean =
    ride.status in setOf(RideStatus.PENDING, RideStatus.ACCEPTED) && ride.scheduledRelease?.isAfter(now) == true

@Composable
internal fun IntegratedDriverGps(vehicles: List<Vehicle>, mapHeight: Dp, autoRequestLocation: Boolean = true,
    destination: com.movitour.driver.data.RoutePoint? = null,
    road: com.movitour.driver.data.RoadRoute? = null, navigating: Boolean = false,
    onMapPointSelected:((com.movitour.driver.data.RoutePoint)->Unit)?=null,
    onFreshFix: (android.location.Location?) -> Unit = {}) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val manager = remember(context) { context.getSystemService(android.content.Context.LOCATION_SERVICE) as android.location.LocationManager }
    var active by remember { mutableStateOf(false) }
    var fix by remember { mutableStateOf<android.location.Location?>(null) }
    var hasFreshFix by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Buscando señal GPS…") }
    fun permitted() = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED || context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) {
        active = permitted()
        if (!active) message = "Permiso no concedido"
    }
    LaunchedEffect(Unit) {
        if (permitted()) active = true
        else if (autoRequestLocation) launcher.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            foreground = owner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) hasFreshFix = false
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                active = permitted()
                hasFreshFix = false
                if (!active) {
                    fix = null
                    message = "Permiso de ubicación no concedido"
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(active, foreground, manager) {
        val listener = android.location.LocationListener { location ->
            if (!foreground || !active) return@LocationListener
            val previous = fix
            if (preferDriverMapFix(location, previous, android.os.SystemClock.elapsedRealtimeNanos())) {
                fix = location
                hasFreshFix = true
            } else if (previous == null) message = "Activa la ubicación precisa y espera una señal GPS más exacta."
        }
        if (active && foreground && permitted()) {
            message = if (fix == null) "Buscando señal GPS…" else "Actualizando señal GPS…"
            val providers = listOf(android.location.LocationManager.GPS_PROVIDER, android.location.LocationManager.NETWORK_PROVIDER)
            var started = false
            for (provider in providers) {
                try {
                    if (manager.isProviderEnabled(provider)) {
                        manager.requestLocationUpdates(provider, 4000L, 0f, listener, android.os.Looper.getMainLooper())
                        val recent = manager.getLastKnownLocation(provider)
                        if (!hasFreshFix && recent != null && recent.hasAccuracy() && recent.accuracy <= 50f && android.os.SystemClock.elapsedRealtimeNanos() - recent.elapsedRealtimeNanos in 0L..900000000000L &&
                            (fix == null || recent.elapsedRealtimeNanos > (fix?.elapsedRealtimeNanos ?: 0L))) {
                            fix = recent
                            message = "Posición reciente · Actualizando GPS"
                        }
                        started = true
                    }
                } catch (_: SecurityException) {} catch (_: IllegalArgumentException) {}
            }
            if (!started) message = "Activa la ubicación del teléfono y verifica los permisos."
        }
        onDispose { manager.removeUpdates(listener) }
    }
    LaunchedEffect(fix, active, foreground, hasFreshFix) {
        val current = fix
        if (active && foreground && hasFreshFix && current != null) {
            val age = (android.os.SystemClock.elapsedRealtimeNanos() - current.elapsedRealtimeNanos) / 1000000L
            kotlinx.coroutines.delay((30000L - age).coerceAtLeast(0L))
            hasFreshFix = false
            message = "Sin señal reciente. Esperando tu ubicación actual…"
        }
    }
    val notifyFix by rememberUpdatedState(onFreshFix)
    LaunchedEffect(fix, foreground, hasFreshFix) { notifyFix(fix.takeIf { foreground && hasFreshFix }) }
    DisposableEffect(Unit) { onDispose { notifyFix(null) } }
    val needsLocationSettings = !active || !listOf(android.location.LocationManager.GPS_PROVIDER,
        android.location.LocationManager.NETWORK_PROVIDER).any { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    DriverGoogleMap(fix, vehicles, mapHeight, foreground, hasFreshFix,
        routePoint = destination, roadRoute = road, embeddedRoute = destination != null || onMapPointSelected!=null, navigating = navigating,onMapPointSelected=onMapPointSelected,
        locationControlDescription = if (needsLocationSettings) "Ajustes GPS" else "Centrar en mi ubicación",
        onLocationUnavailable = if (needsLocationSettings) ({
            val settings = if (!permitted())
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))
            else android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            runCatching { context.startActivity(settings) }
            Unit
        }) else null,
        locationStatus = if (!hasFreshFix) message else null)
}

@Composable
internal fun IntegratedRideNavigation(ride: AssignedRide, repository: DispatchRideRepository, vehicles:List<Vehicle> = emptyList()) {
    var target by remember(ride.id) { mutableStateOf<TripRouteTarget?>(null) }
    val pickup = TripRouteTarget("Recogida", ride.origin, ride.originGps)
    val dropoff = TripRouteTarget("Destino", ride.destination, ride.destinationGps)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RideNavButton("Mapa origen", Modifier.weight(1f), enabled = ride.origin.isNotBlank()) { target = pickup }
        RideNavButton("Mapa destino", Modifier.weight(1f), enabled = ride.destination.isNotBlank()) { target = dropoff }
    }
    if (ride.status == RideStatus.ACCEPTED || ride.status == RideStatus.BOARDED) {
        val next = if (ride.status == RideStatus.ACCEPTED) pickup else dropoff
        Button(onClick = { target = next.copy(autoStart=true) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (ride.status == RideStatus.ACCEPTED) "Navegar hacia recogida" else "Navegar hacia destino")
        }
    }
    target?.let { EmbeddedTripRouteDialog(it, vehicles, ride.id, repository.takeIf { ride.status in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED) }, onDismiss = { target = null }) }
}

/** Embedded map is opt-in; location is sent to the map provider only after consent. */

@Composable
private fun RideOfferDetails(ride: AssignedRide, navy: Color, driverFix: android.location.Location?) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(color = Color(0xFFE1F3EA), contentColor = Color(0xFF125D3B), shape = MaterialTheme.shapes.small) {
            Text(ride.number, Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        val timeLabel = if (ride.broadcast) "Enviada" else "Fecha y hora"
        Text("$timeLabel: ${ecuadorRideDate(ride.requestedTime)}", color = navy,
            style = MaterialTheme.typography.bodySmall)
        OfferRouteBlock("Origen", ride.origin, Color(0xFFEAF3FC), navy,
            distance = pickupDistanceLabel(ride, driverFix), reference = ride.originReference, hasGps = ride.originHasGps)
        OfferRouteBlock("Destino", ride.destination, Color(0xFFEAF6EF), navy,
            reference = ride.destinationReference, hasGps = ride.destinationHasGps)
        Surface(Modifier.fillMaxWidth(), color = Color(0xFFFFF2CB), contentColor = navy, shape = MaterialTheme.shapes.medium) {
            Text("Tu tarifa: ${ride.driverFare}", Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun OfferRouteBlock(label: String, address: String, tint: Color, navy: Color,
    distance: String? = null, reference: String? = null, hasGps: Boolean = false) {
    val place = address.trim()
    val location = hasGps || place.startsWith("https://", ignoreCase = true) ||
        place.startsWith("http://", ignoreCase = true)
    val description = place.takeUnless { it.startsWith("https://", ignoreCase = true) ||
        it.startsWith("http://", ignoreCase = true) }.orEmpty()
    val hint = reference?.trim()?.takeIf { it.isNotEmpty() }
    Surface(Modifier.fillMaxWidth(), color = tint, contentColor = navy, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(if (distance == null) label else "$label · $distance",
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(description.ifBlank { if (location) "Ubicación GPS" else "Por confirmar" },
                style = MaterialTheme.typography.bodyMedium)
            if (hint != null) Text("Referencia: $hint", style = MaterialTheme.typography.bodySmall)
            else if (location && description.isBlank()) Text("Sin referencia registrada",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun StreetPanel(street:com.movitour.driver.data.Street, now:java.time.Instant,
    streetPreview:Boolean,pendingRides:List<AssignedRide>,offeredRide:AssignedRide?,
    driverOfferFix:android.location.Location?,onPreview:(Boolean)->Unit,onFinished:()->Unit) {
    val scope=rememberCoroutineScope()
    val context=LocalContext.current
    val navy=Color(0xFF112A49)
    var closeStreet by remember { mutableStateOf(false) }
        val display=remember(now,street.id){street.display()}
        if (streetPreview && pendingRides.isNotEmpty()) {
            val preview = offeredRide ?: pendingRides.last()
            val distance = pickupDistanceLabel(preview,driverOfferFix)
            Surface(onClick = {
                onPreview(preview.broadcast)
                context.getSystemService(android.app.NotificationManager::class.java).cancel(preview.id.hashCode())
            },modifier=Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.medium,
                color=Color(0xFFFFF1C4),contentColor=navy) {
                Column(Modifier.padding(horizontal=12.dp,vertical=8.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(if(pendingRides.size==1) "Central · 1 disponible" else "Central · "+pendingRides.size+" disponibles",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                        Text("Ver detalles ›",fontWeight=FontWeight.Bold)
                    }
                    Text(preview.origin.ifBlank { "Origen por confirmar" }+" → "+preview.destination.ifBlank { "Destino por confirmar" },
                        maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text((if(preview.broadcast) "Enviada " else "Abordaje ")+ecuadorRideDate(preview.requestedTime)+
                        (distance?.let { " · "+it } ?: ""),style=MaterialTheme.typography.labelMedium)
                }
            }
        }
        Surface(Modifier.fillMaxWidth(),color=Color(0xFF092127),shape=MaterialTheme.shapes.large) {
            Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(if(street.vipProfile) "VIP PARTICULARES · EFECTIVO · PRUEBA" else "CALLE · PRUEBA · NO COBRAR",color=Color(0xFF74E8C6),fontSize=11.sp)
                    if(street.vipProfile) Text("NO COBRAR",color=Color(0xFF74E8C6),fontSize=11.sp)
                    Text(display.first,color=Color(0xFFFFE246),fontWeight=FontWeight.Bold,fontSize=36.sp)
                    Text(display.second,color=Color.White,fontSize=13.sp)
                }
                Button(enabled=!street.busy,onClick={closeStreet=true},colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFFFCA56),contentColor=navy)){ Text("Finalizar") }
            }
        }
        if(closeStreet) AlertDialog(onDismissRequest={closeStreet=false},title={Text("¿Finalizar carrera de calle?")},
            text={ val closing=street.display(final=true); Text(closing.first+" de prueba · "+closing.second) },
            confirmButton={TextButton(onClick={closeStreet=false;scope.launch{
                if(street.request(context,"fin")) {
                    onFinished()
                }
            }}){Text("Finalizar y avisar")}},
            dismissButton={TextButton(onClick={closeStreet=false}){Text("Seguir ocupado")}})
}
