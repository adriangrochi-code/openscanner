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
        // GPS hasta n = -2 m; el INS (alineado) llega 5 m más adelante, al otro lado de la línea.
        val feed = LapFeed(line)
        val end = drive(feed, -100.0, 50.0, { n -> if (n < -2.0) PositionSource.GPS else PositionSource.INS },
            jumpAt = -2.0, jumpM = 5.0)
        assertEquals(0, feed.timer.state(end).lapNumber)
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
}
