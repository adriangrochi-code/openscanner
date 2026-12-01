package com.tisma.nav.route

import com.tisma.nav.map.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteParseTest {
    // Respuesta real de routing.openstreetmap.de (Montevideo, de 18 de Julio a Bulevar Artigas).
    private val json = javaClass.classLoader!!.getResource("osrm-ejemplo.json")!!.readText()

    @Test
    fun `coordenadas distancia y duración`() {
        val r = RouteParse.fromOsrm(json)!!
        assertEquals(58, r.coords.size)
        // GeoJSON viene [lon, lat]: se da vuelta a LatLon.
        assertEquals(LatLon(-34.905834, -56.1913), r.coords.first())
        assertEquals(LatLon(-34.893998, -56.164977), r.coords.last())
        assertEquals(3211.5, r.distanceM, 1e-9)
        assertEquals(386.7, r.durationS, 1e-9)
    }

    @Test
    fun `pasos con maniobra nombre distancia y lugar`() {
        val steps = RouteParse.fromOsrm(json)!!.steps
        assertEquals(listOf("depart", "turn", "turn", "new name", "continue", "turn", "arrive"), steps.map { it.maneuverType })
        assertEquals(listOf(null, "right", "right", "slight left", "slight left", "left", null), steps.map { it.modifier })
        val paraguay = steps[1]
        assertEquals("Paraguay", paraguay.name)
        assertEquals(210.1, paraguay.distanceM, 1e-9)
        assertEquals(LatLon(-34.905987, -56.192507), paraguay.location)
        assertEquals("Eduardo Víctor Haedo", steps[3].name)
    }

    @Test
    fun `respuesta sin ruta o rota da null`() {
        assertNull(RouteParse.fromOsrm("{\"code\":\"NoRoute\",\"message\":\"Impossible route\"}"))
        assertNull(RouteParse.fromOsrm("{\"code\":\"Ok\",\"routes\":[]}"))
        assertNull(RouteParse.fromOsrm("no es json"))
        assertNull(RouteParse.fromOsrm(""))
    }

    @Test
    fun `salida de rotonda`() {
        val r = RouteParse.fromOsrm(
            """{"code":"Ok","routes":[{"distance":10,"duration":2,"geometry":{"type":"LineString","coordinates":[[1,2],[1.5,2.5]]},
            "legs":[{"steps":[{"name":"","distance":10,"maneuver":{"type":"roundabout","modifier":"right","exit":2,"bearing_after":90,"location":[1,2]}}]}]}]}""",
        )!!
        assertEquals(2, r.steps[0].exit)
        assertEquals(90.0, r.steps[0].bearingAfter!!, 1e-9)
        assertEquals("", r.steps[0].name)
    }
}
