package com.tisma.kart.hud

import com.tisma.kart.record.GpsStatus
import com.tisma.kart.record.LiveState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
