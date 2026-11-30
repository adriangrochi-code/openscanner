package com.tisma.kart.laps

/**
 * Línea de meta: punto central, rumbo de marcha (grados desde el norte, sentido horario) y media anchura.
 * La línea es perpendicular al rumbo. [headingDeg] null = todavía no se sabe el sentido de marcha (se marcó parado).
 */
data class FinishLine(val lat: Double, val lon: Double, val headingDeg: Double?, val halfWidthM: Double = 10.0)

/** Fix tomado para marcar la línea parado: precisión horizontal (m) y velocidad, si el fix las trae. */
data class MarkFix(val lat: Double, val lon: Double, val hAccM: Double?, val speedMps: Double?)

/** Qué hacer con los fixes juntados hasta ahora al marcar la línea. */
sealed interface MarkDecision {
    /** Faltan fixes buenos que casen y aún no venció el tiempo. */
    data object Waiting : MarkDecision
    data class Done(val line: FinishLine) : MarkDecision
    /** Hubo fixes pero no 5 buenos que casen: «GPS impreciso, esperá y volvé a marcar». */
    data object Imprecise : MarkDecision
    /** Ningún fix en todo el tiempo. */
    data object NoGps : MarkDecision
}

object FinishLines {
    /** Fixes buenos seguidos que hacen falta para marcar la línea parado. */
    const val MIN_STANDING_FIXES = 5
    /** Un fix sirve para marcar con precisión horizontal ≤ esto (m)... */
    const val MARK_MAX_ACC_M = 8.0
    /** ...y quieto (velocidad menor que esto, m/s; sin velocidad se toma como quieto). */
    const val MARK_STILL_MPS = 1.0
    /** Los 5 fixes tienen que caer a ≤ esto (m) de su promedio. */
    const val MARK_MAX_SPREAD_M = 4.0
    /** Tiempo máximo para juntarlos. */
    const val MARK_TIMEOUT_NS = 15_000_000_000L

    /**
     * Marcar la línea parado: con los últimos 5 fixes buenos (precisión ≤ 8 m, quietos) a ≤ 4 m de su promedio,
     * la línea va en ese promedio (sin rumbo). Si no los hay, se espera hasta 15 s desde [elapsedNs] = 0; vencido
     * el tiempo es [MarkDecision.Imprecise] si llegó algún fix y [MarkDecision.NoGps] si ninguno. [timedOut] lo da
     * por vencido aunque [elapsedNs] diga una fracción menos (el temporizador redondea): nunca devuelve Waiting.
     */
    fun markDecision(fixes: List<MarkFix>, elapsedNs: Long, timedOut: Boolean = false): MarkDecision {
        val good = fixes.filter { f ->
            f.hAccM != null && f.hAccM <= MARK_MAX_ACC_M && (f.speedMps ?: 0.0) < MARK_STILL_MPS
        }
        if (good.size >= MIN_STANDING_FIXES) {
            val last = good.takeLast(MIN_STANDING_FIXES)
            val lat = last.sumOf { it.lat } / last.size
            val lon = last.sumOf { it.lon } / last.size
            val frame = LocalFrame(lat, lon)
            val spread = last.maxOf { f -> frame.toLocal(f.lat, f.lon).let { Math.hypot(it.e, it.n) } }
            if (spread <= MARK_MAX_SPREAD_M) return MarkDecision.Done(FinishLine(lat, lon, null))
        }
        return when {
            !timedOut && elapsedNs < MARK_TIMEOUT_NS -> MarkDecision.Waiting
            fixes.isEmpty() -> MarkDecision.NoGps
            else -> MarkDecision.Imprecise
        }
    }
    fun withHeading(line: FinishLine, headingDeg: Double): FinishLine = line.copy(headingDeg = norm360(headingDeg))

    internal fun norm360(d: Double): Double = ((d % 360.0) + 360.0) % 360.0
}
