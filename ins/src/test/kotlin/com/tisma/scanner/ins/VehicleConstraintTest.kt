package com.tisma.scanner.ins

import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleConstraintTest {
    private val noConstraint = VehicleOptions(
        lateralSigma = Double.POSITIVE_INFINITY, verticalSigma = Double.POSITIVE_INFINITY)

    /**
     * Óvalo con el GNSS cortado los últimos 20 s. Devuelve el error final de posición (m) y la
     * deriva durante el corte: cuánto cambió el error desde que se cortó el GNSS (m).
     */
    private fun outage(options: VehicleOptions, vibration: Double = 1.5, seed: Int = 11,
                       mount: Quat = Quat.IDENTITY): Pair<Double, Double> {
        val samples = KartSim(seed = seed, mount = mount, vibrationStd = vibration, accelBias = Vec3(0.05, -0.04, 0.03))
            .oval(laps = 4, speed = 20.0).toList()
        val cut = samples.last().tNs - 20_000_000_000L
        val ins = StrapdownIns(vehicle = options)
        var errAtCut: Vec3? = null
        samples.forEach {
            ins.feed(if (it.tNs >= cut) it.copy(gnss = null) else it)
            if (errAtCut == null && it.tNs >= cut) errAtCut = ins.latest()!!.position - it.truePos
        }
        val err = ins.latest()!!.position - samples.last().truePos
        return err.norm() to (err - errAtCut!!).norm()
    }

    private fun outageError(options: VehicleOptions, mount: Quat = Quat.IDENTITY) = outage(options, mount = mount).first

    @Test fun outageDriftSmallerWithConstraint() {
        val with = outageError(VehicleOptions(lateralSigma = 0.5))
        val without = outageError(noConstraint)
        println("Error final tras 20 s sin GNSS: con restricción $with m, sin ella $without m")
        assertTrue("con restricción $with m (sin ella $without m)", with < 20.0)
        // Margen holgado (5,3 m frente a 65 m, 12×): la proporción no depende de la semilla.
        assertTrue("con restricción $with m, sin ella $without m", with < without / 3.0)
    }

    /**
     * Igual, con el teléfono girado (70° de cabeceo, 90° de balanceo y 40° de guiñada respecto al
     * kart): al nivelar, el rumbo del INS sale errado y, sin brújula, sólo el GNSS lo corrige. Sin
     * rumbo GNSS no hay posición ni velocidad horizontal del GNSS, y el error se va a cientos de m:
     * esta prueba también vigila el rumbo.
     *
     * Sin proporción con el caso sin restricción: con este montaje el sesgo se proyecta distinto
     * y el error sin restricción varía mucho con la semilla (20,7 m con la 11 y 4 vueltas; 8,7 m
     * con 7 vueltas), así que una proporción sería cuestión de suerte. Cotas absolutas: el error
     * final (incluye ~2-6 m del ruido del primer fix, que fija el origen) y la deriva DURANTE el
     * corte (medida: 0,45 m; sin restricción, 24,7 m).
     */
    @Test fun outageDriftSmallWithConstraintRotatedMountWithoutCompass() {
        val mount = Quat.fromRotationVector(Vec3(0.0, 0.0, Math.toRadians(40.0))) *
            Quat.fromRotationVector(Vec3(Math.PI / 2, 0.0, 0.0)) *
            Quat.fromRotationVector(Vec3(0.0, Math.toRadians(70.0), 0.0))
        val (with, withDrift) = outage(VehicleOptions(lateralSigma = 0.5), mount = mount)
        val (without, withoutDrift) = outage(noConstraint, mount = mount)
        println("Montaje girado, error final tras 20 s sin GNSS: con restricción $with m (deriva $withDrift m), " +
            "sin ella $without m (deriva $withoutDrift m)")
        assertTrue("con restricción $with m (sin ella $without m)", with < 20.0)
        assertTrue("deriva con restricción $withDrift m (sin ella $withoutDrift m)", withDrift < 3.0)
    }

    /**
     * Con poca vibración la deriva sin restricción ya es pequeña: la restricción no debe empeorarla
     * (antes, un "arriba" inclinado por el sesgo empujaba la altura unos 5 m). Se compara la deriva
     * DURANTE el corte: el error al cortar es ruido del GNSS (σ 2 m) y no depende de la restricción.
     */
    @Test fun constraintDoesNotHurtWithLowVibration() {
        for (seed in listOf(11, 12)) {
            val (withErr, withDrift) = outage(VehicleOptions(), vibration = 0.05, seed = seed)
            val (withoutErr, withoutDrift) = outage(noConstraint, vibration = 0.05, seed = seed)
            println("Vibración 0,05, semilla $seed: con restricción $withErr m (deriva $withDrift m), " +
                "sin ella $withoutErr m (deriva $withoutDrift m)")
            assertTrue("semilla $seed: deriva con restricción $withDrift m, sin ella $withoutDrift m",
                withDrift <= withoutDrift + 0.5)
            if (seed == 11) assertTrue("semilla 11: con restricción $withErr m, sin ella $withoutErr m",
                withErr <= withoutErr + 0.5)
        }
    }
}
