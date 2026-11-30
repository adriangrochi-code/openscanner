package com.tisma.scanner.ins

import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleConstraintTest {
    /** Error final de posición (m) en el óvalo con el GNSS cortado los últimos 20 s. */
    private fun outageError(options: VehicleOptions): Double {
        val samples = KartSim(seed = 11, vibrationStd = 1.5, accelBias = Vec3(0.05, -0.04, 0.03))
            .oval(laps = 4, speed = 20.0).toList()
        val cut = samples.last().tNs - 20_000_000_000L
        val ins = StrapdownIns(vehicle = options)
        samples.forEach { ins.feed(if (it.tNs >= cut) it.copy(gnss = null) else it) }
        return (ins.latest()!!.position - samples.last().truePos).norm()
    }

    @Test fun outageDriftSmallerWithConstraint() {
        val with = outageError(VehicleOptions(lateralSigma = 0.5))
        val without = outageError(VehicleOptions(
            lateralSigma = Double.POSITIVE_INFINITY, verticalSigma = Double.POSITIVE_INFINITY))
        println("Error final tras 20 s sin GNSS: con restricción $with m, sin ella $without m")
        assertTrue("con restricción $with m (sin ella $without m)", with < 20.0)
        assertTrue("con restricción $with m, sin ella $without m", with < without / 3.0)
    }
}
