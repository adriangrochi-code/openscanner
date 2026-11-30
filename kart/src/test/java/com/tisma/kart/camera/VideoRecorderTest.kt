package com.tisma.kart.camera

import androidx.camera.video.VideoRecordEvent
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

    // Segmentos de 5 min: el límite de duración (o de tamaño) es un cambio de archivo esperado.
    private val duration = VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
    private val size = VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED

    @Test fun limiteDeDuracionEsCambioDeSegmento() =
        assertEquals(FinalizeKind.ROLL_OVER, finalizeKind(false, null, true, duration))
    @Test fun limiteDeTamanoEsCambioDeSegmento() =
        assertEquals(FinalizeKind.ROLL_OVER, finalizeKind(false, null, true, size))
    @Test fun cambioDeSegmentoNoEsInterrupcion() = assertEquals(false, wasInterruptedCut(false, null, true, duration))
    @Test fun detalleDelCambioDeSegmento() = assertEquals("segmento (error $duration)", stopDetail(false, null, true, duration))
    @Test fun pararJustoAlLimiteNoAbreOtroSegmento() =
        assertEquals(FinalizeKind.STOPPED, finalizeKind(true, null, true, duration))
    @Test fun rebindAlLimiteEsCorte() =
        assertEquals(FinalizeKind.INTERRUPTED, finalizeKind(false, "rebind", true, duration))
    @Test fun otroErrorSinPedirloEsCorte() =
        assertEquals(FinalizeKind.INTERRUPTED, finalizeKind(false, null, true, VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA))
    @Test fun paradaPedidaEsParada() = assertEquals(FinalizeKind.STOPPED, finalizeKind(true, null, false, 0))
}
