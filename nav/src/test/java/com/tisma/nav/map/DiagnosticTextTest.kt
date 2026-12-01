package com.tisma.nav.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticTextTest {
    private val native = NativeInfo("com.google.android.webview 120.0", true, 1080, 2200, 2)

    @Test
    fun consoleLogKeepsLastN() {
        val log = ConsoleLog(30)
        repeat(40) { log.add(ConsoleLine("LOG", "m$it", it)) }
        val s = log.snapshot()
        assertEquals(30, s.size)
        assertEquals("m10", s.first().message)
        assertEquals("m39", s.last().message)
    }

    @Test
    fun formatIncludesAllSections() {
        val t = formatDiagnostic("== JS ==\nzoom 14", native, listOf(ConsoleLine("ERROR", "boom", 7)))
        assertTrue(t.contains("zoom 14"))
        assertTrue(t.contains("WebView: com.google.android.webview 120.0"))
        assertTrue(t.contains("WebView tamaño: 1080x2200"))
        assertTrue(t.contains("layerType: HARDWARE"))
        assertTrue(t.contains("[ERROR] boom (línea 7)"))
    }

    @Test
    fun formatWithoutJsOrConsole() {
        val t = formatDiagnostic(null, native.copy(webViewPackage = null, layerType = 1), emptyList())
        assertTrue(t.contains("sin informe"))
        assertTrue(t.contains("desconocido"))
        assertTrue(t.contains("SOFTWARE"))
        assertTrue(t.contains("(vacía)"))
    }
}
