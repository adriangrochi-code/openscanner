package com.tisma.scanner.ins

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VehicleModeTest {
    /** Fin de la fase de reposo + arranque (s desde el inicio de la simulación) de `straight`. */
    private fun launchEnd(speed: Double) = KartSim.REST_S + speed / KartSim.LAUNCH_ACCEL

    @Test fun speedNotClippedUpTo150kmh() {
        val ins = StrapdownIns(vehicle = VehicleOptions())
        KartSim(seed = 1, vibrationStd = 0.05).launch(toSpeed = 45.0, accel = 4.0).forEach(ins::feed)
        val v = ins.latest()!!.velocity.norm()
        assertTrue("velocidad $v", abs(v - 45.0) < 1.0)
    }

    @Test fun scannerStillClipsAt2mps() {
        val ins = StrapdownIns()
        KartSim(seed = 1, vibrationStd = 0.05).launch(toSpeed = 45.0, accel = 4.0)
            .forEach { ins.feed(it.copy(gnss = null)) }
        val v = ins.latest()!!.velocity.norm()
        assertTrue("velocidad $v", v <= 2.0 + 1e-9)
    }

    @Test fun magnetometerIgnoredInVehicleMode() {
        fun run(withMag: Boolean): Quat {
            val ins = StrapdownIns(vehicle = VehicleOptions())
            var k = 0
            KartSim(seed = 3).straight(10.0, 3.0).forEach {
                ins.feed(it)
                if (withMag && k++ % 8 == 0) {
                    val a = Math.toRadians(90.0 * (it.tNs - 1_000_000_000L) / 1e9 / 6.0)   // gira 90° en 6 s
                    ins.onMag(it.tNs, Vec3(25.0 * kotlin.math.cos(a), 25.0 * kotlin.math.sin(a), -30.0))
                }
            }
            return ins.filter.q
        }
        val a = run(false); val b = run(true)
        val d = abs(a.w - b.w) + abs(a.x - b.x) + abs(a.y - b.y) + abs(a.z - b.z)
        assertTrue("diferencia de actitud $d", d < 1e-9)
    }

    @Test fun noZuptAtConstantSpeedOnSmoothRoad() {
        val ins = StrapdownIns(vehicle = VehicleOptions())
        val tEnd = 1_000_000_000L + (launchEnd(25.0) * 1e9).toLong()
        var checked = 0
        KartSim(seed = 5, vibrationStd = 0.01).straight(speed = 25.0, seconds = 20.0).forEach {
            ins.feed(it)
            if (it.tNs > tEnd) { checked++; assertFalse("ZUPT a ${it.trueVel.norm()} m/s, t=${it.tNs}", ins.isStationary()) }
        }
        assertTrue(checked > 1000)
    }

    @Test fun sensorGapKeepsSpeed() {
        val ins = StrapdownIns(vehicle = VehicleOptions())
        val gapStart = 1_000_000_000L + ((launchEnd(25.0) + 3.0) * 1e9).toLong()
        val gapEnd = gapStart + 300_000_000L
        var checked = false
        KartSim(seed = 7).straight(speed = 25.0, seconds = 8.0).forEach {
            if (it.tNs in gapStart until gapEnd) return@forEach
            // Sin GNSS desde el hueco: si no, el Doppler a 10 Hz devuelve los 25 m/s por sí solo
            // y la prueba no mediría el tratamiento del hueco.
            ins.feed(if (it.tNs >= gapStart) it.copy(gnss = null) else it)
            if (!checked && it.tNs >= gapEnd + 1_000_000_000L) {
                checked = true
                val v = ins.latest()!!.velocity.norm()
                assertTrue("velocidad 1 s tras el hueco $v", abs(v - 25.0) < 2.0)
                assertTrue(ins.gaps > 0)
            }
        }
        assertTrue(checked)
    }

    @Test fun restDetectedDespiteEngineVibration() {
        val ins = StrapdownIns(vehicle = VehicleOptions())
        var firstStillNs = -1L
        KartSim(seed = 9, vibrationStd = 1.5).straight(speed = 20.0, seconds = 1.0).forEach {
            ins.feed(it)
            if (firstStillNs < 0 && ins.isStationary()) firstStillNs = it.tNs
        }
        val start = 1_000_000_000L
        assertTrue("reposo detectado en t=${firstStillNs}", firstStillNs in start..(start + 1_000_000_000L))
    }

    @Test fun noZuptAtConstantSpeedWithEngineVibration() {
        val ins = StrapdownIns(vehicle = VehicleOptions())
        val tEnd = 1_000_000_000L + (launchEnd(25.0) * 1e9).toLong()
        var checked = 0
        KartSim(seed = 5, vibrationStd = 1.5).straight(speed = 25.0, seconds = 20.0).forEach {
            ins.feed(it)
            if (it.tNs > tEnd) { checked++; assertFalse("ZUPT a ${it.trueVel.norm()} m/s, t=${it.tNs}", ins.isStationary()) }
        }
        assertTrue(checked > 1000)
    }

    @Test fun resetAlsoResetsMount() {
        val ins = StrapdownIns(vehicle = VehicleOptions())
        KartSim(seed = 2).straight(speed = 10.0, seconds = 1.0).forEach(ins::feed)
        assertTrue(ins.mount!!.isReady)
        ins.reset()
        assertFalse(ins.mount!!.isReady)
    }
}
