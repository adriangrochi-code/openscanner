package com.tisma.nav.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedBubbleTest {
    @Test
    fun `evento bubble`() {
        assertTrue(bubbleShownOf("1"))
        assertFalse(bubbleShownOf("0"))
        assertFalse(bubbleShownOf(""))
    }

    // La velocidad siempre se ve: en la burbuja junto al auto o, si ésta no está, abajo a la izquierda.
    @Test
    fun `caja de velocidad sólo sin burbuja`() {
        assertTrue(speedBoxVisible(hasLocation = true, bubbleShown = false))
        assertFalse(speedBoxVisible(hasLocation = true, bubbleShown = true))
        assertFalse(speedBoxVisible(hasLocation = false, bubbleShown = false))
    }
}
