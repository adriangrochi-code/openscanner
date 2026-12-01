package com.tisma.nav.map

/** Texto de la pantalla de error: [message] para la persona y [detail] (el motivo crudo) en chico. */
data class MapErrorText(val message: String, val detail: String)

/**
 * Traduce el motivo de [MapLoadState.Error] a un texto. El motivo es "tipo" o "tipo:mensaje"
 * ("style:Failed to fetch", "webgl:…"); el tipo decide el texto y el motivo entero va al detalle.
 */
fun errorTextOf(reason: String): MapErrorText {
    val kind = reason.substringBefore(':').trim().ifEmpty { "desconocido" }
    val message = when (kind) {
        "style", "timeout" -> "Sin conexión: el mapa necesita internet"
        "webgl", "maplibre", "contextlost", "webview" -> "Este teléfono no pudo iniciar el mapa 3D ($kind)"
        "render" -> "El mapa se reinició varias veces (memoria). Probá calidad MEDIA o BAJA."
        else -> "No se pudo cargar el mapa ($kind)"
    }
    return MapErrorText(message, reason)
}

/**
 * Cuenta las muertes del proceso de render del WebView en esta sesión: las primeras [maxRebuilds]
 * se reconstruyen solas; después se para y se muestra el error (el teléfono se queda sin memoria).
 */
class RenderDeaths(private val maxRebuilds: Int = 3) {
    var rebuilds: Int = 0
        private set

    /** true si toca reconstruir el WebView; false si ya se reconstruyó [maxRebuilds] veces. */
    fun onGone(): Boolean {
        if (rebuilds >= maxRebuilds) return false
        rebuilds++
        return true
    }

    /** «Reintentar» a mano: vuelve a permitir [maxRebuilds] reconstrucciones. */
    fun reset() {
        rebuilds = 0
    }
}
