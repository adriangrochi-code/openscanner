package com.tisma.nav

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import com.tisma.nav.map.MapBridge
import com.tisma.nav.map.MapLoadState
import com.tisma.nav.map.MapSettings
import com.tisma.nav.map.MapStyle
import com.tisma.nav.map.UserAgent
import com.tisma.nav.map.loadSources
import com.tisma.nav.map.mapLoadStateOf
import com.tisma.nav.ui.NavColors
import com.tisma.nav.ui.NavTheme
import kotlinx.coroutines.flow.onSubscription

/** Atribución exigida por los datos; siempre visible sobre el mapa. */
const val ATTRIBUTION = "© OpenStreetMap · OpenFreeMap · Mapzen/AWS Terrain Tiles"

/** Página del mapa, servida desde assets por WebViewAssetLoader (dominio seguro de Android). */
private const val MAP_URL = "https://${WebViewAssetLoader.DEFAULT_DOMAIN}/assets/map/index.html"

/** Cámara inicial: lat, lon, rumbo, inclinación, zoom (Santiago, con cordillera de fondo). */
private val DEFAULT_CAMERA = doubleArrayOf(-33.4378, -70.6505, 0.0, 60.0, 14.0)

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
    val webView = remember { createMapWebView(context) }
    val bridge = remember { MapBridge(webView) }
    val initJson = remember { MapStyle.initJson(loadSources(context), MapSettings()) }
    var state by remember { mutableStateOf<MapLoadState>(MapLoadState.Loading) }
    // La cámara sobrevive a la recreación de la actividad (al girar no se recrea: configChanges).
    var camera by rememberSaveable { mutableStateOf(DEFAULT_CAMERA) }

    LaunchedEffect(bridge) {
        // La página se carga al suscribirse, así no se pierde el "ready" de map.js.
        bridge.events.onSubscription { webView.loadUrl(MAP_URL) }.collect { (event, detail) ->
            when (event) {
                "ready" -> {
                    bridge.init(initJson)
                    val c = camera
                    bridge.setCamera(c[0], c[1], c[2], c[3], c[4], 0)
                }
                "camera" -> parseCamera(detail)?.let { camera = it }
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
        AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())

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

/** "lat,lon,bearing,pitch,zoom" de map.js; null si no son 5 números. */
private fun parseCamera(detail: String): DoubleArray? {
    val parts = detail.split(',').mapNotNull { it.trim().toDoubleOrNull() }
    return if (parts.size == 5 && parts.all { it.isFinite() }) parts.toDoubleArray() else null
}

@SuppressLint("SetJavaScriptEnabled")
private fun createMapWebView(context: Context): WebView {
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
        }
    }
}
