package com.tisma.nav.follow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationAccessTest {
    @Test fun `preciso concedido activa`() =
        assertEquals(LocationUi.ACTIVE, locationUiOf(fine = true, coarse = true, askedBefore = true, rationale = false))

    @Test fun `sin permisos y sin pedir antes pide`() =
        assertEquals(LocationUi.ASK, locationUiOf(false, false, askedBefore = false, rationale = false))

    @Test fun `sólo aproximado pide el preciso`() {
        val u = locationUiOf(false, true, askedBefore = false, rationale = false)
        assertEquals(LocationUi.ASK_PRECISE, u)
        assertEquals("Activar ubicación precisa", u.label)
        assertFalse(u.opensSettings)
    }

    @Test fun `negado para siempre abre ajustes`() {
        assertTrue(locationUiOf(false, false, askedBefore = true, rationale = false).opensSettings)
        assertEquals(LocationUi.SETTINGS_PRECISE, locationUiOf(false, true, askedBefore = true, rationale = false))
    }

    @Test fun `negado una vez con justificación vuelve a pedir`() =
        assertEquals(LocationUi.ASK, locationUiOf(false, false, askedBefore = true, rationale = true))
}
