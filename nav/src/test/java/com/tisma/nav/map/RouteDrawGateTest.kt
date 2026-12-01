package com.tisma.nav.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteDrawGateTest {
    private val a = LatLon(-34.90, -56.16)
    private val b = LatLon(-34.91, -56.17)
    private val c = LatLon(-34.92, -56.18)

    @Test
    fun `la misma ruta no se vuelve a mandar`() {
        val g = RouteDrawGate()
        assertTrue(g.routeChanged(listOf(a, b, c), b, 90.0))
        assertFalse(g.routeChanged(listOf(a, b, c), b, 90.0))
        assertFalse(g.routeChanged(ArrayList(listOf(a, b, c)), LatLon(b.lat, b.lon), 90.0))
    }

    @Test
    fun `cambia la ruta o la flecha`() {
        val g = RouteDrawGate()
        g.routeChanged(listOf(a, b, c), b, 90.0)
        assertTrue(g.routeChanged(listOf(a, b, c), c, 90.0))
        assertTrue(g.routeChanged(listOf(a, b, c), c, 180.0))
        assertTrue(g.routeChanged(listOf(a, c), c, 180.0))
        assertTrue(g.routeChanged(listOf(b, c), c, 180.0))
        assertTrue(g.routeChanged(listOf(b, c), null, null))
    }

    @Test
    fun `destino y reinicio`() {
        val g = RouteDrawGate()
        assertTrue(g.destChanged(a))
        assertFalse(g.destChanged(LatLon(a.lat, a.lon)))
        assertTrue(g.destChanged(null))
        assertFalse(g.destChanged(null))
        g.routeChanged(listOf(a, b), null, null)
        g.reset() // mapa nuevo o ruta borrada: hay que mandar todo otra vez
        assertTrue(g.routeChanged(listOf(a, b), null, null))
        assertTrue(g.destChanged(null))
    }
}
