package com.tisma.kart

import android.Manifest
import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import com.tisma.kart.hud.LocationAccess
import com.tisma.kart.hud.hudModelOf
import com.tisma.kart.hud.locationAccess
import com.tisma.kart.laps.TrackStore
import com.tisma.kart.record.LiveState
import com.tisma.kart.record.LiveStateBus
import com.tisma.kart.record.RecordingService
import com.tisma.kart.session.nextVideoFile
import com.tisma.kart.ui.CameraPreview
import com.tisma.kart.ui.CameraUi
import com.tisma.kart.ui.GridScreen
import com.tisma.kart.ui.HUD_CAMERA_RADIUS
import com.tisma.kart.ui.HudScreen
import com.tisma.kart.ui.KartColors
import com.tisma.kart.ui.KartTheme
import com.tisma.kart.ui.SessionsScreen
import com.tisma.kart.camera.VideoStartInputs
import com.tisma.kart.camera.VideoAction
import com.tisma.kart.camera.attemptsAfterEvent
import com.tisma.kart.camera.videoAction
import com.tisma.kart.camera.videoStatus
import com.tisma.kart.session.SessionSummary
import com.tisma.kart.ui.shareSession
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File

/** Pantallas: grilla → HUD → grilla; sesiones (y su detalle) desde la grilla. */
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
    /** Sólo la ubicación precisa da GPS; «aproximada» se avisa en la grilla. */
    private var location by mutableStateOf(LocationAccess.NONE)
    private var cameraBound = false

    /** Sesión (carpeta) para la que este grabador ya arrancó video con éxito; null = ninguna. */
    private var videoSession by mutableStateOf<String?>(null)
    /**
     * Intentos de video seguidos sin un `Start` de CameraX. Sólo el `video_start` lo vuelve a 0
     * (ver [attemptsAfterEvent]); también es clave del efecto que reevalúa el arranque.
     */
    private var videoAttempts by mutableStateOf(0)
    /** Se llegó al tope de intentos: HUD «Sin video» y un solo `video_give_up` en events.csv. */
    private var videoGaveUp by mutableStateOf(false)
    /** Sesión cuyo zip se está armando para compartir (EMPEZAR queda desactivado mientras tanto). */
    private var sharingName by mutableStateOf<String?>(null)
    private var shareError by mutableStateOf<String?>(null)
    /** Se vio `recording = true` desde que se entró al HUD (antes de eso no se vuelve a la grilla). */
    private var sawRecording = false
    /** Parada del servicio pendiente hasta que el video cierre (para que `video_stop` quede en events.csv). */
    private var pendingServiceStop: Runnable? = null
    /** Ubicación fresca pedida desde la grilla ([requestGridFix]). */
    private var gridFix by mutableStateOf<Location?>(null)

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
        // Al volver, el video tiene otra tanda de intentos (si se abandonó, se reintenta).
        videoAttempts = 0
        videoGaveUp = false
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun refreshPermissions() {
        cameraGranted = granted(Manifest.permission.CAMERA)
        location = locationAccess(
            fine = granted(Manifest.permission.ACCESS_FINE_LOCATION),
            coarse = granted(Manifest.permission.ACCESS_COARSE_LOCATION),
        )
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
        videoAttempts = 0
        videoGaveUp = false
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

    /**
     * Envuelve el sumidero de la sesión: el `video_start` reinicia los intentos; al cerrar el video,
     * sigue la parada pendiente del servicio. Llega en el hilo principal.
     */
    private fun trackingSink(sink: (Long, String, String) -> Unit): (Long, String, String) -> Unit = { t, e, d ->
        sink(t, e, d)
        videoAttempts = attemptsAfterEvent(videoAttempts, e)
        if (e == "video_stop" && pendingServiceStop != null) stopService()
    }

    /**
     * Arranca el video cuando se graba en el HUD, con la cámara enlazada, la actividad al frente y la
     * pantalla ya en horizontal. Si un corte (actividad en segundo plano) lo interrumpió, al volver
     * sigue en `video-N.mp4` sin pisar el anterior. Cada llamada a start() cuenta como intento hasta
     * que llega su `Start`; reintentos y reanudaciones esperan [VIDEO_RETRY_MS] y, al llegar a
     * [VIDEO_MAX_ATTEMPTS] sin un `Start`, se abandona (ver [videoAction]).
     */
    private suspend fun maybeStartVideo(inputs: VideoStartInputs) {
        val action = videoAction(inputs, videoAttempts)
        when (action) {
            VideoAction.WAIT -> return
            VideoAction.GIVE_UP -> {
                if (!videoGaveUp) {
                    videoGaveUp = true
                    RecordingService.eventSinkForActiveSession()?.invoke(
                        SystemClock.elapsedRealtimeNanos(), "video_give_up", "$videoAttempts intentos sin empezar")
                }
                return
            }
            VideoAction.START_AFTER_BACKOFF -> delay(VIDEO_RETRY_MS)
            VideoAction.START -> {}
        }
        val dir = inputs.sessionDir ?: return
        // Cuenta antes de llamar: la clave del efecto cambia y, si no hubo éxito, se reevalúa.
        videoAttempts++
        val sink = RecordingService.eventSinkForActiveSession() ?: return
        recorder.setTargetRotation(display?.rotation ?: Surface.ROTATION_90)
        // true = la grabación se preparó; si el Recorder la finaliza antes del Start, el Finalize
        // marca «interrumpido» y se vuelve a intentar con el contador sin reiniciar.
        if (recorder.start(nextVideoFile(File(dir)), trackingSink(sink))) videoSession = dir
    }

    /** «ESTOY EN LA LÍNEA DE META»: sin ubicación precisa la pide primero (sin ella el servicio diría «Sin GPS»). */
    private fun onMarkFinishLine() {
        if (location == LocationAccess.PRECISE) { RecordingService.markFinishLine(this); return }
        afterPermissions = { RecordingService.markFinishLine(this) }
        permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    /**
     * ¿Hay una línea guardada a ≤ 2 km de la ubicación más reciente ([fresh], de [requestGridFix], o la última conocida)? Sin ubicación o sin permiso, no
     * (la grilla dice «automática»). Lee tracks.json: fuera del hilo principal.
     */
    @SuppressLint("MissingPermission")
    private fun savedFinishLineNearby(fresh: Location?): Boolean {
        if (location == LocationAccess.NONE) return false
        val lm = getSystemService(LocationManager::class.java) ?: return false
        val providers = buildList {
            add(LocationManager.GPS_PROVIDER)
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        val known = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
        val last = (known + listOfNotNull(fresh)).maxByOrNull { it.elapsedRealtimeNanos } ?: return false
        return runCatching {
            TrackStore(File(filesDir, RecordingService.TRACKS_FILE)).nearest(last.latitude, last.longitude) != null
        }.getOrDefault(false)
    }

    /**
     * Pide una ubicación fresca mientras se ve la grilla (sin grabar el GPS está apagado y la última conocida puede ser
     * de otro lugar): al llegar, [gridFix] cambia y la grilla vuelve a mirar si hay una línea guardada cerca.
     */
    @SuppressLint("MissingPermission")
    private fun requestGridFix(): CancellationSignal? {
        if (location == LocationAccess.NONE) return null
        val lm = getSystemService(LocationManager::class.java) ?: return null
        val provider = if (location == LocationAccess.PRECISE) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
        val cancel = CancellationSignal()
        runCatching { lm.getCurrentLocation(provider, cancel, mainExecutor) { loc -> if (loc != null) gridFix = loc } }
        return cancel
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
        // Recuadro de la cámara de la pantalla que lo informó: la grilla y el HUD tienen el suyo.
        var previewBounds by remember { mutableStateOf(Screen.GRID to Rect.Zero) }
        var finishLineSaved by remember { mutableStateOf(false) }

        // Enlazar la cámara una sola vez, en cuanto hay permiso (reenlazar cortaría el video).
        LaunchedEffect(cameraGranted) {
            if (cameraGranted && !cameraBound) { cameraBound = true; recorder.bind(previewView) }
        }
        LaunchedEffect(screen) {
            // HUD: el sensor elige el lado al entrar y luego se fija (ver abajo), así un bache no lo gira 180°.
            requestedOrientation = if (screen == Screen.HUD) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            // El HUD usa toda la pantalla; las barras vuelven deslizando desde el borde.
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (screen == Screen.HUD) hide(WindowInsetsCompat.Type.systemBars())
                else show(WindowInsetsCompat.Type.systemBars())
            }
        }
        // Primer diseño en horizontal dentro del HUD: se bloquea esa rotación (LOCKED = la actual).
        LaunchedEffect(screen, landscape) {
            if (screen == Screen.HUD && landscape) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        }
        // Arranque y reanudación del video: se reevalúa con cada cambio (p. ej. al llegar el Finalize
        // de la sesión anterior, parada desde la notificación) y tras cada intento (videoAttempts).
        val startInputs = VideoStartInputs(
            onHud = screen == Screen.HUD, recording = live.recording, sessionDir = live.sessionDir,
            cameraReady = cameraGranted && quality.isNotEmpty(), videoActive = videoActive,
            interrupted = interrupted, videoSession = videoSession, resumed = resumed, landscape = landscape,
        )
        LaunchedEffect(startInputs, videoAttempts) { maybeStartVideo(startInputs) }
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
        // En la grilla se pide una ubicación fresca (al entrar o al cambiar el permiso).
        DisposableEffect(screen, location) {
            val cancel = if (screen == Screen.GRID) requestGridFix() else null
            onDispose { cancel?.cancel() }
        }
        // «Línea de meta: guardada / automática» de la grilla: la guardada más cercana a la ubicación más reciente.
        // Se vuelve a mirar al mostrar la grilla, al llegar una ubicación nueva y tras marcar (no queda fija: en otro
        // circuito vuelve a «automática»).
        LaunchedEffect(screen, location, live.finishLineMark, gridFix) {
            if (screen != Screen.GRID) return@LaunchedEffect
            val fresh = gridFix
            finishLineSaved = withContext(Dispatchers.IO) { savedFinishLineNearby(fresh) }
        }
        BackHandler(enabled = screen != Screen.GRID) {
            // En el HUD «atrás» no hace nada: se para con PARAR (mantener pulsado).
            if (screen == Screen.SESSIONS) screen = Screen.GRID
        }

        Box(Modifier.fillMaxSize().background(KartColors.Background)) {
            // La vista de la cámara va siempre debajo de todo, en el recuadro de la pantalla actual (el de la grilla o
            // el centro del HUD; ninguna de las dos pinta fondo ahí). En Sesiones la tapa su fondo opaco. Así nunca se
            // quita ni se reenlaza, y la cámara sigue grabando.
            if (cameraGranted) {
                val density = LocalDensity.current
                val (owner, bounds) = previewBounds
                // Hasta que la pantalla nueva informe su recuadro, la vista queda reducida (no asoma en otro sitio).
                val r = if (owner != screen || bounds.isEmpty) Rect(0f, 0f, 2f, 2f) else bounds
                val radius = if (screen == Screen.HUD) HUD_CAMERA_RADIUS else 18.dp
                with(density) {
                    CameraPreview(
                        previewView,
                        Modifier
                            .offset { IntOffset(r.left.toInt(), r.top.toInt()) }
                            .size(r.width.toDp(), r.height.toDp())
                            .clip(RoundedCornerShape(radius)),
                    )
                }
            }
            when (screen) {
                Screen.GRID -> GridScreen(
                    live = live,
                    camera = CameraUi(cameraGranted, quality),
                    location = location,
                    mounted = mounted,
                    onMountedChange = { mounted = it },
                    onStart = ::onStartPressed,
                    startEnabled = sharingName == null,
                    onSessions = { screen = Screen.SESSIONS },
                    onPreviewBounds = { previewBounds = Screen.GRID to it },
                    finishLineSaved = finishLineSaved,
                    onMarkFinishLine = ::onMarkFinishLine,
                )
                // Hasta el primer dato del servicio, el estado es el de la sesión anterior: no se muestra.
                Screen.HUD -> {
                    val hudLive = if (live.recording) live else LiveState.IDLE
                    HudScreen(
                        model = hudModelOf(hudLive),
                        live = hudLive,
                        video = videoStatus(cameraGranted, quality, videoActive, interrupted, videoGaveUp),
                        cameraGranted = cameraGranted,
                        onStop = ::stopRecording,
                        onPreviewBounds = { previewBounds = Screen.HUD to it },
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
        /** Espera antes de reintentar o reanudar el video. */
        const val VIDEO_RETRY_MS = 500L
    }
}
