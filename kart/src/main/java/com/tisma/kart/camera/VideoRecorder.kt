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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Texto de calidad, p. ej. «1080p 60». Lógica pura, probada en JVM. */
fun qualityLabel(heightPx: Int, fps: Int): String = "${heightPx}p $fps"

/**
 * Detalle de `video_stop`. [reason] no nulo = corte provocado por nosotros (p. ej. "rebind");
 * si no se pidió parar ni hay motivo, la grabación se interrumpió (ciclo de vida, error del sistema).
 */
fun stopDetail(stopRequested: Boolean, reason: String?, hasError: Boolean, error: Int): String = when {
    reason != null -> "interrumpido ($reason)"
    !stopRequested -> "interrumpido (error $error)"
    hasError -> "error $error"
    else -> "ok"
}

/** Cualquier corte no pedido vía stop() (incluido el rebind) cuenta como interrupción. */
fun wasInterruptedCut(stopRequested: Boolean, reason: String?): Boolean = reason != null || !stopRequested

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
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality)))
                .build()
            val capture = VideoCapture.Builder(recorder)
                .setTargetFrameRate(Range(fps, fps))
                .build()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            // Reenlazar mataría una grabación en curso: se para antes y queda registrado.
            if (recording != null) { stopReason = "rebind"; recording?.stop() }
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                videoCapture = capture
                _quality.value = qualityLabel(if (quality == Quality.FHD) 1080 else 720, fps)
                _bindFailed.value = false
            }.onFailure { _quality.value = ""; _bindFailed.value = true }
          }.onFailure { _quality.value = ""; _bindFailed.value = true }   // fallo del proveedor: sin cámara, sin tumbar la app
        }, ContextCompat.getMainExecutor(context))
    }

    /**
     * Empieza a grabar en [file] (sin audio). [onEvent] recibe `video_start` al arrancar de verdad
     * y `video_stop` al finalizar (detalle = error si lo hay), con `elapsedRealtimeNanos`.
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
            recording = capture.output
                .prepareRecording(context, FileOutputOptions.Builder(file).build())
                .start(ContextCompat.getMainExecutor(context)) { ev ->
                    when (ev) {
                        is VideoRecordEvent.Start -> {
                            _recordingActive.value = true
                            onEvent(SystemClock.elapsedRealtimeNanos(), "video_start", "")
                        }
                        is VideoRecordEvent.Finalize -> {
                            val detail = stopDetail(stopRequested, stopReason, ev.hasError(), ev.error)
                            if (wasInterruptedCut(stopRequested, stopReason)) _wasInterrupted.value = true
                            recording = null
                            _recordingActive.value = false
                            onEvent(SystemClock.elapsedRealtimeNanos(), "video_stop", detail)
                        }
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
