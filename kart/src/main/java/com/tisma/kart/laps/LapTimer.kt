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
    val deltaMs: Long?,            // vs la mejor, a igual distancia recorrida (pasada su distancia, vs su final); null sin mejor
    val laps: List<Lap>,
    val sectors: List<SectorState>,  // 3 tramos de la vuelta en curso
    val idealLapMs: Long?,           // suma de los mejores sectores de la sesión (nunca mayor que la mejor vuelta)
    val lastLapSectors: List<SectorState> = emptyList(),  // S1–S3 de la última vuelta cerrada; vacío si no hay
)

/** deltaMs = tiempo del sector − mejor de ese sector (null si no terminó o no hay mejor). */
data class SectorState(val index: Int, val timeMs: Long?, val deltaMs: Long?, val bestMs: Long?, val done: Boolean)

/**
 * Cronómetro de vueltas sobre posiciones en el plano local [frame]. Puro JVM.
 *
 * - Cruce = intersección del segmento entre dos posiciones con la línea (perpendicular al rumbo, ±halfWidthM),
 *   en el sentido de marcha (movimiento a menos de 90° del rumbo de la línea); instante interpolado.
 * - Se ignoran los cruces a menos de 10 s del anterior (también es la vuelta mínima válida), los hechos a ≤ 3 m/s
 *   y los que llegan sin haber recorrido max(50 m, media primera vuelta) desde el anterior: así un kart parado o
 *   arrastrándose sobre la línea con ruido de GPS no hace vueltas fantasma.
 * - Sin rumbo, la primera pasada a ≤ 15 m del punto con > 3 m/s fija el rumbo y abre la vuelta 1. El rumbo es el
 *   del fix si lo trae; si no, el eje de las posiciones de los últimos 20 m (una base corta con ruido engaña).
 * - Sectores: 3 tramos por distancia, cortados en 1/3 y 2/3 de la primera vuelta válida.
 * - Delta: tiempo actual − tiempo de la mejor vuelta a la misma distancia (integrada de la velocidad).
 * - Números: la primera vuelta es la `lapOffset + 1` (un cronómetro nuevo a mitad de sesión sigue la numeración).
 */
