package com.tisma.kart.laps

import kotlin.math.cos

/** Punto en el plano local: metros al este y al norte del origen. */
data class P2(val e: Double, val n: Double)

/**
 * Plano tangente local (equirectangular) centrado en [lat0]/[lon0]. De sobra preciso para un circuito
 * (error < 1 cm a 2 km del origen). Sin android.*.
 */
class LocalFrame(val lat0: Double, val lon0: Double) {
    private val mPerDegLat = Math.toRadians(1.0) * EARTH_R
    private val mPerDegLon = mPerDegLat * cos(Math.toRadians(lat0))

    fun toLocal(lat: Double, lon: Double): P2 = P2((lon - lon0) * mPerDegLon, (lat - lat0) * mPerDegLat)

    fun toLatLon(p: P2): Pair<Double, Double> = Pair(lat0 + p.n / mPerDegLat, lon0 + p.e / mPerDegLon)

    companion object {
        const val EARTH_R = 6_371_000.0
    }
}
