package com.tisma.scanner.ins

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class TranslationKalmanTest {
    /** Kalman con covarianza anisótropa y correlaciones posición-velocidad-sesgo. */
    private fun anisotropic(): TranslationKalman {
        val kf = TranslationKalman()
        val q = Quat.fromRotationVector(Vec3(0.1, -0.2, 0.3))
        repeat(400) { kf.predict(q, Vec3(0.3, 0.1, MahonyFilter.GRAVITY), 0.0025, 60.0) }
        kf.positionAxis(0, 0.0, 0.05)
        kf.velocityAlong(Vec3(0.6, 0.8, 0.0), 1.0, 0.1)
        return kf
    }

    /** P ← T·P·Tᵀ con T = Rz en (px, py) y en (vx, vy): la incertidumbre sigue al marco. */
    @Test fun rotateYawRotatesCovariance() {
        val kf = anisotropic()
        val n = kf.dim
        val before = kf.covariance()
        val a = 0.7
        kf.rotateYaw(a)
        val after = kf.covariance()
        val t = DoubleArray(n * n)
        for (i in 0 until n) t[i * n + i] = 1.0
        for (o in intArrayOf(0, 3)) {
            t[o * n + o] = cos(a); t[o * n + o + 1] = -sin(a)
            t[(o + 1) * n + o] = sin(a); t[(o + 1) * n + o + 1] = cos(a)
        }
        for (i in 0 until n) for (j in 0 until n) {
            var e = 0.0
            for (k in 0 until n) for (l in 0 until n) e += t[i * n + k] * before[k * n + l] * t[j * n + l]
            assertEquals("P[$i][$j]", e, after[i * n + j], 1e-12)
        }
    }

    @Test fun resetHorizontalPositionForgetsCorrelations() {
        val kf = anisotropic()
        val pz = kf.p.z
        kf.resetHorizontalPosition(3.0, -4.0, 2.0)
        assertEquals(Vec3(3.0, -4.0, pz), kf.p)
        val n = kf.dim
        val cov = kf.covariance()
        for (i in 0..1) for (j in 0 until n) assertEquals(if (i == j) 4.0 else 0.0, cov[i * n + j], 0.0)
    }
}