class LapTimer(
    line: FinishLine,
    private val frame: LocalFrame = LocalFrame(line.lat, line.lon),
    private val lapOffset: Int = 0,
) {
    var line: FinishLine = line
        private set

    private val center = frame.toLocal(line.lat, line.lon)

    /** Punto de la traza de una vuelta: tiempo desde la línea y distancia acumulada. */
    private class TracePoint(val tNs: Long, val distM: Double)
    private class Fix(val tNs: Long, val p: P2, val speedMps: Double)
    /** Posición con el odómetro (distancia integrada total), para aprender el rumbo con una base larga. */
    private class OdoPoint(val p: P2, val odoM: Double)

    private var prev: Fix? = null
    /** Vuelta en curso contada desde 1 en este cronómetro (sin [lapOffset]); 0 = todavía no cruzó. */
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
    /** Longitud integrada de la primera vuelta válida. */
    private var firstLapM: Double? = null
    private var odoM = 0.0
    private val recent = ArrayDeque<OdoPoint>()

    /** Número de la última vuelta cerrada (con [lapOffset]); [lapOffset] si todavía no cerró ninguna. */
    val lastLapNumber: Int get() = laps.lastOrNull()?.number ?: lapOffset

    /** Devuelve la vuelta cerrada, si esta posición cerró una. */
    fun onPosition(tNs: Long, p: P2, speedMps: Double, headingDeg: Double?): Lap? =
        step(tNs, p, speedMps, headingDeg, detect = true)

    /**
     * Toma esta posición como la anterior sin buscar un cruce en el tramo que llega a ella: para un cambio de
     * fuente (GPS ↔ INS), cuyo salto de posición no es movimiento. La distancia se sigue integrando con la
     * velocidad (no salta) y las posiciones guardadas para aprender el rumbo se descartan.
     */
    fun reseed(tNs: Long, p: P2, speedMps: Double) {
        step(tNs, p, speedMps, null, detect = false)
    }

    private fun step(tNs: Long, p: P2, speedMps: Double, headingDeg: Double?, detect: Boolean): Lap? {
        val pr = prev
        if (pr != null && tNs <= pr.tNs) return null   // fuera de orden o repetido
        prev = Fix(tNs, p, speedMps)
        if (pr == null) {
            remember(p)
            return null
        }

        val dtNs = tNs - pr.tNs
        val incM = (pr.speedMps + speedMps) / 2.0 * dtNs / 1e9
        odoM += incM
        if (!detect) recent.clear()
        remember(p)
        if (detect && line.headingDeg == null) learnHeading(p, speedMps, headingDeg)

        val f = if (detect) crossingFraction(pr.p, p) else null
        if (f != null) {
            val crossNs = pr.tNs + (f * dtNs).roundToLong()
            val speedAtCross = pr.speedMps + f * (speedMps - pr.speedMps)
            val distSinceLast = lapDistM + f * incM
            val last = lastCrossNs
            val counts = speedAtCross > MIN_CROSS_SPEED_MPS && (last == null ||
                (crossNs - last >= MIN_LAP_NS && distSinceLast > maxOf(MIN_LAP_M, (firstLapM ?: 0.0) / 2.0)))
            if (counts) {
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
            // Más allá de la distancia de la mejor (integración distinta, trazada más larga) se compara con su
            // final: el delta no desaparece justo antes de la meta.
            val ref = timeAt(bt, lapDistM) ?: bt.last().tNs
            nsToMs((lastFix.tNs - lapStartNs) - ref)
        } else null
        return LapState(
            lapNumber = if (lapNumber > 0) lapNumber + lapOffset else 0,
            currentLapMs = if (lapNumber > 0) nsToMs(nowNs - lapStartNs).coerceAtLeast(0) else null,
            lastLapMs = laps.lastOrNull()?.timeMs,
            bestLapMs = bestLapNs?.let { it / 1_000_000 },
            deltaMs = delta,
            laps = laps.toList(),
            sectors = sectorStates(),
            idealLapMs = idealMs()?.let { ideal -> bestLapNs?.let { minOf(ideal, it / 1_000_000) } ?: ideal },
            lastLapSectors = lastLapSectorStates(),
        )
    }

    /** Tiempos (ms) de los 3 sectores de una vuelta cerrada; null si no hay sectores para ella. */
    fun sectorTimesMs(lapNumber: Int): List<Long>? = lapSectorsNs[lapNumber]?.map { nsToMs(it) }

    private fun learnHeading(b: P2, speedMps: Double, headingDeg: Double?) {
        if (speedMps <= LEARN_MIN_SPEED_MPS) return
        if (hypot(b.e - center.e, b.n - center.n) > LEARN_RADIUS_M) return
        val h = headingDeg ?: axisHeading() ?: return
        line = FinishLines.withHeading(line, h)
    }

    /**
     * Rumbo del eje principal de las posiciones de los últimos ~20 m (orientado de la más antigua a la actual);
     * null si la base recorrida aún no llega a [HEADING_MIN_BASE_M].
     */
    private fun axisHeading(): Double? {
        if (recent.size < 3 || recent.last().odoM - recent.first().odoM < HEADING_MIN_BASE_M) return null
        val me = recent.sumOf { it.p.e } / recent.size
        val mn = recent.sumOf { it.p.n } / recent.size
        var see = 0.0; var snn = 0.0; var sen = 0.0
        for (q in recent) {
            val de = q.p.e - me; val dn = q.p.n - mn
            see += de * de; snn += dn * dn; sen += de * dn
        }
        val th = 0.5 * atan2(2 * sen, see - snn)       // ángulo del eje desde el este
        var ue = cos(th); var un = sin(th)
        val first = recent.first().p; val last = recent.last().p
        if (ue * (last.e - first.e) + un * (last.n - first.n) < 0) { ue = -ue; un = -un }
        return Math.toDegrees(atan2(ue, un))
    }

    /** Guarda la posición para aprender el rumbo; sólo mientras la línea no lo tenga, y con tope (parado no crece). */
    private fun remember(p: P2) {
        if (line.headingDeg != null) { recent.clear(); return }
        recent.addLast(OdoPoint(p, odoM))
        while (recent.size > 2 && recent[1].odoM < odoM - HEADING_BASE_M) recent.removeFirst()
        while (recent.size > MAX_RECENT) recent.removeFirst()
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
            val lap = Lap(lapNumber + lapOffset, lapStartNs, crossNs)
            laps += lap
            if (cuts == null) {
                firstLapM = distAtCrossM
                cuts = doubleArrayOf(distAtCrossM / 3.0, distAtCrossM * 2.0 / 3.0)
            }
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

    /** S1–S3 de la última vuelta cerrada; el delta es contra el mejor de las vueltas anteriores a ella. */
    private fun lastLapSectorStates(): List<SectorState> {
        val n = laps.lastOrNull()?.number ?: return emptyList()
        val sec = lapSectorsNs[n] ?: return emptyList()
        return (0 until 3).map { i ->
            val before = lapSectorsNs.filterKeys { it < n }.values.minOfOrNull { it[i] }
            SectorState(
                index = i,
                timeMs = nsToMs(sec[i]),
                deltaMs = before?.let { nsToMs(sec[i] - it) },
                bestMs = bestClosedNs(i)?.let { nsToMs(it) },
                done = true,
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
        /** Velocidad mínima (interpolada en el cruce) para que un cruce cuente. */
        const val MIN_CROSS_SPEED_MPS = 3.0
        /** Distancia mínima entre cruces contados; tras la primera vuelta, la mitad de su longitud si es mayor. */
        const val MIN_LAP_M = 50.0
        /** Base para el rumbo aprendido sin heading en el fix. */
        const val HEADING_BASE_M = 20.0
        const val HEADING_MIN_BASE_M = 10.0
        /** Tope de posiciones recordadas para el rumbo (parado no avanza el odómetro y la cola crecería). */
        const val MAX_RECENT = 400
    }
}
