package com.tisma.nav.route

import com.tisma.nav.map.LatLon

/**
 * Decide cuándo pedir una ruta nueva: más de [OFF_M] metros fuera de la ruta durante al menos
 * [OFF_NS] seguidos, y nunca antes de [MIN_GAP_NS] desde el pedido anterior (≤ 1 pedido por segundo,
 * la política del servidor público de OSRM). Tras pedidos fallidos seguidos la espera crece
 * (2 s, 4 s, 8 s… hasta [MAX_BACKOFF_S]) para no insistir contra un servidor caído o sin red; quien
 * pide avisa con [onFailure] / [onSuccess]. Puro, para probarlo en la JVM.
 */
class Reroute {
    private var offSince: Long? = null
    private var lastRequest: Long? = null
    private var failures = 0

    /** El último pedido falló: el próximo espera el doble (como mucho [MAX_BACKOFF_S]). */
    fun onFailure() {
        failures++
    }

    /** El último pedido salió bien: vuelve la espera mínima de 1 s. */
    fun onSuccess() {
        failures = 0
    }

    /** `tNs` es el reloj monótono del fijo. true = pedir ruta nueva. */
    fun onFix(tNs: Long, pos: LatLon, route: Route): Boolean {
        if (Geo.distanceToLine(pos, route.coords) <= OFF_M) {
            offSince = null
            return false
        }
        val since = offSince ?: tNs.also { offSince = it }
        if (tNs - since < OFF_NS) return false
        val last = lastRequest
        if (last != null && tNs - last < (backoffS(failures) * 1e9).toLong()) return false
        lastRequest = tNs
        return true
    }

    companion object {
        const val OFF_M = 40.0
        const val OFF_NS = 5_000_000_000L
        const val MIN_GAP_NS = 1_000_000_000L
        const val MAX_BACKOFF_S = 30.0

        /** Espera mínima entre pedidos tras `failures` fallos seguidos: 1 s, 2 s, 4 s, 8 s… tope 30 s. */
        fun backoffS(failures: Int): Double =
            if (failures <= 0) MIN_GAP_NS / 1e9 else Math.pow(2.0, minOf(failures, 10).toDouble()).coerceAtMost(MAX_BACKOFF_S)
    }
}
