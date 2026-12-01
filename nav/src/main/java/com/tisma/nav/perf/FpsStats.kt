package com.tisma.nav.perf

import com.tisma.nav.map.MapSettings
import kotlin.math.ceil

/**
 * Estadística de fluidez sobre las últimas [windowS] muestras (map.js manda una por segundo, así que
 * la ventana son segundos). Puro, sin Android, para probarlo en la JVM.
 */
class FpsStats(private val windowS: Int = 30) {
    private val samples = ArrayDeque<Double>()

    val count: Int get() = samples.size

    fun add(fps: Double) {
        if (!fps.isFinite() || fps < 0) return
        samples.addLast(fps)
        while (samples.size > windowS) samples.removeFirst()
    }

    /** Borra todas las muestras. */
    fun clear() = samples.clear()

    /** Mediana. 0 sin muestras. */
    val p50: Double get() = percentile(0.5)

    /** Percentil 10 (rango más cercano): lo que se ve en los peores momentos. 0 sin muestras. */
    val p10: Double get() = percentile(0.1)

    /** «Fluido» si el p10 llega a 30 fps, «Aceptable» si llega a 20, si no «Lento». */
    val verdict: String
        get() = when {
            p10 >= 30.0 -> "Fluido"
            p10 >= 20.0 -> "Aceptable"
            else -> "Lento"
        }

    private fun percentile(p: Double): Double {
        if (samples.isEmpty()) return 0.0
        val sorted = samples.sorted()
        val rank = ceil(p * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}

/** Calidad del mapa: cada nivel es un juego de [MapSettings] que se aplica sin recargar. BAJA apaga el auto 3D. */
enum class Quality(val settings: MapSettings) {
    ALTA(MapSettings(pixelRatio = 2.0)),
    MEDIA(MapSettings(exaggeration = 1.2, maxPitch = 60.0, pixelRatio = 1.6)),
    BAJA(MapSettings(exaggeration = 1.0, maxPitch = 50.0, buildings3d = false, pixelRatio = 1.25, car3d = false)),
}
