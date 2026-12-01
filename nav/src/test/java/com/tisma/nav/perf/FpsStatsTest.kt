package com.tisma.nav.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class FpsStatsTest {
    @Test
    fun treintaMuestrasDe45SonFluido() {
        val s = FpsStats()
        repeat(30) { s.add(45.0) }
        assertEquals(45.0, s.p50, 0.001)
        assertEquals(45.0, s.p10, 0.001)
        assertEquals("Fluido", s.verdict)
    }

    @Test
    fun conElQuincePorCientoEn18ElP10EsLento() {
        val s = FpsStats()
        repeat(25) { s.add(45.0) }
        repeat(5) { s.add(18.0) } // 5 de 30 = 17 %: el p10 cae en las lentas
        assertEquals(18.0, s.p10, 0.001)
        assertEquals(45.0, s.p50, 0.001)
        assertEquals("Lento", s.verdict)
    }

    @Test
    fun aceptableEntre20Y30() {
        val s = FpsStats()
        repeat(30) { s.add(25.0) }
        assertEquals("Aceptable", s.verdict)
    }

    @Test
    fun laVentanaDescartaLoViejo() {
        val s = FpsStats(windowS = 30)
        repeat(30) { s.add(10.0) }
        repeat(30) { s.add(50.0) }
        assertEquals(30, s.count)
        assertEquals(50.0, s.p10, 0.001)
        assertEquals("Fluido", s.verdict)
    }
}
