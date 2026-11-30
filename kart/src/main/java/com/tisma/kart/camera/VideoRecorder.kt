package com.tisma.kart.camera

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Range
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.tisma.kart.session.nextVideoFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Texto de calidad, p. ej. «1080p 60». Lógica pura, probada en JVM. */
fun qualityLabel(heightPx: Int, fps: Int): String = "${heightPx}p $fps"

/** Duración de cada archivo de video: si el proceso muere, sólo se pierde el segmento en curso (sin moov). */
const val VIDEO_SEGMENT_MS = 5 * 60_000L

/** Cómo terminó una grabación de CameraX (su `Finalize`). */
enum class FinalizeKind {
    /** Pedida vía stop(). */
    STOPPED,
    /** Límite de duración (o de tamaño, ~4 GB) alcanzado sin pedirlo: se sigue en el próximo archivo. */
    ROLL_OVER,
    /** Corte no pedido (ciclo de vida, error del sistema, rebind): la UI reanuda al volver. */
    INTERRUPTED,
}

fun finalizeKind(stopRequested: Boolean, reason: String?, hasError: Boolean, error: Int): FinalizeKind = when {
    reason != null -> FinalizeKind.INTERRUPTED
    stopRequested -> FinalizeKind.STOPPED
    hasError && (error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED ||
        error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED) -> FinalizeKind.ROLL_OVER
    else -> FinalizeKind.INTERRUPTED
}

/**
 * Detalle del evento de cierre. [reason] no nulo = corte provocado por nosotros (p. ej. "rebind");
 * si no se pidió parar ni hay motivo, la grabación se interrumpió (ciclo de vida, error del sistema),
 * salvo el límite de un segmento, que es un cambio de archivo esperado.
 */
fun stopDetail(stopRequested: Boolean, reason: String?, hasError: Boolean, error: Int): String =
    when (finalizeKind(stopRequested, reason, hasError, error)) {
        FinalizeKind.ROLL_OVER -> "segmento (error $error)"
        FinalizeKind.INTERRUPTED -> if (reason != null) "interrumpido ($reason)" else "interrumpido (error $error)"
        FinalizeKind.STOPPED -> if (hasError) "error $error" else "ok"
    }

/** Cualquier corte no pedido vía stop() (incluido el rebind) cuenta como interrupción; el cambio de segmento no. */
fun wasInterruptedCut(stopRequested: Boolean, reason: String?, hasError: Boolean = false, error: Int = 0): Boolean =
    finalizeKind(stopRequested, reason, hasError, error) == FinalizeKind.INTERRUPTED

/** Elige 60 fps si algún rango soportado lo alcanza; si no, 30. */
fun chooseFps(ranges: Collection<Pair<Int, Int>>): Int =
    if (ranges.any { it.first <= 60 && it.second >= 60 }) 60 else 30

/**
 * Vista previa y grabación de video con CameraX, ligada al ciclo de vida de la actividad
 * (no del servicio). Cámara trasera, FHD con respaldo a HD, 60 fps si se puede, sin audio.
 */
class VideoRecorder(private val context: Context, private val lifecycleOwner: LifecycleOwner) {

    private val _quality = MutableStateFlow("")
    /** Calidad realmente elegida, p. ej. «1080p 60»; vacío hasta enlazar la cámara. */
    val quality: StateFlow<String> = _quality

    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var stopRequested = false
    private var stopReason: String? = null

    private val _wasInterrupted = MutableStateFlow(false)
    /** true si la última grabación se cortó sin pedirlo (la UI debe reiniciar al volver); se limpia en start. */
    val wasInterrupted: StateFlow<Boolean> = _wasInterrupted

    private val _recordingActive = MutableStateFlow(false)
    /** true desde el `Start` de CameraX hasta su `Finalize` (o un fallo al empezar): hay video grabándose. */
    val recordingActive: StateFlow<Boolean> = _recordingActive

    private val _bindFailed = MutableStateFlow(false)
    /** true si el último [bind] falló (sin cámara): se puede reintentar. */
    val bindFailed: StateFlow<Boolean> = _bindFailed

