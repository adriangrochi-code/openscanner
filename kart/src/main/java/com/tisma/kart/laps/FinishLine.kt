package com.tisma.kart.laps

/**
 * Línea de meta: punto central, rumbo de marcha (grados desde el norte, sentido horario) y media anchura.
 * La línea es perpendicular al rumbo. [headingDeg] null = todavía no se sabe el sentido de marcha (se marcó parado).
 */
data class FinishLine(val lat: Double, val lon: Double, val headingDeg: Double?, val halfWidthM: Double = 10.0)

object FinishLines {
    /** Mínimo de fixes para marcar la línea parado. */
    const val MIN_STANDING_FIXES = 5
    /** Velocidad a partir de la cual la línea automática se fija en el primer punto. */
    const val AUTO_MIN_SPEED_MPS = 5.0

    /** Media de los fixes (lat, lon) tomados parado sobre la línea; null si hay menos de 5. */
    fun fromStandingFixes(fixes: List<Pair<Double, Double>>): FinishLine? {
        if (fixes.size < MIN_STANDING_FIXES) return null
        return FinishLine(fixes.sumOf { it.first } / fixes.size, fixes.sumOf { it.second } / fixes.size, null)
    }

    fun withHeading(line: FinishLine, headingDeg: Double): FinishLine = line.copy(headingDeg = norm360(headingDeg))

    /** Línea automática: el primer punto que llega con más de 5 m/s, con su rumbo. */
    @Suppress("UNUSED_PARAMETER")
    fun auto(tNs: Long, lat: Double, lon: Double, speedMps: Double, headingDeg: Double): FinishLine? =
        if (speedMps > AUTO_MIN_SPEED_MPS) FinishLine(lat, lon, norm360(headingDeg)) else null

    internal fun norm360(d: Double): Double = ((d % 360.0) + 360.0) % 360.0
}
