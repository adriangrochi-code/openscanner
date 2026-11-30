package com.tisma.kart.laps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class LoopCloserTest {
    private val frame = LocalFrame(40.0, -3.0)
    private val stepNs = 100_000_000L   // 10 Hz

    /** Recorre [path] (posición y rumbo por distancia) a [v] m/s; devuelve (instante, línea) del cierre, o null. */
    private fun run(c: LoopCloser, totalM: Double, v: Double, passHeading: Boolean = true,
                    path: (Double) -> Pair<P2, Double>): Pair<Long, FinishLine>? {
        var t = 0L
        var x = 0.0
        while (x <= totalM) {
            val (p, h) = path(x)
            val (lat, lon) = frame.toLatLon(p)
            c.onPosition(t, lat, lon, v, if (passHeading) h else null)?.let { return t to it }
            t += stepNs
            x += v * stepNs / 1e9
        }
        return null
    }

    @Test fun smallCircleClosesOnlyAfter200mAnd20s() {
        // Círculo de 60 m a 15 m/s: vuelve al mismo punto cada 4 s, pero sólo cierra pasados 200 m y 20 s.
        val r = 60.0 / (2 * PI)
        val (t, line) = run(LoopCloser(), 1_000.0, 15.0) { x ->
            val a = x / r
            P2(r - r * cos(a), r * sin(a)) to Math.toDegrees(a)
        }!!
        assertTrue("cerró a los ${t / 1e9} s", t >= 20_000_000_000L)
        assertTrue(t <= 22_000_000_000L)
        // Rumbo de la línea = sentido de marcha en ese punto.
        val p = frame.toLocal(line.lat, line.lon)
        val a = Math.atan2(p.n, r - p.e)   // ángulo recorrido en el círculo
        val expected = (Math.toDegrees(a) + 360) % 360
        val diff = ((line.headingDeg!! - expected + 540) % 360) - 180
        assertEquals(0.0, diff, 10.0)
    }

    @Test fun outAndBackOnSameRoadDoesNotClose() {
        // 400 m al norte, vuelta en U y 400 m al sur por el mismo camino: rumbo opuesto, no es un circuito.
        val res = run(LoopCloser(), 800.0, 15.0) { x ->
            if (x < 400.0) P2(0.0, x) to 0.0 else P2(2.0, 800.0 - x) to 180.0
        }
        assertNull(res)
    }

    @Test fun straightRoadNeverCloses() {
        assertNull(run(LoopCloser(), 5_000.0, 20.0) { x -> P2(0.0, x) to 0.0 })
    }

    @Test fun closesWithoutHeadingInFixes() {
        // Sin rumbo en los fixes (GPS sin bearing): sale de la dirección del desplazamiento.
        val res = run(LoopCloser(), 1_000.0, 15.0, passHeading = false) { x -> Oval.at(x) }
        assertNotNull(res)
        val h = res!!.second.headingDeg!!
        // Cierra en la recta de salida (s ≈ 300–315 m), rumbo norte.
        assertTrue("rumbo $h", minOf(h, 360 - h) < 15.0)
    }

    @Test fun slowCrawlDoesNotClose() {
        // A 2 m/s (boxes, empujando) no se fija nada.
        val r = 60.0 / (2 * PI)
        assertNull(run(LoopCloser(), 600.0, 2.0) { x -> val a = x / r; P2(r - r * cos(a), r * sin(a)) to Math.toDegrees(a) })
    }
}
