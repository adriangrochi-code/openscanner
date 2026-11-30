package com.tisma.kart.laps

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Línea de meta automática por cierre de vuelta (sin línea guardada ni marcada). Puro JVM.
 *
 * Deja migas cada [CRUMB_STEP_M] de recorrido (por encima de [CRUMB_MIN_SPEED_MPS]) con su rumbo. Cuando el kart,
 * a más de [CLOSE_MIN_SPEED_MPS], vuelve a menos de [CLOSE_RADIUS_M] de una miga dejada hace más de
 * [MIN_LOOP_M] y [MIN_LOOP_NS], con un rumbo parecido (< [MAX_HEADING_DIFF_DEG]), cerró la primera vuelta: la línea
 * va en la posición actual (siempre sobre la pista, aunque la miga sea de boxes) con el rumbo de marcha. Esa primera
 * vuelta no cuenta (salida de boxes): el cronometraje empieza en el cierre.
 *
 * La distancia sale de la velocidad (parado, el ruido del GPS no suma metros). El rumbo es el del fix si lo trae;
 * si no, el del desplazamiento de los últimos [HEADING_BASE_M].
 */
class LoopCloser {
    private class Crumb(val p: P2, val odoM: Double, val tNs: Long, val headingDeg: Double)
    private class Recent(val p: P2, val odoM: Double)

    private var frame: LocalFrame? = null
    private val crumbs = ArrayDeque<Crumb>()
    private val recent = ArrayDeque<Recent>()
    private var odoM = 0.0
    private var lastCrumbOdoM = Double.NEGATIVE_INFINITY
    private var prevNs: Long? = null
    private var prevSpeed = 0.0

    /** La línea, si esta posición cerró la primera vuelta. */
    fun onPosition(tNs: Long, lat: Double, lon: Double, speedMps: Double, headingDeg: Double?): FinishLine? {
        val f = frame ?: LocalFrame(lat, lon).also { frame = it }
        val pn = prevNs
        if (pn != null && tNs <= pn) return null
        if (pn != null) odoM += (prevSpeed + speedMps) / 2.0 * (tNs - pn) / 1e9
        prevNs = tNs; prevSpeed = speedMps
        val p = f.toLocal(lat, lon)
        recent.addLast(Recent(p, odoM))
        while (recent.size > 2 && recent[1].odoM <= odoM - HEADING_BASE_M) recent.removeFirst()
        while (recent.size > MAX_RECENT) recent.removeFirst()

        if (speedMps <= CRUMB_MIN_SPEED_MPS) return null
        val h = headingDeg ?: displacementHeading() ?: return null
        if (speedMps > CLOSE_MIN_SPEED_MPS && odoM >= MIN_LOOP_M) {
            for (c in crumbs) {
                if (c.odoM > odoM - MIN_LOOP_M) break        // en orden: las siguientes son más nuevas
                if (tNs - c.tNs < MIN_LOOP_NS) break
                if (hypot(c.p.e - p.e, c.p.n - p.n) <= CLOSE_RADIUS_M && headingDiff(c.headingDeg, h) < MAX_HEADING_DIFF_DEG) {
                    return FinishLine(lat, lon, FinishLines.norm360(h))
                }
            }
        }
        if (odoM - lastCrumbOdoM >= CRUMB_STEP_M) {
            crumbs.addLast(Crumb(p, odoM, tNs, h))
            lastCrumbOdoM = odoM
            while (crumbs.size > MAX_CRUMBS) crumbs.removeFirst()
        }
        return null
    }

    /** Rumbo del desplazamiento de los últimos ~[HEADING_BASE_M]; null si aún no hay base. */
    private fun displacementHeading(): Double? {
        val a = recent.first(); val b = recent.last()
        if (b.odoM - a.odoM < HEADING_MIN_BASE_M) return null
        return Math.toDegrees(atan2(b.p.e - a.p.e, b.p.n - a.p.n))
    }

    private fun headingDiff(a: Double, b: Double): Double = abs(((a - b) % 360.0 + 540.0) % 360.0 - 180.0)

    companion object {
        const val MIN_LOOP_M = 200.0
        const val MIN_LOOP_NS = 20_000_000_000L
        const val CLOSE_RADIUS_M = 15.0
        const val MAX_HEADING_DIFF_DEG = 30.0
        const val CLOSE_MIN_SPEED_MPS = 5.0
        const val CRUMB_MIN_SPEED_MPS = 3.0
        const val CRUMB_STEP_M = 2.0
        /** Tope de migas (≈ 10 km): sin un circuito (ruta) no crece sin fin. */
        const val MAX_CRUMBS = 5_000
        const val HEADING_BASE_M = 12.0
        const val HEADING_MIN_BASE_M = 8.0
        const val MAX_RECENT = 400
    }
}
