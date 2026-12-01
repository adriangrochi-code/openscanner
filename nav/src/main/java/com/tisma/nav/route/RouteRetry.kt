package com.tisma.nav.route

/**
 * Reintento del primer pedido de ruta (destino elegido y sin ruta aún): con cada fijo pregunta si
 * toca pedir. Sin fallos pide siempre (quien llama ya descarta si hay otro pedido en curso); tras
 * fallos seguidos espera lo mismo que el reroute ([Reroute.backoffS]: 2, 4, 8… hasta 30 s).
 */
class RouteRetry {
    private var failures = 0
    private var lastAttempt: Long? = null

    fun onFailure() {
        failures++
    }

    fun onSuccess() {
        failures = 0
        lastAttempt = null
    }

    /** `tNs` es el reloj monótono del fijo. true = pedir la ruta ahora. */
    fun onFix(tNs: Long): Boolean {
        if (failures == 0) return true
        val last = lastAttempt
        if (last != null && tNs - last < (Reroute.backoffS(failures) * 1e9).toLong()) return false
        lastAttempt = tNs
        return true
    }
}
