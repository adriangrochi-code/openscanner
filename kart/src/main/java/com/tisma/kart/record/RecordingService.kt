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
import com.tisma.kart.accel.AccelRun
import com.tisma.kart.accel.AccelTimer
import com.tisma.kart.accel.DopplerSpeedCorrection
import com.tisma.kart.laps.FinishLines
import com.tisma.kart.laps.Lap
import com.tisma.kart.laps.LapSession
import com.tisma.kart.laps.MarkDecision
import com.tisma.kart.laps.MarkFix
import com.tisma.kart.laps.PositionSource
import com.tisma.kart.laps.TrackStore
import com.tisma.kart.session.FixRow
import com.tisma.kart.session.SessionFormat
import com.tisma.kart.session.SessionMeta
import com.tisma.kart.session.SessionWriter
import com.tisma.kart.session.accelRows
import com.tisma.kart.session.lapRow
import com.tisma.scanner.ins.StrapdownIns
import com.tisma.scanner.ins.Vec3
import com.tisma.scanner.ins.VehicleOptions
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Servicio en primer plano que graba una sesión: sensores, GNSS (fixes y crudo) e INS en vivo.
 * Sigue grabando con la pantalla bloqueada o la app en segundo plano (PARTIAL_WAKE_LOCK).
 * Publica el estado en [LiveStateBus] a ~10 Hz.
 *
 * Vueltas y aceleración: a ~50 Hz (hilo principal) le pasa a [LapSession] y [AccelTimer] la posición del INS si
 * está alineado con el GPS (sigue bajo un techo) o, si no, cada fix nuevo del GPS; los resultados van a laps.csv
 * y accel.csv. [markFinishLine] marca la línea de meta, grabando o no.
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

    private val trackStore by lazy { TrackStore(File(filesDir, TRACKS_FILE)) }
    /** tracks.json (lectura y escritura con fsync) fuera del hilo principal; los resultados vuelven con [main]. */
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private var lapSession: LapSession? = null
    private var accelTimer: AccelTimer? = null
    private var lastAccel: AccelRun? = null
    private var lastAccelEndNs: Long? = null
    /** Última muestra del INS y último fix ya pasados a los cronómetros. */
    private var lastInsFedNs = Long.MIN_VALUE
    private var lastFixFedNs = Long.MIN_VALUE
    /** Velocidad del 0-100 corregida con el Doppler antes de alinear (ver [DopplerSpeedCorrection]). */
    private var speedCorrection = DopplerSpeedCorrection()
    private var lastCorrFixNs = Long.MIN_VALUE

    private var markState = FinishLineMark.Idle
    private var marking = false
    /** La marca ya decidió la línea y se está guardando en tracks.json. */
    private var markSaving = false
    private var markStartId = 0
    /** GNSS propio de la marca cuando no se graba. */
    private var markGnss: GnssSource? = null
    private var markSource: GnssSource? = null
    private val markFixes = ArrayList<MarkFix>()
    private var markStartNs = 0L
    /** Vence el tiempo de la marca (si los fixes no decidieron antes). */
    private val finishMark = Runnable { checkMark(timedOut = true) }

    private val fast = object : Runnable {
        override fun run() {
            feedTimers()
            if (writer != null) main.postDelayed(this, FAST_MS)
        }
    }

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
            ACTION_MARK -> startMark(startId)
            else -> stopSelf(startId)   // reinicio del sistema sin intención: no se inventa una sesión
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (marking) {
            main.removeCallbacks(finishMark)
            endMark(FinishLineMark.Idle)
        }
        stopRecording()
        io.shutdown()   // lo encolado (p. ej. guardar la línea) termina igual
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
        lateinit var session: LapSession
        session = LapSession(
            // Línea guardada más cercana al primer fix, leída en [io]; un tracks.json ilegible es "sin línea". El
            // resultado vuelve al hilo principal y sólo si sigue siendo la misma sesión.
            lookupNearest = { lat, lon, done ->
                io.execute {
                    val found = runCatching { trackStore.nearest(lat, lon) }.getOrNull()
                    main.post { if (lapSession === session) done(found) }
                }
            },
            onEvent = { t, e, d -> w.event(t, e, d) },
            // Línea guardada o marcada sin rumbo: al aprenderlo se guarda con él (la próxima largada abre la vuelta 1).
            onLineLearned = { l ->
                w.event(SystemClock.elapsedRealtimeNanos(), "finish_line_heading", "${l.headingDeg}")
                io.execute { runCatching { trackStore.save(l) } }
            },
        )
        lapSession = session
        accelTimer = AccelTimer()
        lastAccel = null; lastAccelEndNs = null
        lastInsFedNs = Long.MIN_VALUE; lastFixFedNs = Long.MIN_VALUE
        speedCorrection = DopplerSpeedCorrection(); lastCorrFixNs = Long.MIN_VALUE
        main.post(tick)
        main.post(fast)
    }

    /** Detiene las fuentes y cierra los archivos. Idempotente. */
    private fun stopRecording(diskFull: Boolean = false) {
        val w = writer ?: return
        writer = null
        activeWriter = null
        main.removeCallbacks(tick)
        main.removeCallbacks(fast)
        sensors?.stop(); gnss?.stop()
        w.event(SystemClock.elapsedRealtimeNanos(), "stop")   // tras un fallo de disco no se escribe (y no lanza)
        w.close()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        LiveStateBus.publish(LiveStateBus.state.value.copy(recording = false, diskFull = diskFull || w.failed))
        sensors = null; gnss = null; ins = null
        lapSession = null; accelTimer = null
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
                laps = lapSession?.state(now), finishLineSet = lapSession?.finishLineSet ?: false,
                accelCurrent = accelTimer?.current, lastAccel = lastAccel, lastAccelEndNs = lastAccelEndNs,
                bestAccel = accelTimer?.best ?: emptyMap(), finishLineMark = markState,
            )
        }
        val state = liveStateOf(inputs)
        gpsEvent(lastGps, state.gpsStatus)?.let { w.event(now, it) }
        lastGps = state.gpsStatus
        LiveStateBus.publish(state)
    }

    /**
     * Un paso de los cronómetros: la muestra nueva del INS (aceleración siempre; vuelta si está alineado) o, sin
     * INS alineado, el fix nuevo del GPS. [LapSession] descarta lo que no sea más nuevo que lo ya recibido y
     * re-siembra al cambiar de fuente.
     */
    private fun feedTimers() {
        val w = writer ?: return
        val g = gnss ?: return; val nav = ins ?: return; val s = sensors ?: return
        val laps = lapSession ?: return; val acc = accelTimer ?: return
        val lastFix = g.lastFix
        val snap = synchronized(nav) {
            val mount = nav.mount
            val st = nav.latest()
            // Fix nuevo sin el rumbo alineado (el INS aún no fusiona su Doppler): la velocidad del INS en su instante.
            val fix = lastFix?.takeIf { it.tNs > lastCorrFixNs && it.speedMps != null && !nav.headingAligned }
            InsSnap(
                st, nav.geo, nav.headingAligned, nav.declinationDeg, g.insOrigin.offset,
                launchAccel(st, mount?.isReady ?: false, s.accelLaunch, nav.accelBias(),
                    mount?.forwardBody ?: Vec3.ZERO, mount?.leftBody ?: Vec3.ZERO),
                // Morro del kart (sólo con el rumbo alineado): da el sentido a una línea marcada parado.
                noseDeg = if (st != null && nav.headingAligned && mount?.isReady == true)
                    forwardHeadingDeg(st.orientation, mount.forwardBody, nav.declinationDeg) else null,
                fixForSpeed = fix?.let { f -> nav.stateAt(f.tNs)?.let { Triple(f.tNs, hypot(it.velocity.x, it.velocity.y), f.speedMps!!) } },
            )
        }
        val st = snap.state
        val insSpeed = st?.let { hypot(it.velocity.x, it.velocity.y) }
        val geo = snap.geo; val origin = snap.origin
        lastFix?.let { lastCorrFixNs = maxOf(lastCorrFixNs, it.tNs) }
        snap.fixForSpeed?.let { (t, ins, gnss) -> speedCorrection.onFix(t, ins, gnss) }
        if (st != null && insSpeed != null && st.timestampNs > lastInsFedNs) {
            lastInsFedNs = st.timestampNs
            val alt = if (geo != null && origin != null) geo.alt0 + (st.position.z - origin.z) else null
            if (st.stationary) speedCorrection.onStationary()
            // Alineado, el INS ya fusiona el Doppler: su velocidad tal cual. Si no, corregida con el Doppler.
            val accelSpeed = if (snap.aligned) insSpeed else speedCorrection.speed(insSpeed)
            acc.onSample(st.timestampNs, accelSpeed, snap.launchAccel, st.stationary, alt)?.let { run ->
                accelRows(run).forEach(w::accel)
                lastAccel = run; lastAccelEndNs = st.timestampNs
            }
            if (snap.aligned && geo != null && origin != null) {
                val (lat, lon) = insLatLon(st.position, origin, geo, snap.declinationDeg)
                val (ve, vn) = insToEnu(st.velocity, snap.declinationDeg)
                val heading = if (insSpeed > HEADING_MIN_SPEED_MPS) Math.toDegrees(atan2(ve, vn)) else null
                laps.onPosition(st.timestampNs, PositionSource.INS, lat, lon, insSpeed, heading, snap.noseDeg)
                    ?.let { writeLap(w, laps, it) }
            }
        }
        if (snap.aligned && geo != null && origin != null && st != null) return
        val f = g.lastFix ?: return
        if (f.tNs <= lastFixFedNs) return
        lastFixFedNs = f.tNs
        // Antes de alinear el INS no fusiona la velocidad horizontal del GPS: manda el Doppler del fix.
        val speed = f.speedMps ?: insSpeed ?: 0.0
        laps.onPosition(f.tNs, PositionSource.GPS, f.lat, f.lon, speed, f.bearingDeg)?.let { writeLap(w, laps, it) }
    }

    private class InsSnap(
        val state: com.tisma.scanner.ins.InsState?, val geo: com.tisma.scanner.ins.GeoReference?,
        val aligned: Boolean, val declinationDeg: Double, val origin: Vec3?, val launchAccel: Double,
        val noseDeg: Double? = null,
        /** (instante, velocidad del INS entonces, velocidad del fix) para [DopplerSpeedCorrection]. */
        val fixForSpeed: Triple<Long, Double, Double>? = null,
    )

    private fun writeLap(w: SessionWriter, laps: LapSession, lap: Lap) = w.lap(lapRow(lap, laps.sectorTimesMs(lap.number)))

    /**
     * «Estoy en la línea de meta»: hasta 15 s de fixes con el kart quieto; termina con 5 buenos que casen (ver
     * [FinishLines.markDecision]). Sin grabar, arranca un GNSS sólo para eso.
     */
    private fun startMark(startId: Int) {
        markStartId = startId          // el último pedido: al terminar se para con éste (stopSelf(startId))
        if (marking) return
        marking = true
        markSaving = false
        markFixes.clear()
        val src = gnss ?: GnssSource(this, null, null).also { it.start(); markGnss = it }
        markSource = src
        if (!src.locationPermission || !src.gpsEnabled) { endMark(FinishLineMark.NoGps); return }
        markStartNs = SystemClock.elapsedRealtimeNanos()
        src.fixListener = { f ->
            main.post {
                if (marking) { markFixes += MarkFix(f.lat, f.lon, f.hAccM, f.speedMps); checkMark() }
            }
        }
        setMark(FinishLineMark.Measuring)
        main.postDelayed(finishMark, FinishLines.MARK_TIMEOUT_NS / 1_000_000)
    }

    /** Con cada fix y al vencer el tiempo: decide la marca (ver [FinishLines.markDecision]). */
    private fun checkMark(timedOut: Boolean = false) {
        if (!marking || markSaving) return
        val now = SystemClock.elapsedRealtimeNanos()
        when (val d = FinishLines.markDecision(markFixes, now - markStartNs, timedOut)) {
            MarkDecision.Waiting -> return
            MarkDecision.NoGps -> endMark(FinishLineMark.NoGps)
            MarkDecision.Imprecise -> endMark(FinishLineMark.Imprecise)
            is MarkDecision.Done -> {
                val line = d.line
                // La sesión la usa ya; el archivo (fsync) se escribe en [io] y el resultado vuelve aquí.
                lapSession?.setLine(now, line)
                // Sigue «marcando» (otro pedido no empieza otra marca) pero sin más fixes mientras se guarda.
                markSaving = true
                markSource?.fixListener = null
                main.removeCallbacks(finishMark)
                io.execute {
                    val saved = try { trackStore.save(line); true } catch (e: IOException) { false }
                    main.post {
                        if (marking) endMark(if (saved) FinishLineMark.Saved else FinishLineMark.SaveFailed, lineSet = true)
                    }
                }
            }
        }
    }

    private fun endMark(result: FinishLineMark, lineSet: Boolean = false) {
        marking = false
        main.removeCallbacks(finishMark)
        markSource?.fixListener = null
        markSource = null
        markGnss?.stop()
        markGnss = null
        setMark(result, lineSet)
        if (writer == null) stopSelf(markStartId)
    }

    private fun setMark(m: FinishLineMark, lineSet: Boolean = false) {
        markState = m
        val cur = LiveStateBus.state.value
        LiveStateBus.publish(cur.copy(finishLineMark = m, finishLineSet = cur.finishLineSet || lineSet))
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
        const val ACTION_MARK = "com.tisma.kart.record.MARK"
        /** Líneas de meta guardadas (en los archivos internos de la app). */
        const val TRACKS_FILE = "tracks.json"
        private const val FAST_MS = 20L                // ~50 Hz para los cronómetros
        private const val HEADING_MIN_SPEED_MPS = 1.0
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

        /**
         * «Estoy en la línea de meta» (desde la grilla, con la app al frente): junta hasta 15 s de fixes con el kart
         * quieto (5 precisos y juntos), guarda la línea en tracks.json y, si se graba, la usa en la sesión. El resultado llega en
         * [LiveState.finishLineMark].
         */
        fun markFinishLine(context: Context) = context.startService(
            Intent(context, RecordingService::class.java).setAction(ACTION_MARK))
    }
}
