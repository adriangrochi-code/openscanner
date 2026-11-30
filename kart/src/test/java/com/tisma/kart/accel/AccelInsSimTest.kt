package com.tisma.kart.accel

import com.tisma.kart.record.launchAccel
import com.tisma.scanner.ins.KartSim
import com.tisma.scanner.ins.Quat
import com.tisma.scanner.ins.StrapdownIns
import com.tisma.scanner.ins.Vec3
import com.tisma.scanner.ins.VehicleOptions
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Integración del 0-100 por el camino real: un [StrapdownIns] de vehículo (como en el servicio) con el simulador de
 * :ins, y el [AccelTimer] alimentado como `RecordingService.feedTimers`: a 50 Hz con la última muestra del INS
 * (velocidad horizontal corregida con el Doppler mientras el rumbo no está alineado, `stationary`) y la aceleración
 * longitudinal ([launchAccel]) del acelerómetro suavizado con τ = [AccelTimer.LAUNCH_ACCEL_SMOOTH_S] (como
 * `SensorSource.accelLaunch`). Es la primera arrancada de la sesión: el montaje se aprende con ese mismo empuje.
 * La verdad: arranca a los 3 s (1 s de inicio + 2 s quieto).
 *
 * Medido (30 corridas: 5 semillas × vibración 0,05/0,5/1,5 m/s² × {4 m/s², 2,5 m/s² con el teléfono de canto}):
 * antes, la primera arrancada no se medía (sin montaje, aceleración longitudinal 0); con σ = 1,5 m/s² ni se armaba
 * (el `stationary` del INS parpadea) y, ya armada, el INS sin alinear derivaba (0-100 hasta 0,21 s corto). Ahora:
 * error máximo 0,067 s en 0-50 y 0,052 s en 0-100 (t0 llega 20–40 ms tarde por el suavizado y la cadencia de 50 Hz).
 */
class AccelInsSimTest {

    private class Result(val run: AccelRun?, val t0ErrS: Double?)

    private fun simulate(seed: Int, vibration: Double, mount: Quat = Quat.IDENTITY, accel: Double = 4.0): Result {
        val sim = KartSim(seed = seed, vibrationStd = vibration, mount = mount)
        val nav = StrapdownIns(vehicle = VehicleOptions())
        val timer = AccelTimer()
        var smooth: Vec3? = null
        var lastAccelNs = 0L
        var lastFedNs = Long.MIN_VALUE
        var nextFeedNs = 0L
        var run: AccelRun? = null
        val corr = DopplerSpeedCorrection()
        var lastCorrFixNs = Long.MIN_VALUE
        var lastFixNs = 0L
        var lastFixSpeed = 0.0
        for (s in sim.straight(speed = 30.0, seconds = 3.0, accel = accel)) {
            nav.onAccel(s.tNs, s.accel)
            val dt = if (lastAccelNs == 0L) 0.0 else (s.tNs - lastAccelNs) * 1e-9
            lastAccelNs = s.tNs
            smooth = smooth?.let { it + (s.accel - it) * (dt / AccelTimer.LAUNCH_ACCEL_SMOOTH_S).coerceIn(0.0, 1.0) } ?: s.accel
            nav.onGyro(s.tNs, s.gyro)
            s.gnss?.let { f ->
                nav.onGnss(f.lat, f.lon, f.alt, f.horizAcc, null, f.speed, f.bearingDeg, f.speedAcc)
                lastFixNs = s.tNs; lastFixSpeed = f.speed
            }
            if (s.tNs < nextFeedNs) continue
            nextFeedNs = s.tNs + FEED_NS
            val st = nav.latest() ?: continue
            if (st.timestampNs <= lastFedNs) continue
            lastFedNs = st.timestampNs
            // Como feedTimers: sin el rumbo alineado (el INS aún no fusiona el Doppler) el fix nuevo corrige la
            // velocidad con la del INS en su instante; alineado, manda la del INS.
            if (lastFixNs > lastCorrFixNs && !nav.headingAligned) {
                lastCorrFixNs = lastFixNs
                nav.stateAt(lastFixNs)?.let { corr.onFix(lastFixNs, hypot(it.velocity.x, it.velocity.y), lastFixSpeed) }
            }
            if (st.stationary) corr.onStationary()
            val m = nav.mount!!
            val fwd = launchAccel(st, m.isReady, smooth, nav.accelBias(), m.forwardBody, m.leftBody)
            val insSpeed = hypot(st.velocity.x, st.velocity.y)
            timer.onSample(st.timestampNs, if (nav.headingAligned) insSpeed else corr.speed(insSpeed), fwd, st.stationary, null)?.let { run = it }
        }
        val r = run ?: timer.current
        return Result(r, r?.let { (it.startNs - LAUNCH_NS) / 1e9 })
    }

    private fun splitErrS(run: AccelRun, kmh: Int, accel: Double = 4.0): Double {
        val got = run.splits.firstOrNull { it.toKmh == kmh }
        assertNotNull("sin $kmh km/h: ${run.splits}", got)
        return got!!.timeMs / 1000.0 - kmh / 3.6 / accel
    }

    @Test fun firstLaunchOfSessionIsMeasuredWithin100ms() {
        val lines = ArrayList<String>()
        var worst = 0.0
        // Teléfono de canto (girado 90° sobre su eje vertical) e inclinado 15°: «adelante» no es ningún eje del teléfono.
        val rotated = Quat.fromRotationVector(Vec3(0.0, 0.0, Math.PI / 2)) * Quat.fromRotationVector(Vec3(Math.toRadians(15.0), 0.0, 0.0))
        for (seed in 1..5) for (vib in listOf(0.05, 0.5, 1.5)) for ((accel, mount) in listOf(4.0 to Quat.IDENTITY, 2.5 to rotated)) {
            val r = simulate(seed, vib, mount, accel)
            val name = "semilla $seed vib $vib a $accel${if (mount == rotated) " de canto" else ""}"
            assertNotNull("$name: no midió la arrancada", r.run)
            val e50 = splitErrS(r.run!!, 50, accel)
            val e100 = splitErrS(r.run, 100, accel)
            lines += "$name: t0 %+.3f s, 0-50 %+.3f s, 0-100 %+.3f s".format(r.t0ErrS, e50, e100)
            worst = maxOf(worst, abs(e50), abs(e100))
        }
        println(lines.joinToString("\n"))
        assertTrue("error máximo $worst s\n" + lines.joinToString("\n"), worst <= 0.1)
    }

    private companion object {
        const val FEED_NS = 20_000_000L
        const val LAUNCH_NS = 3_000_000_000L
    }
}
