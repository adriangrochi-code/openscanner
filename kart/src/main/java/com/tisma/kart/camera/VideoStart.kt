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

/** Qué hacer con el video ahora. */
enum class VideoAction {
    /** No corresponde arrancar. */
    WAIT,
    /** Arrancar ya (primer intento de la sesión). */
    START,
    /** Arrancar tras una espera corta (reintento tras un fallo o reanudación tras un corte). */
    START_AFTER_BACKOFF,
    /** Se llegó al tope de intentos sin un solo `Start`: se deja de intentar (HUD «Sin video»). */
    GIVE_UP,
}

/** Tope de intentos seguidos sin un `Start` de CameraX (≈10 s con la espera de 500 ms). */
const val VIDEO_MAX_ATTEMPTS = 20

/**
 * Decisión pura del arranque del video. [attempts] = intentos seguidos desde el último `Start`
 * (ver [attemptsAfterEvent]): un start() que devolvió true pero cuyo Recorder finalizó con error
 * antes de empezar sigue contando, así un equipo que rechaza la configuración no reintenta sin fin.
 */
fun videoAction(i: VideoStartInputs, attempts: Int, maxAttempts: Int = VIDEO_MAX_ATTEMPTS): VideoAction = when {
    !shouldStartVideo(i) -> VideoAction.WAIT
    attempts >= maxAttempts -> VideoAction.GIVE_UP
    attempts > 0 || i.interrupted -> VideoAction.START_AFTER_BACKOFF
    else -> VideoAction.START
}

/** Sólo un `video_start` (el `Start` de CameraX) demuestra que el intento funcionó y reinicia el contador. */
fun attemptsAfterEvent(attempts: Int, event: String): Int = if (event == "video_start") 0 else attempts

/** Renglón del video en el HUD; [ok] = se está grabando video. */
data class VideoStatus(val text: String, val ok: Boolean)

fun videoStatus(
    cameraGranted: Boolean, quality: String, active: Boolean, interrupted: Boolean, gaveUp: Boolean = false,
): VideoStatus = when {
    active -> VideoStatus("Video $quality", ok = true)
    gaveUp -> VideoStatus("Sin video", ok = false)
    !cameraGranted -> VideoStatus("Sin video (sin permiso)", ok = false)
    quality.isEmpty() -> VideoStatus("Sin video (cámara no lista)", ok = false)
    interrupted -> VideoStatus("Video cortado", ok = false)
    else -> VideoStatus("Sin video", ok = false)
}
