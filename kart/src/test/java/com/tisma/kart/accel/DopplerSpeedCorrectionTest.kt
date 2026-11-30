package com.tisma.kart.accel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class DopplerSpeedCorrectionTest {
    @Test fun withoutFixesPassesInsSpeedThrough() {
        val c = DopplerSpeedCorrection()
        assertEquals(12.3, c.speed(12.3), 0.0)
        assertEquals(0.0, c.speed(-0.2), 0.0)   // nunca negativa
    }

    @Test fun pullsDriftingInsSpeedToDoppler() {
        // INS sin GNSS (antes de alinear): +3 % de escala y +0,2 m/s de deriva; Doppler a 10 Hz con σ = 0,2 m/s.
        val rnd = Random(3)
        val c = DopplerSpeedCorrection()
        var worst = 0.0
        var t = 0.0
        while (t < 8.0) {
            val truth = 4.0 * t
            val ins = truth * 1.03 + 0.2
            if (abs(t * 10 - Math.round(t * 10)) < 1e-6) c.onFix((t * 1e9).toLong(), ins, truth + rnd.nextGaussian() * 0.2)
            if (t > 2.0) worst = maxOf(worst, abs(c.speed(ins) - truth))
            t += 0.02
            t = Math.round(t * 100) / 100.0
        }
        assertTrue("error máximo $worst m/s", worst < 0.2)
    }

    @Test fun agreeingSpeedsLeaveItAlone() {
        val c = DopplerSpeedCorrection()
        for (i in 0 until 50) c.onFix(i * 100_000_000L, 20.0, 20.0)
        assertEquals(20.0, c.speed(20.0), 1e-9)
    }

    @Test fun stationaryResetsAndSlowFixesAreIgnored() {
        val c = DopplerSpeedCorrection()
        // Ruido del Doppler en reposo o casi (< 3 m/s): no corrige.
        c.onFix(0L, 0.0, 0.4)
        c.onFix(1_000_000_000L, 0.0, 0.4)
        assertEquals(0.0, c.speed(0.0), 0.0)
        c.onFix(2_000_000_000L, 9.0, 10.0)
        c.onFix(3_000_000_000L, 9.0, 10.0)
        assertEquals(10.0, c.speed(9.0), 1e-9)
        c.onStationary()
        assertEquals(9.0, c.speed(9.0), 0.0)
    }

    @Test fun oldFixDoesNotJumpTheOffset() {
        // Tras un corte largo, un fix pesa como mucho un segundo de corrección, no más.
        val c = DopplerSpeedCorrection()
        c.onFix(0L, 10.0, 10.0)
        c.onFix(30_000_000_000L, 12.0, 10.0)
        assertEquals(10.0, c.speed(12.0), 1e-9)   // dt ≥ τ: toma el error entero (no más)
        c.onFix(30_050_000_000L, 12.0, 11.0)
        assertEquals(12.0 - 2.0 + 1.0 * 0.1, c.speed(12.0), 1e-9)
    }
}
