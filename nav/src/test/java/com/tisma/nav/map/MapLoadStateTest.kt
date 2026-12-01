package com.tisma.nav.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MapLoadStateTest {
    @Test
    fun `loaded pasa a Ready`() {
        assertEquals(MapLoadState.Ready, mapLoadStateOf("loaded", ""))
    }

    @Test
    fun `error lleva el motivo`() {
        assertEquals(MapLoadState.Error("style"), mapLoadStateOf("error", "style"))
    }

    @Test
    fun `evento desconocido es Loading`() {
        assertEquals(MapLoadState.Loading, mapLoadStateOf("otro", "x"))
        assertEquals(MapLoadState.Loading, mapLoadStateOf("ready", ""))
    }
}
