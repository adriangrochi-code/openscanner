package com.tisma.kart.laps

import kotlin.math.hypot

/** De dónde sale una posición: el INS (alineado con el GPS) o el último fix del GPS. */
enum class PositionSource { GPS, INS }

/**
 * Un solo flujo de posiciones para el [LapTimer] de [line], mezcla de INS y GPS. Puro JVM.
 *
 * - El tiempo es estrictamente creciente: una muestra que no es más nueva que la última se descarta (p. ej. un fix
 *   del GPS más viejo que la última posición del INS).
 * - Al cambiar de fuente las dos posiciones no casan (unos metros). Si el salto entre la última posición y la de la
 *   fuente nueva cabe en lo recorrido (velocidad · dt) + [SWITCH_SLACK_M], el tramo se trata como movimiento normal:
 *   un cruce real justo en el cambio cuenta. Si es mayor, la muestra sólo re-siembra el cronómetro
 *   ([LapTimer.reseed]) y el salto nunca cuenta como cruce de la línea.
 */
class LapFeed(val line: FinishLine, lapOffset: Int = 0) {
    private val frame = LocalFrame(line.lat, line.lon)
    val timer = LapTimer(line, frame, lapOffset)

    private var lastNs: Long? = null
    private var source: PositionSource? = null
    private var lastP: P2? = null
    private var lastSpeed = 0.0

    /** ¿Entraría una muestra del instante [tNs]? */
    fun accepts(tNs: Long): Boolean = lastNs.let { it == null || tNs > it }

    /** Devuelve la vuelta cerrada, si esta posición cerró una. */
    fun onPosition(tNs: Long, src: PositionSource, lat: Double, lon: Double, speedMps: Double, headingDeg: Double?,
                   noseHeadingDeg: Double? = null): Lap? {
        if (!accepts(tNs)) return null
        val prevNs = lastNs
        val prevP = lastP
        val prevSpeed = lastSpeed
        lastNs = tNs
        val p = frame.toLocal(lat, lon)
        lastP = p
        lastSpeed = speedMps
        val prevSource = source
        source = src
        if (prevSource != null && prevSource != src && prevNs != null && prevP != null) {
            val jumpM = hypot(p.e - prevP.e, p.n - prevP.n)
            val movedM = maxOf(prevSpeed, speedMps) * (tNs - prevNs) / 1e9
            if (jumpM > movedM + SWITCH_SLACK_M) {
                timer.reseed(tNs, p, speedMps)
                return null
            }
        }
        return timer.onPosition(tNs, p, speedMps, headingDeg, noseHeadingDeg)
    }

    companion object {
        /** Diferencia tolerada entre las posiciones de las dos fuentes al cambiar (m). */
        const val SWITCH_SLACK_M = 5.0
    }
}

/**
 * Qué línea de meta usa la sesión y el cronómetro que la sigue. Puro JVM.
 *
 * - Con la primera posición pide la línea guardada más cercana ([lookupNearest], asíncrono: tracks.json se lee fuera
 *   del hilo principal); si llega una y no se marcó otra, la usa (`finish_line_set`).
 * - Mientras no haya línea, [LoopCloser] la busca al cerrar la primera vuelta y la fija ahí (`finish_line_auto`);
 *   esa vuelta no cuenta y la vuelta 1 abre en el cierre.
 * - [setLine] (línea marcada en la grilla durante la sesión) reemplaza la que hubiera y empieza un cronómetro nuevo,
 *   que numera desde la última vuelta cerrada (laps.csv no repite números).
 * - Una línea guardada o marcada sin rumbo lo aprende en la primera pasada: [onLineLearned] la recibe una vez con
 *   el rumbo, para guardarla así en tracks.json (la próxima sesión ya sale con él).
 */
class LapSession(
    private val lookupNearest: (Double, Double, (FinishLine?) -> Unit) -> Unit,
    private val onEvent: (Long, String, String) -> Unit,
    private val onLineLearned: (FinishLine) -> Unit = {},
) {
    private class Sample(val tNs: Long, val src: PositionSource, val lat: Double, val lon: Double,
                         val speedMps: Double, val headingDeg: Double?)

    private var feed: LapFeed? = null
    private var looked = false
    private val closer = LoopCloser()
    private var prev: Sample? = null
    private var lastNs = 0L
    /** La línea en uso llegó sin rumbo (guardada o marcada): avisar cuando lo aprenda. */
    private var headingPending = false

    /** true con una línea guardada o marcada; false sin línea o con la automática. */
    var finishLineSet = false
        private set

    val line: FinishLine? get() = feed?.timer?.line

    fun accepts(tNs: Long): Boolean = feed?.accepts(tNs) ?: prev.let { it == null || tNs > it.tNs }

    /** Devuelve la vuelta cerrada, si esta posición cerró una. */
    fun onPosition(tNs: Long, src: PositionSource, lat: Double, lon: Double, speedMps: Double, headingDeg: Double?,
                   noseHeadingDeg: Double? = null): Lap? {
        lastNs = maxOf(lastNs, tNs)
        if (!looked) {
            looked = true
            lookupNearest(lat, lon) { found -> if (found != null && !finishLineSet) use(lastNs, found, "guardada") }
        }
        feed?.let { f ->
            val lap = f.onPosition(tNs, src, lat, lon, speedMps, headingDeg, noseHeadingDeg)
            if (headingPending && f.timer.line.headingDeg != null) {
                headingPending = false
                onLineLearned(f.timer.line)
            }
            return lap
        }
        if (!accepts(tNs)) return null
        val cur = Sample(tNs, src, lat, lon, speedMps, headingDeg)
        val before = prev
        prev = cur
        val auto = closer.onPosition(tNs, lat, lon, speedMps, headingDeg) ?: return null
        val f = LapFeed(auto)
        feed = f
        onEvent(tNs, "finish_line_auto", describe(auto))
        // La posición anterior queda detrás de la línea (que está en la actual): el tramo cruza y abre la vuelta 1.
        before?.let { f.onPosition(it.tNs, it.src, it.lat, it.lon, it.speedMps, it.headingDeg) }
        return f.onPosition(tNs, src, lat, lon, speedMps, headingDeg)
    }

    /** Línea marcada ahora: reemplaza a la anterior (las vueltas de la anterior quedan en laps.csv). */
    fun setLine(tNs: Long, line: FinishLine) {
        looked = true
        use(tNs, line, "marcada")
    }

    fun state(nowNs: Long): LapState? = feed?.timer?.state(nowNs)

    fun sectorTimesMs(lapNumber: Int): List<Long>? = feed?.timer?.sectorTimesMs(lapNumber)

    private fun use(tNs: Long, line: FinishLine, how: String) {
        // Las vueltas de la línea anterior ya están en laps.csv: la numeración sigue desde la última.
        feed = LapFeed(line, feed?.timer?.lastLapNumber ?: 0)
        finishLineSet = true
        headingPending = line.headingDeg == null
        onEvent(tNs, "finish_line_set", "$how ${describe(line)}")
    }

    private fun describe(l: FinishLine) = "${l.lat} ${l.lon} ${l.headingDeg ?: "-"}"
}
