package com.tisma.kart.accel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccelTimerTest {
    private val stepNs = 10_000_000L   // muestras a 100 Hz

    /** Simulador: mantiene el reloj y devuelve la corrida que se cierre. */
    private class Sim(val timer: AccelTimer, val stepNs: Long) {
        var tNs = 0L
        var finished: AccelRun? = null
        fun feed(speed: Double, accel: Double, stationary: Boolean, alt: Double? = null) {
            timer.onSample(tNs, speed, accel, stationary, alt)?.let { finished = it }
            tNs += stepNs
        }
        fun still(seconds: Double) {
            repeat((seconds * 1e9 / stepNs).toInt()) { feed(0.0, 0.0, true) }
        }
        /** Acelera a [a] m/s² desde la velocidad actual 0 hasta [toKmh], y luego frena a 5 m/s² hasta parar. */
        fun launch(a: Double, toKmh: Double, alt: (Double) -> Double? = { null }) {
            val dt = stepNs / 1e9
            var t = 0.0
            val vMax = toKmh / 3.6
            while (a * t < vMax) { feed(a * t, a, false, alt(t)); t += dt }
            var v = a * t
            while (v > 0) { feed(v, -5.0, false, alt(t)); v -= 5.0 * dt; t += dt }
            repeat(150) { feed(0.0, 0.0, true, alt(t)) }
        }
    }

    @Test fun constantAccelSplits() {
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        s.launch(4.0, 112.0)
        assertNotNull(s.finished)
        val run = s.finished!!
        val by = run.splits.associate { it.toKmh to it.timeMs }
        assertEquals(694.0, by.getValue(10).toDouble(), 5.0)
        assertEquals(6944.0, by.getValue(100).toDouble(), 10.0)
        assertEquals(11, run.splits.size)            // 10..110, el máximo fue 112
        assertEquals(110, run.splits.last().toKmh)
        assertEquals(112.0, run.maxKmh, 1.0)
        assertTrue(run.distanceM > 100.0)
    }

    @Test fun notArmedIfAlreadyMoving() {
        val s = Sim(AccelTimer(), stepNs)
        // En movimiento desde el principio (nunca estuvo parado).
        var t = 0.0
        while (t < 6.0) { s.feed(5.0 + 4.0 * t, 4.0, false); t += 0.01 }
        repeat(300) { s.feed(5.0 + 4.0 * 6.0, -5.0, false) }
        assertNull(s.finished)
        assertNull(s.timer.current)
        assertTrue(!s.timer.armed)
    }

    @Test fun stopsBefore10kmhGivesNothing() {
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        s.launch(4.0, 8.0)
        assertNull(s.finished)
        assertTrue(s.timer.best.isEmpty())
    }

    @Test fun noiseDoesNotStartRun() {
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        repeat(200) { i -> s.feed(0.0, if (i % 2 == 0) 1.5 else -1.5, true) }
        assertNull(s.timer.current)
        assertNull(s.finished)
        // Tras la vibración sigue armado y una arrancada real se mide.
        s.still(0.6)
        s.launch(4.0, 30.0)
        assertNotNull(s.finished)
    }

    @Test fun bestPerThresholdAcrossRuns() {
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        s.launch(4.0, 62.0)
        val first = s.finished!!
        s.finished = null
        s.still(1.0)
        s.launch(6.0, 62.0)
        val second = s.finished!!
        assertTrue(second.splits.first().timeMs < first.splits.first().timeMs)
        val best = s.timer.best
        for (k in listOf(10, 30, 60)) {
            val a = first.splits.first { it.toKmh == k }.timeMs
            val b = second.splits.first { it.toKmh == k }.timeMs
            assertEquals(minOf(a, b), best.getValue(k))
        }
        assertEquals(second.splits.first { it.toKmh == 60 }.timeMs, best.getValue(60))
    }

    @Test fun altitudeDelta() {
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        s.launch(4.0, 40.0) { t -> if (t < 2.0) 10.0 + t else 12.0 }
        assertEquals(2.0, s.finished!!.altDeltaM!!, 1e-6)
    }

    @Test fun noAltitudeGivesNullDelta() {
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        s.launch(4.0, 40.0)
        assertNull(s.finished!!.altDeltaM)
    }

    @Test fun needsHalfSecondStationaryToArm() {
        val s = Sim(AccelTimer(), stepNs)
        s.still(0.3)
        s.launch(4.0, 40.0)
        assertNull(s.finished)
    }
}
