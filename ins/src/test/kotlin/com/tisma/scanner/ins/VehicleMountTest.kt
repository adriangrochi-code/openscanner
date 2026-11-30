package com.tisma.scanner.ins

import kotlin.math.acos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleMountTest {
    // 70° de cabeceo (eje y) y 90° de balanceo (eje x): teléfono horizontal.
    private val mount = Quat.fromRotationVector(Vec3(Math.PI / 2, 0.0, 0.0)) *
        Quat.fromRotationVector(Vec3(0.0, Math.toRadians(70.0), 0.0))

    private fun trueForward() = mount.conj().rotate(Vec3(1.0, 0.0, 0.0))
    private fun trueUp() = mount.conj().rotate(Vec3(0.0, 0.0, 1.0))

    private fun angleDeg(a: Vec3, b: Vec3) =
        Math.toDegrees(acos(((a dot b) / (a.norm() * b.norm())).coerceIn(-1.0, 1.0)))

    /** Alimenta con la verdad de "parado" (velocidad real nula y sin empuje aún). */
    private fun VehicleMount.feed(s: SimSample) =
        onSample(s.accel, s.gyro, s.trueVel.norm() == 0.0 && s.tNs < REST_END_NS, 1.0 / KartSim.RATE)

    @Test
    fun findsMountFromRestThenLaunch() {
        val m = VehicleMount()
        KartSim(seed = 3, mount = mount).launch(20.0, 3.0).forEach { m.feed(it) }
        assertTrue(m.isReady)
        assertTrue("forward ${angleDeg(m.forwardBody, trueForward())}", angleDeg(m.forwardBody, trueForward()) < 3.0)
        assertTrue("up ${angleDeg(m.upBody, trueUp())}", angleDeg(m.upBody, trueUp()) < 2.0)
        assertEquals(1.0, m.leftBody.norm(), 1e-6)
        assertEquals(0.0, m.leftBody dot m.upBody, 1e-6)
        // left = up × forward -> en el marco del kart debe ser +y.
        assertTrue(angleDeg(m.leftBody, mount.conj().rotate(Vec3(0.0, 1.0, 0.0))) < 3.0)
    }

    @Test
    fun ignoresAccelerationInACurve() {
        val m = VehicleMount()
        val samples = KartSim(seed = 4, mount = mount).launchInCurve(3.0, 0.5, 2.0, 2.0).toList()
        val curveEnd = ((KartSim.REST_S + 2.0) * KartSim.RATE).toInt()
        samples.take(curveEnd).forEach { m.feed(it) }
        assertFalse("no debe estar listo tras acelerar sólo en curva", m.isReady)
        samples.drop(curveEnd).forEach { m.feed(it) }
        assertTrue("debe estar listo tras la primera recta", m.isReady)
        assertTrue(angleDeg(m.forwardBody, trueForward()) < 3.0)
    }

    @Test
    fun flipsWhenFirstPushIsBackwards() {
        val m = VehicleMount()
        KartSim(seed = 5, mount = mount).pushBackwards(2.0, 2.0).forEach { m.feed(it) }
        assertTrue(m.isReady)
        assertTrue("antes de corregir apunta atrás", angleDeg(m.forwardBody, trueForward()) > 177.0)
        m.onGnssForwardCheck(forwardSpeedIns = -10.0, gnssSpeed = 10.0)
        assertTrue(angleDeg(m.forwardBody, trueForward()) < 3.0)
        assertTrue(angleDeg(m.leftBody, mount.conj().rotate(Vec3(0.0, 1.0, 0.0))) < 3.0)
        // Una comprobación coherente no invierte nada.
        m.onGnssForwardCheck(forwardSpeedIns = 10.0, gnssSpeed = 10.0)
        assertTrue(angleDeg(m.forwardBody, trueForward()) < 3.0)
    }

    @Test
    fun findsMountDespiteEngineVibration() {
        val m = VehicleMount()
        KartSim(seed = 6, mount = mount, vibrationStd = 1.5).launch(20.0, 3.0).forEach { m.feed(it) }
        assertTrue(m.isReady)
        assertTrue("forward ${angleDeg(m.forwardBody, trueForward())}", angleDeg(m.forwardBody, trueForward()) < 3.0)
        assertTrue("up ${angleDeg(m.upBody, trueUp())}", angleDeg(m.upBody, trueUp()) < 2.0)
    }

    @Test
    fun upFromGravityEstimateIgnoresAccelBias() {
        // Sesgo de 0,3 m/s² ⊥ arriba: con la media del acelerómetro inclinaría arriba ~1,75°.
        val bias = Vec3(0.0, 0.0, 1.0) cross trueUp()
        val m = VehicleMount()
        KartSim(seed = 7, mount = mount, accelBias = bias.normalized() * 0.3).launch(20.0, 3.0).forEach {
            m.onSample(it.accel, it.gyro, it.trueVel.norm() == 0.0 && it.tNs < REST_END_NS, 1.0 / KartSim.RATE,
                upEstimate = trueUp())
        }
        assertTrue(m.isReady)
        assertTrue("up ${angleDeg(m.upBody, trueUp())}", angleDeg(m.upBody, trueUp()) < 0.1)
    }

    @Test
    fun resetForgetsMountAndRelearns() {
        val m = VehicleMount()
        KartSim(seed = 3).launch(20.0, 3.0).forEach { m.feed(it) }   // teléfono alineado con el kart
        assertTrue(m.isReady)
        m.reset()
        assertFalse(m.isReady)
        assertEquals(0.0, m.upBody.norm(), 0.0)
        assertEquals(0.0, m.forwardBody.norm(), 0.0)
        KartSim(seed = 8, mount = mount).launch(20.0, 3.0).forEach { m.feed(it) }
        assertTrue(m.isReady)
        assertTrue("forward ${angleDeg(m.forwardBody, trueForward())}", angleDeg(m.forwardBody, trueForward()) < 3.0)
        assertTrue("up ${angleDeg(m.upBody, trueUp())}", angleDeg(m.upBody, trueUp()) < 2.0)
    }

    @Test
    fun refineUpFollowsGravitySlowly() {
        val m = VehicleMount()
        KartSim(seed = 3, mount = mount).launch(20.0, 3.0).forEach { m.feed(it) }
        assertTrue(m.isReady)
        // La gravedad del filtro dice que arriba está 1° girado (alrededor de adelante).
        val target = Quat.fromRotationVector(m.forwardBody * Math.toRadians(1.0)).rotate(m.upBody)
        val dt = 1.0 / KartSim.RATE
        repeat(KartSim.RATE) { m.refineUp(target, dt) }                  // 1 s: apenas se mueve
        assertTrue("tras 1 s ${angleDeg(m.upBody, target)}", angleDeg(m.upBody, target) > 0.8)
        repeat(60 * KartSim.RATE) { m.refineUp(target, dt) }             // 1 min: la alcanza
        assertTrue("tras 1 min ${angleDeg(m.upBody, target)}", angleDeg(m.upBody, target) < 0.01)
        assertEquals(0.0, m.forwardBody dot m.upBody, 1e-9)
        assertEquals(1.0, m.forwardBody.norm(), 1e-9)
    }

    private companion object {
        // Fin del reposo en el reloj del simulador (arranca en 1 s).
        const val REST_END_NS = 1_000_000_000L + 2_000_000_000L
    }
}
