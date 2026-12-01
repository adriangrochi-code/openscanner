package com.tisma.nav.map

/** User-Agent de todas las peticiones de red de la app (lo piden OpenFreeMap y AWS/Mapzen). */
object UserAgent {
    private const val BASE = "Ruta3D-prueba/0.1"

    /** Con email vacío no se agrega contacto. El email llega de BuildConfig, nunca del repositorio. */
    fun of(contactEmail: String): String {
        val email = contactEmail.trim()
        return if (email.isEmpty()) "$BASE (Android)" else "$BASE (Android; $email)"
    }
}
