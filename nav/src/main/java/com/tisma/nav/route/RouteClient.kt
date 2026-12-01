package com.tisma.nav.route

import com.tisma.nav.map.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Pide rutas al servidor público de OSRM (`baseUrl` de sources.json, termina en "/"). Respeta su
 * política: como mucho un pedido por segundo y un User-Agent que identifica la app (el mismo del
 * mapa). La red corre en Dispatchers.IO, nunca en el hilo principal.
 *
 * El tope de 1 pedido/s es de todo el proceso (vive en el companion, con reloj monótono): recrear la
 * pantalla o el cliente no lo reinicia. La app usa una sola instancia, [shared].
 */
class RouteClient(private val baseUrl: String, private val userAgent: String) {

    suspend fun route(from: LatLon, to: LatLon): Result<Route> = withContext(Dispatchers.IO) {
        runCatching {
            if (baseUrl.isEmpty()) throw IOException("sin servicio de rutas")
            gate.withLock {
                val last = lastAtNs
                if (last != null) {
                    val waitMs = (last + MIN_GAP_MS * 1_000_000 - System.nanoTime()) / 1_000_000
                    if (waitMs > 0) delay(waitMs)
                }
                lastAtNs = System.nanoTime()
                val body = get(URL(baseUrl + path(from, to)))
                RouteParse.fromOsrm(body) ?: throw IOException("respuesta sin ruta")
            }
        }
    }

    private fun get(url: URL): String {
        val c = url.openConnection() as HttpURLConnection
        try {
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.setRequestProperty("User-Agent", userAgent)
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            // OSRM responde 400 con JSON ("NoRoute", ...): RouteParse lo convierte en error.
            val stream = if (code in 200..299) c.inputStream else c.errorStream ?: throw IOException("HTTP $code")
            return stream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        private const val MIN_GAP_MS = 1000L

        // Compartidos por todo el proceso. System.nanoTime es monótono (no salta con la hora).
        private val gate = Mutex()
        private var lastAtNs: Long? = null
        @Volatile private var instance: RouteClient? = null

        /** Cliente único del proceso (sobrevive a la recreación de la actividad). */
        fun shared(baseUrl: String, userAgent: String): RouteClient =
            instance ?: synchronized(this) {
                instance ?: RouteClient(baseUrl, userAgent).also { instance = it }
            }
        private const val TIMEOUT_MS = 15_000

        /** "lon,lat;lon,lat?overview=full&geometries=geojson&steps=true", con punto decimal siempre. */
        fun path(from: LatLon, to: LatLon): String {
            fun p(x: LatLon) = String.format(Locale.ROOT, "%.6f,%.6f", x.lon, x.lat)
            return "${p(from)};${p(to)}?overview=full&geometries=geojson&steps=true"
        }
    }
}
