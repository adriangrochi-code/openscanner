package com.tisma.nav.route

import com.tisma.nav.map.LatLon
import org.junit.Assert.assertEquals
import org.junit.Test

class InstructionsTest {
    private fun step(type: String, modifier: String? = null, name: String = "", exit: Int? = null) =
        Step(type, modifier, name, 100.0, LatLon(0.0, 0.0), exit = exit)

    @Test
    fun `girar a la derecha con y sin nombre`() {
        assertEquals("Girá a la derecha en Av. Italia", Instructions.text(step("turn", "right", "Av. Italia")))
        assertEquals("Girá a la derecha", Instructions.text(step("turn", "right")))
        assertEquals("Girá a la izquierda en Paraguay", Instructions.text(step("turn", "left", "Paraguay")))
    }

    @Test
    fun `seguir derecho`() {
        assertEquals("Seguí derecho", Instructions.text(step("continue", "straight")))
        assertEquals("Seguí derecho", Instructions.text(step("turn", "straight")))
    }

    @Test
    fun `rotonda con salida`() {
        assertEquals("En la rotonda, tomá la 2.ª salida", Instructions.text(step("roundabout", "right", exit = 2)))
        assertEquals("En la rotonda, tomá la 1.ª salida", Instructions.text(step("rotary", null, exit = 1)))
    }

    @Test
    fun `llegada`() {
        assertEquals("Llegaste a destino", Instructions.text(step("arrive", null, "Bulevar Artigas")))
        assertEquals("Llegás a destino", Instructions.text(step("arrive", null), distToStepM = 21.0))
    }

    @Test
    fun `leves cerrados y en U`() {
        assertEquals("Girá levemente a la izquierda", Instructions.text(step("turn", "slight left")))
        assertEquals("Girá cerrado a la derecha", Instructions.text(step("turn", "sharp right")))
        assertEquals("Pegá la vuelta en U", Instructions.text(step("turn", "uturn")))
    }

    @Test
    fun `distancia legible`() {
        assertEquals("300 m", Instructions.distance(298.0))
        assertEquals("40 m", Instructions.distance(42.0))
        assertEquals("1,2 km", Instructions.distance(1234.0))
        assertEquals("12 km", Instructions.distance(12_340.0))
    }

    @Test
    fun `continue con uturn es vuelta en U`() {
        assertEquals("Pegá la vuelta en U", Instructions.text(step("continue", "uturn")))
        assertEquals("Pegá la vuelta en U en Rambla", Instructions.text(step("continue", "uturn", "Rambla")))
    }

    @Test
    fun `llegada lejos o cerca`() {
        assertEquals("Llegás a destino", Instructions.text(step("arrive", null), distToStepM = 150.0))
        assertEquals("Llegaste a destino", Instructions.text(step("arrive", null), distToStepM = 12.0))
    }
}
