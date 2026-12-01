package com.tisma.nav.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class PaletteTest {
    @Test
    fun `los 13 colores coinciden con la paleta del escaner`() {
        assertEquals(Color(0xFF1E1E22), NavColors.Bar)
        assertEquals(Color(0xFF26262B), NavColors.Bg)
        assertEquals(Color(0xFF2C2C31), NavColors.Panel)
        assertEquals(Color(0xFF3A3A40), NavColors.Field)
        assertEquals(Color(0xFF3F3F46), NavColors.Divider)
        assertEquals(Color(0xFF8B2FE0), NavColors.Purple)
        assertEquals(Color(0xFF4E2577), NavColors.PurpleDim)
        assertEquals(Color(0xFFB36BFF), NavColors.PurpleText)
        assertEquals(Color(0xFF5BD47A), NavColors.Ok)
        assertEquals(Color(0xFFF2B84B), NavColors.Warn)
        assertEquals(Color(0xFFE8E8EC), NavColors.Text)
        assertEquals(Color(0xFF9C9CA6), NavColors.TextDim)
        assertEquals(Color(0xFF66666F), NavColors.TextOff)
    }

    @Test
    fun `Surface y Background son alias`() {
        assertEquals(NavColors.Panel, NavColors.Surface)
        assertEquals(NavColors.Bg, NavColors.Background)
    }
}
