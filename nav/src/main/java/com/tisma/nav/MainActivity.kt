package com.tisma.nav

import android.Manifest
import android.app.Activity
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import androidx.compose.foundation.layout.Row
import androidx.webkit.WebViewCompat
import com.tisma.nav.map.ConsoleLine
import com.tisma.nav.map.ConsoleLog
import com.tisma.nav.map.NativeInfo
import com.tisma.nav.map.formatDiagnostic
import com.tisma.nav.ui.DiagToggle
import com.tisma.nav.ui.DiagnosticPanel
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import com.tisma.nav.follow.CameraFollow
import com.tisma.nav.follow.CameraMode
import com.tisma.nav.follow.GpsEvent
import com.tisma.nav.follow.LocationSource
import com.tisma.nav.follow.LocationUi
import com.tisma.nav.follow.locationUiOf
import com.tisma.nav.map.LatLon
import com.tisma.nav.map.MapBridge
import com.tisma.nav.map.PuckDecider
import com.tisma.nav.map.RouteDrawGate
import com.tisma.nav.map.MapLoadState
import com.tisma.nav.map.MapStyle
import com.tisma.nav.map.RenderDeaths
import com.tisma.nav.map.UserAgent
import com.tisma.nav.map.errorTextOf
import com.tisma.nav.map.loadSources
import com.tisma.nav.map.mapLoadStateOf
import com.tisma.nav.map.bubbleShownOf
import com.tisma.nav.map.roadLabel
import com.tisma.nav.map.speedBoxVisible
import com.tisma.nav.ui.Attribution
import com.tisma.nav.ui.BarlowCondensed
import com.tisma.nav.ui.NavColors
import com.tisma.nav.ui.NavTheme
import com.tisma.nav.ui.PrefsStore
import com.tisma.nav.ui.FpsResultStore
import com.tisma.nav.ui.QualitySheet
import com.tisma.nav.perf.FpsMeter
import com.tisma.nav.route.Instructions
import com.tisma.nav.route.Progress
import com.tisma.nav.route.Reroute
import com.tisma.nav.route.Route
import com.tisma.nav.route.RouteClient
import com.tisma.nav.route.RouteProgress
import com.tisma.nav.route.RouteRetry
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onSubscription
import kotlin.math.roundToInt


/** Página del mapa, servida desde assets por WebViewAssetLoader (dominio seguro de Android). */
private const val MAP_URL = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/map/index.html"

/** Sin fijos en este tiempo, la velocidad en pantalla pasa a «—». */
private const val SPEED_STALE_MS = 3000L

/** Si el mapa sigue cargando tras este tiempo (map.js nunca avisó), se muestra el error "timeout". */
private const val LOAD_WATCHDOG_MS = 30_000L

/** Tiempo que se ve el aviso «Mapa reiniciado (n)». */
private const val RESTART_NOTICE_MS = 3000L

/** Aviso cuando falla el pedido de ruta (el mapa sigue como estaba). */
private const val ROUTE_ERROR = "No se pudo calcular la ruta"

/** Cámara inicial: lat, lon, rumbo, inclinación, zoom (Montevideo). Sólo aquí: map.js la recibe en init. */
private val DEFAULT_CAMERA = doubleArrayOf(-34.9058, -56.1913, 0.0, 60.0, 14.0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        setContent { NavTheme { MapScreen() } }
    }
}

