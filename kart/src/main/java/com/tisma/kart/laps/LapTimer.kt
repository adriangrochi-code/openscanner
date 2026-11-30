package com.tisma.kart.laps

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sin

/** Vuelta cerrada: de un cruce de la línea al siguiente. */
data class Lap(val number: Int, val startNs: Long, val endNs: Long) {
    val timeMs: Long get() = (endNs - startNs) / 1_000_000
}

data class LapState(
    val lapNumber: Int,            // vuelta en curso (1 = la primera tras cruzar la línea); 0 = todavía no cruzó
    val currentLapMs: Long?, val lastLapMs: Long?, val bestLapMs: Long?,
    val deltaMs: Long?,            // vs la mejor, a igual distancia recorrida; null sin mejor vuelta
    val laps: List<Lap>,
    val sectors: List<SectorState>,  // 3 tramos de la vuelta en curso
    val idealLapMs: Long?,           // suma de los mejores sectores de la sesión
)

/** deltaMs = tiempo del sector − mejor de ese sector (null si no terminó o no hay mejor). */
data class SectorState(val index: Int, val timeMs: Long?, val deltaMs: Long?, val bestMs: Long?, val done: Boolean)

/**
 * Cronómetro de vueltas sobre posiciones en el plano local [frame]. Puro JVM.
 *
 * - Cruce = intersección del segmento entre dos posiciones con la línea (perpendicular al rumbo, ±halfWidthM),
 *   en el sentido de marcha (movimiento a menos de 90° del rumbo de la línea); instante interpolado.
 * - Se ignoran los cruces a menos de 10 s del anterior (también es la vuelta mínima válida).
 * - Sin rumbo, la primera pasada a ≤ 15 m del punto con > 3 m/s fija el rumbo y abre la vuelta 1.
 * - Sectores: 3 tramos por distancia, cortados en 1/3 y 2/3 de la primera vuelta válida.
 * - Delta: tiempo actual − tiempo de la mejor vuelta a la misma distancia (integrada de la velocidad).
 */
class LapTimer(line: FinishLine, private val frame: LocalFrame = LocalFrame(line.lat, line.lon)) {
    var line: FinishLine = line
        private set

    private val center = frame.toLocal(line.lat, line.lon)

    /** Punto de la traza de una vuelta: tiempo desde la línea y distancia acumulada. */
    private class TracePoint(val tNs: Long, val distM: Double)
    private class Fix(val tNs: Long, val p: P2, val speedMps: Double)

    private var prev: Fix? = null
    private var lapNumber = 0
    private var lapStartNs = 0L
    private var lastCrossNs: Long? = null
    private var lapDistM = 0.0
    private var trace = ArrayList<TracePoint>()
    private val laps = ArrayList<Lap>()
    private var bestTrace: List<TracePoint>? = null
    private var bestLapNs: Long? = null
    /** Cortes de sector (distancia desde la línea), fijados con la primera vuelta válida. */
    private var cuts: DoubleArray? = null
    /** Tiempos de sector (ns) de cada vuelta cerrada, por número de vuelta. */
    private val lapSectorsNs = HashMap<Int, LongArray>()

    /** Devuelve la vuelta cerrada, si esta posición cerró una. */
    fun onPosition(tNs: Long, p: P2, speedMps: Double, headingDeg: Double?): Lap? {
        val pr = prev
        if (pr != null && tNs <= pr.tNs) return null   // fuera de orden o repetido
        prev = Fix(tNs, p, speedMps)
        if (pr == null) return null

        val dtNs = tNs - pr.tNs
        val incM = (pr.speedMps + speedMps) / 2.0 * dtNs / 1e9
        if (line.headingDeg == null) learnHeading(pr.p, p, speedMps, headingDeg)

        val f = crossingFraction(pr.p, p)
        if (f != null) {
            val crossNs = pr.tNs + (f * dtNs).roundToLong()
            val last = lastCrossNs
            if (last == null || crossNs - last >= MIN_LAP_NS) {
                val closed = onCross(crossNs, lapDistM + f * incM)
                lapDistM = (1 - f) * incM
                trace.add(TracePoint(tNs - lapStartNs, lapDistM))
                return closed
            }
        }
        lapDistM += incM
        if (lapNumber > 0) trace.add(TracePoint(tNs - lapStartNs, lapDistM))
        return null
    }

    fun state(nowNs: Long): LapState {
        val lastFix = prev
        val bt = bestTrace
        val delta = if (lapNumber > 0 && bt != null && lastFix != null) {
            timeAt(bt, lapDistM)?.let { nsToMs((lastFix.tNs - lapStartNs) - it) }
        } else null
        return LapState(
            lapNumber = lapNumber,
            currentLapMs = if (lapNumber > 0) nsToMs(nowNs - lapStartNs) else null,
            lastLapMs = laps.lastOrNull()?.timeMs,
            bestLapMs = bestLapNs?.let { it / 1_000_000 },
            deltaMs = delta,
            laps = laps.toList(),
            sectors = sectorStates(),
            idealLapMs = idealMs(),
        )
    }

    /** Tiempos (ms) de los 3 sectores de una vuelta cerrada; null si no hay sectores para ella. */
    fun sectorTimesMs(lapNumber: Int): List<Long>? = lapSectorsNs[lapNumber]?.map { nsToMs(it) }

