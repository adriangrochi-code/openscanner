package com.tisma.nav.follow

import com.tisma.nav.map.MapSettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

enum class CameraMode { FREE, FOLLOW }

/** Una posición del GPS. `tNs` es el reloj monótono (elapsedRealtimeNanos). */
data class Fix(
    val tNs: Long,
    val lat: Double,
    val lon: Double,
    val speedMps: Double?,
    val bearingDeg: Double?,
    val accM: Double?,
)

data class CameraTarget(val lat: Double, val lon: Double, val bearing: Double, val pitch: Double, val zoom: Double)

/**
 * Decide hacia dónde mira la cámara que sigue al auto. Puro (sin Android) para probarlo en la JVM.
 *
 * El adelanto del 30 % se hace desplazando el centro de la cámara por delante del auto, a lo largo
 * del rumbo, una distancia en metros proporcional al zoom (un 30 % de una pantalla de [SCREEN_PX]
 * píxeles CSS a ese zoom): así el auto queda en el tercio inferior de la pantalla.
 */
class CameraFollow(private val settings: MapSettings, private val initialBearing: Double = 0.0) {
    var mode: CameraMode = CameraMode.FOLLOW

    private var bearing: Double? = null
    private var lastT: Long = 0L
    private var zoom: Double = ZOOM_NEAR
    private var lastFix: Fix? = null

    /** Cámara para este fijo: null en FREE o si el fijo es poco fiable (precisión peor que 30 m). */
    fun onFix(f: Fix): CameraTarget? {
        if ((f.accM ?: 0.0) > MAX_ACC_M) return null
        lastFix = f
        if (mode == CameraMode.FREE) return null

        val speed = f.speedMps ?: 0.0
        val target = f.bearingDeg
        if (speed > MIN_TURN_SPEED_MPS && target != null) {
            val prev = bearing
            bearing = if (prev == null) norm(target) else {
                val dt = ((f.tNs - lastT) / 1e9).coerceAtLeast(0.0)
                val alpha = 1.0 - exp(-dt / TAU_S)
                norm(prev + shortestDelta(prev, target) * alpha)
            }
        }
        lastT = f.tNs
        zoom = zoomFor(speed * 3.6)
        val b = bearing ?: norm(initialBearing)

        val metersAhead = AHEAD_FRACTION * SCREEN_PX * metersPerPixel(f.lat, zoom)
        val rad = Math.toRadians(b)
        val dLat = metersAhead * cos(rad) / METERS_PER_DEG
        val dLon = metersAhead * kotlin.math.sin(rad) / (METERS_PER_DEG * cos(Math.toRadians(f.lat)).coerceAtLeast(0.01))
        return CameraTarget(f.lat + dLat, f.lon + dLon, b, min(MAX_PITCH, settings.maxPitch), zoom)
    }

    /** Vuelve a FOLLOW y devuelve la cámara del último fijo bueno (null si aún no hubo ninguno). */
    fun recenter(): CameraTarget? {
        mode = CameraMode.FOLLOW
        return lastFix?.let { onFix(it) }
    }

    companion object {
        const val MAX_ACC_M = 30.0
        const val MIN_TURN_SPEED_MPS = 2.0
        const val TAU_S = 0.8
        const val MAX_PITCH = 60.0
        const val ZOOM_NEAR = 17.0
        const val ZOOM_FAR = 15.0
        const val AHEAD_FRACTION = 0.30
        const val SCREEN_PX = 700.0
        private const val METERS_PER_DEG = 111_320.0

        /** 17 bajo 30 km/h, 15 sobre 90 km/h, lineal entre medio. */
        fun zoomFor(kmh: Double): Double {
            val t = ((kmh - 30.0) / 60.0).coerceIn(0.0, 1.0)
            return ZOOM_NEAR + (ZOOM_FAR - ZOOM_NEAR) * t
        }

        /** Metros por píxel CSS en MapLibre (teselas de 512 px). */
        fun metersPerPixel(lat: Double, zoom: Double): Double =
            2 * PI * 6_378_137.0 * cos(Math.toRadians(lat)) / (512.0 * 2.0.pow(zoom))

        private fun norm(a: Double): Double = ((a % 360.0) + 360.0) % 360.0

        /** Giro firmado más corto de `from` a `to`, en (-180, 180]. */
        private fun shortestDelta(from: Double, to: Double): Double {
            val d = ((to - from) % 360.0 + 540.0) % 360.0 - 180.0
            return d
        }
    }
}
