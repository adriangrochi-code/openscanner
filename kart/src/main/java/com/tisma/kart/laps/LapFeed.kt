package com.tisma.kart.laps

/** De dónde sale una posición: el INS (alineado con el GPS) o el último fix del GPS. */
enum class PositionSource { GPS, INS }

/**
 * Un solo flujo de posiciones para el [LapTimer] de [line], mezcla de INS y GPS. Puro JVM.
 *
 * - El tiempo es estrictamente creciente: una muestra que no es más nueva que la última se descarta (p. ej. un fix
 *   del GPS más viejo que la última posición del INS).
 * - Al cambiar de fuente las dos posiciones no casan (unos metros): la primera muestra de la fuente nueva sólo
 *   re-siembra el cronómetro ([LapTimer.reseed]), así el salto nunca cuenta como cruce de la línea.
 */
class LapFeed(val line: FinishLine) {
    private val frame = LocalFrame(line.lat, line.lon)
    val timer = LapTimer(line, frame)

    private var lastNs: Long? = null
    private var source: PositionSource? = null

    /** ¿Entraría una muestra del instante [tNs]? */
    fun accepts(tNs: Long): Boolean = lastNs.let { it == null || tNs > it }

    /** Devuelve la vuelta cerrada, si esta posición cerró una. */
    fun onPosition(tNs: Long, src: PositionSource, lat: Double, lon: Double, speedMps: Double, headingDeg: Double?): Lap? {
        if (!accepts(tNs)) return null
        lastNs = tNs
        val p = frame.toLocal(lat, lon)
        val prevSource = source
        source = src
        if (prevSource != null && prevSource != src) {
            timer.reseed(tNs, p, speedMps)
            return null
        }
        return timer.onPosition(tNs, p, speedMps, headingDeg)
    }
}

/**
 * Qué línea de meta usa la sesión y el cronómetro que la sigue. Puro JVM.
 *
 * - Con la primera posición busca una línea guardada cerca ([nearest]); si hay, la usa (`finish_line_set`).
 * - Si no, espera al primer punto con más de 5 m/s y rumbo ([FinishLines.auto]) y la fija ahí (`finish_line_auto`).
 * - [setLine] (línea marcada en la grilla durante la sesión) reemplaza la que hubiera y empieza un cronómetro nuevo.
 */
class LapSession(
    private val nearest: (Double, Double) -> FinishLine?,
    private val onEvent: (Long, String, String) -> Unit,
) {
    private var feed: LapFeed? = null
    private var looked = false

    /** true con una línea guardada o marcada; false sin línea o con la automática. */
    var finishLineSet = false
        private set

    val line: FinishLine? get() = feed?.timer?.line

    fun accepts(tNs: Long): Boolean = feed?.accepts(tNs) ?: true

    /** Devuelve la vuelta cerrada, si esta posición cerró una. */
    fun onPosition(tNs: Long, src: PositionSource, lat: Double, lon: Double, speedMps: Double, headingDeg: Double?): Lap? {
        if (!looked) {
            looked = true
            nearest(lat, lon)?.let { use(tNs, it, "guardada") }
        }
        if (feed == null) {
            val auto = headingDeg?.let { FinishLines.auto(tNs, lat, lon, speedMps, it) } ?: return null
            feed = LapFeed(auto)
            onEvent(tNs, "finish_line_auto", describe(auto))
        }
        return feed?.onPosition(tNs, src, lat, lon, speedMps, headingDeg)
    }

    /** Línea marcada ahora: reemplaza a la anterior (las vueltas de la anterior quedan en laps.csv). */
    fun setLine(tNs: Long, line: FinishLine) {
        looked = true
        use(tNs, line, "marcada")
    }

    fun state(nowNs: Long): LapState? = feed?.timer?.state(nowNs)

    fun sectorTimesMs(lapNumber: Int): List<Long>? = feed?.timer?.sectorTimesMs(lapNumber)

    private fun use(tNs: Long, line: FinishLine, how: String) {
        feed = LapFeed(line)
        finishLineSet = true
        onEvent(tNs, "finish_line_set", "$how ${describe(line)}")
    }

    private fun describe(l: FinishLine) = "${l.lat} ${l.lon} ${l.headingDeg ?: "-"}"
}
