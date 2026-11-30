package com.tisma.kart

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.tisma.kart.camera.VideoRecorder
import com.tisma.kart.hud.hudModelOf
import com.tisma.kart.record.LiveState
import com.tisma.kart.record.LiveStateBus
import com.tisma.kart.record.RecordingService
import com.tisma.kart.session.nextVideoFile
import com.tisma.kart.ui.CameraPreview
import com.tisma.kart.ui.CameraUi
import com.tisma.kart.ui.GridScreen
import com.tisma.kart.ui.HudScreen
import com.tisma.kart.ui.KartColors
import com.tisma.kart.ui.KartTheme
import com.tisma.kart.ui.SessionsScreen
import com.tisma.kart.camera.VideoStartInputs
import com.tisma.kart.camera.shouldStartVideo
import com.tisma.kart.camera.videoStatus
import com.tisma.kart.session.SessionSummary
import com.tisma.kart.ui.shareSession
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Pantallas de 0.1: grilla → HUD → grilla; sesiones desde la grilla. */
enum class Screen { GRID, HUD, SESSIONS }

/**
 * Una sola actividad. Declara `configChanges` de orientación: al pasar de la grilla (vertical) al HUD
 * (horizontal) no se recrea, así la cámara (ligada a esta actividad) no se reenlaza ni corta el video.
 */
class MainActivity : ComponentActivity() {

    private lateinit var recorder: VideoRecorder
    private lateinit var previewView: PreviewView
    private val main = Handler(Looper.getMainLooper())

    private var screen by mutableStateOf(Screen.GRID)
    private var cameraGranted by mutableStateOf(false)
    private var locationGranted by mutableStateOf(false)
    private var cameraBound = false

