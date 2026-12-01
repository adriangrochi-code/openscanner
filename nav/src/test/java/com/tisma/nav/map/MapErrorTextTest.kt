package com.tisma.nav.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MapErrorTextTest {
    private val sinConexion = "Sin conexión: el mapa necesita internet"

    @Test
    fun `estilo y tiempo agotado son falta de internet`() {
        assertEquals(sinConexion, errorTextOf("style").message)
        assertEquals(sinConexion, errorTextOf("style:Failed to fetch").message)
        assertEquals(sinConexion, errorTextOf("timeout").message)
    }

    @Test
    fun `fallas del motor dicen que el teléfono no pudo`() {
        assertEquals("Este teléfono no pudo iniciar el mapa 3D (webgl)", errorTextOf("webgl:Failed to initialize WebGL").message)
        assertEquals("Este teléfono no pudo iniciar el mapa 3D (maplibre)", errorTextOf("maplibre").message)
        assertEquals("Este teléfono no pudo iniciar el mapa 3D (contextlost)", errorTextOf("contextlost").message)
        assertEquals("Este teléfono no pudo iniciar el mapa 3D (webview)", errorTextOf("webview").message)
    }

    @Test
    fun `muchos reinicios sugieren bajar la calidad`() {
        assertEquals("El mapa se reinició varias veces (memoria). Probá calidad MEDIA o BAJA.", errorTextOf("render").message)
    }

    @Test
    fun `el motivo crudo va en el detalle`() {
        assertEquals("webgl:Failed to initialize WebGL", errorTextOf("webgl:Failed to initialize WebGL").detail)
        assertEquals("No se pudo cargar el mapa (raro)", errorTextOf("raro").message)
        assertEquals("No se pudo cargar el mapa (desconocido)", errorTextOf("").message)
    }
}
