package com.tisma.kart.record

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.tisma.kart.MainActivity
import com.tisma.kart.session.SessionFormat
import com.tisma.kart.session.SessionMeta
import com.tisma.kart.session.SessionWriter
import com.tisma.scanner.ins.StrapdownIns
import com.tisma.scanner.ins.Vec3
import com.tisma.scanner.ins.VehicleOptions
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

/**
 * Servicio en primer plano que graba una sesión: sensores, GNSS (fixes y crudo) e INS en vivo.
 * Sigue grabando con la pantalla bloqueada o la app en segundo plano (PARTIAL_WAKE_LOCK).
 * Publica el estado en [LiveStateBus] a ~10 Hz.
 */
class RecordingService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private var writer: SessionWriter? = null
    private var sensors: SensorSource? = null
    private var gnss: GnssSource? = null
    private var ins: StrapdownIns? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var sessionDir: File? = null
    private var startedNs = 0L
    private var lastGps: GpsStatus = GpsStatus.Searching

    private val tick = object : Runnable {
        override fun run() {
            publish()
            if (writer != null) main.postDelayed(this, TICK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (writer == null) startRecording()
            // stopSelf(startId): si después llegó otro START, no se lo cancela.
            ACTION_STOP -> { stopRecording(); stopSelf(startId) }
            else -> stopSelf(startId)   // reinicio del sistema sin intención: no se inventa una sesión
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopRecording()
        super.onDestroy()
    }

    private fun startRecording() {
        goForeground()
        val dir = newSessionDir()
        val w = SessionWriter(dir)
        val nav = StrapdownIns(vehicle = VehicleOptions())
        writer = w; ins = nav; sessionDir = dir
        activeWriter = w
        startedNs = SystemClock.elapsedRealtimeNanos()
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kart:recording")
            .apply { setReferenceCounted(false); acquire(MAX_WAKE_MS) }
        w.event(startedNs, "start", dir.name)
        val s = SensorSource(this, w, nav).also { it.start() }
        val g = GnssSource(this, w, nav).also { it.start() }
        sensors = s; gnss = g
        if (!g.locationPermission) w.event(startedNs, "gps_off", "sin permiso de ubicación")
        else if (!g.gpsEnabled) w.event(startedNs, "gps_off", "GPS apagado")
        w.meta(SessionMeta(
            appVersion = appVersion(), device = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})",
            sensors = s.present, missing = s.missing, startedNs = startedNs, wallClockIso = Instant.now().toString(),
        ))
        // Searching: ni el primer fix ni un GPS apagado al empezar generan gps_back/gps_lost.
        lastGps = GpsStatus.Searching
        main.post(tick)
    }

    /** Detiene las fuentes y cierra los archivos. Idempotente. */
    private fun stopRecording(diskFull: Boolean = false) {
        val w = writer ?: return
        writer = null
        activeWriter = null
        main.removeCallbacks(tick)
        sensors?.stop(); gnss?.stop()
        w.event(SystemClock.elapsedRealtimeNanos(), "stop")   // tras un fallo de disco no se escribe (y no lanza)
        w.close()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        LiveStateBus.publish(LiveStateBus.state.value.copy(recording = false, diskFull = diskFull || w.failed))
        sensors = null; gnss = null; ins = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun publish() {
        val w = writer ?: return
        if (w.failed) {
            // Disco lleno (o error de escritura): se para con aviso; lo ya escrito queda legible.
            stopRecording(diskFull = true)
            stopSelf()
            return
        }
        val g = gnss ?: return; val nav = ins ?: return; val s = sensors ?: return
        val now = SystemClock.elapsedRealtimeNanos()
        // El INS se actualiza en el hilo de sensores: foto coherente bajo su mismo cerrojo.
        val inputs = synchronized(nav) {
            val mount = nav.mount
            LiveInputs(
                nowNs = now, recording = true, sessionDir = sessionDir?.absolutePath, startedNs = startedNs,
                locationPermission = g.locationPermission, gpsEnabled = g.gpsEnabled,
                fixTimesNs = g.recentFixTimes(), lastFixAccM = g.lastAccM,
                ins = nav.latest(), mountReady = mount?.isReady ?: false,
                forwardBody = mount?.forwardBody ?: Vec3.ZERO, leftBody = mount?.leftBody ?: Vec3.ZERO,
                accelBody = s.accelSmooth, accelBias = nav.accelBias(), headingAligned = nav.headingAligned,
                missingSensors = s.missing, diskFull = false,
            )
        }
        val state = liveStateOf(inputs)
        gpsEvent(lastGps, state.gpsStatus)?.let { w.event(now, it) }
        lastGps = state.gpsStatus
        LiveStateBus.publish(state)
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Grabación", NotificationManager.IMPORTANCE_LOW))
        // Vuelve a la actividad que ya existe (singleTask + estas banderas): nunca apila una segunda.
        val openIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val open = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("Grabando sesión")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Detener", stop).build())
            .build()
        // Sin permiso de ubicación Android 14+ no deja arrancar un servicio de tipo "location":
        // se usa sólo "health" (sensores; lo habilita HIGH_SAMPLING_RATE_SENSORS) y se graba igual.
        val hasLocation = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val type = if (hasLocation) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        startForeground(NOTIFICATION_ID, n, type)
    }

    /** `sessions/<yyyyMMdd-HHmmss>/` (ver [sessionsRoot]). */
    private fun newSessionDir(): File {
        val name = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        return SessionFormat.uniqueDir(sessionsRoot(this), name)
    }

    private fun appVersion(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName
    }.getOrNull() ?: "?"

    companion object {
        const val ACTION_START = "com.tisma.kart.record.START"
        const val ACTION_STOP = "com.tisma.kart.record.STOP"
        private const val CHANNEL = "recording"
        private const val NOTIFICATION_ID = 1
        private const val TICK_MS = 100L
        private const val MAX_WAKE_MS = 12 * 60 * 60 * 1000L   // tope de seguridad: 12 h

        @Volatile private var activeWriter: SessionWriter? = null

        /**
         * Sumidero de eventos ligado a la sesión activa en este momento (null si no se graba).
         * Captura el writer: si la sesión termina, los eventos tardíos se descartan (SessionWriter
         * ignora escrituras tras close) y nunca caen en otra sesión.
         */
        fun eventSinkForActiveSession(): ((Long, String, String) -> Unit)? {
            val w = activeWriter ?: return null
            return { t, e, d -> w.event(t, e, d) }   // SessionWriter.event es @Synchronized
        }

        /** Carpeta de las sesiones: archivos externos de la app (se pueden compartir); si no, internos. */
        fun sessionsRoot(context: Context): File =
            SessionFormat.sessionsRoot(context.getExternalFilesDir(null) ?: context.filesDir)

        fun start(context: Context) = context.startForegroundService(
            Intent(context, RecordingService::class.java).setAction(ACTION_START))

        fun stop(context: Context) = context.startService(
            Intent(context, RecordingService::class.java).setAction(ACTION_STOP))
    }
}
