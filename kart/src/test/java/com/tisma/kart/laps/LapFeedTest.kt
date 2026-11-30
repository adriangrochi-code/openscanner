package com.tisma.kart.laps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LapFeedTest {
    private val line = FinishLine(40.0, -3.0, 0.0)          // sentido de marcha: norte
    private val frame = LocalFrame(line.lat, line.lon)
    private val stepNs = 20_000_000L                        // 50 Hz
    private val v = 15.0

    /** Recta hacia el norte a 15 m/s; [jumpAt]: a partir de esa distancia, la posición se corre [jumpM] al norte. */
    private fun drive(feed: LapFeed, fromN: Double, toN: Double, source: (Double) -> PositionSource,
                      jumpAt: Double = Double.MAX_VALUE, jumpM: Double = 0.0, t0: Long = 0L): Long {
        var t = t0
        var n = fromN
        while (n <= toN) {
            val shown = if (n >= jumpAt) n + jumpM else n
            val (lat, lon) = frame.toLatLon(P2(0.0, shown))
            feed.onPosition(t, source(n), lat, lon, v, 0.0)
            t += stepNs
            n += v * stepNs / 1e9
        }
        return t
    }

    @Test fun jumpWithinOneSourceCountsAsCrossing() {
        // Control: el mismo salto de -2 m a +3 m sin cambiar de fuente sí cruza la línea.
        val feed = LapFeed(line)
        val end = drive(feed, -100.0, 50.0, { PositionSource.GPS }, jumpAt = -2.0, jumpM = 5.0)
        assertEquals(1, feed.timer.state(end).lapNumber)
    }

    @Test fun sourceSwitchJumpAcrossLineIsNotACrossing() {
        // GPS hasta n = -2 m; el INS (alineado) llega 8 m más adelante, al otro lado de la línea: el salto
        // (8,3 m) es mayor que lo recorrido en el paso (0,3 m) + 5 m, así que no es movimiento y no cuenta.
        val feed = LapFeed(line)
        val end = drive(feed, -100.0, 50.0, { n -> if (n < -2.0) PositionSource.GPS else PositionSource.INS },
            jumpAt = -2.0, jumpM = 8.0)
        assertEquals(0, feed.timer.state(end).lapNumber)
    }

    @Test fun realCrossingOnSourceSwitchCounts() {
        // El cambio GPS -> INS cae justo en el paso que cruza la línea, con 1 m de diferencia entre fuentes:
        // el salto (1,3 m) cabe en lo recorrido + 5 m, así que el cruce es real y cuenta.
        val feed = LapFeed(line)
        val end = drive(feed, -100.0, 50.0, { n -> if (n < -0.5) PositionSource.GPS else PositionSource.INS },
            jumpAt = -0.5, jumpM = 1.0)
        assertEquals(1, feed.timer.state(end).lapNumber)
    }

    @Test fun realCrossingOnSourceSwitchBackToGpsCounts() {
        // Igual en el sentido INS -> GPS: de n = -0,7 m (INS) a +0,1 m (GPS, 0,5 m por delante).
        val feed = LapFeed(line)
        val end = drive(feed, -100.0, 50.0, { n -> if (n < -0.5) PositionSource.INS else PositionSource.GPS },
            jumpAt = -0.5, jumpM = 0.5)
        assertEquals(1, feed.timer.state(end).lapNumber)
    }

    @Test fun afterSwitchRealCrossingCounts() {
        // Cambio de fuente lejos de la línea (con salto de 5 m): el cruce real que sigue cuenta.
        val feed = LapFeed(line)
        val end = drive(feed, -100.0, 50.0, { n -> if (n < -50.0) PositionSource.GPS else PositionSource.INS },
            jumpAt = -50.0, jumpM = 5.0)
        assertEquals(1, feed.timer.state(end).lapNumber)
    }

    @Test fun outOfOrderSamplesAreDropped() {
        val feed = LapFeed(line)
        val (lat, lon) = frame.toLatLon(P2(0.0, -10.0))
        assertNull(feed.onPosition(1_000, PositionSource.INS, lat, lon, v, 0.0))
        // Un fix de GPS más viejo que la última muestra del INS no entra (ni cuenta como cambio de fuente).
        assertFalse(feed.accepts(900))
        assertFalse(feed.accepts(1_000))
        assertTrue(feed.accepts(1_001))
    }

    @Test fun lapSessionUsesSavedLineFromFirstPosition() {
        var lookups = 0
        val events = ArrayList<Pair<String, String>>()
        val s = LapSession(lookupNearest = { _, _, done -> lookups++; done(line) }, onEvent = { _, e, d -> events += e to d })
        assertFalse(s.finishLineSet)
        assertNull(s.state(0))
        val (lat, lon) = frame.toLatLon(P2(0.0, -100.0))
        s.onPosition(1, PositionSource.GPS, lat, lon, 0.0, null)
        s.onPosition(2, PositionSource.GPS, lat, lon, 0.0, null)
        assertEquals(1, lookups)
        assertTrue(s.finishLineSet)
        assertNotNull(s.state(2))
        assertEquals(listOf("finish_line_set"), events.map { it.first })
    }

    @Test fun lapSessionSavedLineArrivingLateReplacesNothingMarked() {
        // La búsqueda en tracks.json es asíncrona: la línea guardada llega después de las primeras posiciones.
        var pending: ((FinishLine?) -> Unit)? = null
        val events = ArrayList<String>()
        val s = LapSession(lookupNearest = { _, _, done -> pending = done }, onEvent = { _, e, _ -> events += e })
        val (lat, lon) = frame.toLatLon(P2(0.0, -100.0))
        s.onPosition(1, PositionSource.GPS, lat, lon, 0.0, null)
        assertNull(s.state(1))
        pending!!(line)
        assertTrue(s.finishLineSet)
        assertEquals(listOf("finish_line_set"), events)
        // Si se marcó la línea antes de que llegara la guardada, se queda la marcada.
        var pending2: ((FinishLine?) -> Unit)? = null
        val s2 = LapSession(lookupNearest = { _, _, done -> pending2 = done }, onEvent = { _, _, _ -> })
        s2.onPosition(1, PositionSource.GPS, lat, lon, 0.0, null)
        val marked = line.copy(lat = line.lat + 1e-5, headingDeg = null)
        s2.setLine(2, marked)
        pending2!!(line)
        assertEquals(marked, s2.line)
    }

    /** Boxes: recta de A = (−20, −120) a B = (0, −37,5) (rumbo ≈ 14°) y luego el óvalo desde s = −37,5 (= B). */
    private fun pitThenOval(x: Double): Pair<P2, Double> {
        val ax = -20.0; val an = -120.0
        val pit = Math.hypot(0.0 - ax, -37.5 - an)
        if (x < pit) {
            val f = x / pit
            return P2(ax + f * (0.0 - ax), an + f * (-37.5 - an)) to Math.toDegrees(Math.atan2(-ax, -37.5 - an))
        }
        return Oval.at(-37.5 + (x - pit))
    }

    private fun drivePath(s: LapSession, toX: Double, path: (Double) -> Pair<P2, Double>): Pair<Long, List<Lap>> {
        val out = ArrayList<Lap>()
        var t = 0L
        var x = 0.0
        while (x <= toX) {
            val (p, h) = path(x)
            val (lat, lon) = frame.toLatLon(p)
            s.onPosition(t, PositionSource.GPS, lat, lon, v, h)?.let { out += it }
            t += stepNs
            x += v * stepNs / 1e9
        }
        return t to out
    }

    @Test fun lapSessionAutoLineClosesFirstLoopFromPitLane() {
        // Sale de boxes (primer punto rápido en boxes: antes la línea quedaba ahí y no había vueltas). La línea se
        // fija al cerrar la primera vuelta y esa vuelta no cuenta; las siguientes sí, de 300 m / 20 s.
        val events = ArrayList<Pair<Long, String>>()
        val s = LapSession(lookupNearest = { _, _, done -> done(null) }, onEvent = { t, e, _ -> events += t to e })
        val (end, laps) = drivePath(s, 85.0 + 4 * 300.0 + 10.0, ::pitThenOval)
        assertEquals(listOf("finish_line_auto"), events.map { it.second })
        assertTrue("se fijó a los ${events[0].first / 1e9} s", events[0].first >= 20_000_000_000L)
        assertFalse("automática no cuenta como marcada", s.finishLineSet)
        // La línea queda sobre el óvalo, no en boxes.
        val p = frame.toLocal(s.line!!.lat, s.line!!.lon)
        assertTrue("línea en $p", p.n > -70.0)
        assertTrue("vueltas: ${laps.map { it.timeMs }}", laps.size >= 3)
        assertEquals(1, laps[0].number)
        for (l in laps) assertEquals(20_000.0, l.timeMs.toDouble(), 50.0)
        // La vuelta 1 abre en el instante del cierre.
        assertEquals(events[0].first.toDouble(), laps[0].startNs.toDouble(), 30_000_000.0)
        assertEquals(laps.size + 1, s.state(end)!!.lapNumber)
    }

    @Test fun lapSessionReportsLearnedHeadingOfStoredLine() {
        // Línea guardada sin rumbo: al aprenderlo se avisa una vez (para guardarlo en tracks.json).
        val learned = ArrayList<FinishLine>()
        val s = LapSession(lookupNearest = { _, _, done -> done(line.copy(headingDeg = null)) },
            onEvent = { _, _, _ -> }, onLineLearned = { learned += it })
        driveSession(s, -50.0, 650.0, 0L)
        assertEquals(1, learned.size)
        assertEquals(0.0, learned[0].headingDeg!!, 1.0)
        assertEquals(line.lat, learned[0].lat, 0.0)
        // Con rumbo ya guardado, o con la automática, no hay nada que guardar.
        val s2 = LapSession(lookupNearest = { _, _, done -> done(line) }, onEvent = { _, _, _ -> }, onLineLearned = { learned += it })
        driveSession(s2, -50.0, 650.0, 0L)
        val s3 = LapSession(lookupNearest = { _, _, done -> done(null) }, onEvent = { _, _, _ -> }, onLineLearned = { learned += it })
        driveSession(s3, -50.0, 650.0, 0L)
        assertEquals(1, learned.size)
    }

    @Test fun lapSessionWithoutLoopHasNoLine() {
        val s = LapSession(lookupNearest = { _, _, done -> done(null) }, onEvent = { _, _, _ -> })
        val (end, laps) = drivePath(s, 3_000.0) { x -> P2(0.0, x) to 0.0 }
        assertTrue(laps.isEmpty())
        assertNull(s.line)
        assertNull(s.state(end))
        assertNull(s.sectorTimesMs(1))
    }

    @Test fun lapSessionMarkedLineReplacesAuto() {
        val events = ArrayList<String>()
        val s = LapSession(lookupNearest = { _, _, done -> done(null) }, onEvent = { _, e, _ -> events += e })
        val (t1, _) = drivePath(s, 400.0) { x -> Oval.at(x) }
        assertEquals(listOf("finish_line_auto"), events)
        s.setLine(t1, line.copy(headingDeg = null))
        assertTrue(s.finishLineSet)
        assertNull(s.line!!.headingDeg)
        assertEquals(listOf("finish_line_auto", "finish_line_set"), events)
        // Después se sigue alimentando la línea nueva (la que lleva la vuelta) sin buscar otra.
        val (lat, lon) = frame.toLatLon(P2(0.0, -100.0))
        s.onPosition(t1 + 1, PositionSource.GPS, lat, lon, 6.0, 0.0)
        assertEquals(listOf("finish_line_auto", "finish_line_set"), events)
    }

    /** Recorre el óvalo de [Oval] por [s] (lat/lon) desde [fromS] hasta [toS] a 15 m/s y 50 Hz. */
    private fun driveSession(s: LapSession, fromS: Double, toS: Double, t0: Long): Pair<Long, List<Lap>> {
        val out = ArrayList<Lap>()
        var t = t0
        var x = fromS
        while (x <= toS) {
            val (p, h) = Oval.at(x)
            val (lat, lon) = frame.toLatLon(p)
            s.onPosition(t, PositionSource.GPS, lat, lon, v, h)?.let { out += it }
            t += stepNs
            x += v * stepNs / 1e9
        }
        return t to out
    }

    @Test fun markedLineMidSessionKeepsLapNumbersIncreasing() {
        val s = LapSession(lookupNearest = { _, _, done -> done(line) }, onEvent = { _, _, _ -> })
        val (t1, before) = driveSession(s, -50.0, 650.0, 0L)
        assertEquals(listOf(1, 2), before.map { it.number })
        // Se marca la línea (la misma) a mitad de sesión: cronómetro nuevo, pero laps.csv no repite números.
        s.setLine(t1, line)
        val (t2, after) = driveSession(s, 650.0, 1550.0, t1)
        assertEquals(listOf(3, 4), after.map { it.number })
        assertEquals(5, s.state(t2)!!.lapNumber)
        assertNotNull(s.sectorTimesMs(4))
        // Antes de cruzar la línea nueva, la vuelta en curso es "ninguna" (no la 2 de antes).
        val s2 = LapSession(lookupNearest = { _, _, done -> done(line) }, onEvent = { _, _, _ -> })
        val (t3, _) = driveSession(s2, -50.0, 350.0, 0L)
        s2.setLine(t3, line)
        assertEquals(0, s2.state(t3)!!.lapNumber)
        val (_, again) = driveSession(s2, 350.0, 950.0, t3)
        assertEquals(listOf(2), again.map { it.number })
    }

    @Test fun lapTimerNumbersFromOffset() {
        val t = LapTimer(line, frame, lapOffset = 5)
        val laps = Oval.drive(t, fromS = -50.0, toS = 610.0, hz = 50) { _, _ -> 15.0 }
        assertEquals(listOf(6, 7), laps.map { it.number })
        assertEquals(8, t.state(Oval.lastT).lapNumber)
        assertEquals(7, t.lastLapNumber)
        assertNotNull(t.sectorTimesMs(7))
        assertEquals(3, t.state(Oval.lastT).lastLapSectors.size)
    }
}
