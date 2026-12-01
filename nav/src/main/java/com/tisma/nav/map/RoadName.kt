package com.tisma.nav.map

/** Largo máximo del nombre de la vía en la píldora, con «…» incluido. */
const val ROAD_LABEL_MAX = 40

/**
 * Texto de la píldora con el nombre de la vía que manda map.js (evento "road"). null si no hay
 * nombre (vacío, solo espacios o el texto "null" que deja un valor JS ausente); si pasa de
 * [ROAD_LABEL_MAX] caracteres se recorta con «…». Puro, para probarlo en la JVM.
 */
fun roadLabel(raw: String?): String? {
    val t = raw?.trim() ?: return null
    if (t.isEmpty() || t == "null") return null
    if (t.length <= ROAD_LABEL_MAX) return t
    var end = ROAD_LABEL_MAX - 1
    // No partir un par sustituto (emoji o letras fuera del plano básico).
    if (Character.isHighSurrogate(t[end - 1])) end--
    return t.substring(0, end) + "…"
}
