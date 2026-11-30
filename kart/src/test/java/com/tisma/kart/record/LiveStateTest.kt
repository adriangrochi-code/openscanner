package com.tisma.kart.record

import com.tisma.kart.accel.AccelRun
import com.tisma.kart.accel.AccelSplit
import com.tisma.kart.laps.Lap
import com.tisma.kart.laps.LapState
import com.tisma.scanner.ins.InsState
import com.tisma.scanner.ins.Quat
import com.tisma.scanner.ins.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveStateTest {
    private val s = 1_000_000_000L
    private val g = 9.80665

    /** Fixes a `hz` desde `fromNs` hasta `toNs` (incluido). */
    private fun fixes(fromNs: Long, toNs: Long, hz: Int): List<Long> =
        (fromNs..toNs step s / hz).toList()

    private fun ins(vx: Double = 0.0, vy: Double = 0.0) =
        InsState(0L, Quat.IDENTITY, Vec3.ZERO, Vec3(vx, vy, 0.0), stationary = false)

    private fun inputs(nowNs: Long, fixTimes: List<Long> = emptyList(), acc: Double? = null) = LiveInputs(
        nowNs = nowNs, recording = true, sessionDir = "/x", startedNs = 0L,
        locationPermission = true, gpsEnabled = true, fixTimesNs = fixTimes, lastFixAccM = acc,
    )

    @Test fun sinFixEnDosSegundosEsPerdidoYEstimado() {
        val st = liveStateOf(inputs(7_500_000_000L, fixes(0, 5 * s, 10), 2.5))
        assertEquals(GpsStatus.Lost, st.gpsStatus)
        assertTrue(st.estimated)
    }

    @Test fun sinNingunFixAunEsBuscandoYEstimado() {
        val st = liveStateOf(inputs(3 * s))
        assertEquals(GpsStatus.Searching, st.gpsStatus)
        assertTrue(st.estimated)
    }

    @Test fun sinPermisoEsOffAunqueHayaFixes() {
        val st = liveStateOf(inputs(5 * s, fixes(0, 5 * s, 10), 2.5).copy(locationPermission = false))
        assertEquals(GpsStatus.Off, st.gpsStatus)
        assertTrue(st.estimated)
    }

    @Test fun gpsApagadoEsOff() {
        val st = liveStateOf(inputs(5 * s).copy(gpsEnabled = false))
        assertEquals(GpsStatus.Off, st.gpsStatus)
    }

    @Test fun fixesA10HzCon2y5MetrosEsOk() {
        val st = liveStateOf(inputs(10 * s, fixes(0, 10 * s, 10), 2.5))
        val ok = st.gpsStatus as GpsStatus.Ok
        assertEquals(10.0, ok.hz, 0.5)
        assertEquals(2.5, ok.accM, 1e-9)
        assertFalse(st.estimated)
    }

    @Test fun hzSeMideEnVentanaDeDosSegundos() {
        // 1 Hz durante 8 s y luego 10 Hz los últimos 2 s: cuenta sólo la ventana.
        val times = fixes(0, 8 * s, 1) + fixes(8 * s + s / 10, 10 * s, 10)
        val ok = liveStateOf(inputs(10 * s, times, 3.0)).gpsStatus as GpsStatus.Ok
        assertEquals(10.0, ok.hz, 0.5)
    }

    @Test fun velocidadNullAntesDeNivelar() {
        assertNull(liveStateOf(inputs(s)).speedKmh)
    }

    @Test fun velocidadHorizontalDelInsEnKmh() {
        val st = liveStateOf(inputs(s).copy(ins = ins(vx = 3.0, vy = 4.0)))
        assertEquals(18.0, st.speedKmh!!, 1e-9)
    }

    @Test fun stillReadySoloConInsNiveladoYMontajeListo() {
        assertFalse(liveStateOf(inputs(s).copy(ins = null, mountReady = true)).stillReady)
        assertFalse(liveStateOf(inputs(s).copy(ins = ins(), mountReady = false)).stillReady)
        assertTrue(liveStateOf(inputs(s).copy(ins = ins(), mountReady = true)).stillReady)
    }

    @Test fun gProyectadaEnLosEjesDelMontaje() {
        // Teléfono plano (identidad), adelante = +x, izquierda = +y; frena a 0,5 g y gira a la izquierda a 1 g.
        val accel = Vec3(-0.5 * g, 1.0 * g, g)
        val base = inputs(s).copy(
            ins = ins(), forwardBody = Vec3(1.0, 0.0, 0.0), leftBody = Vec3(0.0, 1.0, 0.0), accelBody = accel,
        )
        val ready = liveStateOf(base.copy(mountReady = true))
        assertEquals(-0.5, ready.longitudinalG, 1e-9)
        assertEquals(1.0, ready.lateralG, 1e-9)
        val notReady = liveStateOf(base.copy(mountReady = false))
        assertEquals(0.0, notReady.longitudinalG, 0.0)
        assertEquals(0.0, notReady.lateralG, 0.0)
    }

    @Test fun gRestaElSesgoDelAcelerometro() {
        val st = liveStateOf(inputs(s).copy(
            ins = ins(), mountReady = true, forwardBody = Vec3(1.0, 0.0, 0.0), leftBody = Vec3(0.0, 1.0, 0.0),
            accelBody = Vec3(0.2, 0.0, g), accelBias = Vec3(0.2, 0.0, 0.0),
        ))
        assertEquals(0.0, st.longitudinalG, 1e-9)
    }

    @Test fun pasaLosDemasCampos() {
        val st = liveStateOf(inputs(3 * s).copy(
            headingAligned = true, missingSensors = listOf("pressure"), diskFull = true,
        ))
        assertTrue(st.recording)
        assertEquals("/x", st.sessionDir)
        assertEquals(3000L, st.elapsedMs)
        assertTrue(st.headingAligned)
        assertEquals(listOf("pressure"), st.missingSensors)
        assertTrue(st.diskFull)
    }

    @Test fun eventosDePerdidaYVueltaDelGps() {
        val ok = GpsStatus.Ok(10.0, 2.5)
        assertEquals("gps_lost", gpsEvent(ok, GpsStatus.Lost))
        assertEquals("gps_back", gpsEvent(GpsStatus.Lost, ok))
        assertNull(gpsEvent(GpsStatus.Searching, ok))   // primer fix: no es "vuelta"
        assertNull(gpsEvent(ok, GpsStatus.Ok(9.0, 3.0)))
        assertEquals("gps_lost", gpsEvent(ok, GpsStatus.Off))   // GPS apagado a mitad de sesión
    }

    @Test fun liveStateCarriesLaps() {
        val laps = LapState(
            lapNumber = 3, currentLapMs = 12_000, lastLapMs = 61_234, bestLapMs = 60_100, deltaMs = -150,
            laps = listOf(Lap(1, 0, 60_100_000_000), Lap(2, 60_100_000_000, 121_334_000_000)),
            sectors = emptyList(), idealLapMs = 59_900,
        )
        val st = liveStateOf(inputs(s).copy(laps = laps, finishLineSet = true))
        assertEquals(laps, st.laps)
        assertTrue(st.finishLineSet)
        assertNull(liveStateOf(inputs(s)).laps)
        assertFalse(liveStateOf(inputs(s)).finishLineSet)
    }

    private fun run(start: Long, vararg splits: Pair<Int, Long>) =
        AccelRun(start, splits.map { AccelSplit(it.first, it.second) }, 100.0, null, 120.0)

    @Test fun accelShowsCurrentThenLastForTenSeconds() {
        val cur = run(5 * s, 10 to 700L)
        val last = run(1 * s, 10 to 690L, 100 to 6_900L)
        val best = mapOf(10 to 690L, 100 to 6_900L)
        // En curso: manda la corrida en curso.
        assertEquals(cur, liveStateOf(inputs(6 * s).copy(accelCurrent = cur, lastAccel = last, lastAccelEndNs = 5 * s)).accel)
        // Terminada hace 9,9 s: se sigue mostrando; a los 10 s ya no.
        val after = inputs(0).copy(lastAccel = last, lastAccelEndNs = 8 * s, bestAccel = best)
        assertEquals(last, liveStateOf(after.copy(nowNs = 8 * s + 9_900_000_000L)).accel)
        assertNull(liveStateOf(after.copy(nowNs = 18 * s)).accel)
        assertEquals(best, liveStateOf(after.copy(nowNs = 18 * s)).bestAccel)
    }

    @Test fun finishLineMarkIsPublished() {
        assertEquals(FinishLineMark.Idle, liveStateOf(inputs(s)).finishLineMark)
        assertEquals(FinishLineMark.Measuring, liveStateOf(inputs(s).copy(finishLineMark = FinishLineMark.Measuring)).finishLineMark)
    }

    @Test fun launchAccelWithoutMountUsesHorizontalLinear() {
        // Teléfono inclinado 20° sobre X; empuje de 4 m/s² horizontal (en el mundo) + gravedad, más un sesgo conocido.
        val q = Quat.fromRotationVector(Vec3(Math.toRadians(20.0), 0.0, 0.0))
        val st = InsState(0, q, Vec3.ZERO, Vec3.ZERO, false)
        val bias = Vec3(0.1, -0.2, 0.05)
        val world = Vec3(0.0, 4.0, 9.80665)
        val body = q.conj().rotate(world) + bias
        assertEquals(4.0, launchAccel(st, false, body, bias, Vec3.ZERO, Vec3.ZERO), 1e-3)
        // Con montaje listo, la componente de adelante (con signo).
        val fwdBody = q.conj().rotate(Vec3(0.0, -1.0, 0.0))
        assertEquals(-4.0, launchAccel(st, true, body, bias, fwdBody, Vec3.ZERO), 1e-3)
        assertEquals(0.0, launchAccel(null, false, body, bias, Vec3.ZERO, Vec3.ZERO), 0.0)
    }
}
