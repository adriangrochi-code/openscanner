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

    @Test fun estadoDelVideoEnElHud() {
        assertEquals(VideoStatus("Video 1080p 60", ok = true), videoStatus(true, "1080p 60", active = true, interrupted = false))
        assertEquals(VideoStatus("Sin video (sin permiso)", ok = false), videoStatus(false, "", active = false, interrupted = false))
        assertEquals(VideoStatus("Sin video (cámara no lista)", ok = false), videoStatus(true, "", active = false, interrupted = false))
        assertEquals(VideoStatus("Video cortado", ok = false), videoStatus(true, "1080p 60", active = false, interrupted = true))
        assertEquals(VideoStatus("Sin video", ok = false), videoStatus(true, "1080p 60", active = false, interrupted = false))
    }
}
