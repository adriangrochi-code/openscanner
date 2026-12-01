package com.tisma.nav.map

import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentTest {
    @Test
    fun `sin email no lleva contacto`() {
        assertEquals("Ruta3D-prueba/0.2.0 (Android)", UserAgent.of("", "0.2.0"))
        assertEquals("Ruta3D-prueba/0.2.0 (Android)", UserAgent.of("   ", "0.2.0"))
    }

    @Test
    fun `con email lo agrega tras Android`() {
        assertEquals("Ruta3D-prueba/0.2.0 (Android; a@b.c)", UserAgent.of("a@b.c", "0.2.0"))
        assertEquals("Ruta3D-prueba/0.2.0 (Android; a@b.c)", UserAgent.of(" a@b.c\n", "0.2.0"))
    }
}
