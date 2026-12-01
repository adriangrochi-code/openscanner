package com.tisma.nav.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadNameTest {
    @Test
    fun `sin nombre no hay píldora`() {
        assertNull(roadLabel(null))
        assertNull(roadLabel("null"))
        assertNull(roadLabel("  "))
        assertNull(roadLabel(""))
    }

    @Test
    fun `nombre largo se recorta a 40 con puntos suspensivos`() {
        val raw = "Avenida del Libertador General Juan Antonio Lavall" // 50 caracteres
        assertEquals(50, raw.length)
        val out = roadLabel(raw)!!
        assertEquals(40, out.length)
        assertTrue(out, out.endsWith("…"))
        assertEquals(raw.take(39), out.dropLast(1))
    }

    @Test
    fun `nombre normal queda igual`() {
        assertEquals("Av. Italia", roadLabel("Av. Italia"))
        assertEquals("Av. 18 de Julio", roadLabel("  Av. 18 de Julio "))
    }
}
