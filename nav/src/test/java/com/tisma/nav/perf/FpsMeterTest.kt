package com.tisma.nav.perf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FpsMeterTest {
    @Test
    fun `antes de 15 muestras dice midiendo`() {
        val m = FpsMeter()
        m.onPrefs(Quality.ALTA, showFps = true)
        repeat(14) { m.add(50.0) }
        assertEquals("50 fps · midiendo…", m.chip(50.4))
        assertNull(m.result())
        m.add(50.0)
        assertEquals("50 fps · Fluido", m.chip(50.4))
    }

    @Test
    fun `cambiar la calidad empieza de cero`() {
        val m = FpsMeter()
        m.onPrefs(Quality.ALTA, showFps = true)
        repeat(20) { m.add(15.0) }
        assertTrue(m.onPrefs(Quality.MEDIA, showFps = true))
        assertEquals(0, m.count)
        assertNull(m.result())
        repeat(15) { m.add(45.0) }
        assertEquals("Fluido", m.result()!!.verdict)
        assertEquals(Quality.MEDIA, m.quality)
    }

    @Test
    fun `apagar y prender el medidor empieza de cero`() {
        val m = FpsMeter()
        m.onPrefs(Quality.ALTA, showFps = true)
        repeat(20) { m.add(40.0) }
        assertTrue(m.onPrefs(Quality.ALTA, showFps = false))
        assertTrue(m.onPrefs(Quality.ALTA, showFps = true))
        assertEquals(0, m.count)
    }

    @Test
    fun `los mismos ajustes no borran nada`() {
        val m = FpsMeter()
        m.onPrefs(Quality.BAJA, showFps = true)
        repeat(20) { m.add(40.0) }
        assertFalse(m.onPrefs(Quality.BAJA, showFps = true))
        assertEquals(20, m.count)
    }

    @Test
    fun `el resultado cubre toda la medicion, no sólo los últimos 30 s`() {
        val m = FpsMeter()
        m.onPrefs(Quality.ALTA, showFps = true)
        repeat(100) { m.add(18.0) } // 100 s lentos
        repeat(30) { m.add(55.0) } // 30 s fluidos al final
        assertEquals("55 fps · Fluido", m.chip(55.0)) // el chip mira los últimos 30 s
        val r = m.result()!!
        assertEquals(130, r.samples)
        assertEquals("Lento", r.verdict) // el resultado guardado, la medición entera
        assertEquals(18.0, r.p10, 0.001)
        assertEquals(18.0, r.p50, 0.001)
    }

    @Test
    fun `add avisa cuando toca guardar`() {
        val m = FpsMeter()
        m.onPrefs(Quality.ALTA, showFps = true)
        val due = (1..25).map { m.add(40.0) != null }
        // Desde la 15.ª muestra, cada 5: la 15, la 20 y la 25.
        assertEquals(listOf(15, 20, 25), due.withIndex().filter { it.value }.map { it.index + 1 })
    }
}
