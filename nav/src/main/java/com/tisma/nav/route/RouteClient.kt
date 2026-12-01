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
 */
class RouteClient(private val baseUrl: String, private val userAgent: String) {
    private val gate = Mutex()
    private var lastAtMs = 0L

    suspend fun route(from: LatLon, to: LatLon): Result<Route> = withContext(Dispatchers.IO) {
        runCatching {
            if (baseUrl.isEmpty()) throw IOException("sin servicio de rutas")
            gate.withLock {
                val wait = lastAtMs + MIN_GAP_MS - System.currentTimeMillis()
                if (wait > 0) delay(wait)
                lastAtMs = System.currentTimeMillis()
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
        private const val TIMEOUT_MS = 15_000

        /** "lon,lat;lon,lat?overview=full&geometries=geojson&steps=true", con punto decimal siempre. */
        fun path(from: LatLon, to: LatLon): String {
            fun p(x: LatLon) = String.format(Locale.ROOT, "%.6f,%.6f", x.lon, x.lat)
            return "${p(from)};${p(to)}?overview=full&geometries=geojson&steps=true"
        }
    }
}
