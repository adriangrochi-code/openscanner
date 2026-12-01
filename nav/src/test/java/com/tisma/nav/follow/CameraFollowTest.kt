package com.tisma.nav.follow

import com.tisma.nav.map.MapSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CameraFollowTest {
    private val sec = 1_000_000_000L
    private fun kmh(v: Double) = v / 3.6

    private fun fix(t: Long, speedKmh: Double?, bearing: Double?, acc: Double? = 5.0, lat: Double = -34.9, lon: Double = -56.19) =
        Fix(t * sec, lat, lon, speedKmh?.let { kmh(it) }, bearing, acc)

    private fun angDiff(a: Double, b: Double) = abs(((a - b + 540.0) % 360.0) - 180.0)

    @Test
    fun `parado el rumbo no cambia`() {
        val f = CameraFollow(MapSettings())
        val first = f.onFix(fix(0, 50.0, 90.0))!!
        assertEquals(90.0, first.bearing, 1e-6)
        val parado = f.onFix(fix(1, 0.0, 200.0))!!
        assertEquals(90.0, parado.bearing, 1e-6)
        val sinVelocidad = f.onFix(fix(2, null, 10.0))!!
        assertEquals(90.0, sinVelocidad.bearing, 1e-6)
    }

    @Test
    fun `gira por el camino corto de 359 a 1`() {
        val f = CameraFollow(MapSettings())
        assertEquals(359.0, f.onFix(fix(0, 50.0, 359.0))!!.bearing, 1e-6)
        val b = f.onFix(fix(1, 50.0, 1.0))!!.bearing
        // Entre 359 y 1 (pasando por 0), nunca por 180.
        assertTrue("bearing=$b", angDiff(b, 359.0) <= 2.0 && angDiff(b, 1.0) <= 2.0)
        assertTrue(b in 0.0..360.0)
        // Converge a 1 sin dar la vuelta.
        var last = b
        for (t in 2..10) last = f.onFix(fix(t.toLong(), 50.0, 1.0))!!.bearing
        assertTrue("bearing=$last", angDiff(last, 1.0) < 0.1)
    }

    @Test
    fun `suavizado exponencial con tau 0,8 s`() {
        val f = CameraFollow(MapSettings())
        f.onFix(fix(0, 50.0, 0.0))
        val b = f.onFix(fix(1, 50.0, 90.0))!!.bearing
        val esperado = 90.0 * (1 - Math.exp(-1.0 / 0.8))
        assertEquals(esperado, b, 0.01)
    }

    @Test
    fun `zoom segun velocidad`() {
        assertEquals(17.0, CameraFollow(MapSettings()).onFix(fix(0, 20.0, 0.0))!!.zoom, 1e-9)
        assertEquals(17.0, CameraFollow(MapSettings()).onFix(fix(0, 30.0, 0.0))!!.zoom, 1e-9)
        assertEquals(15.0, CameraFollow(MapSettings()).onFix(fix(0, 120.0, 0.0))!!.zoom, 1e-9)
        assertEquals(16.0, CameraFollow(MapSettings()).onFix(fix(0, 60.0, 0.0))!!.zoom, 1e-9)
    }

    @Test
    fun `inclinacion es el minimo entre 60 y el maximo de ajustes`() {
        assertEquals(60.0, CameraFollow(MapSettings(maxPitch = 70.0)).onFix(fix(0, 50.0, 0.0))!!.pitch, 1e-9)
        assertEquals(45.0, CameraFollow(MapSettings(maxPitch = 45.0)).onFix(fix(0, 50.0, 0.0))!!.pitch, 1e-9)
    }

    @Test
    fun `en FREE no hay camara`() {
        val f = CameraFollow(MapSettings())
        f.mode = CameraMode.FREE
        assertNull(f.onFix(fix(0, 50.0, 0.0)))
        f.mode = CameraMode.FOLLOW
        assertNotNull(f.onFix(fix(1, 50.0, 0.0)))
    }

    @Test
    fun `ignora fijos con precision peor que 30 m`() {
        val f = CameraFollow(MapSettings())
        assertNotNull(f.onFix(fix(0, 50.0, 0.0)))
        assertNull(f.onFix(fix(1, 50.0, 0.0, acc = 40.0, lat = -34.8995)))
        assertNotNull(f.onFix(fix(2, 50.0, 0.0, acc = 30.0)))
    }

    @Test
    fun `la camara se adelanta hacia el rumbo`() {
        val f = CameraFollow(MapSettings())
        val norte = f.onFix(fix(0, 50.0, 0.0))!!
        assertTrue(norte.lat > -34.9)
        assertEquals(-56.19, norte.lon, 1e-9)
        val este = CameraFollow(MapSettings()).onFix(fix(0, 50.0, 90.0))!!
        assertTrue(este.lon > -56.19)
        assertEquals(-34.9, este.lat, 1e-6)
        // Más zoom, menos metros: el adelanto es una fracción fija de la pantalla.
        val cerca = CameraFollow(MapSettings()).onFix(fix(0, 10.0, 0.0))!!
        assertTrue(cerca.lat - -34.9 < norte.lat - -34.9)
    }

    @Test
    fun `primer fijo parado sin rumbo conserva el rumbo del mapa`() {
        val f = CameraFollow(MapSettings(), initialBearing = 123.0)
        assertEquals(123.0, f.onFix(fix(0, 0.0, null))!!.bearing, 1e-6)
        // Al arrancar toma el rumbo real sin suavizar desde el del mapa.
        assertEquals(10.0, f.onFix(fix(1, 50.0, 10.0))!!.bearing, 1e-6)
    }

    @Test
    fun `recentrar devuelve la ultima camara y vuelve a FOLLOW`() {
        val f = CameraFollow(MapSettings())
        assertNull(f.recenter())
        f.mode = CameraMode.FREE
        assertNull(f.onFix(fix(0, 50.0, 90.0)))
        val t = f.recenter()
        assertNotNull(t)
        assertEquals(CameraMode.FOLLOW, f.mode)
        assertTrue(t!!.lon > -56.19)
    }
}
