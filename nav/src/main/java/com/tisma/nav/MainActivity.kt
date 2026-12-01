package com.tisma.nav

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import com.tisma.nav.follow.CameraFollow
import com.tisma.nav.follow.CameraMode
import com.tisma.nav.follow.LocationSource
import com.tisma.nav.map.LatLon
import com.tisma.nav.map.MapBridge
import com.tisma.nav.map.MapLoadState
import com.tisma.nav.map.MapSettings
import com.tisma.nav.map.MapStyle
import com.tisma.nav.map.UserAgent
import com.tisma.nav.map.loadSources
import com.tisma.nav.map.mapLoadStateOf
import com.tisma.nav.ui.BarlowCondensed
import com.tisma.nav.ui.NavColors
import com.tisma.nav.ui.NavTheme
import kotlinx.coroutines.flow.onSubscription
import kotlin.math.roundToInt

/** Atribución exigida por los datos; siempre visible sobre el mapa y abre [ATTRIBUTION_URL]. */
const val ATTRIBUTION = "© OpenStreetMap · © OpenMapTiles · OpenFreeMap · Mapzen/AWS Terrain Tiles"
const val ATTRIBUTION_URL = "https://www.openstreetmap.org/copyright"

/** Página del mapa, servida desde assets por WebViewAssetLoader (dominio seguro de Android). */
private const val MAP_URL = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/map/index.html"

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
    // guardada vuelve con el "ready" de la página nueva.
    var generation by remember { mutableIntStateOf(0) }
    val webView = remember(generation) {
        createMapWebView(context, onRenderGone = {
            state = MapLoadState.Loading
            generation++
        })
    }
    val bridge = remember(webView) { MapBridge(webView) }
    val sources = remember { loadSources(context) }
    // La cámara sobrevive a la recreación de la actividad (al girar no se recrea: configChanges).
    var camera by rememberSaveable { mutableStateOf(DEFAULT_CAMERA) }

    // Seguimiento del auto: sin permiso de ubicación queda en FREE y se ofrece «Activar ubicación».
    val follow = remember { CameraFollow(MapSettings()) }
    var mode by remember { mutableStateOf(CameraMode.FREE) }
    var speedKmh by remember { mutableStateOf<Int?>(null) }
    var hasLocation by remember { mutableStateOf(hasLocationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasLocation = hasLocationPermission(context)
    }
    LaunchedEffect(hasLocation) {
        follow.mode = if (hasLocation) CameraMode.FOLLOW else CameraMode.FREE
        mode = follow.mode
    }
    LaunchedEffect(hasLocation, bridge) {
        if (!hasLocation) return@LaunchedEffect
        LocationSource(context).fixes().collect { fix ->
            speedKmh = fix.speedMps?.let { (it * 3.6).roundToInt() }
            follow.onFix(fix)?.let { bridge.setCamera(it.lat, it.lon, it.bearing, it.pitch, it.zoom, 1000) }
        }
    }

    LaunchedEffect(bridge) {
        // La página se carga al suscribirse, así no se pierde el "ready" de map.js.
        bridge.events.onSubscription { webView.loadUrl(MAP_URL) }.collect { (event, detail) ->
            when (event) {
                "ready" -> {
                    val c = camera
                    bridge.init(MapStyle.initJson(sources, MapSettings(), LatLon(c[0], c[1])))
                    bridge.setCamera(c[0], c[1], c[2], c[3], c[4], 0)
                }
                "camera" -> parseCamera(detail)?.let { camera = it }
                // El usuario movió el mapa con el dedo: se deja de seguir al auto.
                "userdrag" -> {
                    follow.mode = CameraMode.FREE
                    mode = CameraMode.FREE
                }
                "fps" -> Unit // El medidor en pantalla llega con los ajustes de calidad.
                else -> state = mapLoadStateOf(event, detail)
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> webView.onResume()
                Lifecycle.Event.ON_PAUSE -> webView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webView.destroy()
        }
    }

    Box(Modifier.fillMaxSize().background(NavColors.Background)) {
        key(webView) { AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize()) }

        when (val s = state) {
            MapLoadState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            MapLoadState.Ready -> Unit
            is MapLoadState.Error -> OfflineNotice(
                modifier = Modifier.align(Alignment.Center),
                onRetry = {
                    state = MapLoadState.Loading
                    webView.reload()
                },
            )
        }

        speedKmh?.let {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 16.dp, bottom = 28.dp)
                    .background(Color(0xAA0B0D10), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text("$it", color = NavColors.Text, fontFamily = BarlowCondensed, fontWeight = FontWeight.Bold, fontSize = 56.sp)
                Text("km/h", color = NavColors.Secondary, fontFamily = BarlowCondensed, fontSize = 16.sp)
            }
        }

        if (!hasLocation || mode == CameraMode.FREE) {
            Button(
                onClick = {
                    if (hasLocation) {
                        follow.mode = CameraMode.FOLLOW
                        mode = CameraMode.FOLLOW
                    } else {
                        permissionLauncher.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(end = 16.dp, bottom = 28.dp),
            ) { Text(if (hasLocation) "Centrar" else "Activar ubicación") }
        }

        Text(
            text = ATTRIBUTION,
            color = NavColors.Text,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 4.dp)
                .background(Color(0xAA0B0D10), RoundedCornerShape(6.dp))
                .clickable { openInBrowser(context, ATTRIBUTION_URL) }
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun OfflineNotice(modifier: Modifier, onRetry: () -> Unit) {
    Column(
        modifier = modifier
            .padding(24.dp)
            .background(NavColors.Surface, RoundedCornerShape(12.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Sin conexión: el mapa necesita internet",
            color = NavColors.Text,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = onRetry) { Text("Reintentar") }
    }
}

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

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

@SuppressLint("SetJavaScriptEnabled")
private fun createMapWebView(context: Context, onRenderGone: () -> Unit): WebView {
    val assetLoader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .build()
    return WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        // Todas las peticiones del mapa (estilo, teselas, relieve) salen con este User-Agent.
        settings.userAgentString = UserAgent.of(BuildConfig.CONTACT_EMAIL)
        setBackgroundColor(android.graphics.Color.parseColor("#0B0D10"))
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
