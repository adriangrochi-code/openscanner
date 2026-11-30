package com.tisma.kart.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoRecorderTest {
    @Test fun etiqueta() = assertEquals("1080p 60", qualityLabel(1080, 60))
    @Test fun sesentaSiRangoLoCubre() = assertEquals(60, chooseFps(listOf(15 to 30, 30 to 60)))
    @Test fun treintaSiNo() = assertEquals(30, chooseFps(listOf(15 to 30, 24 to 30)))
}
