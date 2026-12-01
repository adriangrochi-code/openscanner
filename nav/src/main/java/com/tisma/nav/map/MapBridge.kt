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
 * ("ready", "loaded", "error", "fps", "camera", "userdrag", "longpress"; ver la cabecera de map.js;
 * "road" y "carfail" vienen de car.js).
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

    /**
     * Dibuja la ruta (brillo violeta y núcleo, bajo los textos) y la flecha de la próxima maniobra en
     * `nextManeuver`, orientada a `bearingDeg` (grados desde el norte). Sin maniobra, sin flecha.
     */
    fun setRoute(coords: List<LatLon>, nextManeuver: LatLon?, bearingDeg: Double?) {
        val line = coords.joinToString(",", "[", "]") { "[${n(it.lon)},${n(it.lat)}]" }
        val arrow = nextManeuver?.let { "[${n(it.lon)},${n(it.lat)}]" } ?: "null"
        run("setRoute($line,$arrow,${bearingDeg?.let { n(it) } ?: "0"})")
    }

    /** Borra la ruta, la flecha y el pin del destino. */
    fun clearRoute() = run("clearRoute()")

    /** Pin violeta del destino; null lo quita. */
    fun setDestination(p: LatLon?) =
        run(if (p == null) "setDestination(null)" else "setDestination([${n(p.lon)},${n(p.lat)}])")

    /**
     * Auto 3D en la posición del GPS, girado a `bearingDeg` (el rumbo de la cámara); se desliza 1 s
     * desde donde estaba. `visible` false lo oculta (sin fijo bueno). También fija el punto donde
     * car.js busca el nombre de la vía (evento "road").
     */
    fun setCar(lat: Double, lon: Double, bearingDeg: Double, visible: Boolean) =
        run("setCar(${n(lat)},${n(lon)},${n(bearingDeg)},$visible)")

    /**
     * Punto de ubicación («¿dónde estoy?») en vez del auto con el usuario quieto: círculo de
     * precisión de `accM` metros y cono hacia `headingDeg` (null sin cono). `visible` false lo quita.
     */
    fun setPuck(lat: Double, lon: Double, accM: Double, headingDeg: Double?, visible: Boolean) =
        run("setPuck(${n(lat)},${n(lon)},${n(accM)},${headingDeg?.let { n(it) } ?: "null"},$visible)")

    /** Velocidad de la burbuja junto al auto, en km/h; null muestra «—». */
    fun setSpeed(kmh: Int?) = run("setSpeed(${kmh ?: "null"})")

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
