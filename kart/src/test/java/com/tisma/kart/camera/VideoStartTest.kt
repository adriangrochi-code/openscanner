package com.tisma.kart.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoStartTest {
    /** Todo listo para arrancar el primer video de la sesión B. */
    private val ready = VideoStartInputs(
        onHud = true, recording = true, sessionDir = "/s/B", cameraReady = true, videoActive = false,
        interrupted = false, videoSession = null, resumed = true, landscape = true,
    )

    @Test fun primerVideoDeLaSesion() = assertTrue(shouldStartVideo(ready))

    @Test fun yaArrancadoEnEstaSesionNoSeRepite() =
        assertFalse(shouldStartVideo(ready.copy(videoSession = "/s/B")))

    @Test fun cortadoSeReanuda() =
        assertTrue(shouldStartVideo(ready.copy(videoSession = "/s/B", interrupted = true)))

    @Test fun pararDesdeLaNotificacionYEmpezarOtraSesion() {
        // Sesión A parada desde la notificación: su Finalize aún no llegó, el grabador sigue ocupado.
        val pending = ready.copy(videoSession = "/s/A", videoActive = true)
        assertFalse(shouldStartVideo(pending))
        // Llega el Finalize de A: la sesión B arranca su video (no se queda sin video).
        assertTrue(shouldStartVideo(pending.copy(videoActive = false)))
    }

    @Test fun condicionesQueImpidenArrancar() {
        assertFalse(shouldStartVideo(ready.copy(onHud = false)))
        assertFalse(shouldStartVideo(ready.copy(recording = false)))
        assertFalse(shouldStartVideo(ready.copy(sessionDir = null)))
        assertFalse(shouldStartVideo(ready.copy(cameraReady = false)))
        assertFalse(shouldStartVideo(ready.copy(videoActive = true)))
        assertFalse(shouldStartVideo(ready.copy(resumed = false)))
        assertFalse(shouldStartVideo(ready.copy(landscape = false)))
    }

    @Test fun primerIntentoSinEspera() = assertEquals(VideoAction.START, videoAction(ready, attempts = 0))

    @Test fun nadaQueHacerSiNoCorresponde() =
        assertEquals(VideoAction.WAIT, videoAction(ready.copy(videoSession = "/s/B"), attempts = 0))

    @Test fun reanudarTrasUnCorteEsperaUnPoco() =
        assertEquals(VideoAction.START_AFTER_BACKOFF, videoAction(ready.copy(videoSession = "/s/B", interrupted = true), attempts = 0))

    @Test fun reintentoTrasUnFalloEsperaUnPoco() =
        assertEquals(VideoAction.START_AFTER_BACKOFF, videoAction(ready, attempts = 1))

    /**
     * El equipo rechaza la configuración: start() devuelve true pero el Recorder finaliza con error
     * antes de cualquier Start. Cada Finalize marca «interrumpido» y se vuelve a intentar, pero sin
     * Start el contador no vuelve a cero: al llegar al tope se abandona (no hay bucle infinito).
     */
    @Test fun finalizaSinStartNoReintentaParaSiempre() {
        var attempts = 0
        var inputs = ready
        var starts = 0
        repeat(1000) {
            when (videoAction(inputs, attempts, maxAttempts = 20)) {
                VideoAction.START, VideoAction.START_AFTER_BACKOFF -> {
                    attempts++; starts++
                    // start() == true: la sesión queda con video… y el Finalize llega con error, sin Start.
                    inputs = inputs.copy(videoSession = "/s/B", interrupted = true)
                    attempts = attemptsAfterEvent(attempts, "video_stop")
                }
                VideoAction.GIVE_UP, VideoAction.WAIT -> return@repeat
            }
        }
        assertEquals(20, starts)
        assertEquals(VideoAction.GIVE_UP, videoAction(inputs, attempts, maxAttempts = 20))
    }

    @Test fun soloElStartReiniciaElContador() {
        assertEquals(0, attemptsAfterEvent(7, "video_start"))
        assertEquals(7, attemptsAfterEvent(7, "video_stop"))
        assertEquals(7, attemptsAfterEvent(7, "video_segment"))
    }

    @Test fun abandonadoDiceSinVideo() =
        assertEquals(VideoStatus("Sin video", ok = false), videoStatus(true, "1080p 60", active = false, interrupted = true, gaveUp = true))

    @Test fun estadoDelVideoEnElHud() {
        assertEquals(VideoStatus("Video 1080p 60", ok = true), videoStatus(true, "1080p 60", active = true, interrupted = false))
        assertEquals(VideoStatus("Sin video (sin permiso)", ok = false), videoStatus(false, "", active = false, interrupted = false))
        assertEquals(VideoStatus("Sin video (cámara no lista)", ok = false), videoStatus(true, "", active = false, interrupted = false))
        assertEquals(VideoStatus("Video cortado", ok = false), videoStatus(true, "1080p 60", active = false, interrupted = true))
        assertEquals(VideoStatus("Sin video", ok = false), videoStatus(true, "1080p 60", active = false, interrupted = false))
    }
}
