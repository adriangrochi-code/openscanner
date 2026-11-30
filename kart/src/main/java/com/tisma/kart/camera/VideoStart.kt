package com.tisma.kart.camera

/** Lo que decide si hay que arrancar (o reanudar) el video de la sesión. */
data class VideoStartInputs(
    /** La pantalla actual es el HUD. */
    val onHud: Boolean,
    /** El servicio está grabando. */
    val recording: Boolean,
    /** Carpeta de la sesión activa (null hasta el primer dato del servicio). */
    val sessionDir: String?,
    /** Cámara enlazada (hay calidad elegida). */
    val cameraReady: Boolean,
    /** El grabador tiene un video en curso (incluido uno de la sesión anterior aún sin Finalize). */
    val videoActive: Boolean,
    /** El último video se cortó sin pedirlo. */
    val interrupted: Boolean,
    /** Sesión para la que este grabador ya arrancó video con éxito; null = ninguna. */
    val videoSession: String?,
    /** Actividad al frente. */
    val resumed: Boolean,
    /** Pantalla ya en horizontal (el video toma la rotación al empezar). */
    val landscape: Boolean,
)

/**
 * Arrancar si se graba en el HUD con todo listo, el grabador está libre y esta sesión aún no tiene
 * video o el último se cortó. Lógica pura.
 */
fun shouldStartVideo(i: VideoStartInputs): Boolean =
    i.onHud && i.recording && i.sessionDir != null && i.cameraReady && i.resumed && i.landscape &&
        !i.videoActive && (i.videoSession != i.sessionDir || i.interrupted)

/** Renglón del video en el HUD; [ok] = se está grabando video. */
data class VideoStatus(val text: String, val ok: Boolean)

fun videoStatus(cameraGranted: Boolean, quality: String, active: Boolean, interrupted: Boolean): VideoStatus = when {
    active -> VideoStatus("Video $quality", ok = true)
    !cameraGranted -> VideoStatus("Sin video (sin permiso)", ok = false)
    quality.isEmpty() -> VideoStatus("Sin video (cámara no lista)", ok = false)
    interrupted -> VideoStatus("Video cortado", ok = false)
    else -> VideoStatus("Sin video", ok = false)
}
