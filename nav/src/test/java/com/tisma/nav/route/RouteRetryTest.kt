package com.tisma.nav.route

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteRetryTest {
    private val s = 1_000_000_000L

    @Test
    fun `sin fallos pide en cada fijo`() {
        val r = RouteRetry()
        assertTrue(r.onFix(0))
        assertTrue(r.onFix(s))
    }

    @Test
    fun `tras fallos espera 2 4 8 y vuelve a pedir`() {
        val r = RouteRetry()
        r.onFailure()
        assertTrue(r.onFix(10 * s)) // primer reintento
        assertFalse(r.onFix(11 * s))
        r.onFailure()
        assertFalse(r.onFix(13 * s)) // 3 s < 4 s
        assertTrue(r.onFix(14 * s))
    }

    @Test
    fun `el exito reinicia la espera`() {
        val r = RouteRetry()
        r.onFailure(); r.onFailure()
        r.onSuccess()
        assertTrue(r.onFix(0)); assertTrue(r.onFix(1))
    }
}
