package com.tisma.nav.route

import com.tisma.nav.map.LatLon
import org.junit.Assert.assertEquals
import org.junit.Test

class RouteProgressTest {
    // Recta al este sobre el ecuador: 0.001° de longitud ≈ 111.2 m. Giro a 0.004 y llegada a 0.008.
    private fun at(lon: Double) = LatLon(0.0, lon)
    private val route = Route(
        coords = (0..8).map { at(it * 0.001) },
        distanceM = 889.6,
        durationS = 80.0,
        steps = listOf(
            Step("depart", null, "A", 444.8, at(0.0)),
            Step("turn", "left", "B", 444.8, at(0.004)),
            Step("arrive", null, "B", 0.0, at(0.008)),
        ),
    )

    @Test
    fun `al salir la próxima es el giro`() {
        val p = RouteProgress(route).at(at(0.0))
        assertEquals(1, p.stepIndex)
        assertEquals(444.8, p.distanceM, 1.0)
    }

    @Test
    fun `a mitad de tramo cuenta lo que falta por la ruta`() {
        val p = RouteProgress(route).at(LatLon(0.00005, 0.0025))
        assertEquals(1, p.stepIndex)
        assertEquals(166.8, p.distanceM, 1.0)
    }

    @Test
    fun `pasado el giro la próxima es la llegada`() {
        val p = RouteProgress(route).at(at(0.005))
        assertEquals(2, p.stepIndex)
        assertEquals(333.6, p.distanceM, 1.0)
    }

    @Test
    fun `en la llegada queda la llegada`() {
        val p = RouteProgress(route).at(at(0.008))
        assertEquals(2, p.stepIndex)
        assertEquals(0.0, p.distanceM, 1.0)
    }
}
