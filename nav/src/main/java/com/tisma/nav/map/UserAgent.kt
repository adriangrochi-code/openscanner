package com.tisma.nav.map

/** User-Agent de todas las peticiones de red de la app (lo piden OpenFreeMap y AWS/Mapzen). */
object UserAgent {
    /** `version` es BuildConfig.VERSION_NAME. Con email vacío no se agrega contacto. El email llega de BuildConfig, nunca del repositorio. */
    fun of(contactEmail: String, version: String): String {
        val base = "Ruta3D-prueba/$version"
        val email = contactEmail.trim()
        return if (email.isEmpty()) "$base (Android)" else "$base (Android; $email)"
    }
}
