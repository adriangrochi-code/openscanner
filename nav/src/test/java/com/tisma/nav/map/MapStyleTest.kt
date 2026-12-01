package com.tisma.nav.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStyleTest {
    private val sources = Sources(
        styleUrl = "https://tiles.openfreemap.org/styles/liberty",
        terrainUrl = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png",
    )

    private val montevideo = LatLon(-34.9058, -56.1913)

    @Test
    fun `centro inicial en orden lon lat de MapLibre`() {
        val json = MapStyle.initJson(sources, MapSettings(), montevideo)
        assertTrue(json, json.contains("\"center\":[-56.1913,-34.9058]"))
        val otro = MapStyle.initJson(sources, MapSettings(), LatLon(10.5, 20.0))
        assertTrue(otro, otro.contains("\"center\":[20,10.5]"))
    }

    @Test
    fun `valores por defecto`() {
        val json = MapStyle.initJson(sources, MapSettings(), montevideo)
        assertTrue(json, json.contains("\"styleUrl\":\"https://tiles.openfreemap.org/styles/liberty\""))
        assertTrue(json, json.contains("\"url\":\"https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png\""))
        assertTrue(json, json.contains("\"encoding\":\"terrarium\""))
        assertTrue(json, json.contains("\"tileSize\":256"))
        assertTrue(json, json.contains("\"maxzoom\":14"))
        assertTrue(json, json.contains("\"exaggeration\":1.3"))
        assertTrue(json, json.contains("\"maxPitch\":70"))
        assertTrue(json, json.contains("\"buildings3d\":true"))
        assertTrue(json, json.contains("\"showFps\":true"))
        // La exageración va dentro del objeto del relieve: entre la URL ({z}… lleva llaves) y su cierre.
        val terrainRest = json.substringAfter("{y}.png\"").substringBefore("}")
        assertTrue(json, terrainRest.contains("\"exaggeration\":1.3"))
    }

    @Test
    fun `ajustes cambiados se reflejan`() {
        val json = MapStyle.initJson(
            sources,
            MapSettings(exaggeration = 1.0, maxPitch = 50.0, buildings3d = false, showFps = false),
            montevideo,
        )
        assertTrue(json, json.contains("\"exaggeration\":1"))
        assertFalse(json, json.contains("\"exaggeration\":1.3"))
        assertTrue(json, json.contains("\"maxPitch\":50"))
        assertTrue(json, json.contains("\"buildings3d\":false"))
        assertTrue(json, json.contains("\"showFps\":false"))
    }

    @Test
    fun `settingsJson sólo lleva los ajustes`() {
        val json = MapStyle.settingsJson(MapSettings(exaggeration = 1.2, maxPitch = 60.0))
        assertTrue(json, json == "{\"exaggeration\":1.2,\"maxPitch\":60,\"buildings3d\":true,\"showFps\":true,\"pixelRatio\":2,\"car3d\":true}")
    }

    @Test
    fun `pixelRatio en init y en los ajustes`() {
        val init = MapStyle.initJson(sources, MapSettings(pixelRatio = 1.25), montevideo)
        assertTrue(init, init.contains("\"pixelRatio\":1.25"))
        val s = MapStyle.settingsJson(MapSettings(pixelRatio = 1.6))
        assertTrue(s, s.contains("\"pixelRatio\":1.6"))
    }

    @Test
    fun `car3d en init y en los ajustes`() {
        val init = MapStyle.initJson(sources, MapSettings(car3d = false), montevideo)
        assertTrue(init, init.contains("\"car3d\":false"))
        val s = MapStyle.settingsJson(MapSettings())
        assertTrue(s, s.contains("\"car3d\":true"))
    }

    @Test
    fun `URL de ruteo por defecto vacía`() {
        assertTrue(Sources("a", "b").routingUrl.isEmpty())
    }

    @Test
    fun `escapa comillas y barras en las URL`() {
        val json = MapStyle.initJson(Sources("https://x/\"a\\b", "t"), MapSettings(), montevideo)
        assertTrue(json, json.contains("\"styleUrl\":\"https://x/\\\"a\\\\b\""))
    }
}
