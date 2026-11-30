package com.tisma.kart.hud

import com.tisma.kart.accel.AccelRun
import com.tisma.kart.accel.AccelSplit
import com.tisma.kart.laps.LapState
import com.tisma.kart.laps.SectorState
import com.tisma.kart.record.FinishLineMark
import com.tisma.kart.record.GpsStatus
import com.tisma.kart.record.LiveState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HudModelTest {
    private val base = LiveState.IDLE.copy(recording = true, sessionDir = "/s")

    @Test fun velocidadSeRedondeaAKmHEnteros() {
        assertEquals("87", hudModelOf(base.copy(speedKmh = 87.4)).speedText)
        assertEquals("88", hudModelOf(base.copy(speedKmh = 87.6)).speedText)
        assertEquals("0", hudModelOf(base.copy(speedKmh = 0.2)).speedText)
    }

    @Test fun sinVelocidadDelInsMuestraRaya() {
        assertEquals("—", hudModelOf(base.copy(speedKmh = null)).speedText)
    }

    @Test fun gpsPerdidoEsEstimado() {
        val m = hudModelOf(base.copy(gpsStatus = GpsStatus.Lost, estimated = true))
        assertEquals(GpsChip.ESTIMATED, m.gpsChip)
    }

    @Test fun sinPermisoDeUbicacionEsOff() {
        assertEquals(GpsChip.OFF, hudModelOf(base.copy(gpsStatus = GpsStatus.Off, estimated = true)).gpsChip)
    }

    @Test fun buscandoYConFix() {
        assertEquals(GpsChip.SEARCHING, hudModelOf(base.copy(gpsStatus = GpsStatus.Searching, estimated = true)).gpsChip)
        assertEquals(GpsChip.OK, hudModelOf(base.copy(gpsStatus = GpsStatus.Ok(10.0, 2.0), estimated = false)).gpsChip)
    }

    @Test fun tiempoDeSesionEnMinutosSegundosYDecimas() {
        assertEquals("2:05.3", hudModelOf(base.copy(elapsedMs = 125_300)).elapsedText)
        assertEquals("0:00.0", hudModelOf(base.copy(elapsedMs = 0)).elapsedText)
        assertEquals("0:59.9", hudModelOf(base.copy(elapsedMs = 59_999)).elapsedText)   // décimas truncadas
        assertEquals("61:00.0", hudModelOf(base.copy(elapsedMs = 3_660_000)).elapsedText)
    }

    @Test fun gTotalConUnDecimalSoloConElMontajeListo() {
        val ready = base.copy(stillReady = true, lateralG = 1.2, longitudinalG = -0.9)
        assertEquals("1.5 g", hudModelOf(ready).gText)   // hypot(1.2, 0.9) = 1.5
        assertEquals("— g", hudModelOf(ready.copy(stillReady = false)).gText)
    }

    @Test fun puntoRecSoloGrabando() {
        assertTrue(hudModelOf(base).recDot)
        assertFalse(hudModelOf(base.copy(recording = false)).recDot)
    }

    @Test fun textoDelChipGps() {
        assertEquals("GPS 10 Hz", gpsChipText(GpsStatus.Ok(9.6, 2.0)))
        assertEquals("SIN GPS · ESTIMADO", gpsChipText(GpsStatus.Lost))
        assertEquals("BUSCANDO GPS", gpsChipText(GpsStatus.Searching))
        assertEquals("GPS APAGADO", gpsChipText(GpsStatus.Off))
    }

    @Test fun checklistDeGps() {
        assertEquals("GPS con señal · 10 Hz · ±2 m", gpsChecklistText(GpsStatus.Ok(10.0, 2.4)))
        assertEquals("GPS con señal · 10 Hz", gpsChecklistText(GpsStatus.Ok(10.0, Double.NaN)))
        assertEquals("Buscando señal de GPS", gpsChecklistText(GpsStatus.Searching))
        assertEquals("Sin GPS: se graba igual, con posición estimada", gpsChecklistText(GpsStatus.Off))
    }

    // --- Vueltas, sectores, delta y aceleración (0.2) ---

    private fun sector(i: Int, delta: Long?, done: Boolean = delta != null) =
        SectorState(index = i, timeMs = if (done) 20_000L else null, deltaMs = delta, bestMs = 20_000L, done = done)

    private fun laps(
        lap: Int = 7, current: Long? = 48_312, last: Long? = 49_001, best: Long? = 48_100, delta: Long? = null,
        sectors: List<SectorState> = emptyList(), ideal: Long? = null, lastSectors: List<SectorState> = emptyList(),
    ) = LapState(lap, current, last, best, delta, emptyList(), sectors, ideal, lastSectors)

    @Test fun deltaDeSectorGanaYPierde() {
        val m = hudModelOf(base.copy(laps = laps(sectors = listOf(sector(0, -180), sector(1, 60), sector(2, null)))))
        assertEquals(listOf("\u22120.18" to true, "+0.06" to false, "—" to null), m.sectorTexts)
    }

    @Test fun sectorSinTerminarEsRaya() {
        val m = hudModelOf(base.copy(laps = laps(sectors = listOf(sector(0, null), sector(1, null), sector(2, null)))))
        assertEquals(List(3) { "—" to null }, m.sectorTexts)
        // Terminado pero sin mejor contra qué comparar (primera vuelta): también raya y sin color.
        val first = hudModelOf(base.copy(laps = laps(sectors = listOf(sector(0, null, done = true), sector(1, null), sector(2, null)))))
        assertEquals("—" to null, first.sectorTexts[0])
    }

    @Test fun alEmpezarLaVueltaSeVenLosSectoresDeLaAnterior() {
        // Hasta cerrar S1 de la vuelta en curso se muestran S1–S3 de la última vuelta (así S3 llega a verse).
        val m = hudModelOf(base.copy(laps = laps(
            sectors = listOf(sector(0, null), sector(1, null), sector(2, null)),
            lastSectors = listOf(sector(0, 100), sector(1, -50), sector(2, -1_230)))))
        assertEquals(listOf("+0.10" to false, "\u22120.05" to true, "\u22121.23" to true), m.sectorTexts)
        // Con S1 cerrado ya manda la vuelta en curso.
        val now = hudModelOf(base.copy(laps = laps(
            sectors = listOf(sector(0, -20), sector(1, null), sector(2, null)),
            lastSectors = listOf(sector(0, 100), sector(1, -50), sector(2, -1_230)))))
        assertEquals(listOf("\u22120.02" to true, "—" to null, "—" to null), now.sectorTexts)
    }

    @Test fun tiempoDeVueltaConMilesimas() {
        val m = hudModelOf(base.copy(laps = laps(current = 48_312, last = 61_005, best = 600_000, ideal = 47_950)))
        assertEquals("0:48.312", m.currentLapText)
        assertEquals("1:01.005", m.lastLapText)
        assertEquals("10:00.000", m.bestLapText)
        assertEquals("0:47.950", m.idealText)
        assertEquals("0:48.312", lapTimeText(48_312))
    }

    @Test fun deltaContraLaMejor() {
        val gain = hudModelOf(base.copy(laps = laps(delta = -240)))
        assertEquals("\u22120.24", gain.deltaText)
        assertEquals(true, gain.deltaGain)
        val loss = hudModelOf(base.copy(laps = laps(delta = 60)))
        assertEquals("+0.06", loss.deltaText)
        assertEquals(false, loss.deltaGain)
        val none = hudModelOf(base.copy(laps = laps(delta = null)))
        assertEquals("—", none.deltaText)
        assertNull(none.deltaGain)
    }

    @Test fun barraDelDeltaProporcionalHastaUnSegundo() {
        assertEquals(-0.24, hudModelOf(base.copy(laps = laps(delta = -240))).deltaBar, 1e-9)
        assertEquals(0.5, hudModelOf(base.copy(laps = laps(delta = 500))).deltaBar, 1e-9)
        assertEquals(1.0, hudModelOf(base.copy(laps = laps(delta = 3_000))).deltaBar, 1e-9)
        assertEquals(-1.0, hudModelOf(base.copy(laps = laps(delta = -1_500))).deltaBar, 1e-9)
        assertEquals(0.0, hudModelOf(base.copy(laps = laps(delta = null))).deltaBar, 1e-9)
    }

    @Test fun sinVueltasTodoRaya() {
        val m = hudModelOf(base)
        assertEquals("VUELTA —", m.lapLabel)
        assertEquals("—", m.currentLapText)
        assertEquals("—", m.lastLapText)
        assertEquals("—", m.bestLapText)
        assertEquals("—", m.idealText)
        assertEquals("—", m.deltaText)
        assertNull(m.deltaGain)
        assertEquals(List(3) { "—" to null }, m.sectorTexts)
        // Con línea pero sin cruzarla todavía: igual.
        val waiting = hudModelOf(base.copy(laps = laps(lap = 0, current = null, last = null, best = null)))
        assertEquals("VUELTA —", waiting.lapLabel)
        assertEquals("—", waiting.currentLapText)
    }

    @Test fun rotuloDeVuelta() {
        assertEquals("VUELTA 7", hudModelOf(base.copy(laps = laps(lap = 7))).lapLabel)
    }

    private fun run(vararg splits: Pair<Int, Long>) =
        AccelRun(0L, splits.map { AccelSplit(it.first, it.second) }, 120.0, null, 150.0)

    @Test fun chipDeAceleracionCon100() {
        val m = hudModelOf(base.copy(accel = run(10 to 400, 50 to 3_100, 100 to 6_840, 110 to 8_020)))
        assertEquals("0-100 6.84 s", m.accelChip)
    }

    @Test fun chipDeAceleracionSin100UsaElUmbralMasAlto() {
        assertEquals("0-90 6.12 s", hudModelOf(base.copy(accel = run(10 to 400, 80 to 5_000, 90 to 6_120))).accelChip)
        assertNull(hudModelOf(base.copy(accel = run())).accelChip)
        assertNull(hudModelOf(base.copy(accel = null)).accelChip)
    }

    @Test fun textosDeLaMarcaDeLaLinea() {
        assertNull(finishMarkText(FinishLineMark.Idle))
        assertEquals("Midiendo… quedate quieto (hasta 15 s)", finishMarkText(FinishLineMark.Measuring))
        assertEquals("GPS impreciso, esperá y volvé a marcar", finishMarkText(FinishLineMark.Imprecise))
        assertEquals("Meta guardada para esta pista", finishMarkText(FinishLineMark.Saved))
        assertEquals("Sin GPS: no se pudo marcar", finishMarkText(FinishLineMark.NoGps))
        assertEquals("No se pudo guardar la meta", finishMarkText(FinishLineMark.SaveFailed))
    }

    @Test fun renglonDeLaLineaDeMeta() {
        assertEquals("Línea de meta: guardada", finishLineChecklistText(saved = true))
        assertEquals("Línea de meta: automática", finishLineChecklistText(saved = false))
    }
}
