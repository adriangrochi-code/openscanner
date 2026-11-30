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

    @Test fun flickeringStationaryStillArms() {
        // Con la vibración fuerte del motor en ralentí el `stationary` del INS parpadea (nunca 0,5 s seguidos), pero
        // el kart está quieto: velocidad < 0,3 m/s y sin aceleración. Se arma igual y la arrancada se mide.
        val s = Sim(AccelTimer(), stepNs)
        repeat(150) { i -> s.feed(0.1, 0.2, i % 7 < 4) }
        assertTrue(s.timer.armed)
        s.launch(4.0, 40.0)
        assertNotNull(s.finished)
        // En cambio, rodando despacio (> 0,3 m/s) sin `stationary` no se arma.
        val r = Sim(AccelTimer(), stepNs)
        repeat(150) { r.feed(0.5, 0.0, false) }
        assertTrue(!r.timer.armed)
    }

        @Test fun staleLaunchCandidateIsDropped() {
        // Empujón o pendiente parado: > 0,5 m/s² durante 1,5 s sin pasar de 0,3 m/s; luego arranca.
        // La candidata tiene más de 1 s: no se fecha t0 hacia atrás y no hay corrida (hay que volver a pararse).
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        repeat(150) { s.feed(0.1, 0.8, false) }
        s.launch(4.0, 40.0)
        assertNull(s.finished)
        // Tras pararse de nuevo, la siguiente arrancada se mide normal.
        s.still(1.0)
        s.launch(4.0, 40.0)
        assertNotNull(s.finished)
        assertEquals(694.0, s.finished!!.splits.first { it.toKmh == 10 }.timeMs.toDouble(), 5.0)
    }

    @Test fun recentLaunchCandidateIsKept() {
        // Aceleración 0,5 s antes de moverse (< 1 s): t0 es el inicio de la aceleración.
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        repeat(50) { s.feed(0.0, 4.0, false) }
        s.launch(4.0, 40.0)
        assertNotNull(s.finished)
        assertEquals(694.0 + 500.0, s.finished!!.splits.first { it.toKmh == 10 }.timeMs.toDouble(), 15.0)
    }

    @Test fun runEndsAt150WithSplit() {
        val s = Sim(AccelTimer(), stepNs)
        s.still(1.0)
        var t = 0.0
        var v = 0.0
        while (v < 170 / 3.6 && s.finished == null) { s.feed(v, 8.0, false); t += 0.01; v = 8.0 * t }
        val run = s.finished
        assertNotNull("al llegar a 150 km/h la corrida termina", run)
        assertEquals(150, run!!.splits.last().toKmh)
        assertEquals(15, run.splits.size)
        assertEquals(150 / 3.6 / 8.0 * 1000, run.splits.last().timeMs.toDouble(), 15.0)
        assertTrue(v < 151 / 3.6 + 0.1)
        assertNull(s.timer.current)
    }
}