    /** Enlaza vista previa y captura de video a la cámara trasera. Llamar en el hilo principal. */
    fun bind(previewView: PreviewView) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
          runCatching {
            val provider = future.get()
            val selector = CameraSelector.DEFAULT_BACK_CAMERA
            val info = selector.filter(provider.availableCameraInfos).firstOrNull()
            // FHD y, si el dispositivo no lo ofrece, HD.
            val quality = listOf(Quality.FHD, Quality.HD)
                .firstOrNull { info != null && QualitySelector.isQualitySupported(info, it) } ?: Quality.HD
            val fps = if (info == null) 30 else chooseFps(
                info.supportedFrameRateRanges.map { it.lower to it.upper })
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            // Reenlazar mataría una grabación en curso: se para antes y queda registrado.
            if (recording != null) { stopReason = "rebind"; recording?.stop() }
            /** Enlaza con [targetFps] fijo, o sin pedir cuadros por segundo si es null (≈30). */
            fun bindWith(targetFps: Int?) {
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality)))
                    .build()
                val capture = VideoCapture.Builder(recorder)
                    .apply { if (targetFps != null) setTargetFrameRate(Range(targetFps, targetFps)) }
                    .build()
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                videoCapture = capture
                _quality.value = qualityLabel(if (quality == Quality.FHD) 1080 else 720, targetFps ?: 30)
                _bindFailed.value = false
            }
            runCatching { bindWith(fps) }
                // Si el equipo rechaza 60 fps con esta calidad, una vez más sin pedirlos.
                .recoverCatching { if (fps == 60) bindWith(null) else throw it }
                .onFailure { _quality.value = ""; _bindFailed.value = true }
          }.onFailure { _quality.value = ""; _bindFailed.value = true }   // fallo del proveedor: sin cámara, sin tumbar la app
        }, ContextCompat.getMainExecutor(context))
    }

    /**
     * Empieza a grabar en [file] (sin audio). [onEvent] recibe `video_start` al arrancar de verdad
     * y `video_stop` al finalizar (detalle = error si lo hay), con `elapsedRealtimeNanos`.
     * Cada [VIDEO_SEGMENT_MS] el archivo se cierra y la grabación sigue sola en el siguiente
     * (`video-2.mp4`, …): `video_segment` en vez de `video_stop`, y luego otro `video_start`.
     * Devuelve false si no empezó: cámara sin enlazar, otra grabación aún sin cerrar (su Finalize
     * no llegó) o fallo al preparar. Quien llama debe reintentar más tarde.
     */
    @SuppressLint("MissingPermission")   // no se habilita audio: no hace falta RECORD_AUDIO
    fun start(file: File, onEvent: (tNs: Long, event: String, detail: String) -> Unit): Boolean {
        val capture = videoCapture ?: return false
        if (recording != null) return false
        stopRequested = false; stopReason = null; _wasInterrupted.value = false
        return runCatching {
            file.parentFile?.mkdirs()
            val options = FileOutputOptions.Builder(file).setDurationLimitMillis(VIDEO_SEGMENT_MS).build()
            recording = capture.output
                .prepareRecording(context, options)
                .start(ContextCompat.getMainExecutor(context)) { ev ->
                    when (ev) {
                        is VideoRecordEvent.Start -> {
                            _recordingActive.value = true
                            onEvent(SystemClock.elapsedRealtimeNanos(), "video_start", "")
                        }
                        is VideoRecordEvent.Finalize -> onFinalize(ev, file, onEvent)
                        else -> {}
                    }
                }
            true
        }.getOrElse {
            recording = null
            _recordingActive.value = false
            onEvent(SystemClock.elapsedRealtimeNanos(), "video_stop", "no se pudo iniciar: ${it.message}")
            false
        }
    }

    private fun onFinalize(ev: VideoRecordEvent.Finalize, file: File, onEvent: (Long, String, String) -> Unit) {
        val kind = finalizeKind(stopRequested, stopReason, ev.hasError(), ev.error)
        val detail = stopDetail(stopRequested, stopReason, ev.hasError(), ev.error)
        recording = null
        if (kind == FinalizeKind.ROLL_OVER) {
            // Cambio de segmento esperado: no es un corte ni cuenta como reintento. Sigue enseguida
            // en el próximo archivo (misma rotación); el HUD sigue en «Video» sin parpadear.
            val next = nextVideoFile(file.parentFile ?: return)
            onEvent(SystemClock.elapsedRealtimeNanos(), "video_segment", "${file.name} → ${next.name}; $detail")
            if (start(next, onEvent)) return
            // start() ya dejó su video_stop «no se pudo iniciar»: la UI lo reanuda como un corte.
            _wasInterrupted.value = true
            _recordingActive.value = false
            return
        }
        if (kind == FinalizeKind.INTERRUPTED) _wasInterrupted.value = true
        _recordingActive.value = false
        onEvent(SystemClock.elapsedRealtimeNanos(), "video_stop", detail)
    }

    /**
     * Rotación del video ([android.view.Surface] ROTATION_*): se toma al empezar la próxima grabación.
     * El HUD va en horizontal aunque la cámara se enlace en la grilla (vertical).
     */
    fun setTargetRotation(rotation: Int) {
        videoCapture?.targetRotation = rotation
    }

    /** Detiene la grabación; el `video_stop` llega con el Finalize. */
    fun stop() {
        stopRequested = true
        recording?.stop()
    }
}