    private fun learnHeading(a: P2, b: P2, speedMps: Double, headingDeg: Double?) {
        if (speedMps <= LEARN_MIN_SPEED_MPS) return
        if (hypot(b.e - center.e, b.n - center.n) > LEARN_RADIUS_M) return
        val h = headingDeg ?: run {
            if (a == b) return
            Math.toDegrees(atan2(b.e - a.e, b.n - a.n))
        }
        line = FinishLines.withHeading(line, h)
    }

    /** Fracción del segmento a→b donde cruza la línea hacia delante, o null. */
    private fun crossingFraction(a: P2, b: P2): Double? {
        val hd = line.headingDeg ?: return null
        val r = Math.toRadians(hd)
        val he = sin(r); val hn = cos(r)            // rumbo de marcha
        val da = (a.e - center.e) * he + (a.n - center.n) * hn
        val db = (b.e - center.e) * he + (b.n - center.n) * hn
        // Antes detrás, ahora delante: el movimiento tiene componente positiva sobre el rumbo (< 90°).
        if (!(da < 0 && db >= 0)) return null
        val f = da / (da - db)
        val qe = a.e + f * (b.e - a.e) - center.e
        val qn = a.n + f * (b.n - a.n) - center.n
        val lateral = qe * hn - qn * he
        return if (abs(lateral) <= line.halfWidthM) f else null
    }

    private fun onCross(crossNs: Long, distAtCrossM: Double): Lap? {
        var closed: Lap? = null
        if (lapNumber > 0) {
            trace.add(TracePoint(crossNs - lapStartNs, distAtCrossM))
            val lap = Lap(lapNumber, lapStartNs, crossNs)
            laps += lap
            if (cuts == null) cuts = doubleArrayOf(distAtCrossM / 3.0, distAtCrossM * 2.0 / 3.0)
            closedSectors(trace, crossNs - lapStartNs)?.let { lapSectorsNs[lap.number] = it }
            val lapNs = crossNs - lapStartNs
            if (bestLapNs.let { it == null || lapNs < it }) {
                bestLapNs = lapNs
                bestTrace = trace
            }
            closed = lap
        }
        lapNumber++
        lapStartNs = crossNs
        lastCrossNs = crossNs
        trace = ArrayList<TracePoint>().apply { add(TracePoint(0, 0.0)) }
        return closed
    }

    private fun closedSectors(tr: List<TracePoint>, lapNs: Long): LongArray? {
        val c = cuts ?: return null
        val t1 = timeAt(tr, c[0]) ?: return null
        val t2 = timeAt(tr, c[1]) ?: return null
        return longArrayOf(t1, t2 - t1, lapNs - t2)
    }

    /** Sectores terminados de la vuelta en curso (ns); null para los que faltan. */
    private fun currentSectorsNs(): Array<Long?> {
        val c = cuts ?: return arrayOfNulls(3)
        val t1 = if (lapNumber > 0 && lapDistM >= c[0]) timeAt(trace, c[0]) else null
        val t2 = if (t1 != null && lapDistM >= c[1]) timeAt(trace, c[1]) else null
        return arrayOf(t1, if (t1 != null && t2 != null) t2 - t1 else null, null)
    }

    private fun bestClosedNs(i: Int): Long? = lapSectorsNs.values.minOfOrNull { it[i] }

    private fun sectorStates(): List<SectorState> {
        if (cuts == null) return emptyList()
        val cur = currentSectorsNs()
        return (0 until 3).map { i ->
            val t = cur[i]
            val best = bestClosedNs(i)
            SectorState(
                index = i,
                timeMs = t?.let { nsToMs(it) },
                deltaMs = if (t != null && best != null) nsToMs(t - best) else null,
                bestMs = bestOverallNs(i, cur)?.let { nsToMs(it) },
                done = t != null,
            )
        }
    }

    private fun bestOverallNs(i: Int, cur: Array<Long?>): Long? =
        listOfNotNull(bestClosedNs(i), cur[i]).minOrNull()

    /** Suma de los mejores sectores ya redondeados a ms, para que cuadre con lo que se muestra de cada uno. */
    private fun idealMs(): Long? {
        if (cuts == null) return null
        val cur = currentSectorsNs()
        var sum = 0L
        for (i in 0 until 3) sum += nsToMs(bestOverallNs(i, cur) ?: return null)
        return sum
    }

    /** Tiempo de la traza a la distancia [d], interpolado; null si la traza no llega. */
    private fun timeAt(tr: List<TracePoint>, d: Double): Long? {
        if (tr.isEmpty() || d > tr.last().distM) return null
        if (d <= tr.first().distM) return tr.first().tNs
        var lo = 0; var hi = tr.size - 1       // tr[lo].d < d ≤ tr[hi].d
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (tr[mid].distM < d) lo = mid else hi = mid
        }
        val a = tr[lo]; val b = tr[hi]
        val f = (d - a.distM) / (b.distM - a.distM)
        return a.tNs + (f * (b.tNs - a.tNs)).roundToLong()
    }

    private fun nsToMs(ns: Long): Long = (ns / 1e6).roundToLong()

    companion object {
        const val MIN_LAP_NS = 10_000_000_000L
        const val LEARN_RADIUS_M = 15.0
        const val LEARN_MIN_SPEED_MPS = 3.0
    }
}
