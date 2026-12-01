package com.tisma.nav.map

import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentTest {
    @Test
    fun `sin email no lleva contacto`() {
        assertEquals("Ruta3D-prueba/0.1 (Android)", UserAgent.of(""))
        assertEquals("Ruta3D-prueba/0.1 (Android)", UserAgent.of("   "))
    }

    @Test
    fun `con email lo agrega tras Android`() {
        assertEquals("Ruta3D-prueba/0.1 (Android; a@b.c)", UserAgent.of("a@b.c"))
        assertEquals("Ruta3D-prueba/0.1 (Android; a@b.c)", UserAgent.of(" a@b.c\n"))
    }
}
