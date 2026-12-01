package com.tisma.nav.map

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.Locale

/**
 * Puente tipado Kotlin ↔ map.js. Hacia JS llama a las funciones globales `init`, `setCamera` y
 * `applySettings`; desde JS recibe `NavBridge.post(evento, detalle)` en [events]
 * ("ready", "loaded", "error", "fps", "camera", "userdrag"; ver la cabecera de map.js).
 */
class MapBridge(private val webView: WebView) {
    private val _events = MutableSharedFlow<Pair<String, String>>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<Pair<String, String>> = _events.asSharedFlow()

    init {
        attach()
    }

    // Sólo se expone el método post: la página es nuestra (assets), servida por WebViewAssetLoader.
    @SuppressLint("JavascriptInterface")
    private fun attach() {
        webView.addJavascriptInterface(JsReceiver(), JS_NAME)
    }

    private inner class JsReceiver {
        @JavascriptInterface
        fun post(event: String?, detail: String?) {
            _events.tryEmit((event ?: "") to (detail ?: ""))
        }
    }

    /** `json` es el objeto de [MapStyle.initJson]. */
    fun init(json: String) = run("init($json)")

    fun setCamera(lat: Double, lon: Double, bearing: Double, pitch: Double, zoom: Double, durationMs: Int) =
        run("setCamera(${n(lat)},${n(lon)},${n(bearing)},${n(pitch)},${n(zoom)},$durationMs)")

    fun applySettings(s: MapSettings) = run("applySettings(${MapStyle.settingsJson(s)})")

    // Diagnóstico (temporal): el informe vuelve por el evento "diag".
    fun requestDiag() = run("diagReport()")

    fun diagSet(name: String, on: Boolean) = run("diagSet('$name',$on)")

    fun diagRepaint() = run("diagRepaint()")

    // evaluateJavascript debe llamarse en el hilo principal; post lo asegura desde cualquier hilo.
    private fun run(script: String) {
        webView.post { webView.evaluateJavascript(script, null) }
    }

    /** Números con punto decimal sea cual sea el idioma del teléfono. */
    private fun n(d: Double): String = if (d.isFinite()) String.format(Locale.ROOT, "%.7f", d) else "0"

    companion object {
        const val JS_NAME = "NavBridge"
    }
}
