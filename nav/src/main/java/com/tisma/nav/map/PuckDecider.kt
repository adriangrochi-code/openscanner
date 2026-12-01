package com.tisma.nav.map

/**
 * «¿Dónde estoy?»: decide si se dibuja el punto de ubicación (como Google Maps) en vez del auto 3D.
 * Punto si el usuario está quieto (menos de [STILL_MPS] durante más de [STILL_MS]) o si no hay ruta
 * y la cámara no lo sigue. Al volver a moverse vuelve el auto. `tMs` es un reloj monótono.
 */
class PuckDecider {
    private var movingAt: Long? = null // último fijo en marcha
    private var stillSince: Long? = null

    fun onFix(tMs: Long, speedMps: Double?, hasRoute: Boolean, following: Boolean): Boolean {
        val moving = (speedMps ?: 0.0) >= STILL_MPS
        if (moving) {
            movingAt = tMs
            stillSince = null
        } else if (stillSince == null) {
            stillSince = if (movingAt == null) tMs - STILL_MS - 1 else tMs
        }
        if (!hasRoute && !following) return true
        val since = stillSince ?: return false
        return tMs - since > STILL_MS
    }

    companion object {
        const val STILL_MPS = 1.5
        const val STILL_MS = 3000L
    }
}
