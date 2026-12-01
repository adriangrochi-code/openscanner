package com.tisma.nav.route

import com.tisma.nav.map.LatLon

/**
 * Decide cuándo pedir una ruta nueva: más de [OFF_M] metros fuera de la ruta durante al menos
 * [OFF_NS] seguidos, y nunca antes de [MIN_GAP_NS] desde el pedido anterior (≤ 1 pedido por segundo,
 * la política del servidor público de OSRM). Puro, para probarlo en la JVM.
 */
class Reroute {
    private var offSince: Long? = null
    private var lastRequest: Long? = null

    /** `tNs` es el reloj monótono del fijo. true = pedir ruta nueva. */
    fun onFix(tNs: Long, pos: LatLon, route: Route): Boolean {
        if (Geo.distanceToLine(pos, route.coords) <= OFF_M) {
            offSince = null
            return false
        }
        val since = offSince ?: tNs.also { offSince = it }
        if (tNs - since < OFF_NS) return false
        val last = lastRequest
        if (last != null && tNs - last < MIN_GAP_NS) return false
        lastRequest = tNs
        return true
    }

    companion object {
        const val OFF_M = 40.0
        const val OFF_NS = 5_000_000_000L
        const val MIN_GAP_NS = 1_000_000_000L
    }
}
