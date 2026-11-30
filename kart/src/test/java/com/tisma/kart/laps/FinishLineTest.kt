package com.tisma.kart.laps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FinishLineTest {
    private val frame = LocalFrame(40.4168, -3.7038)

    private fun fix(e: Double, n: Double, acc: Double? = 3.0, speed: Double? = 0.0): MarkFix {
        val (lat, lon) = frame.toLatLon(P2(e, n))
        return MarkFix(lat, lon, acc, speed)
    }

    private val sec = 1_000_000_000L

    @Test fun markNeedsFiveGoodFixes() {
        val four = (0 until 4).map { fix(it * 0.5, 0.0) }
        assertEquals(MarkDecision.Waiting, FinishLines.markDecision(four, 4 * sec))
        val done = FinishLines.markDecision(four + fix(0.0, 0.5), 5 * sec)
        assertTrue(done is MarkDecision.Done)
        val line = (done as MarkDecision.Done).line
        assertNull(line.headingDeg)
        assertEquals(10.0, line.halfWidthM, 0.0)
        val p = frame.toLocal(line.lat, line.lon)
        assertEquals(0.6, p.e, 1e-6)
        assertEquals(0.1, p.n, 1e-6)
    }

    @Test fun markIgnoresInaccurateAndMovingFixes() {
        // Con precisión > 8 m, sin precisión, o moviéndose: no cuentan (y lejos no tiran del promedio).
        val bad = listOf(fix(30.0, 0.0, acc = 12.0), fix(30.0, 0.0, acc = null), fix(30.0, 0.0, speed = 2.0))
        val good = (0 until 5).map { fix(1.0, 1.0, acc = 8.0) }
        val d = FinishLines.markDecision(bad + good.take(2) + bad + good.drop(2), 7 * sec)
        val p = frame.toLocal((d as MarkDecision.Done).line.lat, d.line.lon)
        assertEquals(1.0, p.e, 1e-6)
        assertEquals(1.0, p.n, 1e-6)
        // Sólo malos: espera hasta 15 s y entonces es «impreciso» (no «sin GPS»: hay señal).
        assertEquals(MarkDecision.Waiting, FinishLines.markDecision(bad + bad, 14 * sec))
        assertEquals(MarkDecision.Imprecise, FinishLines.markDecision(bad + bad, 15 * sec))
    }

    @Test fun markRejectsWideSpread() {
        // 5 buenos pero a ±5 m del promedio: se sigue esperando 5 seguidos que casen; a los 15 s, impreciso.
        val wide = listOf(fix(5.0, 0.0), fix(-5.0, 0.0), fix(0.0, 5.0), fix(0.0, -5.0), fix(0.0, 0.0))
        assertEquals(MarkDecision.Waiting, FinishLines.markDecision(wide, 6 * sec))
        assertEquals(MarkDecision.Imprecise, FinishLines.markDecision(wide, 15 * sec))
        // Si después llegan 5 que casan (≤ 4 m del promedio), vale con esos.
        val tight = (0 until 5).map { fix(10.0 + it * 0.5, 0.0) }
        val d = FinishLines.markDecision(wide + tight, 11 * sec)
        val p = frame.toLocal((d as MarkDecision.Done).line.lat, d.line.lon)
        assertEquals(11.0, p.e, 1e-6)
    }

    @Test fun timeoutRunnableForcesADecision() {
        // El temporizador de 15 s puede disparar una fracción de ms antes (redondeo de postDelayed): con timedOut
        // la decisión se fuerza igual y la marca nunca queda «Midiendo» para siempre.
        val early = 15 * sec - 300_000L
        assertEquals(MarkDecision.Waiting, FinishLines.markDecision(emptyList(), early))
        assertEquals(MarkDecision.NoGps, FinishLines.markDecision(emptyList(), early, timedOut = true))
        val bad = listOf(fix(0.0, 0.0, acc = 20.0))
        assertEquals(MarkDecision.Imprecise, FinishLines.markDecision(bad, 0L, timedOut = true))
        // Con 5 buenos que casan, gana la línea aunque venza el tiempo.
        val good = (0 until 5).map { fix(1.0, 1.0) }
        assertTrue(FinishLines.markDecision(good, early, timedOut = true) is MarkDecision.Done)
    }

    @Test fun markWithoutFixesIsNoGpsAfterTimeout() {
        assertEquals(MarkDecision.Waiting, FinishLines.markDecision(emptyList(), 10 * sec))
        assertEquals(MarkDecision.NoGps, FinishLines.markDecision(emptyList(), 15 * sec))
    }

    @Test fun withHeadingKeepsPoint() {
        val l = FinishLines.withHeading(FinishLine(1.0, 2.0, null), 90.0)
        assertEquals(FinishLine(1.0, 2.0, 90.0), l)
    }

    @Test fun localFrameRoundTrip() {
        val (lat, lon) = frame.toLatLon(P2(100.0, -250.0))
        val p = frame.toLocal(lat, lon)
        assertEquals(100.0, p.e, 1e-6)
        assertEquals(-250.0, p.n, 1e-6)
        // 1° de latitud ≈ 111,2 km
        assertEquals(111_195.0, frame.toLocal(41.4168, -3.7038).n, 200.0)
    }
}
