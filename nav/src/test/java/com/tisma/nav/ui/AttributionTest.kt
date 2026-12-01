package com.tisma.nav.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AttributionTest {
    @Test
    fun `atribución sin ruta`() {
        assertEquals(
            "© OpenStreetMap contributors · © OpenMapTiles · OpenFreeMap · Mapzen/AWS Terrain Tiles",
            Attribution.text(routing = false),
        )
    }

    @Test
    fun `con ruta se agrega OSRM FOSSGIS`() {
        assertEquals(
            "© OpenStreetMap contributors · © OpenMapTiles · OpenFreeMap · Mapzen/AWS Terrain Tiles · Rutas: OSRM/FOSSGIS",
            Attribution.text(routing = true),
        )
    }

    @Test
    fun `enlace para corregir el mapa`() {
        assertEquals("https://www.openstreetmap.org/fixthemap", Attribution.FIX_THE_MAP_URL)
    }
}