    /** Sesión (carpeta) para la que este grabador ya arrancó video con éxito; null = ninguna. */
    private var videoSession by mutableStateOf<String?>(null)
    /** Sube cuando start() no pudo arrancar: vuelve a evaluar el arranque un poco después. */
    private var videoRetry by mutableStateOf(0)
    /** Sesión cuyo zip se está armando para compartir (EMPEZAR queda desactivado mientras tanto). */
    private var sharingName by mutableStateOf<String?>(null)
    private var shareError by mutableStateOf<String?>(null)
    /** Se vio `recording = true` desde que se entró al HUD (antes de eso no se vuelve a la grilla). */
    private var sawRecording = false
    /** Parada del servicio pendiente hasta que el video cierre (para que `video_stop` quede en events.csv). */
    private var pendingServiceStop: Runnable? = null

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshPermissions()
        afterPermissions?.invoke()
        afterPermissions = null
    }
    private var afterPermissions: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recorder = VideoRecorder(this, this)
        previewView = PreviewView(this).apply {
            // TextureView: sobrevive a quitarla y volverla a poner, y se puede recortar y tapar desde Compose.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        refreshPermissions()
        val live = LiveStateBus.state.value
        if (live.recording) { screen = Screen.HUD; sawRecording = true }
        if (savedInstanceState == null && missingPermissions().isNotEmpty()) permissions.launch(missingPermissions())
        setContent { KartTheme { KartApp() } }
    }

    /**
     * Tocar la notificación con la app ya abierta llega aquí (singleTask): no hay nada que hacer,
     * la pantalla y la cámara siguen como estaban.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissions()   // pudo cambiar en Ajustes
        // Si el enlace de la cámara falló, se reintenta al volver (no hay video en curso que cortar).
        if (cameraGranted && cameraBound && recorder.bindFailed.value) recorder.bind(previewView)
        videoRetry = 0   // al volver se puede volver a intentar el video
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun refreshPermissions() {
        cameraGranted = granted(Manifest.permission.CAMERA)
        locationGranted = granted(Manifest.permission.ACCESS_FINE_LOCATION) ||
            granted(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private fun missingPermissions(): Array<String> {
        val all = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        if (Build.VERSION.SDK_INT >= 33) all += Manifest.permission.POST_NOTIFICATIONS
        return all.filterNot(::granted).toTypedArray()
    }

    /** «EMPEZAR A GRABAR»: pide lo que falte y graba igual con lo que haya (sin GPS o sin video). */
    private fun onStartPressed() {
        val missing = missingPermissions()
        if (missing.isEmpty()) startRecording()
        else { afterPermissions = ::startRecording; permissions.launch(missing) }
    }

    private fun startRecording() {
        // Aún cerrando la sesión anterior (esperando el video): el servicio ignoraría el START.
        if (screen == Screen.HUD || pendingServiceStop != null || sharingName != null) return
        sawRecording = LiveStateBus.state.value.recording
        videoRetry = 0
        RecordingService.start(this)
        screen = Screen.HUD   // el video arranca desde el HUD, ya en horizontal (ver maybeStartVideo)
    }

    /** «PARAR»: primero el video (su `video_stop` va a events.csv), luego el servicio. */
    private fun stopRecording() {
        screen = Screen.GRID
        val videoActive = recorder.recordingActive.value
        recorder.stop()
        if (!videoActive) { stopService(); return }   // sin video en curso no hay video_stop que esperar
        val r = Runnable { stopService() }
        pendingServiceStop = r
        main.postDelayed(r, VIDEO_STOP_WAIT_MS)   // por si el Finalize no llega
    }

    private fun stopService() {
        pendingServiceStop?.let { main.removeCallbacks(it) }
        pendingServiceStop = null
        RecordingService.stop(this)
    }

    /** Envuelve el sumidero de la sesión: al cerrar el video, sigue la parada pendiente del servicio. */
    private fun trackingSink(sink: (Long, String, String) -> Unit): (Long, String, String) -> Unit = { t, e, d ->
        sink(t, e, d)
        if (e == "video_stop" && pendingServiceStop != null) stopService()
    }

    /**
     * Arranca el video cuando se graba en el HUD, con la cámara enlazada, la actividad al frente y la
     * pantalla ya en horizontal. Si un corte (actividad en segundo plano) lo interrumpió, al volver
     * sigue en `video-N.mp4` sin pisar el anterior.
     */
    private suspend fun maybeStartVideo(inputs: VideoStartInputs) {
        if (!shouldStartVideo(inputs) || videoRetry >= VIDEO_MAX_RETRIES) return
        val dir = inputs.sessionDir ?: return
        val sink = RecordingService.eventSinkForActiveSession()
        recorder.setTargetRotation(display?.rotation ?: Surface.ROTATION_90)
        if (sink != null && recorder.start(nextVideoFile(File(dir)), trackingSink(sink))) {
            videoSession = dir   // sólo con éxito: si no, se reintenta
            videoRetry = 0
        } else {
            delay(VIDEO_RETRY_MS)
            videoRetry++
        }
    }

    /** «Compartir»: el zip se arma en el alcance de la actividad (sigue aunque se cambie de pantalla). */
    private fun share(s: SessionSummary) {
        if (sharingName != null) return
        sharingName = s.name; shareError = null
        lifecycleScope.launch {
            try {
                shareSession(this@MainActivity, s)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                shareError = e.message ?: "No se pudo preparar el zip."
            } finally {
                sharingName = null
            }
        }
    }

    @Composable
    private fun KartApp() {
        val live by LiveStateBus.state.collectAsStateWithLifecycle()
        val quality by recorder.quality.collectAsState()
        val interrupted by recorder.wasInterrupted.collectAsState()
        val videoActive by recorder.recordingActive.collectAsState()
        val lifecycleState by lifecycle.currentStateAsState()
        val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        var mounted by rememberSaveable { mutableStateOf(false) }
        var previewBounds by remember { mutableStateOf(Rect.Zero) }

        // Enlazar la cámara una sola vez, en cuanto hay permiso (reenlazar cortaría el video).
        LaunchedEffect(cameraGranted) {
            if (cameraGranted && !cameraBound) { cameraBound = true; recorder.bind(previewView) }
        }
        LaunchedEffect(screen) {
            requestedOrientation = if (screen == Screen.HUD) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            // El HUD usa toda la pantalla; las barras vuelven deslizando desde el borde.
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (screen == Screen.HUD) hide(WindowInsetsCompat.Type.systemBars())
                else show(WindowInsetsCompat.Type.systemBars())
            }
        }
        // Arranque y reanudación del video: se reevalúa con cada cambio (p. ej. al llegar el Finalize
        // de la sesión anterior, parada desde la notificación) y tras un start() fallido (videoRetry).
        val startInputs = VideoStartInputs(
            onHud = screen == Screen.HUD, recording = live.recording, sessionDir = live.sessionDir,
            cameraReady = cameraGranted && quality.isNotEmpty(), videoActive = videoActive,
            interrupted = interrupted, videoSession = videoSession, resumed = resumed, landscape = landscape,
        )
        LaunchedEffect(startInputs, videoRetry) { maybeStartVideo(startInputs) }
        // Parada desde fuera (notificación «Detener», disco lleno): volver a la grilla.
        LaunchedEffect(live.recording) {
            if (live.recording) sawRecording = true
            else if (screen == Screen.HUD && sawRecording) {
                recorder.stop()
                screen = Screen.GRID
            }
        }
        val keepOn = live.recording || screen == Screen.HUD
        DisposableEffect(keepOn) {
            if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { }
        }
        BackHandler(enabled = screen != Screen.GRID) {
            // En el HUD «atrás» no hace nada: se para con PARAR (mantener pulsado).
            if (screen == Screen.SESSIONS) screen = Screen.GRID
        }

        Box(Modifier.fillMaxSize().background(KartColors.Background)) {
            // La vista de la cámara va siempre debajo de todo, en el recuadro de la grilla. En el HUD y
            // en Sesiones la tapan sus fondos opacos: así nunca se quita y la cámara sigue grabando.
            if (cameraGranted) {
                val density = LocalDensity.current
                val r = if (previewBounds.isEmpty) Rect(0f, 0f, 2f, 2f) else previewBounds
                with(density) {
                    CameraPreview(
                        previewView,
                        Modifier
                            .offset { IntOffset(r.left.toInt(), r.top.toInt()) }
                            .size(r.width.toDp(), r.height.toDp())
                            .clip(RoundedCornerShape(18.dp)),
                    )
                }
            }
            when (screen) {
                Screen.GRID -> GridScreen(
                    live = live,
                    camera = CameraUi(cameraGranted, quality),
                    locationGranted = locationGranted,
                    mounted = mounted,
                    onMountedChange = { mounted = it },
                    onStart = ::onStartPressed,
                    startEnabled = sharingName == null,
                    onSessions = { screen = Screen.SESSIONS },
                    onPreviewBounds = { previewBounds = it },
                )
                // Hasta el primer dato del servicio, el estado es el de la sesión anterior: no se muestra.
                Screen.HUD -> {
                    val hudLive = if (live.recording) live else LiveState.IDLE
                    HudScreen(
                        model = hudModelOf(hudLive),
                        live = hudLive,
                        video = videoStatus(cameraGranted, quality, videoActive, interrupted),
                        onStop = ::stopRecording,
                    )
                }
                Screen.SESSIONS -> SessionsScreen(
                    activeSessionDir = live.sessionDir.takeIf { live.recording },
                    sharingName = sharingName,
                    shareError = shareError,
                    onShare = ::share,
                    onBack = { screen = Screen.GRID },
                )
            }
        }
    }

    override fun onDestroy() {
        pendingServiceStop?.let { main.removeCallbacks(it); RecordingService.stop(this) }
        pendingServiceStop = null
        super.onDestroy()
    }

    private companion object {
        const val VIDEO_STOP_WAIT_MS = 2000L
        const val VIDEO_RETRY_MS = 500L
        /** Tope de reintentos seguidos (10 s): un fallo duro no llena events.csv de video_stop. */
        const val VIDEO_MAX_RETRIES = 20
    }
}
