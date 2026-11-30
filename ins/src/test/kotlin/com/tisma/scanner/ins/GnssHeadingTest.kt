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

    /**
     * Arranque lento (2 m/s² hasta 15 m/s, luego 25 s en recta) con el kart mirando `yawDeg` a la
     * izquierda del norte: sin brújula, el INS nivela con rumbo 0 y el error inicial es `yawDeg`.
     * Hay un corte de GNSS de 3 s a los 7 s del arranque. Devuelve el error máximo de rumbo tras
     * 30 s (grados), el error del sesgo del acelerómetro al final (m/s²) y la deriva de posición
     * durante el corte (m: cuánto cambió el error; el error al cortar es ruido del GNSS).
     */
    private fun slowLaunch(yawDeg: Double, seed: Int): Triple<Double, Double, Double> {
        // Sesgo verdadero nulo (como en las pruebas del revisor): así ‖kf.b‖ mide sólo lo que el
        // filtro mete en el sesgo. Con (0,05; −0,04; 0,03) el error queda en 0,06-0,08 m/s² en
        // cualquier rumbo: en recta y sin paradas el sesgo apenas es observable.
        val bias = Vec3.ZERO
        val samples = KartSim(seed = seed, vibrationStd = 0.5, accelBias = bias, initialHeadingDeg = yawDeg)
            .straight(speed = 15.0, seconds = 25.0, accel = 2.0).toList()
        val t0 = samples.first().tNs
        val launch = t0 + (KartSim.REST_S * 1e9).toLong()
        val cut = launch + 7_000_000_000L
        val back = cut + 3_000_000_000L
        val after = t0 + 30_000_000_000L
        val ins = StrapdownIns(vehicle = VehicleOptions())
        var errAtCut: Vec3? = null
        var drift = Double.NaN
        var maxErr = 0.0
        for (s in samples) {
            ins.feed(if (s.tNs in cut until back) s.copy(gnss = null) else s)
            if (errAtCut == null && s.tNs >= cut) errAtCut = ins.latest()!!.position - s.truePos
            if (drift.isNaN() && s.tNs >= back - 1_000_000L)
                drift = (ins.latest()!!.position - s.truePos - errAtCut!!).norm()
            if (s.tNs >= after) maxErr = maxOf(maxErr, abs(headingErrorDeg(ins.filter.q, s.trueOrientation)))
        }
        assertTrue(ins.headingAligned)
        return Triple(maxErr, (ins.kf.b - bias).norm(), drift)
    }

    /**
     * Sin brújula el rumbo inicial es cualquiera (en el campo, 0-360°). Antes de alinear el rumbo
     * con el GNSS no se puede fusionar la posición ni la velocidad horizontal del GNSS: se
     * mezclarían dos marcos, el sesgo absorbería la diferencia y, cerca de 180°, "adelante" del
     * montaje se invertiría y el rumbo quedaría 180° errado. Semillas 21 y 31: las del revisor.
     */
    @Test fun slowLaunchWithAnyInitialHeading() {
        val runs = listOf(21, 31).flatMap { seed -> listOf(0.0, 90.0, 180.0).map { yaw -> Triple(seed, yaw, slowLaunch(yaw, seed)) } }
        for ((seed, yaw, r) in runs) println("Arranque lento, semilla $seed, rumbo inicial $yaw°: error de rumbo " +
            "tras 30 s ${r.first}°, error del sesgo ${r.second} m/s², deriva en el corte de 3 s ${r.third} m")
        for ((seed, yaw, r) in runs) {
            val (headErr, biasErr, drift) = r
            assertTrue("semilla $seed, $yaw°: error de rumbo $headErr°", headErr < 3.0)
            assertTrue("semilla $seed, $yaw°: error del sesgo $biasErr m/s²", biasErr < 0.1)
            assertTrue("semilla $seed, $yaw°: deriva en el corte $drift m", drift < 2.0)
            // Antes de alinear todo es del marco INS, y al alinear se gira entero: el resultado casi
            // no depende del rumbo inicial. Con la fusión en marcos mezclados, a 90° el sesgo se iba
            // 0,03-0,07 m/s² y la deriva 0,3 m respecto de 0° (cotas holgadas en los dos sentidos).
            val (_, bias0, drift0) = runs.first { it.first == seed && it.second == 0.0 }.third
            assertTrue("semilla $seed, $yaw°: sesgo $biasErr frente a $bias0 a 0°", abs(biasErr - bias0) < 0.01)
            assertTrue("semilla $seed, $yaw°: deriva $drift frente a $drift0 a 0°", abs(drift - drift0) < 0.1)
        }
    }

    /**
     * GNSS con 150 ms de retraso en el óvalo (curvas a 0,67 rad/s): en las curvas el rumbo GNSS
     * va ~6° por detrás del real. La corrección continua no debe seguirlo (sólo con giro pequeño y
     * con una ganancia por tiempo, no por fix): en las rectas el error de rumbo queda < 2°.
     * La regla anterior (10 % del error en cada fix, siempre) daba más en la salida de cada curva.
     */
    @Test fun gnssLatencyDoesNotBendHeadingInCorners() {
        for (seed in listOf(21, 31)) {
            val samples = KartSim(seed = seed, vibrationStd = 0.5, gnssLatencyS = 0.15).oval(laps = 4, speed = 20.0).toList()
            val ins = StrapdownIns(vehicle = VehicleOptions())
            val after = samples.first().tNs + 30_000_000_000L
            var maxStraight = 0.0
            for (s in samples) {
                ins.feed(s)
                if (s.tNs >= after && s.trueYawRate == 0.0)
                    maxStraight = maxOf(maxStraight, abs(headingErrorDeg(ins.filter.q, s.trueOrientation)))
            }
            println("GNSS con 150 ms de retraso, semilla $seed: error de rumbo máximo en las rectas $maxStraight°")
            assertTrue(ins.headingAligned)
            assertTrue("semilla $seed: error de rumbo en las rectas $maxStraight°", maxStraight < 2.0)
        }
    }

    /**
     * La corrección continua del rumbo va por tiempo, no por fix: un error de 5° metido en recta ya
     * alineado baja a ~5°·e⁻¹ ≈ 1,8° en τ = 7 s, con el GNSS a 10 Hz o a 1 Hz. La regla anterior
     * (10 % por fix) lo dejaba en 0,08° a 10 Hz y en 2,5° a 1 Hz.
     */
    @Test fun headingCorrectionIsTimeBasedNotPerFix() {
        fun remaining(everyNthFix: Int): Double {
            val samples = KartSim(seed = 41, vibrationStd = 0.5).straight(speed = 20.0, seconds = 30.0).toList()
            val ins = StrapdownIns(vehicle = VehicleOptions())
            val inject = samples.first().tNs + 15_000_000_000L
            val tau = (VehicleOptions().gnssHeadingTauS * 1e9).toLong()
            var injected = false
            var fixes = 0
            for (s in samples) {
                ins.feed(if (s.gnss != null && fixes++ % everyNthFix != 0) s.copy(gnss = null) else s)
                if (!injected && s.tNs >= inject) { assertTrue(ins.headingAligned); ins.filter.rotateYaw(Math.toRadians(5.0)); injected = true }
                if (s.tNs >= inject + tau) return headingErrorDeg(ins.filter.q, s.trueOrientation)
            }
            error("la simulación es corta")
        }
        val at10 = remaining(1); val at1 = remaining(10)
        println("Error de rumbo de 5° tras τ: con GNSS a 10 Hz $at10°, a 1 Hz $at1°")
        for (e in listOf(at10, at1)) assertTrue("queda $e° (esperado ~1,8°)", e in 1.2..2.5)
        assertTrue("10 Hz $at10°, 1 Hz $at1°", abs(at10 - at1) < 0.5)
    }

    /**
     * Al alinear de golpe el historial gira con el marco: un estado de antes de alinear, pedido
     * después, está en el marco nuevo (si no, la interpolación mezclaría marcos 90° distintos).
     */
    @Test fun historyFollowsHeadingSnap() {
        val samples = KartSim(seed = 21, vibrationStd = 0.5, initialHeadingDeg = 90.0)
            .straight(speed = 15.0, seconds = 5.0, accel = 2.0).toList()
        val ins = StrapdownIns(vehicle = VehicleOptions())
        // 1 s después del arranque: velocidad 2 m/s, aún sin alinear (hace falta > 5 m/s).
        val probe = samples.first { it.tNs >= samples.first().tNs + ((KartSim.REST_S + 1.0) * 1e9).toLong() }
        var alignedAt = -1L
        for (s in samples) {
            ins.feed(s)
            if (s.tNs == probe.tNs) assertFalse(ins.headingAligned)
            if (alignedAt < 0 && ins.headingAligned) alignedAt = s.tNs
        }
        assertTrue(alignedAt > probe.tNs)
        val st = ins.stateAt(probe.tNs)!!
        val angle = Math.toDegrees(atan2(st.velocity.y, st.velocity.x) - atan2(probe.trueVel.y, probe.trueVel.x))
        val err = abs((angle + 540.0) % 360.0 - 180.0)
        println("Historial tras alinear: dirección de la velocidad de antes con error $err°, rumbo ${headingErrorDeg(st.orientation, probe.trueOrientation)}°")
        assertTrue("dirección de la velocidad $err°", err < 5.0)
        assertTrue("rumbo", abs(headingErrorDeg(st.orientation, probe.trueOrientation)) < 5.0)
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
