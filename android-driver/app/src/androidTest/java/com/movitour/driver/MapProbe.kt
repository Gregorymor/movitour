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
    private var bio: String? = null
    private var testOffers = false
    private var testHistoryTotals = false
    private var testReceipt = false
    private var etaScenario: String? = null
    private var etaExpected: Int = 10
    private var testAlertHandoff = false
    private var testRouteFlow = false
    private var testRelaunchFlow = false
    private var testNavigationChoice = false
    private var testArrivalFlow = false
    private var testCheckoutVariant:String? = null
    private var testRouteFooter=false
    private var testPhoneFlow=false
    private var compactActive = false
    private var testQuickCustomer = false
    private var testActiveRelease = false
    private var testChat = false
    private var early = false
    private var testScheduled = false
    override fun onCreate(arguments: Bundle?) { bio=arguments?.getString("bio"); testHistoryTotals=arguments?.getString("historyTotals")=="yes"; testReceipt=arguments?.getString("receiptFlow")=="yes"; testPhoneFlow=arguments?.getString("phoneFlow")=="yes"; testActiveRelease = arguments?.getString("activeRelease") == "yes"; testQuickCustomer = arguments?.getString("quickCustomer") == "yes"; compactActive = arguments?.getString("compactActive") == "yes" || testQuickCustomer; etaScenario = arguments?.getString("etaScenario"); etaExpected = arguments?.getString("etaExpected")?.toIntOrNull() ?: 10; testOffers = arguments?.getString("offers") == "yes" || etaScenario != null; testAlertHandoff = arguments?.getString("alertHandoff") == "yes"; testRouteFlow = arguments?.getString("routeFlow") == "yes"; testRelaunchFlow = arguments?.getString("relaunchFlow") == "yes"; testNavigationChoice = arguments?.getString("navigationChoice") == "yes"; testArrivalFlow = arguments?.getString("arrivalFlow") == "yes"; testCheckoutVariant=arguments?.getString("checkoutVariant"); testRouteFooter=arguments?.getString("routeFooter")=="yes"; testChat = arguments?.getString("chat") == "yes"; early = arguments?.getString("scheduled") == "early"; testScheduled = early || arguments?.getString("scheduled") == "yes"; super.onCreate(arguments); start() }
    override fun onStart() {
        val h = listOf(com.movitour.driver.data.PortalRide("QA-1", "", "A", "B", "finalizada", "4.00"), com.movitour.driver.data.PortalRide("QA-2", "", "A", "B", "terminada", "$6.70"), com.movitour.driver.data.PortalRide("QA-3", "", "A", "B", "finalizada", "—"), com.movitour.driver.data.PortalRide("QA-4", "", "A", "B", "anulada", "100.00"), com.movitour.driver.data.PortalRide("QA-5", "", "A", "B", "asignada", "200.00"))
        val orderFixture=listOf(h[0].copy(number="MET",date="2026-12-02T04:00:00Z",launchOrder="2026-12-02T04:00:00Z"),h[0].copy(number="LOG",date="2026-12-02T02:50:00Z",launchOrder="2026-12-02T02:50:00Z"),h[0].copy(number="TRI",date="2026-12-02T01:35:00Z",launchOrder="2026-12-02T01:35:00Z"),h[0].copy(number="A",date="2026-12-31T16:00:00Z",launchOrder="2026-12-31T13:00:00Z"),h[0].copy(number="B",date="2026-12-31T15:00:00Z",launchOrder="2026-12-31T14:00:00Z"))
        check(orderDriverHistory(orderFixture).map { it.number } == listOf("A","B","TRI","LOG","MET"))
        android.util.Log.i("MapProbe","history order service day and launch sequence verified")
        val ht = summarizeDriverHistory(h)
        check(ht.count == 3 && ht.missing == 1 && ht.amountLabel == "$10.70")
        check(summarizeDriverHistory(emptyList()).amountLabel == "$0.00")
        android.util.Log.i("MapProbe", "history totals exact cents, finalized only, missing and empty verified")
        val vipTariff=Json.parseToJsonElement("""{"base":0.45,"minima":2.50,"precioKm":0.45,"precioEspera":0.10,"recargo":0,"formula":"vip_efectivo_v2","version":1}""").jsonObject
        val legacyTariff=Json.parseToJsonElement("""{"base":2.50,"minima":2.50,"precioKm":0.45,"precioEspera":0.10,"recargo":0}""").jsonObject
        fun fare(tariff:JsonObject,mm:Long,min:Long,final:Boolean)=com.movitour.driver.data.streetFare(tariff,mm,min,final).toPlainString()
        check(fare(vipTariff,0,0,false)=="0.45")
        check(fare(vipTariff,2073000,6,false)=="1.98")
        check(fare(vipTariff,2073000,6,true)=="2.50")
        check(fare(vipTariff,10000000,10,true)=="5.95")
        check(fare(legacyTariff,2073000,6,false)=="4.03")
        android.util.Log.i("MapProbe","Calle VIP: raw 0.45 / 1.98, final 2.50 / 5.95, legacy 4.03")
        val receiptRow=Json.parseToJsonElement("""{"id":"00000000-0000-0000-0000-000000000001","unidad":"105","fin":"2026-12-29T21:59:00+00:00","importe_prueba":8.31,"distancia_mm":12922000,"espera_min":0,"parcial":false}""")
        val receipt=checkNotNull(com.movitour.driver.data.StreetReceipt.read(receiptRow))
        check(receipt.amount=="8.31" && receipt.distance=="12.922" && receipt.minutes==0L)
        check(receipt.dateLabel=="29/12/2026 · 16:59:00" && receipt.unit=="105")
        check(com.movitour.driver.data.StreetReceipt.read(JsonNull)==null)
        val share=streetReceiptShareIntent(targetContext,receipt)
        check(share.action==Intent.ACTION_SEND && share.type=="image/png")
        val uri=checkNotNull(share.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
        check(uri.scheme=="content" && uri.authority==targetContext.packageName+".street.receipts")
        check(share.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        check(share.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0)
        check(share.clipData?.getItemAt(0)?.uri==uri && !share.hasExtra(Intent.EXTRA_TEXT))
        val sharedBitmap=checkNotNull(targetContext.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) })
        check(sharedBitmap.width==900 && sharedBitmap.height==1180)
        check(sharedBitmap.getPixel(80,410)==android.graphics.Color.rgb(17,42,73))
        check(sharedBitmap.getPixel(450,30)==android.graphics.Color.rgb(255,207,39))
        val other=renderStreetReceipt(targetContext,receipt.copy(partial=true,amount="12.50",unit="127"))
        check(!other.sameAs(sharedBitmap))
        other.recycle(); sharedBitmap.recycle()
        if(testReceipt) targetContext.contentResolver.openInputStream(uri)?.use { input ->
            java.io.File(targetContext.cacheDir,"receipt-probe.png").outputStream().use { input.copyTo(it) }
        }
        android.util.Log.i("MapProbe","Calle receipt: confirmed amount, Ecuador date, PNG 900x1180, content URI read-only, no fiscal value")
        val centralSample=com.movitour.driver.data.CentralReceipt(
            id="00000000-0000-4000-8000-000000000555",numero="CENTRAL-QA",fin="2026-12-29T21:59:00Z",
            pasajero="Pasajero de prueba",origen="Origen de prueba",destino="Destino de prueba",unidad="105",
            pago="efectivo_confirmado",importe=7.25).validatedFor("00000000-0000-4000-8000-000000000555")
        check(centralSample.amountLabel=="$7.25" && centralSample.paymentLabel=="Efectivo recibido" && centralSample.dateLabel=="29/12/2026 · 16:59")
        val corporate=centralSample.copy(pago="corporativo",importe=null)
        check(corporate.amountLabel==null && corporate.paymentLabel.contains("sin cobro"))
        check(centralSample.copy(pago="transferencia").paymentLabel.contains("no verificado"))
        check(runCatching { corporate.copy(importe=4.0).validatedFor(corporate.id) }.isFailure)
        val centralShare=centralReceiptShareIntent(targetContext,centralSample)
        val centralUri=checkNotNull(centralShare.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
        check(centralShare.action==Intent.ACTION_SEND && centralShare.type=="image/png" && centralUri.authority==targetContext.packageName+".central.receipts")
        check(centralShare.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0 && centralShare.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION == 0)
        check(centralShare.clipData?.getItemAt(0)?.uri==centralUri&&!centralShare.hasExtra(Intent.EXTRA_TEXT))
        val centralBitmap=checkNotNull(targetContext.contentResolver.openInputStream(centralUri)?.use { android.graphics.BitmapFactory.decodeStream(it) })
        check(centralBitmap.width==900&&centralBitmap.height>=1320&&centralBitmap.getPixel(80,410)==android.graphics.Color.rgb(17,42,73))
        centralBitmap.recycle()
        if(testCheckoutVariant=="receipt") targetContext.contentResolver.openInputStream(centralUri)?.use { input ->
            java.io.File(targetContext.cacheDir,"central-receipt-probe.png").outputStream().use { input.copyTo(it) }
        }
        android.util.Log.i("MapProbe","Central receipt verified PNG, exact cash, protected corporate amount, transfer not verified, read-only URI")
        val llegada=arrivalWhatsAppMessage("  Kimberly   Wang ")
        check(llegada=="Hola, Kimberly. 🚕\n\n*¡Tu taxi Movitour ha llegado!*\nRecuerda que tienes *10 minutos para abordar la unidad.*\n\nMovitour agradece tu preferencia.")
        check(arrivalWhatsAppMessage("  *María-José*   Pérez").startsWith("Hola, María-José."))
        check(arrivalWhatsAppMessage(null).startsWith("Hola. 🚕") && arrivalWhatsAppMessage("  ").startsWith("Hola. 🚕"))
        check(arrivalWhatsAppMessage("＊＊").startsWith("Hola. 🚕"))
        val direct=arrivalDirectUri("593990000002",llegada)
        check(direct.getQueryParameter("text")==llegada && direct.getQueryParameter("phone")=="593990000002")
        check(differentKilometre("KM 16 VIA DAULE DIVERSQUIN","km. 5, Vía a Daule 16, Guayaquil"))
        val wa=arrivalWhatsAppUri("593990000002",llegada)
        check(wa.scheme=="https" && wa.host=="wa.me" && wa.path=="/593990000002" && wa.getQueryParameter("text")==llegada)
        check(wa.encodedQuery.orEmpty().contains("%0A") && wa.encodedQuery.orEmpty().contains("%F0%9F%9A%95",ignoreCase=true))
        android.util.Log.i("MapProbe","arrival template first-name, formatting, URI roundtrip, same exact recipient")
        val clientDraft="Hola, María & José. ¿Listos? 🚕\nA+B #100%."
        val clientUri=customerWhatsAppUri("593990000002",clientDraft)
        check(clientUri.scheme=="https" && clientUri.host=="wa.me" && clientUri.path=="/593990000002" && clientUri.getQueryParameter("text")==clientDraft)
        check(clientUri.queryParameterNames==setOf("text"))
        check(runCatching { customerWhatsAppUri("593990000002","  ") }.isFailure)
        check(runCatching { customerWhatsAppUri("wrong","Hola") }.isFailure)
        check(customerWhatsAppUri("593990000002",null).query==null)
        android.util.Log.i("MapProbe","customer text URI exact accents emoji line break reserved chars; blank and invalid reject")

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
        val car105 = unitTaxiMarker(targetContext.resources,"105",0)
        val car127 = unitTaxiMarker(targetContext.resources,"127",0)
        val noUnit=unitTaxiMarker(targetContext.resources,null,0)
        val badUnit=unitTaxiMarker(targetContext.resources,"",0)
        check(driverUnitLabel("105")=="105" && driverUnitLabel("127")=="127" && driverUnitLabel(null)==null)
        check(!car105.sameAs(car127)&&noUnit.sameAs(badUnit)&&car105.height>noUnit.height)
        check(android.graphics.Color.alpha(car105.getPixel(car105.width/2,car105.height*75/92))==0)
        check(android.graphics.Color.alpha(car105.getPixel(car105.width/2,car105.height*10/92))==0)
        check(car105.getPixel(car105.width/2,car105.height*16/92)==android.graphics.Color.parseColor("#FFD34F"))
        val reverse=unitTaxiMarker(targetContext.resources,"105",180)
        check(!car105.sameAs(reverse))
        // The label remains upright, while only the car rotates around the GPS anchor.
        val labelEnd=(car105.height*30/92).coerceAtLeast(1)
        val leftLabel=android.graphics.Bitmap.createBitmap(car105,0,0,car105.width,labelEnd)
        val reverseLabel=android.graphics.Bitmap.createBitmap(reverse,0,0,reverse.width,labelEnd)
        check(leftLabel.sameAs(reverseLabel))
        listOf(car105,car127,noUnit,badUnit,reverse,leftLabel,reverseLabel).forEach{it.recycle()}
        android.util.Log.i("MapProbe","OK unidad 105/127 real encima del carrito amarillo, sin unidad no inventa, etiqueta no gira; GPS centrado")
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
        if(testReceipt) {
            runOnMainSync {
                activity.setContent { MaterialTheme {
                    DriverDrawer(DriverDestination.Online,true,null,"fixture-receipt",{},readStreetReceipt={
                        android.util.Log.i("MapProbe","Loaded synthetic saved Calle receipt")
                        receipt
                    }) { openMenu ->
                        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            DriverTopBar(openMenu)
                            Text("Central · En camino")
                            Text("TEST-CENTRAL-001")
                        }
                    }
                } }
            }
            Thread.sleep(120000)
            finish(0,Bundle());return
        }
        if (bio != null) {
            try {
                runOnMainSync { activity.setContent { androidx.compose.material3.Text("Prueba de huella") } }
                Thread.sleep(1200)
                val gate = QuickAccess(activity)
                val fake = "synthetic-driver-session"
                check(gate.supported()) { "Biometría no disponible" }
                if (bio=="enroll") {
                    kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.Main) { gate.activate("demo",fake) }
                    check(gate.exists())
                    android.util.Log.i("BioTest","SAVED")
                } else {
                    check(gate.exists()) { "Acceso perdido al reiniciar" }
                    val done = java.util.concurrent.CountDownLatch(1)
                    val actual = java.util.concurrent.atomic.AtomicReference<String?>()
                    runOnMainSync { gate.unlock { actual.set(it); done.countDown() } }
                    check(done.await(45,java.util.concurrent.TimeUnit.SECONDS))
                    check(actual.get()==if(bio=="first") fake else fake+"2") { "Sin acceso con la huella" }
                    if (bio=="first") gate.rotate("demo",fake+"2") else {
                        gate.clear()
                        check(!gate.exists())
                    }
                    android.util.Log.i("BioTest","UNLOCKED "+bio)
                }
            } catch (e:Throwable) { android.util.Log.e("BioTest","ERROR",e) }
            finish(0,Bundle())
            return
        }
        if (testChat) {
            runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        TripChatScreen(null, false, exit = {}, nameLookup = { id -> if (id == "00000000-0000-4000-8000-000000000123") "Solicitante de prueba" else null }) { room, message ->
                            check(message == null) { "This probe must not send messages" }
                            if (room == null) buildJsonArray { add(buildJsonObject {
                                put("sala", "d:TEST"); put("titulo", "Despacho")
                            }); add(buildJsonObject { put("sala", "v:00000000-0000-4000-8000-000000000123:probe"); put("titulo", "Carrera TEST-CHAT") }); add(buildJsonObject { put("sala", "v:00000000-0000-4000-8000-000000000124:probe"); put("titulo", "Carrera TEST-PENDIENTE") }) } else buildJsonArray {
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
        val repo = DispatchRideRepository(client, targetContext.getSharedPreferences("probe_progress", 0))
        if(testPhoneFlow) {
            val mode=java.io.File(targetContext.filesDir,"qa-phone-mode")
            val id="driver-fixture"
            var actual="+593900000000"
            var pending:String?=null
            var state:String?=null
            var requests=0
            fun result(outcome:JsonObject?=null)=buildJsonObject{
                put("conductor_id",id);put("telefono",actual);put("pendiente",pending?.let{JsonPrimitive(it)}?:JsonNull)
                put("estado",state?.let{JsonPrimitive(it)}?:JsonNull);put("resultado",outcome?:JsonNull)
            }
            runOnMainSync {
                activity.setContent { MaterialTheme { Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp)) {
                    DriverPhoneContactCard(id,"conductor@example.org",
                        call={payload->
                            val action=runCatching{mode.readText().trim()}.getOrDefault("")
                            if(action=="legacy") error("PGRST202 synthetic")
                            if(payload.isEmpty()){
                                if(pending!=null&&action=="reject"){pending=null;state="rechazada";mode.delete();android.util.Log.i("MapProbe","server rejected, old number retained")}
                                if(pending!=null&&action=="approve"){actual=pending!!;pending=null;state="aprobada";mode.delete();android.util.Log.i("MapProbe","server approved, current changed")}
                                result()
                            }else {
                                check(payload.keys==setOf("p_telefono")&&pending==null)
                                val number=payload["p_telefono"]!!.jsonPrimitive.content
                                check(number=="+593987654321"||number=="+593987654322")
                                requests++; check(requests<=2);pending=number;state="pendiente"
                                android.util.Log.i("MapProbe","request synthetic #"+requests+" no current write")
                                result(buildJsonObject{put("ok",true);put("estado","pendiente")})
                            }
                        },readLegacy={
                            android.util.Log.i("MapProbe","legacy read only; no write")
                            result()
                        },onEmail={error("Email not touched")})
                } } }
            }
            // Test actual Compose accessibility actions, not transient screen coordinates.
            fun nodes(root:android.view.accessibility.AccessibilityNodeInfo?):List<android.view.accessibility.AccessibilityNodeInfo> {
                if(root==null) return emptyList()
                return listOf(root)+(0 until root.childCount).flatMap{nodes(root.getChild(it))}
            }
            fun scan()=nodes(uiAutomation.rootInActiveWindow)
            fun awaitNode(label:String,timeout:Long=30_000L):android.view.accessibility.AccessibilityNodeInfo {
                val end=android.os.SystemClock.elapsedRealtime()+timeout
                while(android.os.SystemClock.elapsedRealtime()<end){
                    scan().firstOrNull{it.text?.toString()==label || it.contentDescription?.toString()==label}?.let{return it}
                    Thread.sleep(250)
                }
                error("UI missing: "+label+" ; "+scan().mapNotNull{it.text})
            }
            fun click(label:String) {
                val end=android.os.SystemClock.elapsedRealtime()+20_000L
                while(android.os.SystemClock.elapsedRealtime()<end) {
                    var node:android.view.accessibility.AccessibilityNodeInfo?=awaitNode(label)
                    while(node!=null){
                        if(node.isEnabled && node.isClickable && node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return
                        node=node.parent
                    }
                    Thread.sleep(300)
                }
                error("Could not activate UI: "+label)
            }
            fun disabled() {
                val initial=awaitNode("Solicitar cambio de teléfono")
                val bounds=android.graphics.Rect();initial.getBoundsInScreen(bounds)
                check(initial.isVisibleToUser && bounds.width()>0 && bounds.height()>0)
                var node:android.view.accessibility.AccessibilityNodeInfo?=initial
                var foundDisabled=false
                while(node!=null) {
                    if(!node.isEnabled) foundDisabled=true
                    check(!(node.isEnabled&&node.isClickable)){"Pending phone UI unexpectedly clickable"}
                    node=node.parent
                }
                check(foundDisabled){"Missing disabled ancestor"}
                check(!initial.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
                Thread.sleep(300)
                check(scan().none{it.text?.toString()=="Cambiar teléfono de contacto"})
            }
            fun snapshot(name:String) {
                uiAutomation.takeScreenshot()?.let{bitmap->
                    java.io.File(targetContext.filesDir,name+".png").outputStream().use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
                    bitmap.recycle()
                }
            }
            fun request(number:String) {
                click("Solicitar cambio de teléfono")
                awaitNode("Cambiar teléfono de contacto")
                val end=android.os.SystemClock.elapsedRealtime()+10_000L
                var entered=false
                while(android.os.SystemClock.elapsedRealtime()<end&&!entered) {
                    val edit=scan().firstOrNull{it.isEditable&&it.isEnabled}
                    if(edit!=null) entered=edit.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT,Bundle().apply{
                        putCharSequence(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,number)
                    })
                    if(!entered)Thread.sleep(300)
                }
                check(entered){"No editable phone field"}
                awaitNode(number)
                click("Solicitar cambio")
                awaitNode("Nuevo número pendiente de aprobación: +593"+number.drop(1))
                awaitNode("+593900000000")
                check(scan().none{it.text?.toString()=="+593"+number.drop(1)})
                disabled()
            }
            try {
                awaitNode("+593900000000")
                if(runCatching{mode.readText().trim()}.getOrDefault("")=="legacy") {
                    disabled();snapshot("telefono-legacy-solo-lectura")
                } else {
                    request("0987654321");snapshot("telefono-pendiente")
                    mode.writeText("reject")
                    awaitNode("La última solicitud no fue aprobada.",40_000L)
                    awaitNode("+593900000000");snapshot("telefono-rechazado")
                    request("0987654322");mode.writeText("approve")
                    awaitNode("La última solicitud fue aprobada.",40_000L)
                    awaitNode("+593987654322");snapshot("telefono-aprobado")
                    runOnMainSync{check(requests==2){"unexpected request count"}}
                }
                android.util.Log.i("MapProbe","PHONE QA PASS exact UI actions, no real network/SMS")
                finish(0,Bundle())
            }catch(t:Throwable){android.util.Log.e("MapProbe","PHONE QA FAIL",t);finish(1,Bundle())}
            return
        }
        if(testRouteFooter) {
            runOnMainSync {
                activity.setContent { MaterialTheme {
                    val density=androidx.compose.ui.platform.LocalDensity.current.density
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        for (width in listOf(320,360,411)) for(scale in listOf(1f,1.3f)) {
                            Text("QA ${width}dp fuente ${scale}")
                            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density,scale)) {
                                Box(Modifier.width(width.dp)) {
                                    RouteFooter(showSearch=true,canNavigate=true,primaryEnabled=true,primaryLabel="Recalcular",
                                        onBack={},onSearch={},onPrimary={},onLabelLayout={label,layout->
                                            check(!layout.hasVisualOverflow && layout.lineCount<=2)
                                            if(label=="Recalcular")check(layout.lineCount==1)
                                            for(line in 0 until layout.lineCount-1) {
                                                val end=layout.getLineEnd(line,visibleEnd=false)
                                                check(end>0&&(label.getOrNull(end-1)?.isWhitespace()==true||label.getOrNull(end)?.isWhitespace()==true))
                                            }
                                            android.util.Log.i("MapProbe","footer size="+width+" scale="+scale+" search=true label="+label+" count="+layout.lineCount)
                                        })
                                }
                                Box(Modifier.width(width.dp)) {
                                    RouteFooter(showSearch=false,canNavigate=true,primaryEnabled=true,primaryLabel="Recalcular",
                                        onBack={},onSearch={},onPrimary={},onLabelLayout={label,layout->
                                            check(!layout.hasVisualOverflow && layout.lineCount<=2)
                                            if(label=="Recalcular")check(layout.lineCount==1)
                                            for(line in 0 until layout.lineCount-1) {
                                                val end=layout.getLineEnd(line,visibleEnd=false)
                                                check(end>0&&(label.getOrNull(end-1)?.isWhitespace()==true||label.getOrNull(end)?.isWhitespace()==true))
                                            }
                                            android.util.Log.i("MapProbe","footer size="+width+" scale="+scale+" search=false label="+label+" count="+layout.lineCount)
                                        })
                                }
                            }
                        }
                    }
                } }
            }
            return
        }
        if(testArrivalFlow) {
            var waiting=false
            val ride=AssignedRide("TEST-ARRIVAL","Origen ficticio","Destino ficticio",java.time.Instant.now().toString(),"\$8.00",
                RideStatus.ACCEPTED,"ARRIVAL-QA",originGps="-2.18,-79.88")
            runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            DispatchInbox(repo,"arrival-fixture",modifier=Modifier.weight(1f),
                                meterGpsActive=true,
                                readAssignments={listOf(ride.copy(waitingForPassenger=waiting))},readPassenger={null},
                                waitAssignment={id -> check(id==ride.id && !waiting); waiting=true; android.util.Log.i("MapProbe","arrival stage once");true},
                                readActiveWhatsAppContact={id->check(id==ride.id);com.movitour.driver.data.ActiveWhatsAppContact("  Kimberly   Wang ","0990000002")},
                                openArrivalWhatsApp={num,msg->
                                    check(num=="593990000002" && msg==arrivalWhatsAppMessage("Kimberly Wang") && waiting)
                                    check(arrivalWhatsAppUri(num,msg).getQueryParameter("text")==msg)
                                    check(com.movitour.driver.meter.TripMeter.isMeasuring(ride.id)) { "VIPER debe arrancar antes de abrir WhatsApp" }
                                    android.util.Log.i("MapProbe","arrival meter started before WhatsApp")
                                    android.util.Log.i("MapProbe","arrival draft exact 10 minutes not sent")
                                    false
                                })
                        }
                    }
                }
            }
            return
        }
        if(testNavigationChoice) {
            val pointCases=listOf("-2.18,-79.88","geo:-2.18,-79.88","https://maps.google.com/?q=-2.18%2C-79.88",
                "https://www.google.com/maps/search/?api=1&query=-2.18%2C-79.88","https://maps.apple.com/?ll=-2.18,-79.88",
                "https://waze.com/ul?ll=-2.18,-79.88","https://www.google.com/maps/dir/?api=1&destination=-2.18,-79.88")
            for(p in pointCases) check(parseNavigationInput(p).target?.let { it.latitude==-2.18 && it.longitude==-79.88 }==true) { "Valid point not parsed" }
            for(p in listOf("Av. Francisco de Orellana 123","https://maps.google.com/?q=Avenida%20Central","geo:0,0?q=Parque%20Central"))
                check(parseNavigationInput(p).target?.address?.isNotBlank()==true)
            for(p in listOf("0,0","91,0","-2,181","NaN,NaN","https://maps.app.goo.gl/abc","https://goo.gl/maps/abc",
                "https://maps.apple.com/p/abc","https://evil.example/?q=-2,-79","https://google.com.evil.example/maps?q=-2,-79",
                "https://maps.google.com@evil.example/?q=-2,-79","intent://maps.google.com/?q=-2,-79","file:///tmp/path",
                "https://www.google.com/maps/@-2.18,-79.88,18z","https://maps.google.com/?q=-2,-79&q=-3,-80",
                "https://maps.google.com/?q=javascript:evil","https://maps.google.com:81/?q=-2,-79")){
                check(parseNavigationInput(p).target==null) { "Unsafe or ambiguous location accepted: "+p }
            }
            android.util.Log.i("MapProbe","navigation parser 26 cases PASS")
            val now=android.os.SystemClock.elapsedRealtimeNanos()
            fun gps(acc:Float,ago:Long,lat:Double=-2.1,lng:Double=-79.9)=android.location.Location("gps").apply {
                latitude=lat;longitude=lng;accuracy=acc;elapsedRealtimeNanos=now-ago*1_000_000_000L
            }
            check(currentManualCandidate(gps(8f,1),now)?.let{it.point.latitude==-2.1&&it.fromCurrent&&it.label.contains("±8 m")}==true)
            check(currentManualCandidate(gps(26f,1),now)==null)
            check(currentManualCandidate(gps(8f,21),now)==null)
            check(currentManualCandidate(gps(8f,-1),now)==null)
            check(currentManualCandidate(gps(Float.NaN,1),now)==null)
            check(currentManualCandidate(gps(8f,1,40.0,-70.0),now)==null)
            check(currentManualCandidate(null,now)==null)
            android.util.Log.i("MapProbe","current GPS accuracy/age/region seven checks PASS")
            // Verify actual request contract with a fake transport, with no network or Maps call.
            kotlinx.coroutines.runBlocking {
                val source=com.movitour.driver.data.RoutePoint(-2.1,-79.8)
                val manual=com.movitour.driver.data.RoutePoint(-2.2,-79.9)
                val calls=mutableListOf<org.json.JSONObject>()
                fun reply(manualFlag:Boolean,end:com.movitour.driver.data.RoutePoint=manual)=org.json.JSONObject("""
                    {"byAddress":false,"manual":$manualFlag,"route":{"distanceMeters":567,"duration":"83s",
                    "polyline":{"geoJsonLinestring":{"coordinates":[[-79.8,-2.1],[${end.longitude},${end.latitude}]]}},
                    "legs":[{"steps":[{"endLocation":{"latLng":{"latitude":${end.latitude},"longitude":${end.longitude}}},"navigationInstruction":{"instructions":"Gira a la derecha"}}]}]}}
                """)
                val old=runCatching { com.movitour.driver.data.calculateAuthorizedDirections("TEST",true,source,manual){payload->calls.add(payload);400 to null} }.exceptionOrNull()
                check(old is com.movitour.driver.data.RouteFailure && old.status==412 && calls.size==1 && calls[0].optString("capability")=="manual_route_v1")
                calls.clear()
                val valid=com.movitour.driver.data.calculateAuthorizedDirections("TEST",false,source,manual){payload ->
                    calls.add(payload);200 to if(payload.has("capability")) org.json.JSONObject("""{"manualRoute":true}""") else reply(true)
                }
                check(valid.manual && calls.size==2 && calls[1].getString("stop")=="dropoff" && calls[1].getJSONObject("manualDestination").getDouble("latitude")==manual.latitude && calls[1].getDouble("latitude")==source.latitude)
                calls.clear()
                val normal=com.movitour.driver.data.calculateAuthorizedDirections("TEST",true,source,null){payload->calls.add(payload);200 to reply(false)}
                check(!normal.manual && calls.size==1 && !calls[0].has("manualDestination") && !calls[0].has("capability"))
                val ignored=runCatching{com.movitour.driver.data.calculateAuthorizedDirections("TEST",false,source,manual){payload->200 to if(payload.has("capability")) org.json.JSONObject("""{"manualRoute":true}""") else reply(false)}}.exceptionOrNull()
                check(ignored is com.movitour.driver.data.RouteFailure && ignored.status==412)
                val wrong=runCatching{com.movitour.driver.data.calculateAuthorizedDirections("TEST",false,source,manual){payload->200 to if(payload.has("capability")) org.json.JSONObject("""{"manualRoute":true}""") else reply(true,com.movitour.driver.data.RoutePoint(-3.0,-80.0))}}.exceptionOrNull()
                check(wrong is com.movitour.driver.data.RouteFailure && wrong.status==422)
                android.util.Log.i("MapProbe","manual route capability legacy denied, normal one call, manual exact and flagged, mismatched route denied")
            }
            var stage=RideStatus.ACCEPTED
            val ride=AssignedRide("TEST-NAV","Origen ficticio","Destino ficticio",java.time.Instant.now().toString(),"\$8.00",
                RideStatus.ACCEPTED,"NAV-QA",originGps="-2.18,-79.88",destinationGps=null)
            fun fakeRoute(source:com.movitour.driver.data.RoutePoint,end:com.movitour.driver.data.RoutePoint,manual:Boolean)=
                com.movitour.driver.data.Directions(com.movitour.driver.data.RoadRoute(listOf(source,end),1200.0,150.0),
                    listOf(com.movitour.driver.data.Turn(end,"Gira a la derecha")),false,manual)
            runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            DispatchInbox(repo,"nav-fixture",modifier=Modifier.weight(1f),vehicles=listOf(Vehicle("QA-0000","Amarillo",JsonPrimitive("105"))),
                                readAssignments={listOf(ride.copy(status=stage))},readPassenger={null},
                                sharedNavigationText=activity.incomingNavigationText,onSharedNavigationHandled={activity.clearIncomingNavigationText()},
                                readNavigationRoute={source ->
                                    check(stage==RideStatus.ACCEPTED)
                                    android.util.Log.i("MapProbe","official pickup route internal, no write")
                                    fakeRoute(source,com.movitour.driver.data.RoutePoint(-2.18,-79.88),false)
                                },readNavigationSearch={q ->
                                    check(stage==RideStatus.BOARDED && q=="Destino ficticio")
                                    listOf(ManualCandidate("Destino A",com.movitour.driver.data.RoutePoint(-2.19,-79.89)),
                                        ManualCandidate("Destino B",com.movitour.driver.data.RoutePoint(-2.21,-79.91)))
                                },readNavigationManualRoute={source,selected->
                                    check(stage==RideStatus.BOARDED)
                                    check(selected==com.movitour.driver.data.RoutePoint(-2.19,-79.89)||selected==com.movitour.driver.data.RoutePoint(-2.2,-79.8))
                                    android.util.Log.i("MapProbe",if(selected.latitude==-2.2)"shared destination internal no write" else "selected destination internal no write")
                                    fakeRoute(source,selected,true)
                                },
                                advanceAssignment={id,action ->
                                    check(id=="TEST-NAV" && action=="abordar" && stage==RideStatus.ACCEPTED)
                                    stage=RideStatus.BOARDED
                                    android.util.Log.i("MapProbe","only explicit boarding changes stage")
                                    "en_curso"
                                })
                        }
                    }
                }
            }
            return
        }
        testCheckoutVariant?.let { variant ->
            val checkout=when(variant) {
                "cash" -> com.movitour.driver.data.DriverCheckout("efectivo",true,4.0)
                "transfer" -> com.movitour.driver.data.DriverCheckout("transferencia",true,4.0)
                "credit", "dictation", "receipt" -> com.movitour.driver.data.DriverCheckout("corporativo",false,9.99)
                "different" -> com.movitour.driver.data.DriverCheckout("efectivo",true,5.5)
                else -> error("Unknown fixture variant")
            }
            var dictationAttempts = 0
            var closedFixture=false
            val receiptAttempts=java.util.concurrent.atomic.AtomicInteger(0)
            val ride=AssignedRide(if(variant=="receipt")centralSample.id else "TEST-CHECKOUT","Origen ficticio","Destino ficticio",java.time.Instant.now().toString(),"\$4.00",
                RideStatus.BOARDED,"COBRO-QA",checkout=checkout)
            runOnMainSync {
                activity.setContent { MaterialTheme { Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    DispatchInbox(repo,"checkout-variant",modifier=Modifier.weight(1f),
                        readAssignments={if(closedFixture) emptyList() else listOf(ride)},readPassenger={null},
                        readCentralReceipt={id->check(variant=="receipt"&&closedFixture&&id==ride.id);receiptAttempts.incrementAndGet();android.util.Log.i("MapProbe","central receipt loaded after confirmed fixture closure"); corporate},
                        launchCheckoutDictation=if(variant=="dictation") { intent:Intent, result:(androidx.activity.result.ActivityResult)->Unit ->
                            check(intent.action==android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            check(intent.getStringExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE)=="es-EC")
                            dictationAttempts++
                            android.util.Log.i("MapProbe","checkout dictation synthetic attempt "+dictationAttempts)
                            when(dictationAttempts) {
                                1 -> throw IllegalStateException("Synthetic provider unavailable")
                                2 -> result(androidx.activity.result.ActivityResult(android.app.Activity.RESULT_CANCELED,null))
                                3 -> result(androidx.activity.result.ActivityResult(android.app.Activity.RESULT_OK,Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS,arrayListOf("Comentario dictado"))))
                                4 -> result(androidx.activity.result.ActivityResult(android.app.Activity.RESULT_OK,Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS,arrayListOf("x".repeat(550)))))
                                5 -> throw IllegalStateException("Synthetic Activity unavailable; use native service")
                                else -> error("Unexpected repeat")
                            }
                        } else null,
                        launchCheckoutNativeDictation=if(variant=="dictation") { intent:Intent, result:(String?)->Unit ->
                            check(intent.getStringExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE)=="es-EC")
                            android.util.Log.i("MapProbe","native dictation fallback synthetic attempt " + dictationAttempts)
                            result(if(dictationAttempts==5) "Alternativa de voz" else null)
                        } else null,
                        closeAssignment={id,paid,amount,rating->
                            check(variant=="receipt"&&!closedFixture&&id==ride.id&&!paid&&amount==null&&rating==null)
                            closedFixture=true
                            android.util.Log.i("MapProbe","central receipt confirmed synthetic close; no network")
                        },
                        closeWithDetails={_,_,_,_,_,_->error("Never close a real or fixture ride in presentation test")})
                } } }
            }
            return
        }
        if(testRelaunchFlow) {
            val id = "12345678-1234-1234-1234-123456789abc"
            val first = com.movitour.driver.data.RelaunchEvent(id,"23345678-1234-1234-1234-123456789abc",java.time.Instant.now().minusSeconds(2).toString())
            val second = first.copy(evento="33345678-1234-1234-1234-123456789abc",sentAt=java.time.Instant.now().toString())
            val prefs=targetContext.getSharedPreferences("qa-relaunch-events",0)
            check(prefs.edit().clear().commit())
            val probeFlag=java.io.File(targetContext.filesDir,"qa-relaunch-mode")
            fun snapshot(): List<AssignedRide> {
                val mode = runCatching { probeFlag.readText().trim() }.getOrDefault("")
                if(mode=="released") return emptyList()
                val event = when(mode) { "first" -> first; "second" -> second; else -> null }
                return listOf(AssignedRide(id,"Origen ficticio","Destino ficticio",java.time.Instant.now().toString(),
                    "\$8.00",RideStatus.PENDING,"RELAUNCH-001",relaunch=event))
            }
            // The previous presentation already used this UUID. Both old/repeated events and
            // restart persistence are checked independently before rendering real UI.
            val seen=mutableSetOf(id)
            val ds=mutableMapOf(id to 123L)
            val ledger=com.movitour.driver.data.RelaunchAlertState(prefs,"driver-fixture")
            val checkLedger=com.movitour.driver.data.RelaunchAlertState(prefs,"ledger-only")
            val probeSeen=mutableSetOf(id)
            check(checkLedger.reconcile(listOf(first),probeSeen,null,{})==setOf(id) && id !in probeSeen)
            checkLedger.markPresented(id)
            check(checkLedger.reconcile(listOf(first),probeSeen,null,{}).isEmpty())
            check(checkLedger.reconcile(listOf(second),probeSeen,null,{})==setOf(id))
            check(checkLedger.reconcile(listOf(first),probeSeen,null,{}).isEmpty())
            checkLedger.markPresented(id)
            val reloaded=com.movitour.driver.data.RelaunchAlertState(prefs,"ledger-only")
            check(reloaded.reconcile(listOf(second),probeSeen,null,{}).isEmpty() && id in probeSeen)
            runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        LaunchedEffect(activity.incomingRideAlert) {
                            activity.incomingRideAlert?.let { a ->
                                android.util.Log.i("MapProbe","relaunch intent exact="+(a.id==id && a.relaunchEvent==second.evento))
                            }
                        }
                        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            ShiftAlerts(repo,"driver-fixture",seen,ds,showPrompt=false,relaunchState=ledger,
                                readAlerts={
                                    val rows=snapshot()
                                    DispatchRideRepository.RideAlerts(rows.map { it.id }.toSet(),emptySet(),emptyMap(),rows.mapNotNull { it.relaunch }.associateBy { it.id })
                                },publishPresence={true})
                            DispatchInbox(repo,"driver-fixture",modifier=Modifier.weight(1f),offeredRideIds=seen,deadlines=ds,relaunchState=ledger,
                                readAssignments={snapshot().also { rows -> android.util.Log.i("MapProbe","relaunch foreground read rows="+rows.size+" second="+(rows.firstOrNull()?.relaunch?.evento==second.evento)) }},readPassenger={null},alertRideId=activity.incomingRideAlert?.id,
                                alertExpiry=activity.incomingRideAlert?.expiresAt ?: 0L,
                                alertRelaunchEvent=activity.incomingRideAlert?.relaunchEvent,
                                onAlertHandled={android.util.Log.i("MapProbe","relaunch handoff processed");activity.clearIncomingRideAlert()},
                                onAlertDecision={android.util.Log.i("MapProbe","relaunch decision "+it)},
                                confirmAssignment={_,_->error("Must never autoaccept")},rejectAssignment={true})
                        }
                    }
                }
            }
            android.util.Log.i("MapProbe","synthetic relaunch ledger dedupe and persistent restart pass")
            return
        }
        if (testRouteFlow) {
            val sample = com.movitour.driver.data.decodeDirections(org.json.JSONObject("""{"byAddress":false,"route":{"distanceMeters":567,"duration":"83s","polyline":{"geoJsonLinestring":{"coordinates":[[-79.9,-2.1],[-79.89,-2.12]]}},"legs":[{"steps":[{"endLocation":{"latLng":{"latitude":-2.12,"longitude":-79.89}},"navigationInstruction":{"instructions":"Gira a la derecha"}}]}]}}"""))
            runOnMainSync { activity.setContent { MaterialTheme { EmbeddedTripRouteDialog(TripRouteTarget("Recogida","Punto de prueba","-2.12,-79.89"), emptyList(), "TEST-ROUTE", null, readRoute = { android.util.Log.i("MapProbe","synthetic route loaded"); sample }, onDismiss = {}) } } }
            return
        }
        if (testScheduled) {
            val sample = com.movitour.driver.data.decodeDirections(org.json.JSONObject("""
                {"byAddress":true,"route":{"distanceMeters":567,"duration":"83s",
                "polyline":{"geoJsonLinestring":{"coordinates":[[-79.9,-2.1],[-79.89,-2.12]]}},
                "legs":[{"steps":[{"endLocation":{"latLng":{"latitude":-2.12,"longitude":-79.89}},
                "navigationInstruction":{"instructions":"Gira a la derecha"}}]}]}}
            """))
            check(sample.byAddress && sample.road.points.last() == sample.steps.single().end)
            check(sample.steps.single().instruction == "Gira a la derecha" && sample.road.seconds == 83.0)
            val now = java.time.Instant.now()
            val requested = now.plusSeconds(53 * 60)
            val release = checkNotNull(com.movitour.driver.data.DispatchSchedule.releaseAt(requested.toString(), now.toString()))
            check(release == requested.minusSeconds(20 * 60))
            check(!com.movitour.driver.data.DispatchSchedule.reminderDue(release, requested.toString(), release.minusSeconds(1)))
            check(com.movitour.driver.data.DispatchSchedule.reminderDue(release, requested.toString(), release))
            check(com.movitour.driver.data.DispatchSchedule.releaseAt(now.plusSeconds(49 * 60).toString(), now.toString()) == null
                || requested.atZone(java.time.ZoneId.of("America/Guayaquil")).toLocalDate() != now.atZone(java.time.ZoneId.of("America/Guayaquil")).toLocalDate())
            val future = AssignedRide("TEST-PROGRAMADA", "Origen ficticio", "Destino ficticio",
                requested.toString(), "7.00", if (early) RideStatus.PENDING else RideStatus.ACCEPTED, "TEST-PROGRAMADA", scheduledRelease = release)
            runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        var advanced by remember { mutableStateOf(false) }
                        var released by remember { mutableStateOf(false) }
                        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                            DispatchInbox(repo, "simulado", modifier = Modifier.weight(1f),
                                readAssignments = { if (released) emptyList() else listOf(if (advanced && repo.advanced("simulado", future.id, future.requestedTime)) future.copy(status = RideStatus.ACCEPTED, scheduledRelease = null, advanced = true) else future) },
                                readPassenger = { null },
                                confirmAssignment = { id, minutes ->
                                    check(early && id == future.id && minutes == 10 && !advanced)
                                    advanced = true
                                    android.util.Log.i("MapProbe", "early accepted")
                                },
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
        if (testAlertHandoff) Thread {
            for (id in listOf("TEST-002", "TEST-001")) {
                val flag = java.io.File(targetContext.filesDir, "qa-lock-"+id)
                while (!flag.exists()) Thread.sleep(250)
                flag.delete()
                val expiry = android.os.SystemClock.elapsedRealtime()+60_000L
                runOnMainSync { targetContext.startActivity(rideAlertIntent(targetContext, RideLockAlertActivity::class.java,id,false,expiry).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }.start()
        val fixture = listOf("TEST-001", "TEST-002").map { id ->
            AssignedRide(id, "Parque Centenario", "Malecón 2000", java.time.Instant.now().toString(), "\$8.00", RideStatus.PENDING, id, destinationGps = "-2.191,-79.882", originGps = "https://www.google.com/maps/search/?api=1&query=-2.178%2C-79.886")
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
        check(com.movitour.driver.ui.combineTripNote("Primera parada.", "  Pasajero esperó cinco minutos. ") == "Primera parada. Pasajero esperó cinco minutos.")
        check(com.movitour.driver.ui.combineTripNote("", "Novedad de prueba") == "Novedad de prueba")
        val firstPause = com.movitour.driver.ui.TripAdditions(startedAt = 10_000L).resume(50_000L)
        val secondPause = firstPause.copy(startedAt = 80_000L).resume(120_000L)
        check(firstPause.waitMillis == 40_000L && secondPause.waitMillis == 80_000L && secondPause.minutes(200_000L) == 1)
        var accepted: String? = if (compactActive || testActiveRelease) "TEST-001" else null
        var progress = if (compactActive) RideStatus.BOARDED else RideStatus.ACCEPTED
        var waiting = false
        var customerOpenAttempts = 0
        var checkout: com.movitour.driver.data.DriverCheckout? = null
        val earlier = AssignedRide("OLD", "Punto anterior ficticio", "Llegada anterior", java.time.Instant.now().minusSeconds(259200).toString(), "6.00", RideStatus.COMPLETED, "TEST-ANTERIOR")
        runOnMainSync {
            activity.setContent {
                MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF112A49), secondary = Color(0xFFFFCF27), background = Color(0xFFF3F6FA), surface = Color.White)) {
                    val explicitOffers = remember { mutableSetOf("TEST-001", "TEST-002") }
                    var released by remember { mutableStateOf<String?>(null) }
                    var paused by remember { mutableStateOf(false) }
                    var pausedUntil by remember { mutableStateOf<java.time.Instant?>(null) }
                    var page by remember { mutableStateOf(if(testHistoryTotals) DriverDestination.Completed else DriverDestination.Online) }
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
                                    OutlinedButton(onClick = { page = DriverDestination.Online }) { Text("Volver de referidos") }
                                } else if (page == DriverDestination.Chat) {
                                    TripChat(null,false) { page = DriverDestination.Online }
                                } else if (page == DriverDestination.History) {
                                    for (number in listOf("TRI-001-2026","VEN-002-2026")) {
                                        val sample = AssignedRide("test", "Parque Centenario", "Malecón 2000", "", "8.00", RideStatus.ACCEPTED, number)
                                        Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = rideCompanyTint(number))) {
                                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                RideSummary(number, "14/12/2026 · 08:30", "Pasajero de prueba", sample.origin, sample.destination, sample.driverFare)
                                                if (number.startsWith("TRI")) IntegratedRideNavigation(sample, repo)
                                                else Text("Finalizada")
                                            }
                                        }
                                    }
                                } else if (page == DriverDestination.Passenger) PassengerScreen(null, { page = DriverDestination.Online }) else if (page == DriverDestination.Profile) {
                                    DriverProfileCard(Json.parseToJsonElement("""{"nombre":"Conductor de prueba","categoria":"socio_conductor","licencia_vence":"2028-01-15","vehiculos_asignados":[{"placa":"ABC-0123","unidad":105}]}""").jsonObject)
                                    var testPhonePending by remember { mutableStateOf<String?>(null) }
                                    DriverContactCard("conductor@example.org", "+593900000000", true,
                                        onEmail = { next ->
                                            check(next == "nuevo@example.org")
                                            android.util.Log.i("MapProbe", "synthetic email change requested; no mail sent")
                                            "Solicitud iniciada. Revisa tus correos para verificar el cambio."
                                        },
                                        onPhone = { next ->
                                            check(next == "+593987654321")
                                            testPhonePending = next
                                        },phonePending=testPhonePending,phoneRequestState=if(testPhonePending!=null)"pendiente" else null)
                                    var packet by remember { mutableStateOf(DriverDocumentPacket()) }
                                    DriverDocumentsForm(packet, false, onRetry = {}, onPick = { slot ->
                                        packet = packet.copy(files = packet.files + slot.key)
                                    }, onSend = { packet = packet.copy(state = "en_revision") })
                                    OutlinedButton(onClick = { page = DriverDestination.Online }) { Text("← Volver a Carreras en línea") }
                                } else DispatchInbox(repo,etaScenario?.let { "eta-fixture-$it-$etaExpected" } ?: "simulado",modifier=if(page == DriverDestination.Online) Modifier.weight(1f) else Modifier,page=page,vehicles=listOf(Vehicle("ABC-0123","Amarillo",JsonPrimitive("105"))),showDispatchGpsSharing=true,driverPaused=paused,
                                    timedPauseUntil=pausedUntil, returnToMapRequest=returnToMapRequest, onTimedPause={ minutes ->
                                        paused=minutes>0
                                        pausedUntil=if(paused) java.time.Instant.now().plusSeconds(minutes*60L) else null
                                    },
                                    offeredRideIds = if(testAlertHandoff) explicitOffers else null,
                                    alertRideId = if(testAlertHandoff) activity.incomingRideAlert?.id else null,
                                    alertExpiry = if(testAlertHandoff) activity.incomingRideAlert?.expiresAt ?: 0L else 0L,
                                    onAlertHandled = { if(testAlertHandoff) activity.clearIncomingRideAlert() },
                                    onDispatchChat = { page = DriverDestination.Chat },
                                    readActiveWhatsAppContact = { id -> check(id == "TEST-001"); com.movitour.driver.data.ActiveWhatsAppContact("Solicitante de prueba", "0990000002") },
                                    openCustomerWhatsApp = if(testQuickCustomer) { uri: android.net.Uri ->
                                        check(uri.host=="wa.me" && uri.path=="/593990000002")
                                        check(uri.getQueryParameter("text")=="Hola cliente 105")
                                        customerOpenAttempts++
                                        android.util.Log.i("MapProbe","customer WhatsApp draft verified attempt "+customerOpenAttempts)
                                        customerOpenAttempts > 1
                                    } else null,
                                    openArrivalWhatsApp = { n,msg -> check(n == "593990000002" && msg == "Hola, Solicitante. 🚕\n\n*¡Tu taxi Movitour ha llegado!*\nRecuerda que tienes *10 minutos para abordar la unidad.*\n\nMovitour agradece tu preferencia."); android.util.Log.i("MapProbe","synthetic arrival WhatsApp prepared, not sent"); false },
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
                                        if (testHistoryTotals) emptyList()
                                        else if (etaScenario != null) fixture.take(1).map { it.copy(status = if (accepted == it.id) RideStatus.ACCEPTED else RideStatus.PENDING, noticeSeconds = if (etaScenario == "list") 0 else 60) }
                                        else if (testAlertHandoff) fixture
                                        else if (testActiveRelease) fixture.take(1).filter { accepted != null }.map { it.copy(status = RideStatus.ACCEPTED) }
                                        else if (compactActive) listOf(fixture.first().copy(status = RideStatus.BOARDED, passenger = if(testQuickCustomer) "Solicitante de prueba" else "No disponible"))
                                        else if (!testOffers) repo.assignedRides("simulado") else fixture.map { if (it.id == accepted) it.copy(status = progress, checkout = checkout, waitingForPassenger = waiting, broadcast = false) else if (it.id == released) it.copy(origin = "https://maps.example/pickup", destination = "Avenida de prueba", passenger = "No disponible", originGps = null, broadcast = true, noticeSeconds = 0, originHasGps = true, originReference = "Puerta azul", destinationReference = "Entrada lateral") else it } + earlier +
                                        fixture.first().copy(id = "LIBRE", number = "TEST-OFERTA", broadcast = true, noticeSeconds = 0) +
                                        if (progress == RideStatus.COMPLETED) listOf(
                                            earlier.copy(id = "PEND-CIERRE-1", number = "TEST-CIERRE-1", status = RideStatus.ACCEPTED, driverFare = "Por confirmar"),
                                            earlier.copy(id = "PEND-CIERRE-2", number = "TEST-CIERRE-2", status = RideStatus.ACCEPTED)
                                        ) else emptyList() },
                                    confirmAssignment = { id,minutes -> check(minutes == etaExpected); check(testOffers); check(accepted == null); accepted = id; android.util.Log.i("MapProbe","mock accepted " + id); if (etaScenario != null) android.util.Log.i("MapProbe","ETA confirmed $id $minutes") },
                                    rejectAssignment = { id -> check(testOffers && id == "TEST-001"); released = id; true },
                                    confirmBroadcast = { id,minutes -> check(testOffers && released == id && minutes == 10 && accepted == null); accepted = id; android.util.Log.i("MapProbe","mock accepted " + id) },
                                    readPassenger = { id ->
                                        check(testOffers && accepted == id && progress in setOf(RideStatus.ACCEPTED, RideStatus.BOARDED))
                                        com.movitour.driver.data.AssignedPassenger("Pasajero Ejemplo", "0900000000", "Parque Centenario", "Puerta de prueba", "-2.178,-79.886", "Malecón 2000", "Entrada de prueba", "https://maps.google.com/?q=-2.192,-79.878")
                                    },
                                    waitAssignment = { id -> check(testOffers && id == accepted && progress == RideStatus.ACCEPTED); check(!waiting); waiting = true; android.util.Log.i("MapProbe","synthetic arrival confirmed once"); true },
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
                                        val zone = java.time.ZoneId.of("America/Guayaquil")
                                        val today = java.time.LocalDate.now(zone)
                                        fun day(d:java.time.LocalDate)=d.atTime(12,0).atZone(zone).toOffsetDateTime().toString()
                                        fun row(number:String,date:java.time.LocalDate,status:String,fare:String)=com.movitour.driver.data.PortalRide(number,day(date),"Origen ficticio","Destino ficticio",status,fare)
                                        val base = listOf(row("TEST-REALIZADA",today,"finalizada","4.00"),row("TEST-ANULADA",today,"anulada","100.00"),row("TEST-PENDIENTE",today,"asignada","200.00"))
                                        if (!testHistoryTotals) base else base + listOf(row("QA-SIN-TARIFA",today,"finalizada","—"),row("QA-AYER",today.minusDays(1),"finalizada","6.70"),row("QA-ARCHIVO",today.withDayOfMonth(1).minusDays(1),"finalizada","8.25"))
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