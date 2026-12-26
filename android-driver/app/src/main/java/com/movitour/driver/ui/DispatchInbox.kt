package com.movitour.driver.ui
import com.movitour.driver.meter.TripMeter

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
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

// Stable accessibility IDs identify actual editable fields instead of clipped labels.
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.checkoutFieldId(id: String): Modifier = testTag(id).semantics { testTagsAsResourceId = true }

// Select one row only if each full label fits at the actual system font scale.
internal fun compactNavColumns(availablePx: Int, labelsPx: List<Int>, gapPx: Int, insetPx: Int): Int {
    if (labelsPx.isEmpty()) return 1
    val usable = (availablePx - (labelsPx.size - 1) * gapPx).coerceAtLeast(0)
    if (labelsPx.size == 3 && labelsPx.indices.all { labelsPx[it] + insetPx <= usable * (if (it == 1) 1.35f else 1f) / 3.35f }) return 3
    if (labelsPx.size != 3 && labelsPx.all { it + insetPx <= usable / labelsPx.size }) return labelsPx.size
    val two = (availablePx - gapPx).coerceAtLeast(0) / 2
    return if (labelsPx.size > 1 && labelsPx.all { it + insetPx <= two }) 2 else 1
}

/**
 * Wires the incoming ride screen to the real dispatch read repository.
 * Requires the authenticated driver's ID resolved server-side and RLS in Supabase.
 */
