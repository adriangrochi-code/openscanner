package com.tisma.nav.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FpsResultTest {
    @Test
    fun `formato para la hoja de calidad`() {
        val r = FpsResult(p50 = 52.4, p10 = 33.6, verdict = "Fluido", samples = 120)
        assertEquals("ALTA: Fluido · p10 34 · p50 52 (n=120)", r.format(Quality.ALTA))
    }

    @Test
    fun `sin resultado dice sin medir`() {
        assertEquals("MEDIA: sin medir", FpsResult.format(Quality.MEDIA, null))
    }

    @Test
    fun `ida y vuelta por texto`() {
        val r = FpsResult(p50 = 41.5, p10 = 22.25, verdict = "Aceptable", samples = 77)
        assertEquals(r, FpsResult.decode(r.encode()))
    }

    @Test
    fun `texto roto es null`() {
        assertNull(FpsResult.decode(null))
        assertNull(FpsResult.decode(""))
        assertNull(FpsResult.decode("1;2"))
        assertNull(FpsResult.decode("a;b;Fluido;3"))
    }
}
