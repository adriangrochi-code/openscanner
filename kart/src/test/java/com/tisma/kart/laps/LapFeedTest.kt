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
        val s = LapSession(nearest = { _, _ -> lookups++; line }, onEvent = { _, e, d -> events += e to d })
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

    @Test fun lapSessionAutoLineAtFirstFastPoint() {
        val events = ArrayList<String>()
        val s = LapSession(nearest = { _, _ -> null }, onEvent = { _, e, _ -> events += e })
        val (lat, lon) = frame.toLatLon(P2(0.0, -100.0))
        s.onPosition(1, PositionSource.GPS, lat, lon, 4.0, 0.0)
        assertNull(s.state(1))
        s.onPosition(2, PositionSource.GPS, lat, lon, 6.0, null)    // sin rumbo no se puede fijar la línea
        assertNull(s.state(2))
        s.onPosition(3, PositionSource.GPS, lat, lon, 6.0, 90.0)
        assertNotNull(s.state(3))
        assertFalse("automática no cuenta como marcada", s.finishLineSet)
        assertEquals(listOf("finish_line_auto"), events)
        assertEquals(90.0, s.line!!.headingDeg!!, 1e-9)
    }

    @Test fun lapSessionMarkedLineReplacesAuto() {
        val events = ArrayList<String>()
        val s = LapSession(nearest = { _, _ -> null }, onEvent = { _, e, _ -> events += e })
        val (lat, lon) = frame.toLatLon(P2(0.0, -100.0))
        s.onPosition(1, PositionSource.GPS, lat, lon, 6.0, 0.0)
        s.setLine(5, line.copy(headingDeg = null))
        assertTrue(s.finishLineSet)
        assertNull(s.line!!.headingDeg)
        assertEquals(listOf("finish_line_auto", "finish_line_set"), events)
        // Después se sigue alimentando la línea nueva (la que lleva la vuelta) sin buscar otra.
        s.onPosition(6, PositionSource.GPS, lat, lon, 6.0, 0.0)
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
        val s = LapSession(nearest = { _, _ -> line }, onEvent = { _, _, _ -> })
        val (t1, before) = driveSession(s, -50.0, 650.0, 0L)
        assertEquals(listOf(1, 2), before.map { it.number })
        // Se marca la línea (la misma) a mitad de sesión: cronómetro nuevo, pero laps.csv no repite números.
        s.setLine(t1, line)
        val (t2, after) = driveSession(s, 650.0, 1550.0, t1)
        assertEquals(listOf(3, 4), after.map { it.number })
        assertEquals(5, s.state(t2)!!.lapNumber)
        assertNotNull(s.sectorTimesMs(4))
        // Antes de cruzar la línea nueva, la vuelta en curso es "ninguna" (no la 2 de antes).
        val s2 = LapSession(nearest = { _, _ -> line }, onEvent = { _, _, _ -> })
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
