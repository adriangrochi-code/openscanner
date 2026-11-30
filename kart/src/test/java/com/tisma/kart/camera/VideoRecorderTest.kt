package com.tisma.kart.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoRecorderTest {
    @Test fun etiqueta() = assertEquals("1080p 60", qualityLabel(1080, 60))
    @Test fun sesentaSiRangoLoCubre() = assertEquals(60, chooseFps(listOf(15 to 30, 30 to 60)))
    @Test fun treintaSiNo() = assertEquals(30, chooseFps(listOf(15 to 30, 24 to 30)))
    @Test fun paradaNormal() = assertEquals("ok", stopDetail(true, null, false, 0))
    @Test fun paradaConError() = assertEquals("error 3", stopDetail(true, null, true, 3))
    @Test fun cortePorCiclo() = assertEquals("interrumpido (error 8)", stopDetail(false, null, true, 8))
    @Test fun corePorRebind() = assertEquals("interrumpido (rebind)", stopDetail(false, "rebind", false, 0))
    @Test fun interrupcionRebind() = assertEquals(true, wasInterruptedCut(false, "rebind"))
    @Test fun interrupcionCiclo() = assertEquals(true, wasInterruptedCut(false, null))
    @Test fun paradaPedidaNoInterrumpe() = assertEquals(false, wasInterruptedCut(true, null))
}
