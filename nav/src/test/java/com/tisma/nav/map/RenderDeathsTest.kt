package com.tisma.nav.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderDeathsTest {
    @Test
    fun `tres reconstrucciones y a la cuarta muerte se para`() {
        val d = RenderDeaths()
        assertTrue(d.onGone()); assertEquals(1, d.rebuilds)
        assertTrue(d.onGone()); assertEquals(2, d.rebuilds)
        assertTrue(d.onGone()); assertEquals(3, d.rebuilds)
        assertFalse(d.onGone())
        assertFalse(d.onGone())
        assertEquals(3, d.rebuilds)
    }

    @Test
    fun `reintentar a mano vuelve a contar desde cero`() {
        val d = RenderDeaths(maxRebuilds = 1)
        assertTrue(d.onGone())
        assertFalse(d.onGone())
        d.reset()
        assertEquals(0, d.rebuilds)
        assertTrue(d.onGone())
    }
}
