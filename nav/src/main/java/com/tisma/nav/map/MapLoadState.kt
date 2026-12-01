package com.tisma.nav.map

/** Estado de carga del mapa en pantalla. */
sealed interface MapLoadState {
    data object Loading : MapLoadState
    data object Ready : MapLoadState
    data class Error(val reason: String) : MapLoadState
}

/** Traduce un evento de map.js a estado: "loaded" → Ready, "error" → Error(detalle), otro → Loading. */
fun mapLoadStateOf(event: String, detail: String): MapLoadState = when (event) {
    "loaded" -> MapLoadState.Ready
    "error" -> MapLoadState.Error(detail)
    else -> MapLoadState.Loading
}
