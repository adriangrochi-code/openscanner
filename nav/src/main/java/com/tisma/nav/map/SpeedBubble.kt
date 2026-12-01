package com.tisma.nav.map

/** Detalle del evento "bubble" de car.js: "1" si la burbuja de velocidad junto al auto está a la vista. */
fun bubbleShownOf(detail: String): Boolean = detail.trim() == "1"

/**
 * La velocidad abajo a la izquierda: con ubicación y mientras la burbuja junto al auto no se ve
 * (BAJA, three.js cargando o fallado, auto fuera de pantalla, sin fijo bueno). Así siempre se ve.
 */
fun speedBoxVisible(hasLocation: Boolean, bubbleShown: Boolean): Boolean = hasLocation && !bubbleShown
