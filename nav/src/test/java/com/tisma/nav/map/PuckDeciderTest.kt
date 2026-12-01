package com.tisma.nav.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PuckDeciderTest {
    @Test
    fun `en marcha se ve el auto`() {
        val d = PuckDecider()
        assertFalse(d.onFix(0, 10.0, hasRoute = true, following = true))
        assertFalse(d.onFix(1000, 5.0, hasRoute = true, following = true))
    }

    @Test
    fun `quieto más de 3 s pasa al punto y vuelve al moverse`() {
        val d = PuckDecider()
        d.onFix(0, 10.0, hasRoute = true, following = true)
        assertFalse(d.onFix(1000, 0.5, hasRoute = true, following = true))
        assertFalse(d.onFix(3500, 0.5, hasRoute = true, following = true))
        assertTrue(d.onFix(4100, null, hasRoute = true, following = true))
        assertTrue(d.onFix(5000, 1.0, hasRoute = true, following = true))
        assertFalse(d.onFix(6000, 3.0, hasRoute = true, following = true))
    }

    @Test
    fun `sin ruta y sin seguir siempre el punto`() {
        val d = PuckDecider()
        assertTrue(d.onFix(0, 10.0, hasRoute = false, following = false))
        assertFalse(d.onFix(1000, 10.0, hasRoute = false, following = true))
        assertFalse(d.onFix(2000, 10.0, hasRoute = true, following = false))
    }
}
