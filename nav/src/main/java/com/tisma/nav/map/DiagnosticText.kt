package com.tisma.nav.map

/** Diagnóstico temporal: mensajes de consola de la página (nivel, texto, línea). */
data class ConsoleLine(val level: String, val message: String, val line: Int)

/** Guarda sólo los últimos [capacity] mensajes. */
class ConsoleLog(private val capacity: Int = 30) {
    private val lines = ArrayDeque<ConsoleLine>()

    @Synchronized
    fun add(l: ConsoleLine) {
        lines.addLast(l)
        while (lines.size > capacity) lines.removeFirst()
    }

    @Synchronized
    fun snapshot(): List<ConsoleLine> = lines.toList()
}

/** Datos del lado Kotlin/Android del WebView. */
data class NativeInfo(
    val webViewPackage: String?,
    val hardwareAccelerated: Boolean,
    val width: Int,
    val height: Int,
    val layerType: Int,
)

fun layerTypeName(t: Int): String = when (t) {
    0 -> "NONE"
    1 -> "SOFTWARE"
    2 -> "HARDWARE"
    else -> "?($t)"
}

/** Texto completo del diagnóstico: informe de JS (o aviso si no llegó), datos nativos y consola. */
fun formatDiagnostic(js: String?, native: NativeInfo, console: List<ConsoleLine>): String = buildString {
    appendLine(js ?: "== JS ==\n(sin informe de la página todavía)")
    appendLine()
    appendLine("== Kotlin ==")
    appendLine("WebView: ${native.webViewPackage ?: "desconocido"}")
    appendLine("aceleración por hardware: ${native.hardwareAccelerated}")
    appendLine("WebView tamaño: ${native.width}x${native.height}")
    appendLine("layerType: ${layerTypeName(native.layerType)}")
    appendLine()
    appendLine("== Consola (últimos ${console.size}) ==")
    if (console.isEmpty()) appendLine("(vacía)")
    console.forEach { appendLine("[${it.level}] ${it.message} (línea ${it.line})") }
}.trimEnd()
