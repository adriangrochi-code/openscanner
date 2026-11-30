package com.tisma.scanner.ins

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.random.Random

class GnssHeadingTest {
    /** Error de rumbo (grados, (−180, 180]) entre la orientación del INS y la verdadera. */
    private fun headingErrorDeg(ins: Quat, truth: Quat): Double {
        val d = (ins * truth.conj()).rotate(Vec3(1.0, 0.0, 0.0))
        return Math.toDegrees(atan2(d.y, d.x))
    }

    /** Rumbo (grados) del eje X del teléfono en el marco INS. */
    private fun yawDeg(q: Quat): Double {
        val d = q.rotate(Vec3(1.0, 0.0, 0.0))
        return Math.toDegrees(atan2(d.y, d.x))
    }

    /** Teléfono girado respecto al kart: 70° de cabeceo, 90° de balanceo y 40° de guiñada. */
    private val rotatedMount = Quat.fromRotationVector(Vec3(0.0, 0.0, Math.toRadians(40.0))) *
        Quat.fromRotationVector(Vec3(Math.PI / 2, 0.0, 0.0)) *
        Quat.fromRotationVector(Vec3(0.0, Math.toRadians(70.0), 0.0))

    /** Óvalo de 3 vueltas a 20 m/s; devuelve el error de rumbo inicial y el máximo tras 30 s (grados). */
    private fun headingErrors(sim: KartSim): Pair<Double, Double> {
        val samples = sim.oval(laps = 3, speed = 20.0).toList()
        val ins = StrapdownIns(vehicle = VehicleOptions())
        val after = samples.first().tNs + 30_000_000_000L
        var initialErr = Double.NaN
        var maxErr = 0.0
        for (s in samples) {
            ins.feed(s)
            if (initialErr.isNaN() && ins.filter.isInitialized) initialErr = headingErrorDeg(ins.filter.q, s.trueOrientation)
            if (s.tNs >= after) maxErr = maxOf(maxErr, abs(headingErrorDeg(ins.filter.q, s.trueOrientation)))
        }
        assertTrue(ins.headingAligned)
        return initialErr to maxErr
    }

    @Test fun alignsHeadingWithoutCompass() {
        // El kart sale 40° a la izquierda del norte; el INS nivela con rumbo 0: 40° de error.
        val (initialErr, maxErr) = headingErrors(KartSim(seed = 21, vibrationStd = 0.5, initialHeadingDeg = 40.0))
        println("Rumbo: error inicial $initialErr°, máximo tras 30 s $maxErr°")
        assertTrue("error inicial $initialErr°", abs(abs(initialErr) - 40.0) < 2.0)
        assertTrue("error de rumbo tras 30 s $maxErr°", maxErr < 3.0)
        // Lo mismo con el teléfono girado: el rumbo inicial sale errado por la guiñada del montaje.
        val (initialRot, maxRot) = headingErrors(KartSim(seed = 21, mount = rotatedMount, vibrationStd = 0.5))
        println("Rumbo, montaje girado: error inicial $initialRot°, máximo tras 30 s $maxRot°")
        assertTrue("error inicial $initialRot°", abs(initialRot) > 20.0)
        assertTrue("error de rumbo tras 30 s $maxRot°", maxRot < 3.0)
    }

    @Test fun ignoresBearingWhenSlow() {
        // Arranque corto (el montaje queda listo) y luego 10 s parado. El GNSS dice 0,3 m/s con
        // un rumbo aleatorio en cada fix: no debe girar el filtro.
        val rnd = Random(5)
        val ins = StrapdownIns(vehicle = VehicleOptions())
        fun slow(s: SimSample) = s.copy(gnss = s.gnss?.copy(speed = 0.3, bearingDeg = rnd.nextDouble(0.0, 360.0)))
        val launch = KartSim(seed = 22).launch(toSpeed = 4.0, accel = 4.0).toList()
        launch.forEach { ins.feed(slow(it)) }
        assertTrue("el montaje debe estar listo", ins.mount!!.isReady)
        // 10 s parado (otra simulación en reposo, con los instantes a continuación).
        val t0 = launch.last().tNs
        val rest = KartSim(seed = 23).launch(toSpeed = 4.0, accel = 4.0).toList()
            .takeWhile { it.trueVel.norm() == 0.0 }
        val yaw0 = yawDeg(ins.filter.q)
        repeat(5) { k ->
            rest.forEachIndexed { i, s ->
                ins.feed(slow(s.copy(tNs = t0 + (k * rest.size + i + 1) * (1_000_000_000L / KartSim.RATE))))
            }
        }
        val change = abs(yawDeg(ins.filter.q) - yaw0)
        println("Rumbo parado con GNSS a 0,3 m/s: cambio $change°")
        assertFalse(ins.headingAligned)
        assertTrue("cambio de rumbo $change°", change < 0.1)
    }

    /**
     * Escáner de mano (`vehicle = null`): el rumbo GNSS nunca gira el filtro. Se da un rumbo GNSS
     * mentiroso (90° a la derecha del real) y se compara con una corrida sin velocidad GNSS. No
     * puede ser idéntica: la velocidad GNSS corrige el sesgo del acelerómetro del Kalman y la
     * actitud usa `accel − sesgo` (≈0,003° de rumbo); girar el filtro hacia el GNSS serían ~90°.
     */
    @Test fun scannerUnaffected() {
        fun run(withVelocity: Boolean): StrapdownIns {
            val ins = StrapdownIns()
            KartSim(seed = 24).straight(speed = 10.0, seconds = 10.0).forEach {
                ins.onAccel(it.tNs, it.accel); ins.onGyro(it.tNs, it.gyro)
                it.gnss?.let { g ->
                    if (withVelocity) ins.onGnss(g.lat, g.lon, g.alt, g.horizAcc, null, g.speed, (g.bearingDeg + 90.0) % 360.0, g.speedAcc)
                    else ins.onGnss(g.lat, g.lon, g.alt, g.horizAcc, null)
                }
            }
            return ins
        }
        val a = run(true); val b = run(false)
        val dyaw = abs(yawDeg(a.filter.q) - yawDeg(b.filter.q))
        println("Escáner con rumbo GNSS mentiroso: diferencia de rumbo $dyaw°")
        assertFalse(a.headingAligned)
        assertTrue("diferencia de rumbo $dyaw°", dyaw < 0.1)
    }
}
