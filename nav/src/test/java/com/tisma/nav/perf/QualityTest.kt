package com.tisma.nav.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class QualityTest {
    // En el teléfono del dueño (dpr 3.25) el lienzo de ALTA era 1199x2652 a 21 fps: se limita la
    // densidad de píxeles del mapa según la calidad.
    @Test
    fun `densidad de píxeles por calidad`() {
        assertEquals(2.0, Quality.ALTA.settings.pixelRatio, 1e-9)
        assertEquals(1.6, Quality.MEDIA.settings.pixelRatio, 1e-9)
        assertEquals(1.25, Quality.BAJA.settings.pixelRatio, 1e-9)
    }
}
