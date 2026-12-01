package com.tisma.nav.follow

/** Qué ofrece la pantalla según los permisos de ubicación. */
enum class LocationUi(val label: String) {
    /** Permiso preciso concedido: se sigue al auto. */
    ACTIVE(""),
    /** Sin permisos: pedirlos. */
    ASK("Activar ubicación"),
    /** Sólo aproximado: pedir el preciso (el GPS lo necesita). */
    ASK_PRECISE("Activar ubicación precisa"),
    /** Denegado para siempre sin permiso: el sistema ya no pregunta; abrir ajustes de la app. */
    SETTINGS("Activar ubicación"),
    SETTINGS_PRECISE("Activar ubicación precisa");

    val opensSettings get() = this == SETTINGS || this == SETTINGS_PRECISE
}

/**
 * Sólo ACCESS_FINE_LOCATION sirve para GPS_PROVIDER. `askedBefore`: ya se pidió el permiso en esta
 * sesión; si además el sistema no muestra justificación, el usuario lo negó para siempre.
 */
fun locationUiOf(fine: Boolean, coarse: Boolean, askedBefore: Boolean, rationale: Boolean): LocationUi = when {
    fine -> LocationUi.ACTIVE
    askedBefore && !rationale -> if (coarse) LocationUi.SETTINGS_PRECISE else LocationUi.SETTINGS
    coarse -> LocationUi.ASK_PRECISE
    else -> LocationUi.ASK
}