@Composable
fun DispatchInbox(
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
    onTimedPause: ((Int) -> Unit)? = null,
    timedPauseUntil: java.time.Instant? = null,
    timedPauseBusy: Boolean = false,
    returnToMapRequest: Int = 0,
    alertRideId: String? = null,
    alertExpiry: Long = 0L,
    alertWasScheduled: Boolean = false,
    onAlertHandled: () -> Unit = {},
    timedPauseError: String? = null,
    checkoutSupported: Boolean? = true,
    showDispatchGpsSharing: Boolean = false,
    locationConsentManaged: Boolean = false,
    arriveAssignment: suspend (String) -> DriverCheckout = { repository.arriveAtDestination(it) },
    closeAssignment: suspend (String, Boolean, Double?, Int?) -> Unit = { id, paid, amount, rating -> repository.closeRide(id, paid, amount, rating) },
    readPassenger: suspend (String) -> com.movitour.driver.data.AssignedPassenger? = repository::assignedPassenger,
    closeWithDetails: suspend (String, Boolean, Double?, Int?, Int?, String?) -> Unit = repository::closeRideWithDetails,
    onRequestActiveCancellation: ((String) -> Unit)? = null,
    releaseActive: suspend (String, String) -> Boolean = repository::releaseActiveAssignment,
    releaseScheduled: suspend (String, String) -> Boolean = repository::cancelOwnScheduledRide,
    readHistory: suspend (java.time.LocalDate, java.time.LocalDate) -> List<com.movitour.driver.data.PortalRide> = { from, to -> repository.portalHistory(from, to) },
    readRelaunches: suspend (Set<String>) -> Set<String> = repository::consumeRelaunchEvents
) {
    val completedOnly = page == DriverDestination.Completed
    val historyOnly = page == DriverDestination.History || completedOnly
    var rides by remember { mutableStateOf<List<AssignedRide>>(emptyList()) }
    var history by remember { mutableStateOf<List<com.movitour.driver.data.PortalRide>>(emptyList()) }
    var historyError by remember { mutableStateOf(false) }
    var showHistory by remember(page) { mutableStateOf(historyOnly) }
    var period by remember(page) { mutableStateOf(if (completedOnly) "Este mes" else "Hoy") }
    var today by remember { mutableStateOf(java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil"))) }
    LaunchedEffect(Unit) { while (true) { today = java.time.LocalDate.now(java.time.ZoneId.of("America/Guayaquil")); kotlinx.coroutines.delay(30000) } }
    var archiveMonth by remember { mutableStateOf(java.time.YearMonth.now(java.time.ZoneId.of("America/Guayaquil")).minusMonths(1)) }
    var historyLoading by remember { mutableStateOf(true) }
    var historyRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(repository, showHistory, historyRefresh, period, today, archiveMonth) {
        if (showHistory) {
            historyError = false
            historyLoading = true
            try {
                val from = when (period) { "Hoy" -> today; "Esta semana" -> today.with(java.time.DayOfWeek.MONDAY); "Este mes" -> today.withDayOfMonth(1); else -> archiveMonth.atDay(1) }
                val to = if (period == "Historial anterior") archiveMonth.atEndOfMonth() else today
                history = readHistory(from, to)
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { historyError = true }
            finally { historyLoading = false }
        }
    }
    var loading by remember { mutableStateOf(false) }
    var assignmentsLoaded by remember(repository, authenticatedDriverId) { mutableStateOf(false) }
    var relaunchRevision by remember(repository, authenticatedDriverId) { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var acceptingRideId by remember { mutableStateOf<String?>(null) }
    var acceptanceMessage by remember { mutableStateOf<String?>(null) }
    var releasedAssignmentNotice by remember { mutableStateOf(false) }
    var acceptanceError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun finishMeasurement(id: String) {
        val sample = TripMeter.end(id) ?: return
        scope.launch {
            try { repository.reportMeasurement(id, sample) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { android.util.Log.w("TripMeter", "Medición sin entregar") }
        }
    }
    var refresh by remember { mutableIntStateOf(0) }

    val currentAssignmentsReader by rememberUpdatedState(readAssignments)
    val currentRelaunchReader by rememberUpdatedState(readRelaunches)
    var requestWaves by remember(repository, authenticatedDriverId) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var requestWave by remember(repository, authenticatedDriverId) { mutableLongStateOf(0L) }
    val offeredIds = offeredRideIds ?: remember(repository, authenticatedDriverId) { mutableSetOf<String>() }
    var offer by remember(repository, authenticatedDriverId) { mutableStateOf<Pair<String, Long>?>(null) }
    var secondsLeft by remember { mutableIntStateOf(OFFER_WINDOW_SECONDS) }
    var offerSoundInForeground by remember { mutableStateOf(false) }
    val context = LocalContext.current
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
            if (!foreground) offer = null
        }
        owner?.lifecycle?.addObserver(listener)
        onDispose { owner?.lifecycle?.removeObserver(listener) }
    }
    LaunchedEffect(repository, authenticatedDriverId, refresh, foreground) {
        if (!foreground) return@LaunchedEffect
        var consecutiveFailures = 0
        while (true) {
            loading = !assignmentsLoaded
            try {
                val startedRefresh = refresh
                val latest = kotlinx.coroutines.withTimeout(12_000L) { currentAssignmentsReader() }
                if (acceptingRideId == null && refresh == startedRefresh) {
                    // A relaunch changes only the alert revision, never the voucher or assignment.
                    val fresh = currentRelaunchReader(latest.filter { !it.broadcast && it.status==RideStatus.PENDING }.map { it.id }.toSet())
                    val pendingIds = latest.filter { it.status == RideStatus.PENDING }.map { it.id }.toSet()
                    val arrived = (pendingIds - requestWaves.keys) + fresh.intersect(pendingIds)
                    val retained = requestWaves.filterKeys { it in pendingIds }
                    if (arrived.isNotEmpty()) {
                        requestWave++
                        requestWaves = retained + arrived.associateWith { requestWave }
                    } else if (retained != requestWaves) requestWaves = retained
                    if(fresh.isNotEmpty()){
                        fresh.forEach { offeredIds.remove(it);deadlines?.remove(it) }
                        if(offer?.first?.let { it in fresh }==true)offer=null
                        relaunchRevision++
                    }
                    val previous = rides.associateBy { it.id }
                    rides = latest.map { next ->
                        val old = previous[next.id]?.takeIf { !it.broadcast && !next.broadcast && it.status == next.status }
                        if (old == null) next else next.copy(
                            checkout = next.checkout ?: old.checkout,
                            waitingForPassenger = next.waitingForPassenger || old.waitingForPassenger,
                            waitStartedAt = next.waitStartedAt ?: old.waitStartedAt)
                    }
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
    var showPausePicker by remember { mutableStateOf(false) }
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
    val featuredRide = currentInProgress ?: started.firstOrNull { it.id == focusedRideId }
        ?: started.filter { rideLocalDay(it.requestedTime) == today ||
            com.movitour.driver.data.DispatchSchedule.reminderDue(it.scheduledRelease, it.requestedTime, now) }
            .maxWithOrNull(compareBy<AssignedRide> { it.status == RideStatus.BOARDED }.thenBy { it.requestedTime })
    // Keep Android's normal lock behavior for offers, reservations and completed rides.
    // No background wake lock, and a manual lock still works.
    val keepTripScreenOn = featuredRide != null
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
    val periodStart = when (period) { "Hoy" -> today; "Esta semana" -> today.with(java.time.DayOfWeek.MONDAY); "Este mes" -> today.withDayOfMonth(1); else -> archiveMonth.atDay(1) }
    val periodEnd = if (period == "Historial anterior") archiveMonth.atEndOfMonth() else today
    val historicalRides = history.filter { ride ->
        val date = rideLocalDay(ride.date)
        val estados = if (completedOnly) setOf("finalizada", "terminada", "completada") else setOf("finalizada", "cancelada", "anulada", "terminada", "rechazada")
        ride.status.trim().lowercase() in estados && date != null && !date.isBefore(periodStart) && !date.isAfter(periodEnd)
    }.sortedByDescending { it.date }
    val reservedDue = started.filter { it.status == RideStatus.ACCEPTED && !it.waitingForPassenger &&
        com.movitour.driver.data.DispatchSchedule.reminderDue(it.scheduledRelease, it.requestedTime, now)
    }.map { it.id }
    var scheduledNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(foreground, driverPaused, page, loading, error, reservedDue, scheduledNotice, currentInProgress?.id, showPausePicker, offer, detailsForId) {
        if (!foreground || driverPaused || page != DriverDestination.Online || loading || error != null ||
            scheduledNotice != null || currentInProgress != null || showPausePicker || offer != null || detailsForId != null) return@LaunchedEffect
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
    fun atrasada(ride:AssignedRide)=!ride.broadcast&&ride.status==RideStatus.PENDING&&(rideLocalDay(ride.requestedTime)?.isBefore(today)==true)
    val anteriores=rides.filter(::atrasada)
    val pendingRides = rides.filter { it.status == RideStatus.PENDING && !atrasada(it) && !isScheduledRide(it, now) && (!driverPaused || !it.broadcast) }
    val occupied = rides.any { !it.broadcast && it.status in setOf(RideStatus.ACCEPTED,RideStatus.BOARDED) && !isScheduledRide(it, now) }
    val newestPending = newestRideRequests(pendingRides, requestWaves)
    val queuedAssignments = newestPending.filterNot { it.broadcast } + anteriores.sortedByDescending { it.requestedTime }
    val freeOffers = newestPending.filter { it.broadcast }
    var offersTab by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<String?>(null) }
    var selectedRequestId by remember { mutableStateOf<String?>(null) }
    // Count only current actionable rides, not old assignments or scheduled services.
    val availableRideIds = pendingRides.map { it.id }.toSet()
    var reviewedRideIds by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(availableRideIds, picker, offersTab) {
        reviewedRideIds = reviewedRideIds.intersect(availableRideIds)
        if (picker == "Disponibles" || picker == "Aceptar") {
            reviewedRideIds = reviewedRideIds + (if (offersTab) freeOffers else queuedAssignments)
                .filter { it.id in availableRideIds }.map { it.id }
        }
    }
    val pendingReview = availableRideIds.any { it !in reviewedRideIds } && picker == null && !occupied && !driverPaused
    var highlight by remember { mutableStateOf(false) }
    LaunchedEffect(pendingReview) {
        highlight = pendingReview
        while (pendingReview) {
            kotlinx.coroutines.delay(1100)
            highlight = !highlight
        }
        highlight = false
    }
    var lastPresentedId by remember { mutableStateOf<String?>(null) }
    var eta by remember { mutableStateOf<Int?>(null) }
    var inlineEta by remember(picker, offersTab) { mutableStateOf<Pair<String, Int>?>(null) }
    var confirmedEta by remember { mutableStateOf(mapOf<String, Int>()) }
    LaunchedEffect(driverPaused) {
        if (driverPaused) {
            offer = null
        }
    }
    LaunchedEffect(driverPaused, foreground, page, showScheduled, showPausePicker, timedPauseBusy,
        newestPending.map { it.id to it.noticeSeconds }, relaunchRevision, loading, error, picker, acceptingRideId, offer, detailsForId, occupied, scheduledNotice, alertRideId) {
        if (alertRideId != null) return@LaunchedEffect
        if (driverPaused || !foreground || page != DriverDestination.Online || occupied || loading || error != null || detailsForId != null || scheduledNotice != null ||
            showScheduled || showPausePicker || timedPauseBusy || picker != null || acceptingRideId != null || offer != null) return@LaunchedEffect
        val ride = newestPending.firstOrNull { it.id !in offeredIds && (it.noticeSeconds ?: 60) > 0 && (deadlines?.get(it.id) ?: Long.MAX_VALUE)>SystemClock.elapsedRealtime() && !isScheduledRide(it, java.time.Instant.now()) && (it.scheduledRelease != null || rideLocalDay(it.requestedTime) == today) } ?: return@LaunchedEffect
        offeredIds.add(ride.id)
        lastPresentedId = ride.id
        offerSoundInForeground = deadlines?.containsKey(ride.id) != true
        eta = null
        secondsLeft = OFFER_WINDOW_SECONDS
        val expiry = SystemClock.elapsedRealtime() + (ride.noticeSeconds ?: OFFER_WINDOW_SECONDS) * 1000L
        val end = minOf(deadlines?.getOrPut(ride.id) { expiry } ?: expiry, expiry)
        // If Android already posted the alert, leave it and its sound running.
        if(end>SystemClock.elapsedRealtime()) offer=ride.id to end
    }
    LaunchedEffect(alertRideId, foreground, page, loading, assignmentsLoaded, error, rides, driverPaused, occupied) {
        val id = alertRideId ?: return@LaunchedEffect
        if (!foreground || page != DriverDestination.Online || loading || !assignmentsLoaded || error != null) return@LaunchedEffect
        val nowMs = SystemClock.elapsedRealtime()
        if (alertExpiry > nowMs && !driverPaused) {
            val target = rides.firstOrNull { it.id == id }
            if (alertWasScheduled && target != null && !target.broadcast && target.status == RideStatus.ACCEPTED &&
                !isScheduledRide(target, java.time.Instant.now())) {
                scheduledNotice = null
                offer = null
                showScheduled = false
                // If another trip is active, view the reservation without replacing it.
                if (!occupied || featuredRide?.id == id) focusedRideId = id
                detailsForId = id
                onAlertHandled()
                return@LaunchedEffect
            }
            val pending = pendingRides.firstOrNull { it.id == id }
            if (!alertWasScheduled && pending != null && !occupied && (pending.noticeSeconds ?: 60) > 0) {
                val end = minOf(alertExpiry, deadlines?.get(id) ?: alertExpiry,
                    nowMs + (pending.noticeSeconds ?: OFFER_WINDOW_SECONDS) * 1000L)
                if (end > nowMs) {
                    scheduledNotice = null
                    showScheduled = false
                    detailsForId = null
                    picker = null
                    offeredIds.add(id)
                    lastPresentedId = id
                    offerSoundInForeground = false
                    eta = null
                    secondsLeft = ((end - nowMs + 999) / 1000).toInt()
                    offer = id to end
                    onAlertHandled()
                    return@LaunchedEffect
                }
            }
        }
        offeredIds.add(id)
        android.widget.Toast.makeText(context, if (driverPaused) "Estás en pausa."
            else if (occupied && pendingRides.any { it.id == id }) "Ya tienes una carrera activa. Consulta Disponibles."
            else "Esta oferta ya no está disponible.", android.widget.Toast.LENGTH_SHORT).show()
        onAlertHandled()
    }
    LaunchedEffect(offer) {
        val active = offer ?: return@LaunchedEffect
        val tone = if (offerSoundInForeground) playRideAlert(context) else null
        try {
            while (offer == active) {
                val remaining = active.second - SystemClock.elapsedRealtime()
                if (remaining <= 0L) { offer = null; break }
                secondsLeft = ((remaining + 999L) / 1000L).toInt()
                kotlinx.coroutines.delay(minOf(remaining, 200L))
            }
        } finally { runCatching { tone?.stop() } }
    }
    fun rejectRide(ride: AssignedRide) {
        if(atrasada(ride)){acceptanceError="Carrera de fecha anterior. Verifica con Central antes de reprogramar o cerrar.";return}
        if (acceptingRideId != null) return
        offer = null
        offeredIds.add(ride.id)
        context.getSystemService(android.app.NotificationManager::class.java).cancel(ride.id.hashCode())
        if (ride.broadcast) return
        acceptingRideId = ride.id
        scope.launch {
            try {
                if (rejectAssignment(ride.id)) {
                    // Do not carry the driver's old private assignment data into a public offer.
                    rides = rides.map { if (it.id == ride.id) it.copy(origin = "", destination = "",
                        passenger = "No disponible", originGps = null, destinationGps = null, paymentMethod = null,
                        originReference = null, destinationReference = null, originHasGps = false, destinationHasGps = false,
                        assignedUnit = null, noticeSeconds = 0, broadcast = true) else it }
                } else {
                    android.widget.Toast.makeText(context, "No se liberó la carrera. Verifica la asignación con Central.", android.widget.Toast.LENGTH_LONG).show()
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) {
                android.widget.Toast.makeText(context, "No se pudo confirmar el rechazo. Verifica la asignación con Central.", android.widget.Toast.LENGTH_LONG).show()
              } finally { acceptingRideId = null; refresh++ }
        }
    }
    fun commitAccept(ride: AssignedRide, minutes: Int) {
        if (minutes !in listOf(10, 15, 20) || acceptingRideId != null || occupied ||
            loading || error != null || pendingRides.none { it.id == ride.id }) return
        picker = null
        offer = null
        offeredIds.add(ride.id)
        context.getSystemService(android.app.NotificationManager::class.java).cancel(ride.id.hashCode())
       acceptingRideId = ride.id
       acceptanceError = null
       acceptanceMessage = null
       releasedAssignmentNotice = false
       scope.launch {
           try {
               if (ride.broadcast) confirmBroadcast(ride.id, minutes) else confirmAssignment(ride.id, minutes)
               showScheduled = false
               focusedRideId = ride.id
               confirmedEta = confirmedEta + (ride.id to minutes)
               rides = rides.map { if (it.id == ride.id) it.copy(status = RideStatus.ACCEPTED, broadcast = false) else it }
               detailsForId = ride.id
               acceptanceMessage = if (isScheduledRide(ride, java.time.Instant.now()))
                   "Carrera reservada. Estará disponible para iniciar a la hora programada."
               else "Carrera aceptada · ${minutes} min para llegar al origen."
               onAcceptedFromAnotherScreen?.invoke(ride.id)
           } catch (e: CancellationException) { throw e }
             catch (e: RideNoLongerAvailable) { rides = rides.filterNot { it.id == ride.id }; acceptanceError = e.message }
             catch (_: Exception) { acceptanceError = "No se pudo confirmar la aceptación. Revisa el estado antes de repetir." }
           finally { acceptingRideId = null; refresh++ }
       }
    }
    picker?.let { action ->
        AlertDialog(onDismissRequest = { picker = null }, containerColor = Color.White, titleContentColor = navy, textContentColor = navy,
            title = { Text(when(action) { "Aceptar" -> "Carreras para aceptar"; "Seleccionada" -> "Solicitud de viaje"; else -> action }, fontWeight = FontWeight.Bold) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (action != "Seleccionada") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RideNavButton("Asignadas", Modifier.weight(1f), active = !offersTab) { offersTab=false }
                    RideNavButton("En espera", Modifier.weight(1f), active = offersTab) { offersTab=true }
                }
                val list = if (action == "Seleccionada") newestPending.filter { it.id == selectedRequestId }
                    else if (offersTab) freeOffers else queuedAssignments
                if (occupied) Text("Termina tu carrera actual antes de aceptar otra.", fontWeight = FontWeight.SemiBold)
                val resumable = if (offersTab && action !in listOf("Rechazar","Seleccionada")) started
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
                    RideRequestCard(ride, driverOfferFix, newest = ride.id == newestPending.firstOrNull()?.id)
                    if (action == "Seleccionada") RequestMapPreview(ride)
                    if(atrasada(ride)){Text("PENDIENTE ANTERIOR · Revisa con Central; no es una oferta nueva.",color=Color(0xFF912C39),fontWeight=FontWeight.Bold);HorizontalDivider();return@forEach}
                    val choice = inlineEta?.takeIf { it.first == ride.id }?.second
                    val available = !occupied && !loading && acceptingRideId == null
                    if (action != "Rechazar" && !occupied) ArrivalTimeChoices(choice, available) { inlineEta = ride.id to it }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (action != "Rechazar") Button(enabled = available && choice != null,
                            onClick = { choice?.let { commitAccept(ride, it) } },
                            colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text("Aceptar carrera") }
                        if (action != "Aceptar") TextButton(onClick = { rejectRide(ride) }) { Text(if(ride.broadcast) "Omitir" else "Rechazar") }
                    }
                    HorizontalDivider()
                }
            }
        }, confirmButton = { TextButton(onClick = { picker = null }) { Text("Cerrar") } })
    }
    val offerSnapshot = offer
    val offeredRide = offerSnapshot?.let { active -> pendingRides.firstOrNull { it.id == active.first } }
    LaunchedEffect(offerSnapshot, offeredRide?.id) {
        // A previous dialog's cleanup must not clear the next offer queued by another effect.
        if (offerSnapshot != null && offeredRide == null && offer == offerSnapshot) offer = null
    }
    offeredRide?.let { ride ->
        val active = offer?.takeIf { it.first == ride.id }
        val valid = pendingRides.any { it.id == ride.id } && error == null && !loading && acceptingRideId == null && !occupied
        AlertDialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false, dismissOnClickOutside = false),
            containerColor = Color.White,
            titleContentColor = navy,
            textContentColor = navy,
            title = { Text("Nueva carrera", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (active != null) {
                        Surface(color = Color(0xFFFFEDB1), contentColor = navy, shape = MaterialTheme.shapes.small) {
                            Text("Responde en ${secondsLeft.coerceIn(0, OFFER_WINDOW_SECONDS)} s",
                                Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontWeight = FontWeight.Bold)
                        }
                    }
                    RideRequestCard(ride, driverOfferFix, newest = true)
                    RequestMapPreview(ride)
                    ArrivalTimeChoices(eta, valid) { eta = it }
                    if (!valid) Text("Verifica la disponibilidad de la carrera.", color = Color(0xFF9C2525))
                }
            },
            dismissButton = { TextButton(enabled = active != null && valid, onClick = {
                if (active != null && SystemClock.elapsedRealtime() < active.second) rejectRide(ride)
            }, colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF912C39))) {
                Text(if (ride.broadcast) "Omitir" else "Rechazar")
            } },
            confirmButton = {
                Button(enabled = valid && eta != null,
                    colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White), onClick = {
                    if (active != null && SystemClock.elapsedRealtime() < active.second) {
                        eta?.let { commitAccept(ride, it) }
                    }
                }) { Text(if (ride.driverFare.startsWith(') "Aceptar por " + ride.driverFare else "Aceptar carrera") }
            }
        )
    }
    var routeTarget by remember(authenticatedDriverId) { mutableStateOf<TripRouteTarget?>(null) }
    detailsForId?.let { id ->
        val confirmedRide = rides.firstOrNull { it.id == id && !it.broadcast && it.status in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED) }
        val target = routeTarget
        if (target != null && confirmedRide != null) {
            EmbeddedTripRouteDialog(target, driverOfferFix, vehicles, foreground,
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

    var checkoutRide by remember { mutableStateOf<AssignedRide?>(null) }
    var progressRide by remember { mutableStateOf<AssignedRide?>(null) }
    var cancellationForId by remember { mutableStateOf<String?>(null) }
    var cancellationError by remember(cancellationForId) { mutableStateOf<String?>(null) }
    cancellationForId?.let { id ->
        val ride = rides.firstOrNull {
            it.id == id && !it.broadcast && it.checkout == null && it.status == RideStatus.ACCEPTED
        }
        if (ride != null) {
            ActiveCancellationDialog(ride.number, acceptingRideId != null, cancellationError,
                onDismiss = { cancellationForId = null }) { reason ->
                if (acceptingRideId == null) {
                    acceptingRideId = id
                    cancellationError = null
                    acceptanceError = null
                    scope.launch {
                        try {
                            if (releaseActive(id, reason)) {
                                TripMeter.cancel(id)
                                offeredIds.add(id)
                                if (offer?.first == id) offer = null
                                context.getSystemService(android.app.NotificationManager::class.java).cancel(id.hashCode())
                                rides = rides.filterNot { it.id == id }
                                if (focusedRideId == id) focusedRideId = null
                                if (detailsForId == id) detailsForId = null
                                if (localWaitStarted?.first == id) localWaitStarted = null
                                cancellationForId = null
                                releasedAssignmentNotice = true
                            } else {
                                cancellationError = "La asignación no se liberó. Puede que el estado de la carrera haya cambiado."
                            }
                        } catch (e: CancellationException) { throw e }
                          catch (e: io.github.jan.supabase.postgrest.exception.PostgrestRestException) {
                            cancellationError = if (e.code == "PGRST202")
                                "La liberación todavía no está habilitada en Despacho. Tu asignación sigue activa."
                            else "No se pudo confirmar la liberación. Tu asignación no se quitó de esta pantalla."
                          } catch (_: Exception) {
                            cancellationError = "No se pudo confirmar la liberación. Revisa la conexión antes de intentarlo de nuevo."
                          } finally { acceptingRideId = null; refresh++ }
                    }
                }
            }
        } else SideEffect {
            cancellationForId = null
            acceptanceError = "Esta asignación ya no está disponible para liberarla antes del abordaje."
        }
    }
    progressRide?.let { ride ->
        val boarding = ride.status == RideStatus.ACCEPTED
        val legacyClose = !boarding && checkoutSupported == false && ride.checkout == null
        val action = if (boarding) "abordar" else "terminar"
        val expected = if (boarding) "en_curso" else "finalizada"
        val next = if (boarding) RideStatus.BOARDED else RideStatus.COMPLETED
        val finishBlue = Color(0xFF112A49)
        val finishSlate = Color(0xFF445B73)
        val finishShape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
        AlertDialog(onDismissRequest = { progressRide = null },
            shape = if (boarding) AlertDialogDefaults.shape else finishShape,
            containerColor = if (boarding) AlertDialogDefaults.containerColor else Color.White,
            title = {
                if (boarding) Text("Confirmar abordaje")
                else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = Color(0xFFFFE7A3), contentColor = finishBlue,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)) {
                        Text("FIN DEL VIAJE", Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    Text("Confirmar fin de la carrera", color = finishBlue,
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (boarding) {
                    Text(ride.number, fontWeight = FontWeight.SemiBold)
                    Text("Confirma solo si el pasajero ya está en el vehículo.")
                } else {
                    val currentRide = rides.firstOrNull { it.id == ride.id } ?: ride
                    val data = additions(ride.id)
                    val time = now.toEpochMilli()
                    val wait = data.elapsed(time)
                    fun clock(ms: Long): String {
                        val sec = ms.coerceAtLeast(0L) / 1000
                        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", sec/3600, sec/60%60, sec%60)
                    }
                    Surface(color = Color(0xFFE5F6EF), contentColor = Color(0xFF11553E),
                        shape = finishShape, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(currentRide.number, fontWeight = FontWeight.Bold)
                            Text("Tu tarifa asignada", style = MaterialTheme.typography.labelLarge)
                            Text(currentRide.driverFare, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            if (wait > 0 || data.pickupWait > 0 || data.stops.isNotEmpty())
                                Text("Confirma con Central si incluye los adicionales.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("Pasajero · "+currentRide.passenger, color = finishBlue, fontWeight = FontWeight.SemiBold)
                    Text("Servicio · "+ecuadorRideDate(currentRide.requestedTime), color = finishSlate)
                    currentRide.assignedUnit?.takeIf { it.isNotBlank() }?.let { Text("Unidad · "+it, color = finishSlate) }
                    Surface(color = Color(0xFFEDF3F9), shape = finishShape, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("ORIGEN", color = finishSlate, style = MaterialTheme.typography.labelMedium)
                            Text(currentRide.origin.ifBlank { "Sin dirección" }, color = finishBlue)
                            currentRide.originReference?.takeIf { it.isNotBlank() }?.let { Text(it, color = finishSlate) }
                            data.stops.forEachIndexed { index, address ->
                                Text("PARADA ADICIONAL "+(index+1), color = Color(0xFF795000), style = MaterialTheme.typography.labelMedium)
                                Text(address, color = finishBlue)
                            }
                            Text("DESTINO ASIGNADO", color = finishSlate, style = MaterialTheme.typography.labelMedium)
                            Text(currentRide.destination.ifBlank { "Sin dirección" }, color = finishBlue)
                            currentRide.destinationReference?.takeIf { it.isNotBlank() }?.let { Text(it, color = finishSlate) }
                        }
                    }
                    if (data.boardedAt > 0) Text("Tiempo a bordo · "+clock(time-data.boardedAt), color = finishBlue)
                    if (data.pickupWait > 0 || wait > 0 || data.startedAt != 0L) {
                        Surface(color = Color(0xFFFFF3D4), shape = finishShape, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Espera registrada · "+clock(data.pickupWait + wait), color = finishBlue, fontWeight = FontWeight.Bold)
                                if (data.pickupWait > 0) Text("En origen · "+clock(data.pickupWait), color = finishSlate)
                                if (wait > 0 || data.startedAt != 0L) Text(
                                    (if (data.startedAt != 0L) "En viaje (activa) · " else "En viaje · ")+clock(wait), color = finishSlate)
                            }
                        }
                    }
                    Text("Confirma que llegaste al destino.", style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold, color = finishBlue)
                    if (legacyClose) Text("Si hay un cobro, confirma el total con Central. Aquí no se registra el pago.", color = finishSlate)
                }
            } },
            dismissButton = { TextButton(onClick = { progressRide = null }) { Text("Cancelar") } },
            confirmButton = { Button(enabled = canProgressRide(ride),
                colors = if (boarding) ButtonDefaults.buttonColors()
                         else ButtonDefaults.buttonColors(containerColor = finishBlue, contentColor = Color.White),
                onClick = {
                progressRide = null
                if (acceptingRideId != null) return@Button
                acceptingRideId = ride.id
                acceptanceMessage = null
                acceptanceError = null
                scope.launch {
                    try {
                        if (!boarding && !legacyClose) {
                            val summary = kotlinx.coroutines.withTimeout(12_000L) { arriveAssignment(ride.id) }
                            finishMeasurement(ride.id)
                            val extras = additions(ride.id)
                            if (extras.startedAt != 0L) saveAdditions(ride.id, extras.resume(System.currentTimeMillis()))
                            val arrived = ride.copy(checkout = summary)
                            rides = rides.map { if (it.id == ride.id) arrived else it }
                            checkoutRide = arrived
                            acceptanceMessage = ride.number + ": Llegada registrada"
                            return@launch
                        }
                        when (kotlinx.coroutines.withTimeout(12_000L) { advanceAssignment(ride.id, action) }) {
                            expected -> {
                                if (boarding) {
                                    TripMeter.begin(ride.id)
                                    val at = System.currentTimeMillis()
                                    val since = ride.waitStartedAt?.let {
                                        runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull()
                                    } ?: localWaitStarted?.takeIf { it.first == ride.id }?.second
                                    val pickup = since?.let { (at - it.toEpochMilli()).coerceIn(0L, 86400000L) } ?: 0L
                                    saveAdditions(ride.id, additions(ride.id).copy(boardedAt = at, pickupWait = pickup))
                                } else {
                                    finishMeasurement(ride.id)
                                    tripExtras.clear(ride.id)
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
            }) { Text(if (!boarding && !legacyClose) "Cobrar" else "Confirmar") } })
    }
    extraStopRide?.let { id ->
        val stops = additions(id)
        var mode by remember(id) { mutableStateOf("manual") }
        var point by remember(id) { mutableStateOf<com.movitour.driver.data.RoutePoint?>(null) }
        var menu by remember(id) { mutableStateOf(false) }
        val fix = driverOfferFix?.takeIf { it.hasAccuracy() && it.accuracy in 0.01f..75f &&
            android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos in 0L..30_000_000_000L }
        val coordinates = point?.let { String.format(java.util.Locale.ROOT,"%.6f, %.6f",it.latitude,it.longitude) }
        val address = if (mode == "gps" && coordinates != null)
            listOf(extraStopText.trim(), "GPS: $coordinates").filter { it.isNotBlank() }.joinToString(" · ") else extraStopText.trim()
        val proposed = stops.copy(stops = stops.stops + address)
        val fits = proposed.stopNote().length <= 380 && proposed.stops.size <= 8 && address.length <= 120
        val writable = rides.any { it.id == id && it.status == RideStatus.BOARDED && it.checkout == null }
        AlertDialog(onDismissRequest = { extraStopRide = null }, title = { Text("Direcciones adicionales") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stops.stops.forEachIndexed { index, stop -> Text("${index + 1}. $stop") }
                Box {
                    OutlinedButton(onClick = { menu=true }, modifier = Modifier.fillMaxWidth()) { Text(if(mode=="gps") "MARCAR EN GOOGLE MAPS / GPS ▾" else "ESCRIBIR DIRECCIÓN ▾") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu=false }) {
                        DropdownMenuItem(text = { Text("Escribir dirección manualmente") }, onClick = { mode="manual";menu=false;point=null })
                        DropdownMenuItem(text = { Text("Marcar en Google Maps / GPS") }, onClick = { mode="gps";menu=false })
                    }
                }
                OutlinedTextField(extraStopText, { extraStopText = it.take(if(mode=="gps") 85 else 120) }, modifier = Modifier.fillMaxWidth().checkoutFieldId("extra_stop"),
                    label = { Text(if(mode=="gps") "Referencia o nombre (opcional)" else "Nueva dirección o parada") }, minLines=1,maxLines=2)
                if (mode=="gps") {
                    Text("Toca un punto o un lugar en el mapa para elegir la parada.")
                    DriverGoogleMap(driverOfferFix, vehicles, 215.dp, foreground, fix!=null,
                        routePoint=point, embeddedRoute=true, onPickPoint={ picked,name ->
                            point=picked
                            if (!name.isNullOrBlank()) extraStopText=name.take(85)
                        })
                    OutlinedButton(enabled=fix!=null,onClick={fix?.let{point=com.movitour.driver.data.RoutePoint(it.latitude,it.longitude)}},modifier=Modifier.fillMaxWidth()) { Text("Usar mi GPS actual") }
                    coordinates?.let { Text("Punto elegido: $it", color=Color(0xFF176747), fontWeight=FontWeight.SemiBold) }
                }
                Text("Se guarda en esta carrera y se envía a Central al cerrarla.")
                if (!fits) Text("Llegaste al límite de direcciones o de caracteres.", color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = { Button(enabled = address.isNotEmpty() && (mode!="gps" || point!=null) && fits && writable, onClick = {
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
            val noteLimit = if (stopNote.isEmpty()) 500 else 499 - stopNote.length
            var waitText by remember(ride.id) { mutableStateOf(totalMinutes?.toString().orEmpty()) }
            var note by rememberSaveable(ride.id) { mutableStateOf("") }
            val commentFocus = remember(ride.id) { FocusRequester() }
            var dictationNotice by remember(ride.id) { mutableStateOf<String?>(null) }
            val dictation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                    if (spoken.isNullOrBlank()) dictationNotice = "No se reconoció el dictado. Puedes intentar de nuevo."
                    else {
                        val combined = combineTripNote(note, spoken)
                        if (combined.length > noteLimit) {
                            dictationNotice = "El dictado supera el espacio disponible. Intenta con un comentario más corto."
                        } else {
                            note = combined
                            dictationNotice = null
                        }
                    }
                }
            }
            var closeError by remember(ride.id) { mutableStateOf<String?>(null) }
            val waitEdited = waitText.isNotEmpty() && waitText != checkout.waitMinutes?.toString()
            val waitValue = waitText.toIntOrNull()
            val waitValid = waitText.isEmpty() || (waitValue != null && waitValue in 0..1440)
            val closing = acceptingRideId == ride.id
            val amountReady = !checkout.direct || (checkout.amount?.let { it.isFinite() && it > 0 && it <= 100_000 } == true)
            val registered = checkout.paymentMethod?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty()
            val canSwitch = checkout.direct && checkout.mobile100
            var method by remember(ride.id, registered) { mutableStateOf(if (canSwitch && registered != "transferencia") "efectivo" else registered) }
            val needsCashConfirmation = checkout.direct && amountReady
            AlertDialog(onDismissRequest = { if (!closing) checkoutRide = null }, containerColor = Color.White,
                titleContentColor = navy, textContentColor = navy,
                title = { Text(if (needsCashConfirmation) "Cobrar y terminar" else "Cerrar carrera", fontWeight = FontWeight.Bold) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(ride.number, fontWeight = FontWeight.SemiBold)
                        val methodLabel = if (!checkout.direct) "VOUCHER CORPORATIVO" else when (method) {
                            "efectivo" -> "EFECTIVO"
                            "transferencia" -> "TRANSFERENCIA"
                            "credito", "crédito", "corporativo", "voucher", "credito_corporativo", "crédito corporativo", "mensual_factura" -> "VOUCHER CORPORATIVO"
                            "" -> "FORMA DE PAGO SIN REGISTRAR"
                            else -> method.uppercase(java.util.Locale.ROOT)
                        }
                        if (checkout.direct) {
                            val amountInk = if (amountReady) Color(0xFF14553C) else Color(0xFF915300)
                            Surface(modifier = Modifier.fillMaxWidth().heightIn(min = 146.dp),
                                shape = MaterialTheme.shapes.large, shadowElevation = 3.dp,
                                border = androidx.compose.foundation.BorderStroke(2.dp, amountInk),
                                color = if (amountReady) Color(0xFFE8F4ED) else Color(0xFFFFF2CB), contentColor = amountInk) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                                    Text("TARIFA A COBRAR", fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                    Text(if (amountReady) java.text.NumberFormat.getCurrencyInstance(java.util.Locale.US).format(checkout.amount!!) else "IMPORTE SIN CONFIRMAR",
                                        fontSize = if (amountReady) 48.sp else 24.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                                }
                            }
                            if (needsCashConfirmation) Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = received, onCheckedChange = { received = it })
                                Text("Confirmo que recibí el pago")
                            } else if (!amountReady) Text("Central no registró un precio al pasajero. Solicita el importe antes de cerrar.")
                        } else {
                            Text("No cobres al pasajero.", fontWeight = FontWeight.Bold)
                            if (registered in listOf("efectivo","transferencia")) Text("La forma registrada en Central difiere del crédito. Solicita revisión antes de cerrar.", color = Color(0xFF8C4500))
                        }
                        Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                            color = Color(0xFFEAF3FC), contentColor = navy,
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF6B98BB))) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("FORMA DE PAGO", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                if (canSwitch) {
                                    listOf("efectivo", "transferencia").forEach { option ->
                                        Row(Modifier.fillMaxWidth().selectable(selected = method == option, enabled = !closing,
                                            role = Role.RadioButton, onClick = { if (method != option) { method = option; received = false } }),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(selected = method == option, onClick = null)
                                            Text(option.replaceFirstChar { it.uppercase() }, Modifier.padding(12.dp), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                } else Text(methodLabel, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider(color = Color(0xFFB7CDDF))
                                Spacer(Modifier.height(8.dp))
                                // Only the assigned driver's fare, never the confidential passenger/company fare.
                                val driverAmount = ride.driverFare.trim().ifBlank { "Por confirmar" }
                                Text("TU TARIFA", fontWeight = FontWeight.Bold, fontSize = 15.sp, textAlign = TextAlign.Center, color = Color(0xFF14553C))
                                Text(driverAmount, modifier = Modifier.fillMaxWidth(),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = if (driverAmount.contains('$')) 42.sp else 22.sp,
                                    color = Color(0xFF14553C), textAlign = TextAlign.Center)
                            }
                        }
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
                            modifier = Modifier.fillMaxWidth().checkoutFieldId("checkout_wait"), enabled = !closing, singleLine = true, isError = !waitValid,
                            label = { Text("Tiempo de espera (minutos)") },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { commentFocus.requestFocus() }),
                            supportingText = { if (!waitValid) Text("Ingresa entre 0 y 1440 minutos.") })
                        OutlinedTextField(note, { if (it.length <= noteLimit) note = it }, modifier = Modifier.fillMaxWidth().focusRequester(commentFocus).checkoutFieldId("checkout_comment"),
                            enabled = !closing, minLines = 2, maxLines = 4, label = { Text("Comentario o novedades") },
                            supportingText = { Text("${note.length}/$noteLimit") },
                            trailingIcon = {
                                IconButton(enabled = !closing && note.length < noteLimit, onClick = {
                                    dictationNotice = null
                                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-EC")
                                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Dicta las novedades de la carrera")
                                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                                    }
                                    try { dictation.launch(intent) }
                                    catch (_: android.content.ActivityNotFoundException) {
                                        dictationNotice = "Este teléfono no tiene dictado disponible. Puedes escribir el comentario."
                                    } catch (_: SecurityException) {
                                        dictationNotice = "No se pudo iniciar el dictado. Revisa la configuración de voz del teléfono."
                                    }
                                }) { Icon(Icons.Outlined.Mic, contentDescription = "Dictar comentario") }
                            })
                        if (extras.stops.isNotEmpty()) {
                            Text("PARADAS ADICIONALES (${extras.stops.size})", fontWeight = FontWeight.Bold, color = navy)
                            extras.stops.forEachIndexed { index, stop ->
                                Surface(modifier = Modifier.fillMaxWidth(), color = Color(0xFFFFF2CB),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD6AE53)),
                                    shape = MaterialTheme.shapes.medium) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("PARADA ${index + 1}", color = Color(0xFF815100), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(stop, color = navy, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Text("El total a cobrar es el importe confirmado por Central.", color = Color(0xFF52677E), style = MaterialTheme.typography.bodySmall)
                        }
                        dictationNotice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        closeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                },
                dismissButton = { TextButton(onClick = { checkoutRide = null }, enabled = !closing) { Text("Volver") } },
                confirmButton = {
                    Button(enabled = waitValid && amountReady && (!needsCashConfirmation || received) && acceptingRideId == null, onClick = {
                        if (acceptingRideId != null) return@Button
                        acceptingRideId = ride.id
                        acceptanceError = null
                        scope.launch {
                            try {
                                val collectDirect = needsCashConfirmation
                                closeError = null
                                val amount = checkout.amount.takeIf { collectDirect }
                                val stars = rating.takeIf { it > 0 }
                                val detail = listOf(stopNote, note.trim()).filter { it.isNotBlank() }.joinToString("\n").ifEmpty { null }
                                if (canSwitch)
                                    repository.closeMobile100(ride.id, received, amount, stars, waitValue.takeIf { waitEdited }, detail, registered, method)
                                else if (waitEdited || detail != null)
                                    closeWithDetails(ride.id, collectDirect && received, amount, stars, waitValue.takeIf { waitEdited }, detail)
                                else closeAssignment(ride.id, collectDirect && received, amount, stars)
                                tripExtras.clear(ride.id)
                                extrasRevision++
                                checkoutRide = null
                                rides = rides.map { if (it.id == ride.id) it.copy(status = RideStatus.COMPLETED, checkout = null) else it }
                                acceptanceMessage = ride.number + ": Terminada"
                                historyRefresh++
                            } catch (e: CancellationException) { throw e }
                              catch (_: Exception) { closeError = "No se confirmó el cierre. Tus datos siguen aquí para revisar o reintentar." }
                            finally { acceptingRideId = null; refresh++ }
                        }
                    }) { Text(when {
                        needsCashConfirmation -> "Cobrar y terminar"
                        checkout.direct && !amountReady -> "Importe pendiente"
                        else -> "Cerrar carrera"
                    }) }
                })
        }
    }
    val fixedGpsPage = page == DriverDestination.Online
    var submittedPauseMinutes by remember { mutableStateOf<Int?>(null) }
    var previousPauseUntil by remember { mutableStateOf<java.time.Instant?>(null) }
    val pauseActionConfirmed = submittedPauseMinutes?.let { requested ->
        !timedPauseBusy && timedPauseError == null &&
            (if (requested == 0) !driverPaused else driverPaused && timedPauseUntil != null && timedPauseUntil != previousPauseUntil)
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
    if (showPausePicker && !pauseActionConfirmed && onTimedPause != null) {
        DriverPausePicker(driverPaused, timedPauseUntil, timedPauseBusy, timedPauseError,
            onDismiss = { showPausePicker = false }, onSubmit = { requested ->
                previousPauseUntil = timedPauseUntil
                submittedPauseMinutes = requested
                onTimedPause(requested)
            })
    }
    Column(modifier = if (fixedGpsPage) modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp).clipToBounds() else modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if(fixedGpsPage) 6.dp else 12.dp)) {
        val bodySpace=if(fixedGpsPage) Modifier.weight(1f).fillMaxWidth().clipToBounds() else Modifier.fillMaxWidth()
        BoxWithConstraints(bodySpace) {
        val activeControlsHeight = if (featuredRide != null && !showScheduled) 54.dp else 0.dp
        val navLabels = buildList { add("En Línea"); add("Programadas"); if(onTimedPause != null || onTogglePause != null) add(if(driverPaused) "En pausa" else "Pausa") }
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val navColumns = if(!fixedGpsPage || maxWidth == Dp.Infinity) navLabels.size else with(density) {
            compactNavColumns(maxWidth.roundToPx(), navLabels.map { measurer.measure(it, style=TextStyle(fontSize=12.sp,fontWeight=FontWeight.Bold), softWrap=false).size.width }, 5.dp.roundToPx(), 14.dp.roundToPx())
        }
        val navRows = (navLabels.size + navColumns - 1)/navColumns
        val navHeight = if(fixedGpsPage) 48.dp * navRows + 5.dp * (navRows-1) else 18.dp
        val showRequestList = fixedGpsPage && !showScheduled && !occupied && newestPending.isNotEmpty() && error == null
        val mapHeight = if(maxHeight == Dp.Infinity) 400.dp else if(showRequestList)
            minOf(198.dp, (maxHeight - navHeight - 12.dp).coerceAtLeast(56.dp) * 0.36f)
        else minOf(524.dp, maxHeight*0.80f, (maxHeight - activeControlsHeight - navHeight - 12.dp).coerceAtLeast(56.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if(fixedGpsPage) 6.dp else 12.dp)) {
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
            val pauseSelected = showPausePicker || (driverPaused && !showScheduled )
            val navActions = listOf<() -> Unit>(
                { showScheduled=false; if(driverPaused) { if(onTimedPause != null) onTimedPause(0) else onTogglePause?.invoke() } },
                { showScheduled=true },
                { if(onTimedPause != null) showPausePicker=true else onTogglePause?.invoke() }
            )
            val navSelected = listOf(!showScheduled && !pauseSelected,showScheduled && !pauseSelected,pauseSelected)
            Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(5.dp)) {
                navLabels.indices.toList().chunked(navColumns).forEach { indexes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(5.dp), verticalAlignment=Alignment.CenterVertically) {
                        indexes.forEach { i ->
                            RideNavButton(navLabels[i],modifier=Modifier.weight(if (navColumns==3 && i==1) 1.35f else 1f),active=navSelected[i],enabled=(i!=0&&i!=2)||!timedPauseBusy,maxLines=2,compact=true,onClick=navActions[i])
                        }


                    }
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
            val statusAccent = when {
                featuredRide.checkout != null -> Color(0xFF185B40)
                waiting -> Color(0xFF9A5600)
                boarding -> Color(0xFF1D527C)
                else -> Color(0xFF176747)
            }
            val statusBg = when {
                featuredRide.checkout != null -> Color(0xFFE1F3EA)
                waiting -> Color(0xFFFFE9C5)
                boarding -> Color(0xFFE0EFFA)
                else -> Color(0xFFDDF3E7)
            }
            Surface(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                color = statusBg, shape = MaterialTheme.shapes.medium, shadowElevation = 3.dp,
                border = androidx.compose.foundation.BorderStroke(2.dp, statusAccent)) {
                Text((phase + if (!boarding && clock.isNotEmpty()) " · Espera" + clock else clock).uppercase(java.util.Locale("es","EC")),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    textAlign = TextAlign.Center, color = statusAccent, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            }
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
                IntegratedDriverGps(vehicles, mapHeight, autoRequestLocation = !locationConsentManaged) { fix ->
                    driverOfferFix = fix
                    if (showDispatchGpsSharing && fix != null) {
                        com.movitour.driver.DispatchLocationService.offerForegroundFix(repository, fix)
                    }
                }
            }
        }
        }
        val panelScroll=rememberScrollState()
        LaunchedEffect(showScheduled) { panelScroll.scrollTo(0) }
        val ridesArea = if (fixedGpsPage) {
            Modifier.weight(1f).clipToBounds().verticalScroll(panelScroll)
        } else Modifier
        Column(Modifier.fillMaxWidth().then(ridesArea), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!historyOnly) {
        if (showRequestList) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Solicitudes de viaje", color = navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("${newestPending.size} disponibles", color = navy, style = MaterialTheme.typography.labelMedium)
            }
            newestPending.forEach { ride ->
                RideRequestCard(ride, driverOfferFix, newest = ride.id == newestPending.firstOrNull()?.id,
                    onOpen = {
                        if (acceptingRideId == null && !occupied && error == null) {
                            offeredIds.add(ride.id)
                            reviewedRideIds = reviewedRideIds + ride.id
                            selectedRequestId = ride.id
                            offersTab = ride.broadcast
                            picker = "Seleccionada"
                        }
                    })
            }
        }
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
                    if (!showScheduled) IntegratedRideNavigation(ride)
                    val status = when (ride.status) {
                        RideStatus.PENDING -> if (showScheduled) "Programada" else "Asignada"
                        RideStatus.ACCEPTED -> if (showScheduled) "Reservada" else "En camino"
                        RideStatus.BOARDED -> "Abordado"
                        RideStatus.COMPLETED -> "Terminada"
                        RideStatus.REJECTED -> "Cancelada"
                    }
                    Text("Estado: $status")
                    if (showScheduled && isScheduledRide(ride, now)) {
                        ScheduledRideCancelAction(ride.id, ride.number,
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
                        val choice = inlineEta?.takeIf { it.first == ride.id }?.second
                        val available = !occupied && !loading && acceptingRideId == null && error == null
                        if (!occupied) ArrivalTimeChoices(choice, available) { inlineEta = ride.id to it }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RideNavButton("Aceptar carrera", Modifier.weight(1f), active = available && choice != null,
                                enabled = available && choice != null) { choice?.let { commitAccept(ride, it) } }
                            RideNavButton("Rechazar", Modifier.weight(1f)) { rejectRide(ride) }
                        }
                    }
                }
            }
        }
        if ((!fixedGpsPage || showScheduled) && !loading && error == null && visibleRides.isEmpty()) Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(if (page == DriverDestination.Alerts) "Sin notificaciones pendientes" else if (showScheduled) "Sin carreras programadas" else "Sin servicios activos", style = MaterialTheme.typography.titleMedium); Text(if (showScheduled) "Los servicios futuros asignados aparecerán aquí." else "Cuando despacho te asigne un servicio, aparecerá aquí automáticamente mientras el panel esté abierto.") } }
        }
        if (!fixedGpsPage && page != DriverDestination.Alerts && !historyOnly) Button(onClick = { showHistory = !showHistory }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text(if (showHistory) "Ocultar mis carreras" else "Mis carreras · Historial") }
        if (showHistory) {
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
            if (historyLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            else if (historyError) Text("No se pudo consultar el historial.", color = MaterialTheme.colorScheme.error)
            else if (historicalRides.isEmpty()) Text(if (completedOnly) "No tienes carreras realizadas en este período." else "Sin carreras finalizadas o canceladas en el período.")
            if (!historyLoading && !historyError) historicalRides.forEach { ride ->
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
        if (!fixedGpsPage) Text("Sesión iniciada · Alfa " + com.movitour.driver.BuildConfig.VERSION_NAME, modifier = Modifier.fillMaxWidth(), color = navy, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
        }
        }
        if (fixedGpsPage && !showScheduled && featuredRide != null) {
        val ride = featuredRide
        val boarding = ride.status == RideStatus.ACCEPTED
        val waiting = boarding && ride.waitingForPassenger
        val actionEnabled = canProgressRide(ride)
        val extra = additions(ride.id)
        val showTripExtras = checkoutSupported == true && ride.status == RideStatus.BOARDED && ride.checkout == null
        val nextLabel = when {
            boarding -> "A bordo"
            ride.checkout?.let { it.direct && it.amount != null } == true -> "Cobrar y terminar"
            ride.checkout != null -> "Cerrar carrera"
            else -> "Terminar carrera"
        }
        val stage: @Composable (Modifier) -> Unit = { size ->
            if (boarding) {
                TripAction(if (waiting) "✓ En espera" else "En espera", size,
                    active = waiting, enabled = actionEnabled && !waiting) {
                  if (acceptingRideId == null) {
                      val id = ride.id
                      acceptingRideId = id
                      acceptanceError = null
                      scope.launch {
                          try {
                              if (waitAssignment(id)) {
                                  localWaitStarted = id to java.time.Instant.now()
                                  rides = rides.map { if (it.id == id) it.copy(waitingForPassenger = true) else it }
                              }
                              else acceptanceError = "No se confirmó En espera: verifica que esta carrera sigue asignada a tu unidad."
                          } catch (e: CancellationException) { throw e }
                            catch (e: io.github.jan.supabase.postgrest.exception.PostgrestRestException) {
                                acceptanceError = when (e.code) {
                                    "PGRST202" -> "Central aún no tiene habilitado el estado En espera."
                                    "PGRST301", "42501" -> "Central rechazó el acceso. Vuelve a verificar tu sesión."
                                    else -> "Central no confirmó En espera. No se ha iniciado el contador."
                                }
                            } catch (_: com.movitour.driver.data.DispatchConnectionException) {
                                acceptanceError = "Sin respuesta de la central tras dos intentos. Se conservó la carrera; vuelve a pulsar En espera al recuperar la señal."
                            } catch (_: Exception) { acceptanceError = "No se confirmó En espera. Se conservó la carrera." }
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
                if (ride.checkout != null) checkoutRide = ride else progressRide = ride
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
        val canRequestCancellation = ride.checkout == null && ride.status == RideStatus.ACCEPTED
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            color = Color(0xFFF1F5FA),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCCD9E7))
        ) {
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
    if (fixedGpsPage && !showScheduled && occupied && featuredRide == null) {
            Text("Tienes carreras aceptadas por cerrar. Ve a Disponibles → En espera para retomarlas.",color=navy,style=MaterialTheme.typography.labelMedium)
        }
        if (fixedGpsPage && !showScheduled && featuredRide == null) BoxWithConstraints(Modifier.fillMaxWidth()) {
            val ready = pendingRides.isNotEmpty() && acceptingRideId == null && error == null && !loading
            val rejectTarget = pendingRides.firstOrNull { it.id == lastPresentedId } ?: pendingRides.singleOrNull()
            val availableLabel = if (availableRideIds.isEmpty()) "Disponibles" else "Disponibles (" + availableRideIds.size + ")"
            val bottomLabels = listOf("Aceptar", "Rechazar", availableLabel)
            val bottomMeasurer = rememberTextMeasurer()
            val bottomDensity = LocalDensity.current
            val columns = if (maxWidth==Dp.Infinity) 3 else with(bottomDensity) {
                compactNavColumns(maxWidth.roundToPx(), bottomLabels.map {
                    bottomMeasurer.measure(it, style=TextStyle(fontSize=12.sp,fontWeight=FontWeight.Bold),softWrap=false).size.width
                }, 6.dp.roundToPx(), 16.dp.roundToPx())
            }
            val actions: List<@Composable (Modifier) -> Unit> = listOf(
                { size -> DriverBottomAction("Aceptar",size,tone=Color(0xFF166546),active=picker=="Aceptar",enabled=ready&&!occupied) {
                    offersTab=queuedAssignments.isEmpty();picker="Aceptar"
                } },
                { size -> DriverBottomAction("Rechazar",size,tone=Color(0xFF912C39),enabled=ready&&rejectTarget!=null) {
                    rejectTarget?.let(::rejectRide)
                } },
                { size -> DriverBottomAction(availableLabel,size,tone=if(highlight) Color(0xFF925200) else navy,
                    active=picker=="Disponibles"||picker==null,enabled=acceptingRideId==null) {
                    offersTab=freeOffers.any { it.id !in reviewedRideIds } && queuedAssignments.none { it.id in availableRideIds && it.id !in reviewedRideIds } || queuedAssignments.isEmpty()
                    picker="Disponibles"
                } }
            )
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
                actions.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        row.forEach { action -> action(Modifier.weight(1f)) }
                    }
                }
            }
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
private fun ActiveCancellationDialog(number: String, busy: Boolean, error: String?,
    onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var expanded by remember(number) { mutableStateOf(true) }
    var reason by remember(number) { mutableStateOf<String?>(null) }
    val navy = Color(0xFF112A49)
    val slate = Color(0xFF445B73)
    val wine = Color(0xFF902337)
    val round = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    val reasons = listOf("Pasajero no se presentó", "Problema con el vehículo",
        "Emergencia personal", "El pasajero pidió cancelar", "Carrera equivocada", "Otro motivo")
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
        containerColor = Color.White,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = Color(0xFFFFE7A3), contentColor = navy, shape = round) {
                    Text("CARRERA $number", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
                Text("Anular mi asignación", color = navy,
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(color = Color(0xFFF0F5FA), contentColor = slate, shape = round) {
                    Text("Quedas libre para tomar otra carrera. Esta carrera vuelve a Despacho: no se cancela ni se ofrece automáticamente.",
                        Modifier.fillMaxWidth().padding(12.dp))
                }
                Text("Motivo", color = navy, fontWeight = FontWeight.SemiBold)
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { expanded = !expanded }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                        shape = round) {
                        Text(reason ?: "Seleccionar motivo", Modifier.weight(1f))
                        Text(if (expanded) "▴" else "▾")
                    }
                }
                if (expanded) {
                    Column(Modifier.fillMaxWidth()) {
                        reasons.forEach { option ->
                            TextButton(onClick = { reason = option; expanded = false },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(option, color = navy, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                if (error != null) Text(error, color = wine, style = MaterialTheme.typography.bodyMedium)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Volver", color = navy) } },
        confirmButton = {
            Button(enabled = reason != null && !busy,
                colors = ButtonDefaults.buttonColors(containerColor = wine, contentColor = Color.White),
                onClick = { reason?.let(onConfirm) }) {
                Text(if (busy) "Liberando…" else "Liberar asignación", fontWeight = FontWeight.SemiBold)
            }
        })
}

@Composable
private fun ArrivalTimeChoices(selected: Int?, enabled: Boolean, onChoose: (Int) -> Unit) {
    val navy = Color(0xFF112A49)
    Text("Minutos para llegar al origen", fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(10, 15, 20).forEach { minutes ->
            FilterChip(selected = selected == minutes, onClick = { onChoose(minutes) }, enabled = enabled,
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
    ) { Text(label, maxLines = 2, fontSize=12.sp, textAlign=TextAlign.Center, fontWeight = FontWeight.Bold) }
}

@Composable
private fun RideNavButton(label: String, modifier: Modifier = Modifier, active: Boolean = false,
    enabled: Boolean = true, maxLines: Int = 1, compact:Boolean = false, onClick: () -> Unit) {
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
            val size = if(compact) 12f else (maxWidth.value * maxLines / (0.57f * label.length * scale)).coerceIn(10f, 13f)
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
internal fun IntegratedDriverGps(vehicles: List<Vehicle>, mapHeight: Dp, autoRequestLocation: Boolean = true, onFreshFix: (android.location.Location?) -> Unit = {}) {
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
internal fun IntegratedRideNavigation(ride: AssignedRide) {
    var target by remember(ride.id) { mutableStateOf<TripRouteTarget?>(null) }
    val pickup = TripRouteTarget("Recogida", ride.origin, ride.originGps)
    val dropoff = TripRouteTarget("Destino", ride.destination, null)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RideNavButton("Mapa origen", Modifier.weight(1f), enabled = ride.origin.isNotBlank()) { target = pickup }
        RideNavButton("Mapa destino", Modifier.weight(1f), enabled = ride.destination.isNotBlank()) { target = dropoff }
    }
    if (ride.status == RideStatus.ACCEPTED || ride.status == RideStatus.BOARDED) {
        val next = if (ride.status == RideStatus.ACCEPTED) pickup else dropoff
        Button(onClick = { target = next }, enabled = next.address.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(if (ride.status == RideStatus.ACCEPTED) "Navegar hacia recogida" else "Navegar hacia destino")
        }
    }
    target?.let { EmbeddedTripRouteDialog(it, null, emptyList(), true, onDismiss = { target = null }) }
}
)) "Aceptar por " + ride.driverFare else "Aceptar carrera") }
            }
        )
    }
    var routeTarget by remember(authenticatedDriverId) { mutableStateOf<TripRouteTarget?>(null) }
    detailsForId?.let { id ->
        val confirmedRide = rides.firstOrNull { it.id == id && !it.broadcast && it.status in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED) }
        val target = routeTarget
        if (target != null && confirmedRide != null) {
            EmbeddedTripRouteDialog(target, driverOfferFix, vehicles, foreground,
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

    var checkoutRide by remember { mutableStateOf<AssignedRide?>(null) }
    var progressRide by remember { mutableStateOf<AssignedRide?>(null) }
    var cancellationForId by remember { mutableStateOf<String?>(null) }
    var cancellationError by remember(cancellationForId) { mutableStateOf<String?>(null) }
    cancellationForId?.let { id ->
        val ride = rides.firstOrNull {
            it.id == id && !it.broadcast && it.checkout == null && it.status == RideStatus.ACCEPTED
        }
        if (ride != null) {
            ActiveCancellationDialog(ride.number, acceptingRideId != null, cancellationError,
                onDismiss = { cancellationForId = null }) { reason ->
                if (acceptingRideId == null) {
                    acceptingRideId = id
                    cancellationError = null
                    acceptanceError = null
                    scope.launch {
                        try {
                            if (releaseActive(id, reason)) {
                                TripMeter.cancel(id)
                                offeredIds.add(id)
                                if (offer?.first == id) offer = null
                                context.getSystemService(android.app.NotificationManager::class.java).cancel(id.hashCode())
                                rides = rides.filterNot { it.id == id }
                                if (focusedRideId == id) focusedRideId = null
                                if (detailsForId == id) detailsForId = null
                                if (localWaitStarted?.first == id) localWaitStarted = null
                                cancellationForId = null
                                releasedAssignmentNotice = true
                            } else {
                                cancellationError = "La asignación no se liberó. Puede que el estado de la carrera haya cambiado."
                            }
                        } catch (e: CancellationException) { throw e }
                          catch (e: io.github.jan.supabase.postgrest.exception.PostgrestRestException) {
                            cancellationError = if (e.code == "PGRST202")
                                "La liberación todavía no está habilitada en Despacho. Tu asignación sigue activa."
                            else "No se pudo confirmar la liberación. Tu asignación no se quitó de esta pantalla."
                          } catch (_: Exception) {
                            cancellationError = "No se pudo confirmar la liberación. Revisa la conexión antes de intentarlo de nuevo."
                          } finally { acceptingRideId = null; refresh++ }
                    }
                }
            }
        } else SideEffect {
            cancellationForId = null
            acceptanceError = "Esta asignación ya no está disponible para liberarla antes del abordaje."
        }
    }
    progressRide?.let { ride ->
        val boarding = ride.status == RideStatus.ACCEPTED
        val legacyClose = !boarding && checkoutSupported == false && ride.checkout == null
        val action = if (boarding) "abordar" else "terminar"
        val expected = if (boarding) "en_curso" else "finalizada"
        val next = if (boarding) RideStatus.BOARDED else RideStatus.COMPLETED
        val finishBlue = Color(0xFF112A49)
        val finishSlate = Color(0xFF445B73)
        val finishShape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp)
        AlertDialog(onDismissRequest = { progressRide = null },
            shape = if (boarding) AlertDialogDefaults.shape else finishShape,
            containerColor = if (boarding) AlertDialogDefaults.containerColor else Color.White,
            title = {
                if (boarding) Text("Confirmar abordaje")
                else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(color = Color(0xFFFFE7A3), contentColor = finishBlue,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)) {
                        Text("FIN DEL VIAJE", Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                    Text("Confirmar fin de la carrera", color = finishBlue,
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (boarding) {
                    Text(ride.number, fontWeight = FontWeight.SemiBold)
                    Text("Confirma solo si el pasajero ya está en el vehículo.")
                } else {
                    val currentRide = rides.firstOrNull { it.id == ride.id } ?: ride
                    val data = additions(ride.id)
                    val time = now.toEpochMilli()
                    val wait = data.elapsed(time)
                    fun clock(ms: Long): String {
                        val sec = ms.coerceAtLeast(0L) / 1000
                        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", sec/3600, sec/60%60, sec%60)
                    }
                    Surface(color = Color(0xFFE5F6EF), contentColor = Color(0xFF11553E),
                        shape = finishShape, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(currentRide.number, fontWeight = FontWeight.Bold)
                            Text("Tu tarifa asignada", style = MaterialTheme.typography.labelLarge)
                            Text(currentRide.driverFare, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            if (wait > 0 || data.pickupWait > 0 || data.stops.isNotEmpty())
                                Text("Confirma con Central si incluye los adicionales.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("Pasajero · "+currentRide.passenger, color = finishBlue, fontWeight = FontWeight.SemiBold)
                    Text("Servicio · "+ecuadorRideDate(currentRide.requestedTime), color = finishSlate)
                    currentRide.assignedUnit?.takeIf { it.isNotBlank() }?.let { Text("Unidad · "+it, color = finishSlate) }
                    Surface(color = Color(0xFFEDF3F9), shape = finishShape, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("ORIGEN", color = finishSlate, style = MaterialTheme.typography.labelMedium)
                            Text(currentRide.origin.ifBlank { "Sin dirección" }, color = finishBlue)
                            currentRide.originReference?.takeIf { it.isNotBlank() }?.let { Text(it, color = finishSlate) }
                            data.stops.forEachIndexed { index, address ->
                                Text("PARADA ADICIONAL "+(index+1), color = Color(0xFF795000), style = MaterialTheme.typography.labelMedium)
                                Text(address, color = finishBlue)
                            }
                            Text("DESTINO ASIGNADO", color = finishSlate, style = MaterialTheme.typography.labelMedium)
                            Text(currentRide.destination.ifBlank { "Sin dirección" }, color = finishBlue)
                            currentRide.destinationReference?.takeIf { it.isNotBlank() }?.let { Text(it, color = finishSlate) }
                        }
                    }
                    if (data.boardedAt > 0) Text("Tiempo a bordo · "+clock(time-data.boardedAt), color = finishBlue)
                    if (data.pickupWait > 0 || wait > 0 || data.startedAt != 0L) {
                        Surface(color = Color(0xFFFFF3D4), shape = finishShape, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Espera registrada · "+clock(data.pickupWait + wait), color = finishBlue, fontWeight = FontWeight.Bold)
                                if (data.pickupWait > 0) Text("En origen · "+clock(data.pickupWait), color = finishSlate)
                                if (wait > 0 || data.startedAt != 0L) Text(
                                    (if (data.startedAt != 0L) "En viaje (activa) · " else "En viaje · ")+clock(wait), color = finishSlate)
                            }
                        }
                    }
                    Text("Confirma que llegaste al destino.", style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold, color = finishBlue)
                    if (legacyClose) Text("Si hay un cobro, confirma el total con Central. Aquí no se registra el pago.", color = finishSlate)
                }
            } },
            dismissButton = { TextButton(onClick = { progressRide = null }) { Text("Cancelar") } },
            confirmButton = { Button(enabled = canProgressRide(ride),
                colors = if (boarding) ButtonDefaults.buttonColors()
                         else ButtonDefaults.buttonColors(containerColor = finishBlue, contentColor = Color.White),
                onClick = {
                progressRide = null
                if (acceptingRideId != null) return@Button
                acceptingRideId = ride.id
                acceptanceMessage = null
                acceptanceError = null
                scope.launch {
                    try {
                        if (!boarding && !legacyClose) {
                            val summary = kotlinx.coroutines.withTimeout(12_000L) { arriveAssignment(ride.id) }
                            finishMeasurement(ride.id)
                            val extras = additions(ride.id)
                            if (extras.startedAt != 0L) saveAdditions(ride.id, extras.resume(System.currentTimeMillis()))
                            val arrived = ride.copy(checkout = summary)
                            rides = rides.map { if (it.id == ride.id) arrived else it }
                            checkoutRide = arrived
                            acceptanceMessage = ride.number + ": Llegada registrada"
                            return@launch
                        }
                        when (kotlinx.coroutines.withTimeout(12_000L) { advanceAssignment(ride.id, action) }) {
                            expected -> {
                                if (boarding) {
                                    TripMeter.begin(ride.id)
                                    val at = System.currentTimeMillis()
                                    val since = ride.waitStartedAt?.let {
                                        runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull()
                                    } ?: localWaitStarted?.takeIf { it.first == ride.id }?.second
                                    val pickup = since?.let { (at - it.toEpochMilli()).coerceIn(0L, 86400000L) } ?: 0L
                                    saveAdditions(ride.id, additions(ride.id).copy(boardedAt = at, pickupWait = pickup))
                                } else {
                                    finishMeasurement(ride.id)
                                    tripExtras.clear(ride.id)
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
            }) { Text(if (!boarding && !legacyClose) "Cobrar" else "Confirmar") } })
    }
    extraStopRide?.let { id ->
        val stops = additions(id)
        var mode by remember(id) { mutableStateOf("manual") }
        var point by remember(id) { mutableStateOf<com.movitour.driver.data.RoutePoint?>(null) }
        var menu by remember(id) { mutableStateOf(false) }
        val fix = driverOfferFix?.takeIf { it.hasAccuracy() && it.accuracy in 0.01f..75f &&
            android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos in 0L..30_000_000_000L }
        val coordinates = point?.let { String.format(java.util.Locale.ROOT,"%.6f, %.6f",it.latitude,it.longitude) }
        val address = if (mode == "gps" && coordinates != null)
            listOf(extraStopText.trim(), "GPS: $coordinates").filter { it.isNotBlank() }.joinToString(" · ") else extraStopText.trim()
        val proposed = stops.copy(stops = stops.stops + address)
        val fits = proposed.stopNote().length <= 380 && proposed.stops.size <= 8 && address.length <= 120
        val writable = rides.any { it.id == id && it.status == RideStatus.BOARDED && it.checkout == null }
        AlertDialog(onDismissRequest = { extraStopRide = null }, title = { Text("Direcciones adicionales") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stops.stops.forEachIndexed { index, stop -> Text("${index + 1}. $stop") }
                Box {
                    OutlinedButton(onClick = { menu=true }, modifier = Modifier.fillMaxWidth()) { Text(if(mode=="gps") "MARCAR EN GOOGLE MAPS / GPS ▾" else "ESCRIBIR DIRECCIÓN ▾") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu=false }) {
                        DropdownMenuItem(text = { Text("Escribir dirección manualmente") }, onClick = { mode="manual";menu=false;point=null })
                        DropdownMenuItem(text = { Text("Marcar en Google Maps / GPS") }, onClick = { mode="gps";menu=false })
                    }
                }
                OutlinedTextField(extraStopText, { extraStopText = it.take(if(mode=="gps") 85 else 120) }, modifier = Modifier.fillMaxWidth().checkoutFieldId("extra_stop"),
                    label = { Text(if(mode=="gps") "Referencia o nombre (opcional)" else "Nueva dirección o parada") }, minLines=1,maxLines=2)
                if (mode=="gps") {
                    Text("Toca un punto o un lugar en el mapa para elegir la parada.")
                    DriverGoogleMap(driverOfferFix, vehicles, 215.dp, foreground, fix!=null,
                        routePoint=point, embeddedRoute=true, onPickPoint={ picked,name ->
                            point=picked
                            if (!name.isNullOrBlank()) extraStopText=name.take(85)
                        })
                    OutlinedButton(enabled=fix!=null,onClick={fix?.let{point=com.movitour.driver.data.RoutePoint(it.latitude,it.longitude)}},modifier=Modifier.fillMaxWidth()) { Text("Usar mi GPS actual") }
                    coordinates?.let { Text("Punto elegido: $it", color=Color(0xFF176747), fontWeight=FontWeight.SemiBold) }
                }
                Text("Se guarda en esta carrera y se envía a Central al cerrarla.")
                if (!fits) Text("Llegaste al límite de direcciones o de caracteres.", color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = { Button(enabled = address.isNotEmpty() && (mode!="gps" || point!=null) && fits && writable, onClick = {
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
            val noteLimit = if (stopNote.isEmpty()) 500 else 499 - stopNote.length
            var waitText by remember(ride.id) { mutableStateOf(totalMinutes?.toString().orEmpty()) }
            var note by rememberSaveable(ride.id) { mutableStateOf("") }
            val commentFocus = remember(ride.id) { FocusRequester() }
            var dictationNotice by remember(ride.id) { mutableStateOf<String?>(null) }
            val dictation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                    if (spoken.isNullOrBlank()) dictationNotice = "No se reconoció el dictado. Puedes intentar de nuevo."
                    else {
                        val combined = combineTripNote(note, spoken)
                        if (combined.length > noteLimit) {
                            dictationNotice = "El dictado supera el espacio disponible. Intenta con un comentario más corto."
                        } else {
                            note = combined
                            dictationNotice = null
                        }
                    }
                }
            }
            var closeError by remember(ride.id) { mutableStateOf<String?>(null) }
            val waitEdited = waitText.isNotEmpty() && waitText != checkout.waitMinutes?.toString()
            val waitValue = waitText.toIntOrNull()
            val waitValid = waitText.isEmpty() || (waitValue != null && waitValue in 0..1440)
            val closing = acceptingRideId == ride.id
            val amountReady = !checkout.direct || (checkout.amount?.let { it.isFinite() && it > 0 && it <= 100_000 } == true)
            val registered = checkout.paymentMethod?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty()
            val canSwitch = checkout.direct && checkout.mobile100
            var method by remember(ride.id, registered) { mutableStateOf(if (canSwitch && registered != "transferencia") "efectivo" else registered) }
            val needsCashConfirmation = checkout.direct && amountReady
            AlertDialog(onDismissRequest = { if (!closing) checkoutRide = null }, containerColor = Color.White,
                titleContentColor = navy, textContentColor = navy,
                title = { Text(if (needsCashConfirmation) "Cobrar y terminar" else "Cerrar carrera", fontWeight = FontWeight.Bold) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(ride.number, fontWeight = FontWeight.SemiBold)
                        val methodLabel = if (!checkout.direct) "VOUCHER CORPORATIVO" else when (method) {
                            "efectivo" -> "EFECTIVO"
                            "transferencia" -> "TRANSFERENCIA"
                            "credito", "crédito", "corporativo", "voucher", "credito_corporativo", "crédito corporativo", "mensual_factura" -> "VOUCHER CORPORATIVO"
                            "" -> "FORMA DE PAGO SIN REGISTRAR"
                            else -> method.uppercase(java.util.Locale.ROOT)
                        }
                        if (checkout.direct) {
                            val amountInk = if (amountReady) Color(0xFF14553C) else Color(0xFF915300)
                            Surface(modifier = Modifier.fillMaxWidth().heightIn(min = 146.dp),
                                shape = MaterialTheme.shapes.large, shadowElevation = 3.dp,
                                border = androidx.compose.foundation.BorderStroke(2.dp, amountInk),
                                color = if (amountReady) Color(0xFFE8F4ED) else Color(0xFFFFF2CB), contentColor = amountInk) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                                    Text("TARIFA A COBRAR", fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                    Text(if (amountReady) java.text.NumberFormat.getCurrencyInstance(java.util.Locale.US).format(checkout.amount!!) else "IMPORTE SIN CONFIRMAR",
                                        fontSize = if (amountReady) 48.sp else 24.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                                }
                            }
                            if (needsCashConfirmation) Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = received, onCheckedChange = { received = it })
                                Text("Confirmo que recibí el pago")
                            } else if (!amountReady) Text("Central no registró un precio al pasajero. Solicita el importe antes de cerrar.")
                        } else {
                            Text("No cobres al pasajero.", fontWeight = FontWeight.Bold)
                            if (registered in listOf("efectivo","transferencia")) Text("La forma registrada en Central difiere del crédito. Solicita revisión antes de cerrar.", color = Color(0xFF8C4500))
                        }
                        Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                            color = Color(0xFFEAF3FC), contentColor = navy,
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF6B98BB))) {
                            Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("FORMA DE PAGO", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                if (canSwitch) {
                                    listOf("efectivo", "transferencia").forEach { option ->
                                        Row(Modifier.fillMaxWidth().selectable(selected = method == option, enabled = !closing,
                                            role = Role.RadioButton, onClick = { if (method != option) { method = option; received = false } }),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(selected = method == option, onClick = null)
                                            Text(option.replaceFirstChar { it.uppercase() }, Modifier.padding(12.dp), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                } else Text(methodLabel, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider(color = Color(0xFFB7CDDF))
                                Spacer(Modifier.height(8.dp))
                                // Only the assigned driver's fare, never the confidential passenger/company fare.
                                val driverAmount = ride.driverFare.trim().ifBlank { "Por confirmar" }
                                Text("TU TARIFA", fontWeight = FontWeight.Bold, fontSize = 15.sp, textAlign = TextAlign.Center, color = Color(0xFF14553C))
                                Text(driverAmount, modifier = Modifier.fillMaxWidth(),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = if (driverAmount.contains('$')) 42.sp else 22.sp,
                                    color = Color(0xFF14553C), textAlign = TextAlign.Center)
                            }
                        }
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
                            modifier = Modifier.fillMaxWidth().checkoutFieldId("checkout_wait"), enabled = !closing, singleLine = true, isError = !waitValid,
                            label = { Text("Tiempo de espera (minutos)") },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = { commentFocus.requestFocus() }),
                            supportingText = { if (!waitValid) Text("Ingresa entre 0 y 1440 minutos.") })
                        OutlinedTextField(note, { if (it.length <= noteLimit) note = it }, modifier = Modifier.fillMaxWidth().focusRequester(commentFocus).checkoutFieldId("checkout_comment"),
                            enabled = !closing, minLines = 2, maxLines = 4, label = { Text("Comentario o novedades") },
                            supportingText = { Text("${note.length}/$noteLimit") },
                            trailingIcon = {
                                IconButton(enabled = !closing && note.length < noteLimit, onClick = {
                                    dictationNotice = null
                                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-EC")
                                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Dicta las novedades de la carrera")
                                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                                    }
                                    try { dictation.launch(intent) }
                                    catch (_: android.content.ActivityNotFoundException) {
                                        dictationNotice = "Este teléfono no tiene dictado disponible. Puedes escribir el comentario."
                                    } catch (_: SecurityException) {
                                        dictationNotice = "No se pudo iniciar el dictado. Revisa la configuración de voz del teléfono."
                                    }
                                }) { Icon(Icons.Outlined.Mic, contentDescription = "Dictar comentario") }
                            })
                        if (extras.stops.isNotEmpty()) {
                            Text("PARADAS ADICIONALES (${extras.stops.size})", fontWeight = FontWeight.Bold, color = navy)
                            extras.stops.forEachIndexed { index, stop ->
                                Surface(modifier = Modifier.fillMaxWidth(), color = Color(0xFFFFF2CB),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFD6AE53)),
                                    shape = MaterialTheme.shapes.medium) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("PARADA ${index + 1}", color = Color(0xFF815100), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(stop, color = navy, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Text("El total a cobrar es el importe confirmado por Central.", color = Color(0xFF52677E), style = MaterialTheme.typography.bodySmall)
                        }
                        dictationNotice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        closeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                },
                dismissButton = { TextButton(onClick = { checkoutRide = null }, enabled = !closing) { Text("Volver") } },
                confirmButton = {
                    Button(enabled = waitValid && amountReady && (!needsCashConfirmation || received) && acceptingRideId == null, onClick = {
                        if (acceptingRideId != null) return@Button
                        acceptingRideId = ride.id
                        acceptanceError = null
                        scope.launch {
                            try {
                                val collectDirect = needsCashConfirmation
                                closeError = null
                                val amount = checkout.amount.takeIf { collectDirect }
                                val stars = rating.takeIf { it > 0 }
                                val detail = listOf(stopNote, note.trim()).filter { it.isNotBlank() }.joinToString("\n").ifEmpty { null }
                                if (canSwitch)
                                    repository.closeMobile100(ride.id, received, amount, stars, waitValue.takeIf { waitEdited }, detail, registered, method)
                                else if (waitEdited || detail != null)
                                    closeWithDetails(ride.id, collectDirect && received, amount, stars, waitValue.takeIf { waitEdited }, detail)
                                else closeAssignment(ride.id, collectDirect && received, amount, stars)
                                tripExtras.clear(ride.id)
                                extrasRevision++
                                checkoutRide = null
                                rides = rides.map { if (it.id == ride.id) it.copy(status = RideStatus.COMPLETED, checkout = null) else it }
                                acceptanceMessage = ride.number + ": Terminada"
                                historyRefresh++
                            } catch (e: CancellationException) { throw e }
                              catch (_: Exception) { closeError = "No se confirmó el cierre. Tus datos siguen aquí para revisar o reintentar." }
                            finally { acceptingRideId = null; refresh++ }
                        }
                    }) { Text(when {
                        needsCashConfirmation -> "Cobrar y terminar"
                        checkout.direct && !amountReady -> "Importe pendiente"
                        else -> "Cerrar carrera"
                    }) }
                })
        }
    }
    val fixedGpsPage = page == DriverDestination.Online
    var submittedPauseMinutes by remember { mutableStateOf<Int?>(null) }
    var previousPauseUntil by remember { mutableStateOf<java.time.Instant?>(null) }
    val pauseActionConfirmed = submittedPauseMinutes?.let { requested ->
        !timedPauseBusy && timedPauseError == null &&
            (if (requested == 0) !driverPaused else driverPaused && timedPauseUntil != null && timedPauseUntil != previousPauseUntil)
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
    if (showPausePicker && !pauseActionConfirmed && onTimedPause != null) {
        DriverPausePicker(driverPaused, timedPauseUntil, timedPauseBusy, timedPauseError,
            onDismiss = { showPausePicker = false }, onSubmit = { requested ->
                previousPauseUntil = timedPauseUntil
                submittedPauseMinutes = requested
                onTimedPause(requested)
            })
    }
    Column(modifier = if (fixedGpsPage) modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp).clipToBounds() else modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if(fixedGpsPage) 6.dp else 12.dp)) {
        val bodySpace=if(fixedGpsPage) Modifier.weight(1f).fillMaxWidth().clipToBounds() else Modifier.fillMaxWidth()
        BoxWithConstraints(bodySpace) {
        val activeControlsHeight = if (featuredRide != null && !showScheduled) 54.dp else 0.dp
        val navLabels = buildList { add("En Línea"); add("Programadas"); if(onTimedPause != null || onTogglePause != null) add(if(driverPaused) "En pausa" else "Pausa") }
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val navColumns = if(!fixedGpsPage || maxWidth == Dp.Infinity) navLabels.size else with(density) {
            compactNavColumns(maxWidth.roundToPx(), navLabels.map { measurer.measure(it, style=TextStyle(fontSize=12.sp,fontWeight=FontWeight.Bold), softWrap=false).size.width }, 5.dp.roundToPx(), 14.dp.roundToPx())
        }
        val navRows = (navLabels.size + navColumns - 1)/navColumns
        val navHeight = if(fixedGpsPage) 48.dp * navRows + 5.dp * (navRows-1) else 18.dp
        val showRequestList = fixedGpsPage && !showScheduled && !occupied && newestPending.isNotEmpty() && error == null
        val mapHeight = if(maxHeight == Dp.Infinity) 400.dp else if(showRequestList)
            minOf(198.dp, (maxHeight - navHeight - 12.dp).coerceAtLeast(56.dp) * 0.36f)
        else minOf(524.dp, maxHeight*0.80f, (maxHeight - activeControlsHeight - navHeight - 12.dp).coerceAtLeast(56.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if(fixedGpsPage) 6.dp else 12.dp)) {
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
            val pauseSelected = showPausePicker || (driverPaused && !showScheduled )
            val navActions = listOf<() -> Unit>(
                { showScheduled=false; if(driverPaused) { if(onTimedPause != null) onTimedPause(0) else onTogglePause?.invoke() } },
                { showScheduled=true },
                { if(onTimedPause != null) showPausePicker=true else onTogglePause?.invoke() }
            )
            val navSelected = listOf(!showScheduled && !pauseSelected,showScheduled && !pauseSelected,pauseSelected)
            Column(Modifier.fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(5.dp)) {
                navLabels.indices.toList().chunked(navColumns).forEach { indexes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(5.dp), verticalAlignment=Alignment.CenterVertically) {
                        indexes.forEach { i ->
                            RideNavButton(navLabels[i],modifier=Modifier.weight(if (navColumns==3 && i==1) 1.35f else 1f),active=navSelected[i],enabled=(i!=0&&i!=2)||!timedPauseBusy,maxLines=2,compact=true,onClick=navActions[i])
                        }


                    }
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
            val statusAccent = when {
                featuredRide.checkout != null -> Color(0xFF185B40)
                waiting -> Color(0xFF9A5600)
                boarding -> Color(0xFF1D527C)
                else -> Color(0xFF176747)
            }
            val statusBg = when {
                featuredRide.checkout != null -> Color(0xFFE1F3EA)
                waiting -> Color(0xFFFFE9C5)
                boarding -> Color(0xFFE0EFFA)
                else -> Color(0xFFDDF3E7)
            }
            Surface(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                color = statusBg, shape = MaterialTheme.shapes.medium, shadowElevation = 3.dp,
                border = androidx.compose.foundation.BorderStroke(2.dp, statusAccent)) {
                Text((phase + if (!boarding && clock.isNotEmpty()) " · Espera" + clock else clock).uppercase(java.util.Locale("es","EC")),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    textAlign = TextAlign.Center, color = statusAccent, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            }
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
                IntegratedDriverGps(vehicles, mapHeight, autoRequestLocation = !locationConsentManaged) { fix ->
                    driverOfferFix = fix
                    if (showDispatchGpsSharing && fix != null) {
                        com.movitour.driver.DispatchLocationService.offerForegroundFix(repository, fix)
                    }
                }
            }
        }
        }
        val panelScroll=rememberScrollState()
        LaunchedEffect(showScheduled) { panelScroll.scrollTo(0) }
        val ridesArea = if (fixedGpsPage) {
            Modifier.weight(1f).clipToBounds().verticalScroll(panelScroll)
        } else Modifier
        Column(Modifier.fillMaxWidth().then(ridesArea), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!historyOnly) {
        if (showRequestList) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Solicitudes de viaje", color = navy, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text("${newestPending.size} disponibles", color = navy, style = MaterialTheme.typography.labelMedium)
            }
            newestPending.forEach { ride ->
                RideRequestCard(ride, driverOfferFix, newest = ride.id == newestPending.firstOrNull()?.id,
                    onOpen = {
                        if (acceptingRideId == null && !occupied && error == null) {
                            offeredIds.add(ride.id)
                            reviewedRideIds = reviewedRideIds + ride.id
                            selectedRequestId = ride.id
                            offersTab = ride.broadcast
                            picker = "Seleccionada"
                        }
                    })
            }
        }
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
                    if (!showScheduled) IntegratedRideNavigation(ride)
                    val status = when (ride.status) {
                        RideStatus.PENDING -> if (showScheduled) "Programada" else "Asignada"
                        RideStatus.ACCEPTED -> if (showScheduled) "Reservada" else "En camino"
                        RideStatus.BOARDED -> "Abordado"
                        RideStatus.COMPLETED -> "Terminada"
                        RideStatus.REJECTED -> "Cancelada"
                    }
                    Text("Estado: $status")
                    if (showScheduled && isScheduledRide(ride, now)) {
                        ScheduledRideCancelAction(ride.id, ride.number,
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
                        val choice = inlineEta?.takeIf { it.first == ride.id }?.second
                        val available = !occupied && !loading && acceptingRideId == null && error == null
                        if (!occupied) ArrivalTimeChoices(choice, available) { inlineEta = ride.id to it }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RideNavButton("Aceptar carrera", Modifier.weight(1f), active = available && choice != null,
                                enabled = available && choice != null) { choice?.let { commitAccept(ride, it) } }
                            RideNavButton("Rechazar", Modifier.weight(1f)) { rejectRide(ride) }
                        }
                    }
                }
            }
        }
        if ((!fixedGpsPage || showScheduled) && !loading && error == null && visibleRides.isEmpty()) Card(modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(if (page == DriverDestination.Alerts) "Sin notificaciones pendientes" else if (showScheduled) "Sin carreras programadas" else "Sin servicios activos", style = MaterialTheme.typography.titleMedium); Text(if (showScheduled) "Los servicios futuros asignados aparecerán aquí." else "Cuando despacho te asigne un servicio, aparecerá aquí automáticamente mientras el panel esté abierto.") } }
        }
        if (!fixedGpsPage && page != DriverDestination.Alerts && !historyOnly) Button(onClick = { showHistory = !showHistory }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = navy, contentColor = Color.White)) { Text(if (showHistory) "Ocultar mis carreras" else "Mis carreras · Historial") }
        if (showHistory) {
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
            if (historyLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            else if (historyError) Text("No se pudo consultar el historial.", color = MaterialTheme.colorScheme.error)
            else if (historicalRides.isEmpty()) Text(if (completedOnly) "No tienes carreras realizadas en este período." else "Sin carreras finalizadas o canceladas en el período.")
            if (!historyLoading && !historyError) historicalRides.forEach { ride ->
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
        if (!fixedGpsPage) Text("Sesión iniciada · Alfa " + com.movitour.driver.BuildConfig.VERSION_NAME, modifier = Modifier.fillMaxWidth(), color = navy, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
        }
        }
        if (fixedGpsPage && !showScheduled && featuredRide != null) {
        val ride = featuredRide
        val boarding = ride.status == RideStatus.ACCEPTED
        val waiting = boarding && ride.waitingForPassenger
        val actionEnabled = canProgressRide(ride)
        val extra = additions(ride.id)
        val showTripExtras = checkoutSupported == true && ride.status == RideStatus.BOARDED && ride.checkout == null
        val nextLabel = when {
            boarding -> "A bordo"
            ride.checkout?.let { it.direct && it.amount != null } == true -> "Cobrar y terminar"
            ride.checkout != null -> "Cerrar carrera"
            else -> "Terminar carrera"
        }
        val stage: @Composable (Modifier) -> Unit = { size ->
            if (boarding) {
                TripAction(if (waiting) "✓ En espera" else "En espera", size,
                    active = waiting, enabled = actionEnabled && !waiting) {
                  if (acceptingRideId == null) {
                      val id = ride.id
                      acceptingRideId = id
                      acceptanceError = null
                      scope.launch {
                          try {
                              if (waitAssignment(id)) {
                                  localWaitStarted = id to java.time.Instant.now()
                                  rides = rides.map { if (it.id == id) it.copy(waitingForPassenger = true) else it }
                              }
                              else acceptanceError = "No se confirmó En espera: verifica que esta carrera sigue asignada a tu unidad."
                          } catch (e: CancellationException) { throw e }
                            catch (e: io.github.jan.supabase.postgrest.exception.PostgrestRestException) {
                                acceptanceError = when (e.code) {
                                    "PGRST202" -> "Central aún no tiene habilitado el estado En espera."
                                    "PGRST301", "42501" -> "Central rechazó el acceso. Vuelve a verificar tu sesión."
                                    else -> "Central no confirmó En espera. No se ha iniciado el contador."
                                }
                            } catch (_: com.movitour.driver.data.DispatchConnectionException) {
                                acceptanceError = "Sin respuesta de la central tras dos intentos. Se conservó la carrera; vuelve a pulsar En espera al recuperar la señal."
                            } catch (_: Exception) { acceptanceError = "No se confirmó En espera. Se conservó la carrera." }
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
                if (ride.checkout != null) checkoutRide = ride else progressRide = ride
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
        val canRequestCancellation = ride.checkout == null && ride.status == RideStatus.ACCEPTED
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
            color = Color(0xFFF1F5FA),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFCCD9E7))
        ) {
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
    if (fixedGpsPage && !showScheduled && occupied && featuredRide == null) {
            Text("Tienes carreras aceptadas por cerrar. Ve a Disponibles → En espera para retomarlas.",color=navy,style=MaterialTheme.typography.labelMedium)
        }
        if (fixedGpsPage && !showScheduled && featuredRide == null) BoxWithConstraints(Modifier.fillMaxWidth()) {
            val ready = pendingRides.isNotEmpty() && acceptingRideId == null && error == null && !loading
            val rejectTarget = pendingRides.firstOrNull { it.id == lastPresentedId } ?: pendingRides.singleOrNull()
            val availableLabel = if (availableRideIds.isEmpty()) "Disponibles" else "Disponibles (" + availableRideIds.size + ")"
            val bottomLabels = listOf("Aceptar", "Rechazar", availableLabel)
            val bottomMeasurer = rememberTextMeasurer()
            val bottomDensity = LocalDensity.current
            val columns = if (maxWidth==Dp.Infinity) 3 else with(bottomDensity) {
                compactNavColumns(maxWidth.roundToPx(), bottomLabels.map {
                    bottomMeasurer.measure(it, style=TextStyle(fontSize=12.sp,fontWeight=FontWeight.Bold),softWrap=false).size.width
                }, 6.dp.roundToPx(), 16.dp.roundToPx())
            }
            val actions: List<@Composable (Modifier) -> Unit> = listOf(
                { size -> DriverBottomAction("Aceptar",size,tone=Color(0xFF166546),active=picker=="Aceptar",enabled=ready&&!occupied) {
                    offersTab=queuedAssignments.isEmpty();picker="Aceptar"
                } },
                { size -> DriverBottomAction("Rechazar",size,tone=Color(0xFF912C39),enabled=ready&&rejectTarget!=null) {
                    rejectTarget?.let(::rejectRide)
                } },
                { size -> DriverBottomAction(availableLabel,size,tone=if(highlight) Color(0xFF925200) else navy,
                    active=picker=="Disponibles"||picker==null,enabled=acceptingRideId==null) {
                    offersTab=freeOffers.any { it.id !in reviewedRideIds } && queuedAssignments.none { it.id in availableRideIds && it.id !in reviewedRideIds } || queuedAssignments.isEmpty()
                    picker="Disponibles"
                } }
            )
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
                actions.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        row.forEach { action -> action(Modifier.weight(1f)) }
                    }
                }
            }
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
private fun ActiveCancellationDialog(number: String, busy: Boolean, error: String?,
    onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var expanded by remember(number) { mutableStateOf(true) }
    var reason by remember(number) { mutableStateOf<String?>(null) }
    val navy = Color(0xFF112A49)
    val slate = Color(0xFF445B73)
    val wine = Color(0xFF902337)
    val round = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    val reasons = listOf("Pasajero no se presentó", "Problema con el vehículo",
        "Emergencia personal", "El pasajero pidió cancelar", "Carrera equivocada", "Otro motivo")
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
        containerColor = Color.White,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = Color(0xFFFFE7A3), contentColor = navy, shape = round) {
                    Text("CARRERA $number", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
                Text("Anular mi asignación", color = navy,
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(color = Color(0xFFF0F5FA), contentColor = slate, shape = round) {
                    Text("Quedas libre para tomar otra carrera. Esta carrera vuelve a Despacho: no se cancela ni se ofrece automáticamente.",
                        Modifier.fillMaxWidth().padding(12.dp))
                }
                Text("Motivo", color = navy, fontWeight = FontWeight.SemiBold)
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { expanded = !expanded }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                        shape = round) {
                        Text(reason ?: "Seleccionar motivo", Modifier.weight(1f))
                        Text(if (expanded) "▴" else "▾")
                    }
                }
                if (expanded) {
                    Column(Modifier.fillMaxWidth()) {
                        reasons.forEach { option ->
                            TextButton(onClick = { reason = option; expanded = false },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(option, color = navy, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                if (error != null) Text(error, color = wine, style = MaterialTheme.typography.bodyMedium)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Volver", color = navy) } },
        confirmButton = {
            Button(enabled = reason != null && !busy,
                colors = ButtonDefaults.buttonColors(containerColor = wine, contentColor = Color.White),
                onClick = { reason?.let(onConfirm) }) {
                Text(if (busy) "Liberando…" else "Liberar asignación", fontWeight = FontWeight.SemiBold)
            }
        })
}

@Composable
private fun ArrivalTimeChoices(selected: Int?, enabled: Boolean, onChoose: (Int) -> Unit) {
    val navy = Color(0xFF112A49)
    Text("Minutos para llegar al origen", fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(10, 15, 20).forEach { minutes ->
            FilterChip(selected = selected == minutes, onClick = { onChoose(minutes) }, enabled = enabled,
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
    ) { Text(label, maxLines = 2, fontSize=12.sp, textAlign=TextAlign.Center, fontWeight = FontWeight.Bold) }
}

@Composable
private fun RideNavButton(label: String, modifier: Modifier = Modifier, active: Boolean = false,
    enabled: Boolean = true, maxLines: Int = 1, compact:Boolean = false, onClick: () -> Unit) {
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
            val size = if(compact) 12f else (maxWidth.value * maxLines / (0.57f * label.length * scale)).coerceIn(10f, 13f)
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
internal fun IntegratedDriverGps(vehicles: List<Vehicle>, mapHeight: Dp, autoRequestLocation: Boolean = true, onFreshFix: (android.location.Location?) -> Unit = {}) {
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
internal fun IntegratedRideNavigation(ride: AssignedRide) {
    var target by remember(ride.id) { mutableStateOf<TripRouteTarget?>(null) }
    val pickup = TripRouteTarget("Recogida", ride.origin, ride.originGps)
    val dropoff = TripRouteTarget("Destino", ride.destination, null)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RideNavButton("Mapa origen", Modifier.weight(1f), enabled = ride.origin.isNotBlank()) { target = pickup }
        RideNavButton("Mapa destino", Modifier.weight(1f), enabled = ride.destination.isNotBlank()) { target = dropoff }
    }
    if (ride.status == RideStatus.ACCEPTED || ride.status == RideStatus.BOARDED) {
        val next = if (ride.status == RideStatus.ACCEPTED) pickup else dropoff
        Button(onClick = { target = next }, enabled = next.address.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text(if (ride.status == RideStatus.ACCEPTED) "Navegar hacia recogida" else "Navegar hacia destino")
        }
    }
    target?.let { EmbeddedTripRouteDialog(it, null, emptyList(), true, onDismiss = { target = null }) }
}