@Composable
private fun MapScreen() {
    val context = LocalContext.current
    var state by remember { mutableStateOf<MapLoadState>(MapLoadState.Loading) }
    // Si el proceso de render del WebView muere, se crea otro WebView (nueva generación); la cámara
    // guardada vuelve con el "ready" de la página nueva. Tras 3 reconstrucciones en la sesión se para:
    // el WebView nuevo se crea pero no carga la página, y se muestra el error "render".
    var generation by remember { mutableIntStateOf(0) }
    val renderDeaths = remember { RenderDeaths() }
    var restartNotice by remember { mutableStateOf<Int?>(null) }
    // null si el teléfono no pudo crear el WebView (falta o se está actualizando el de sistema).
    val consoleLog = remember { ConsoleLog() }
    val webView: WebView? = remember(generation) {
        try {
            createMapWebView(context, consoleLog, onRenderGone = {
                if (renderDeaths.onGone()) {
                    state = MapLoadState.Loading
                    restartNotice = renderDeaths.rebuilds
                } else {
                    state = MapLoadState.Error("render")
                }
                generation++
            })
        } catch (e: Exception) {
            null
        }
    }
    LaunchedEffect(webView, generation) { if (webView == null) state = MapLoadState.Error("webview") }
    // Si map.js nunca avisa (ni "loaded" ni "error"), la pantalla no queda cargando para siempre.
    LaunchedEffect(state, generation) {
        if (state == MapLoadState.Loading) {
            delay(LOAD_WATCHDOG_MS)
            if (state == MapLoadState.Loading) state = MapLoadState.Error("timeout")
        }
    }
    LaunchedEffect(restartNotice) {
        if (restartNotice != null) {
            delay(RESTART_NOTICE_MS)
            restartNotice = null
        }
    }
    val bridge = remember(webView) { webView?.let { MapBridge(it) } }
    val sources = remember { loadSources(context) }
    // La cámara sobrevive a la recreación de la actividad (al girar no se recrea: configChanges).
    var camera by rememberSaveable { mutableStateOf(DEFAULT_CAMERA) }

    // Seguimiento del auto: sin permiso preciso de ubicación queda en FREE y se ofrece activarlo.
    // Calidad y medidor guardados: sobreviven al WebView nuevo y a reiniciar la app.
    var prefs by remember { mutableStateOf(PrefsStore.load(context)) }
    var showSheet by remember { mutableStateOf(false) }
    // Medidor de fluidez: empieza de cero con cada calidad (o al prender el medidor), así nunca mezcla
    // calidades. Su resultado se guarda por calidad y se lee en la hoja «Calidad».
    val fpsMeter = remember { FpsMeter() }
    var fpsResults by remember { mutableStateOf(FpsResultStore.load(context)) }
    var fpsChip by remember { mutableStateOf<String?>(null) }
    // Diagnóstico temporal: informe de JS, texto armado y estado de los interruptores.
    var showDiag by remember { mutableStateOf(false) }
    var diagJs by remember { mutableStateOf<String?>(null) }
    var diagText by remember { mutableStateOf("") }
    var dTerrain by remember { mutableStateOf(true) }
    var dSky by remember { mutableStateOf(true) }
    var dBuildings by remember { mutableStateOf(true) }
    var dShade by remember { mutableStateOf(true) }
    var dSoftware by remember { mutableStateOf(false) }
    LaunchedEffect(showDiag, webView, bridge) {
        while (showDiag && webView != null) {
            bridge?.requestDiag()
            delay(300)
            val info = NativeInfo(
                webViewPackage = runCatching { WebViewCompat.getCurrentWebViewPackage(context) }.getOrNull()
                    ?.let { "${it.packageName} ${it.versionName}" },
                hardwareAccelerated = webView.isHardwareAccelerated,
                width = webView.width,
                height = webView.height,
                layerType = webView.layerType,
            )
            diagText = formatDiagnostic(diagJs, info, consoleLog.snapshot())
            delay(1700)
        }
    }
    LaunchedEffect(prefs) {
        if (fpsMeter.onPrefs(prefs.quality, prefs.showFps) || !prefs.showFps) fpsChip = null
    }
    val follow = remember { CameraFollow(prefs.mapSettings, initialBearing = camera[2]) }
    // Cambio de calidad: se aplica en caliente al mapa y a la inclinación del seguimiento.
    LaunchedEffect(prefs, bridge, state) {
        follow.settings = prefs.mapSettings
        if (state == MapLoadState.Ready) bridge?.applySettings(prefs.mapSettings)
    }
    var mode by remember { mutableStateOf(CameraMode.FREE) }
    var speedKmh by remember { mutableStateOf<Int?>(null) }
    var gpsOff by remember { mutableStateOf(false) }
    var askedBefore by remember { mutableStateOf(false) }
    var permTick by remember { mutableIntStateOf(0) } // sube al volver de ajustes o del diálogo
    val locationUi = remember(permTick, askedBefore) { currentLocationUi(context, askedBefore) }
    val hasLocation = locationUi == LocationUi.ACTIVE
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        askedBefore = true
        permTick++
    }
    // Los fijos sólo mueven la cámara con el mapa ya cargado.
    val mapReady by rememberUpdatedState(state == MapLoadState.Ready)
    LaunchedEffect(hasLocation) {
        follow.mode = if (hasLocation) CameraMode.FOLLOW else CameraMode.FREE
        mode = follow.mode
    }
    // Siguiendo al auto la pantalla no se apaga (sólo mientras esta vista está visible).
    val view = LocalView.current
    DisposableEffect(view, mode) {
        view.keepScreenOn = mode == CameraMode.FOLLOW
        onDispose { view.keepScreenOn = false }
    }
    // Ruta: destino elegido con un toque largo, ruta de OSRM y avance sobre ella.
    val scope = rememberCoroutineScope()
    val routeClient = remember { RouteClient.shared(sources.routingUrl, UserAgent.of(BuildConfig.CONTACT_EMAIL, BuildConfig.VERSION_NAME)) }
    var destination by remember { mutableStateOf<LatLon?>(null) }
    var route by remember { mutableStateOf<Route?>(null) }
    var progress by remember { mutableStateOf<Progress?>(null) }
    var routeBusy by remember { mutableStateOf(false) }
    var routeError by remember { mutableStateOf<String?>(null) }
    var lastPos by remember { mutableStateOf<LatLon?>(null) }
    val puck = remember { PuckDecider() }
    // Ruta, flecha y destino sólo se mandan a map.js cuando cambian (cada setData re-tesela).
    val drawGate = remember { RouteDrawGate() }
    // El GPS se recoge en un LaunchedEffect largo: lee siempre los de la ruta actual.
    // Se arma una sola vez por ruta (al recibirla), no en cada fijo.
    var routeProgress by remember { mutableStateOf<RouteProgress?>(null) }
    val reroute by rememberUpdatedState(remember(route) { Reroute() })
    // Primer pedido fallido: se reintenta con los fijos siguientes con la misma espera que el reroute.
    val firstRetry = remember { RouteRetry() }
    // Destino elegido mientras corría otro pedido: se pide al terminar ése.
    var pendingDest by remember { mutableStateOf<LatLon?>(null) }
    // Pide la ruta fuera del hilo principal (RouteClient usa Dispatchers.IO). Un pedido a la vez;
    // si falla queda el aviso y el mapa sigue igual (la ruta anterior, si había, no se borra).
    // `queue`: si hay otro en curso, éste queda pendiente (toque largo) en vez de descartarse.
    fun requestRoute(from: LatLon, to: LatLon, queue: Boolean = false) {
        if (routeBusy) {
            if (queue) pendingDest = to
            return
        }
        routeBusy = true
        routeError = null
        scope.launch {
            var target = to
            var origin = from
            while (true) {
                val rr = reroute
                routeClient.route(origin, target)
                    .onSuccess { r ->
                        rr.onSuccess()
                        firstRetry.onSuccess()
                        if (destination == target) {
                            val rp = RouteProgress(r)
                            routeProgress = rp
                            route = r
                            progress = rp.at(lastPos ?: origin)
                        }
                    }
                    .onFailure {
                        rr.onFailure()
                        firstRetry.onFailure()
                        if (destination == target) routeError = ROUTE_ERROR
                    }
                val next = pendingDest
                pendingDest = null
                if (next == null || next != destination) break
                target = next
                origin = lastPos ?: break
                routeError = null
            }
            routeBusy = false
        }
    }
    fun cancelRoute() {
        destination = null
        route = null
        routeProgress = null
        progress = null
        routeError = null
        pendingDest = null
        drawGate.reset()
        bridge?.clearRoute()
    }
    // Un fijo viejo no debe dejar una velocidad que ya no es cierta: tras 3 s sin fijos se borra.
    var lastFixAt by remember { mutableStateOf(0L) }
    // Auto 3D: rumbo con el que se dibuja (el de la cámara siguiendo; si no, el del GPS en marcha),
    // nombre de la vía bajo el auto y si la burbuja de velocidad junto al auto está a la vista.
    var carBearing by remember { mutableStateOf(camera[2]) }
    var roadName by remember { mutableStateOf<String?>(null) }
    var bubbleShown by remember { mutableStateOf(false) }
    // Sin fijos (o con el GPS apagado) el auto se oculta: no queda quieto donde ya no está.
    fun hideCar() {
        lastPos?.let {
            if (mapReady) {
                bridge?.setCar(it.lat, it.lon, carBearing, false)
                bridge?.setPuck(it.lat, it.lon, 0.0, null, false)
            }
        }
    }
    LaunchedEffect(speedKmh, bridge, state) {
        if (state == MapLoadState.Ready) bridge?.setSpeed(speedKmh)
    }
    LaunchedEffect(lastFixAt) {
        delay(SPEED_STALE_MS)
        speedKmh = null
        hideCar()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    // El GPS sólo corre con la app visible (STARTED); la navegación en segundo plano vendrá con un
    // servicio en primer plano.
    LaunchedEffect(hasLocation, bridge) {
        if (!hasLocation) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            LocationSource(context).events().collect { ev ->
                when (ev) {
                    is GpsEvent.Enabled -> {
                        gpsOff = !ev.on
                        if (!ev.on) hideCar()
                    }
                    is GpsEvent.Position -> {
                        speedKmh = ev.fix.speedMps?.let { (it * 3.6).roundToInt() }
                        lastFixAt = SystemClock.elapsedRealtime()
                        val cam = if (mapReady) follow.onFix(ev.fix) else null
                        cam?.let { bridge?.setCamera(it.lat, it.lon, it.bearing, it.pitch, it.zoom, 1000) }
                        if ((ev.fix.accM ?: 0.0) <= CameraFollow.MAX_ACC_M) {
                            val pos = LatLon(ev.fix.lat, ev.fix.lon)
                            val gpsBearing = ev.fix.bearingDeg?.takeIf { (ev.fix.speedMps ?: 0.0) > CameraFollow.MIN_TURN_SPEED_MPS }
                            carBearing = cam?.bearing ?: gpsBearing ?: carBearing
                            // Quieto (o sin ruta y sin seguir): punto de ubicación en la posición real.
                            val showPuck = puck.onFix(
                                SystemClock.elapsedRealtime(), ev.fix.speedMps,
                                hasRoute = route != null, following = follow.mode == CameraMode.FOLLOW,
                            )
                            if (mapReady) {
                                bridge?.setCar(pos.lat, pos.lon, carBearing, !showPuck)
                                bridge?.setPuck(pos.lat, pos.lon, ev.fix.accM ?: 0.0, ev.fix.bearingDeg, showPuck)
                            }
                            lastPos = pos
                            val dest = destination
                            val r = route
                            when {
                                dest == null -> Unit
                                // Destino elegido antes de tener ubicación: se pide con el primer fijo.
                                r == null -> if (firstRetry.onFix(ev.fix.tNs)) requestRoute(pos, dest)
                                else -> {
                                    progress = routeProgress?.at(pos)
                                    if (reroute.onFix(ev.fix.tNs, pos, r)) requestRoute(pos, dest)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(bridge) {
        if (bridge == null || webView == null) return@LaunchedEffect
        // La página se carga al suscribirse, así no se pierde el "ready" de map.js. Tras demasiadas
        // muertes del render (error "render") no se carga: espera a «Reintentar».
        bridge.events.onSubscription { if (state is MapLoadState.Loading) webView.loadUrl(MAP_URL) }.collect { (event, detail) ->
            when (event) {
                "ready" -> {
                    drawGate.reset()
                    bubbleShown = false
                    roadName = null
                    val c = camera
                    bridge.init(MapStyle.initJson(sources, prefs.mapSettings, LatLon(c[0], c[1])))
                    bridge.setCamera(c[0], c[1], c[2], c[3], c[4], 0)
                }
                "camera" -> parseCamera(detail)?.let { camera = it }
                // El usuario movió el mapa con el dedo: se deja de seguir al auto.
                "userdrag" -> {
                    follow.mode = CameraMode.FREE
                    mode = CameraMode.FREE
                }
                // Toque largo en el mapa: nuevo destino y ruta desde la posición actual.
                "longpress" -> parseLatLon(detail)?.let { dest ->
                    destination = dest
                    route = null
                    routeProgress = null
                    progress = null
                    routeError = null
                    firstRetry.onSuccess()
                    drawGate.reset()
                    bridge.clearRoute()
                    drawGate.destChanged(dest)
                    bridge.setDestination(dest)
                    lastPos?.let { requestRoute(it, dest, queue = true) }
                }
                "diag" -> diagJs = detail
                "road" -> roadName = roadLabel(detail)
                "bubble" -> bubbleShown = bubbleShownOf(detail)
                "carfail" -> Unit // car.js ya ocultó la burbuja ("bubble" 0): vuelve la velocidad de abajo
                "fps" -> detail.toDoubleOrNull()?.let {
                    fpsMeter.add(it)?.let { r ->
                        FpsResultStore.save(context, fpsMeter.quality, r)
                        fpsResults = fpsResults + (fpsMeter.quality to r)
                    }
                    fpsChip = if (prefs.showFps) fpsMeter.chip(it) else null
                }
                else -> state = mapLoadStateOf(event, detail)
            }
        }
    }

    // Ruta y flecha en el mapa: al llegar una ruta, al cambiar la próxima maniobra y cada vez que el
    // mapa (re)carga (un WebView nuevo empieza sin ruta).
    val nextStep = progress?.let { p -> route?.steps?.getOrNull(p.stepIndex) }
    LaunchedEffect(route, nextStep, destination, state, bridge) {
        if (state != MapLoadState.Ready || bridge == null) return@LaunchedEffect
        if (drawGate.destChanged(destination)) bridge.setDestination(destination)
        val r = route ?: return@LaunchedEffect
        val arrow = nextStep?.takeIf { it.maneuverType != "arrive" }
        if (drawGate.routeChanged(r.coords, arrow?.location, arrow?.bearingAfter)) {
            bridge.setRoute(r.coords, arrow?.location, arrow?.bearingAfter)
        }
    }

    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> {
                    webView?.onResume()
                    permTick++ // quizá volvió de los ajustes con el permiso cambiado
                }
                Lifecycle.Event.ON_PAUSE -> webView?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webView?.destroy()
        }
    }

    Box(Modifier.fillMaxSize().background(NavColors.Background)) {
        if (webView != null) key(webView) { AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize()) }

        when (val s = state) {
            MapLoadState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            MapLoadState.Ready -> Unit
            is MapLoadState.Error -> MapErrorNotice(
                reason = s.reason,
                modifier = Modifier.align(Alignment.Center),
                onRetry = {
                    val rebuild = webView == null || s.reason == "render"
                    state = MapLoadState.Loading
                    if (rebuild) {
                        // WebView nuevo; tras "render" vuelve a permitir 3 reconstrucciones.
                        renderDeaths.reset()
                        generation++
                    } else {
                        webView?.reload()
                    }
                },
            )
        }

        // Tarjeta de la ruta y aviso «Mapa reiniciado» apilados: nunca se tapan entre sí.
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 12.dp, end = 12.dp, top = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (destination != null) {
                // Tras un recálculo fallido sigue valiendo la ruta anterior: su indicación no va en
                // color de aviso; el aviso sólo se ve cuando no hay ruta.
                val showError = route == null && routeError != null
                RouteCard(
                    text = when {
                        route != null && nextStep != null -> Instructions.text(nextStep, progress?.distanceM ?: 0.0)
                        showError -> routeError!!
                        routeBusy || route != null || lastPos != null -> "Calculando ruta…"
                        !hasLocation -> "Activá la ubicación para calcular la ruta"
                        else -> "Esperando tu ubicación…"
                    },
                    distance = if (route != null && nextStep != null) progress?.let { Instructions.distance(it.distanceM) } else null,
                    warn = showError,
                    onCancel = { cancelRoute() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            restartNotice?.let { n ->
                Text(
                    "Mapa reiniciado ($n)",
                    color = NavColors.Text,
                    fontFamily = BarlowCondensed,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .background(Color(0xAA1E1E22), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }

        fpsChip?.let { chip ->
            Text(
                chip,
                color = NavColors.Text,
                fontFamily = BarlowCondensed,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 12.dp, top = 8.dp)
                    .background(Color(0xAA1E1E22), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        Row(
            Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(end = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Diagnóstico",
                color = NavColors.Text,
                fontFamily = BarlowCondensed,
                fontSize = 14.sp,
                modifier = Modifier
                    .background(Color(0xAA1E1E22), RoundedCornerShape(12.dp))
                    .clickable { showDiag = !showDiag }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Text(
                "Calidad",
                color = NavColors.Text,
                fontFamily = BarlowCondensed,
                fontSize = 14.sp,
                modifier = Modifier
                    .background(Color(0xAA1E1E22), RoundedCornerShape(12.dp))
                    .clickable { showSheet = true }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        if (showDiag) {
            DiagnosticPanel(
                text = diagText,
                toggles = listOf(
                    DiagToggle("Relieve 3D", dTerrain) { dTerrain = it; bridge?.diagSet("terrain", it) },
                    DiagToggle("Cielo", dSky) { dSky = it; bridge?.diagSet("sky", it) },
                    DiagToggle("Edificios 3D", dBuildings) { dBuildings = it; bridge?.diagSet("buildings", it) },
                    DiagToggle("Sombreado", dShade) { dShade = it; bridge?.diagSet("hillshade", it) },
                    DiagToggle("WebView en software", dSoftware) {
                        dSoftware = it
                        webView?.setLayerType(if (it) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_HARDWARE, null)
                    },
                ),
                onRepaint = { bridge?.diagRepaint() },
                onCopy = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("diagnostico", diagText))
                },
                onClose = { showDiag = false },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        if (showSheet) {
            QualitySheet(
                prefs = prefs,
                results = fpsResults,
                onChange = {
                    prefs = it
                    PrefsStore.save(context, it)
                },
                onDismiss = { showSheet = false },
            )
        }

        // Espacio propio para la atribución (abajo, 2-3 líneas con ruta): los controles quedan encima
        // y la píldora de la vía encima de ellos, sin pisarse en pantallas de 360 dp.
        val routing = route != null
        val controlsBottom = (if (routing) 84 else 48).dp
        val speedBox = speedBoxVisible(hasLocation, bubbleShown)
        // Con el auto 3D a la vista la velocidad va en la burbuja junto al auto (car.js); si no, aquí abajo.
        if (speedBox) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 16.dp, bottom = controlsBottom)
                    .background(Color(0xAA1E1E22), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(speedKmh?.toString() ?: "—", color = NavColors.Text, fontFamily = BarlowCondensed, fontWeight = FontWeight.Bold, fontSize = 56.sp)
                Text("km/h", color = NavColors.TextDim, fontFamily = BarlowCondensed, fontSize = 16.sp)
            }
        }

        if (gpsOff && hasLocation) {
            Text(
                "GPS apagado",
                color = NavColors.Bg,
                fontFamily = BarlowCondensed,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 8.dp)
                    .background(NavColors.Warn, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }

        if (!hasLocation || mode == CameraMode.FREE) {
            Button(
                onClick = {
                    when {
                        hasLocation -> {
                            mode = CameraMode.FOLLOW
                            val t = follow.recenter()
                            if (t != null && mapReady) bridge?.setCamera(t.lat, t.lon, t.bearing, t.pitch, t.zoom, 500)
                        }
                        locationUi.opensSettings -> openAppSettings(context)
                        else -> permissionLauncher.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(end = 16.dp, bottom = controlsBottom),
            ) { Text(if (hasLocation) "Centrar" else locationUi.label) }
        }

        // Nombre de la vía bajo el auto: píldora abajo al centro, por encima de los botones.
        roadName?.let { name ->
            Text(
                name,
                color = NavColors.Text,
                fontFamily = BarlowCondensed,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 24.dp, end = 24.dp, bottom = controlsBottom + (if (speedBox) 108 else 52).dp)
                    .widthIn(max = 320.dp)
                    .background(NavColors.Panel, RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        // Con una ruta en pantalla, la política del servidor de rutas pide nombrarlo y ofrecer el
        // enlace para corregir el mapa (se abre en el navegador, nunca en el WebView).
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (routing) {
                Text(
                    "Corregí el mapa",
                    color = NavColors.PurpleText,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .background(Color(0xAA1E1E22), RoundedCornerShape(6.dp))
                        .clickable { openInBrowser(context, Attribution.FIX_THE_MAP_URL) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Text(
                text = Attribution.text(routing),
                color = NavColors.Text,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(Color(0xAA1E1E22), RoundedCornerShape(6.dp))
                    .clickable { openInBrowser(context, Attribution.URL) }
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

/** Tarjeta de la próxima indicación (o del estado del pedido) con «✕» para borrar la ruta. */
@Composable
private fun RouteCard(text: String, distance: String?, warn: Boolean, onCancel: () -> Unit, modifier: Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(NavColors.Panel, RoundedCornerShape(14.dp))
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (distance != null) {
                Text(distance, color = NavColors.PurpleText, fontFamily = BarlowCondensed, fontWeight = FontWeight.Bold, fontSize = 30.sp)
            }
            Text(
                text,
                color = if (warn) NavColors.Warn else NavColors.Text,
                fontFamily = BarlowCondensed,
                fontWeight = FontWeight.SemiBold,
                fontSize = 22.sp,
                maxLines = 2,
            )
        }
        Text(
            "✕",
            color = NavColors.TextDim,
            fontSize = 22.sp,
            modifier = Modifier
                .clickable(onClick = onCancel)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/** Error del mapa: el texto depende del motivo ([errorTextOf]) y el motivo crudo va en chico. */
@Composable
private fun MapErrorNotice(reason: String, modifier: Modifier, onRetry: () -> Unit) {
    val text = errorTextOf(reason)
    Column(
        modifier = modifier
            .padding(24.dp)
            .background(NavColors.Surface, RoundedCornerShape(12.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text.message,
            color = NavColors.Text,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text.detail,
            color = NavColors.TextDim,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = onRetry) { Text("Reintentar") }
    }
}

private fun currentLocationUi(context: Context, askedBefore: Boolean): LocationUi {
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val activity = context as? Activity
    val rationale = activity?.let {
        ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.ACCESS_FINE_LOCATION)
    } ?: false
    return locationUiOf(
        fine = granted(Manifest.permission.ACCESS_FINE_LOCATION),
        coarse = granted(Manifest.permission.ACCESS_COARSE_LOCATION),
        askedBefore = askedBefore,
        rationale = rationale,
    )
}

/** Ajustes de la app, para cuando el sistema ya no vuelve a pedir el permiso. */
private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}

/** "lat,lon" del toque largo de map.js; null si no son 2 números válidos. */
private fun parseLatLon(detail: String): LatLon? {
    val parts = detail.split(',').mapNotNull { it.trim().toDoubleOrNull() }
    if (parts.size != 2 || !parts.all { it.isFinite() }) return null
    return if (parts[0] in -90.0..90.0 && parts[1] in -180.0..180.0) LatLon(parts[0], parts[1]) else null
}

/** "lat,lon,bearing,pitch,zoom" de map.js; null si no son 5 números. */
private fun parseCamera(detail: String): DoubleArray? {
    val parts = detail.split(',').mapNotNull { it.trim().toDoubleOrNull() }
    return if (parts.size == 5 && parts.all { it.isFinite() }) parts.toDoubleArray() else null
}

/** Abre un enlace en el navegador del teléfono, nunca dentro del WebView del mapa. */
private fun openInBrowser(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Sin navegador instalado: no hay nada que abrir.
    }
}

/** Lanza si el teléfono no puede crear un WebView (por ejemplo, el WebView del sistema se está actualizando). */
@SuppressLint("SetJavaScriptEnabled")
private fun createMapWebView(context: Context, consoleLog: ConsoleLog, onRenderGone: () -> Unit): WebView {
    val assetLoader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()
    return WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        // Todas las peticiones del mapa (estilo, teselas, relieve) salen con este User-Agent.
        settings.userAgentString = UserAgent.of(BuildConfig.CONTACT_EMAIL, BuildConfig.VERSION_NAME)
        setBackgroundColor(android.graphics.Color.parseColor("#26262B"))
        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                consoleLog.add(ConsoleLine(m.messageLevel().name, m.message(), m.lineNumber()))
                return false
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                assetLoader.shouldInterceptRequest(request.url)

            // El WebView sólo muestra nuestras páginas; cualquier otro enlace va al navegador.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == WebViewAssetLoader.DEFAULT_DOMAIN && request.url.scheme == "https") return false
                if (request.hasGesture()) openInBrowser(view.context, request.url.toString())
                return true
            }

            // Si muere el proceso de render, este WebView ya no sirve: onRenderGone cambia la
            // generación, Compose lo quita de la pantalla y lo destruye (onDispose) y crea otro.
            // Devolver true evita que se cierre la app.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                onRenderGone()
                return true
            }
        }
    }
}
