package com.tisma.nav.route

import com.tisma.nav.map.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RerouteTest {
    // Ruta recta hacia el este sobre el ecuador (1e-3 grados de longitud ≈ 111 m).
    private val route = Route(
        coords = listOf(LatLon(0.0, 0.0), LatLon(0.0, 0.01)),
        distanceM = 1113.0,
        durationS = 100.0,
        steps = emptyList(),
    )
    private val off50 = LatLon(50.0 / 111_195.0, 0.005) // 50 m al norte de la ruta
    private val onRoute = LatLon(0.0, 0.005)
    private fun s(x: Double) = (x * 1e9).toLong()

    @Test
    fun `fuera de la ruta 4 s no pide`() {
        val r = Reroute()
        assertFalse(r.onFix(s(0.0), off50, route))
        assertFalse(r.onFix(s(4.0), off50, route))
    }

    @Test
    fun `fuera de la ruta 5 s pide y enseguida no vuelve a pedir`() {
        val r = Reroute()
        assertFalse(r.onFix(s(0.0), off50, route))
        assertTrue(r.onFix(s(5.0), off50, route))
        assertFalse(r.onFix(s(5.5), off50, route))
        assertTrue(r.onFix(s(6.0), off50, route))
    }

    @Test
    fun `en la ruta no pide y reinicia la cuenta`() {
        val r = Reroute()
        assertFalse(r.onFix(s(0.0), onRoute, route))
        assertFalse(r.onFix(s(10.0), onRoute, route))
        assertFalse(r.onFix(s(11.0), off50, route))
        assertFalse(r.onFix(s(14.0), onRoute, route))
        assertFalse(r.onFix(s(15.0), off50, route))
        assertFalse(r.onFix(s(19.0), off50, route))
        assertTrue(r.onFix(s(20.0), off50, route))
    }

    @Test
    fun `a 30 m sigue en la ruta`() {
        val r = Reroute()
        val off30 = LatLon(30.0 / 111_195.0, 0.005)
        assertFalse(r.onFix(s(0.0), off30, route))
        assertFalse(r.onFix(s(10.0), off30, route))
    }

    @Test
    fun `tras fallos seguidos espera 2 4 8 s y como mucho 30 s`() {
        val r = Reroute()
        assertFalse(r.onFix(s(0.0), off50, route))
        assertTrue(r.onFix(s(5.0), off50, route))
        r.onFailure()
        assertFalse(r.onFix(s(6.0), off50, route))
        assertTrue(r.onFix(s(7.0), off50, route)) // 2 s
        r.onFailure()
        assertFalse(r.onFix(s(10.5), off50, route))
        assertTrue(r.onFix(s(11.0), off50, route)) // 4 s
        r.onFailure()
        assertFalse(r.onFix(s(18.5), off50, route))
        assertTrue(r.onFix(s(19.0), off50, route)) // 8 s
        r.onFailure(); r.onFailure(); r.onFailure()
        assertFalse(r.onFix(s(48.5), off50, route))
        assertTrue(r.onFix(s(49.0), off50, route)) // tope 30 s (no 64 s)
    }

    @Test
    fun `un éxito vuelve a la espera de 1 s`() {
        assertEquals(1.0, Reroute.backoffS(0), 1e-9)
        assertEquals(2.0, Reroute.backoffS(1), 1e-9)
        assertEquals(16.0, Reroute.backoffS(4), 1e-9)
        assertEquals(30.0, Reroute.backoffS(5), 1e-9)
        assertEquals(30.0, Reroute.backoffS(40), 1e-9)
        val r = Reroute()
        assertFalse(r.onFix(s(0.0), off50, route))
        assertTrue(r.onFix(s(5.0), off50, route))
        r.onFailure()
        r.onSuccess()
        assertTrue(r.onFix(s(6.0), off50, route))
    }
}
