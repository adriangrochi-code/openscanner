package com.tisma.kart.record

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import com.tisma.kart.accel.AccelTimer
import com.tisma.kart.session.SessionWriter
import com.tisma.scanner.ins.StrapdownIns
import com.tisma.scanner.ins.Vec3

/**
 * Lee los sensores inerciales del teléfono en un hilo propio, los escribe en imu.csv y alimenta
 * el INS. El instante de cada muestra es `SensorEvent.timestamp` (base elapsedRealtimeNanos).
 *
 * Acelerómetro, giróscopo y magnetómetro van a la máxima frecuencia (permiso
 * HIGH_SAMPLING_RATE_SENSORS); el resto a 50 Hz. Los sensores que el teléfono no tiene quedan
 * en [missing] (se guardan en meta.json).
 */
class SensorSource(context: Context, private val writer: SessionWriter, private val ins: StrapdownIns) :
    SensorEventListener {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var thread: HandlerThread? = null

    /** Nombres (los de imu.csv) de los sensores registrados y de los que no existen. */
    var present: List<String> = emptyList(); private set
    var missing: List<String> = emptyList(); private set

    /** Acelerómetro suavizado (τ = [SMOOTH_S]) para la G en pantalla: la vibración del motor no cuenta. */
    @Volatile var accelSmooth: Vec3? = null; private set
    /** Acelerómetro suavizado más corto ([AccelTimer.LAUNCH_ACCEL_SMOOTH_S]) para fechar el inicio del 0-100. */
    @Volatile var accelLaunch: Vec3? = null; private set
    private var lastAccelNs = 0L

    fun start() {
        if (thread != null) return
        val t = HandlerThread("kart-imu", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
        thread = t
        val h = Handler(t.looper)
        val ok = ArrayList<String>(); val absent = ArrayList<String>()
        for ((type, name) in TYPES) {
            val s = sm.getDefaultSensor(type)
            if (s == null) { absent += name; continue }
            val delay = if (type in ESSENTIAL) SensorManager.SENSOR_DELAY_FASTEST else SLOW_DELAY_US
            // Algunos fabricantes rechazan la máxima frecuencia: se reintenta a la de juego.
            val registered = runCatching { sm.registerListener(this, s, delay, h) }.getOrDefault(false) ||
                runCatching { sm.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME, h) }.getOrDefault(false)
            if (registered) ok += name else absent += name
        }
        present = ok; missing = absent
    }

    fun stop() {
        sm.unregisterListener(this)
        // Se espera a que el hilo termine lo encolado: el servicio cierra el escritor justo después.
        thread?.let { it.quitSafely(); it.join(JOIN_MS) }
        thread = null
    }

    override fun onSensorChanged(e: SensorEvent) {
        val t = e.timestamp
        val v = e.values
        val name = TYPES[e.sensor.type] ?: return
        // Presión: un solo valor (hPa), en x. Sin calibrar y vectores de rotación: los tres primeros.
        val x = v[0].toDouble()
        val y = if (v.size > 1) v[1].toDouble() else 0.0
        val z = if (v.size > 2) v[2].toDouble() else 0.0
        writer.imu(t, name, x, y, z)
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val a = Vec3(x, y, z)
                ins.onAccel(t, a)
                val prev = accelSmooth
                val dt = if (lastAccelNs == 0L) 0.0 else (t - lastAccelNs) * 1e-9
                lastAccelNs = t
                accelSmooth = if (prev == null) a else prev + (a - prev) * (dt / SMOOTH_S).coerceIn(0.0, 1.0)
                val prevL = accelLaunch
                accelLaunch = if (prevL == null) a
                else prevL + (a - prevL) * (dt / AccelTimer.LAUNCH_ACCEL_SMOOTH_S).coerceIn(0.0, 1.0)
            }
            Sensor.TYPE_GYROSCOPE -> ins.onGyro(t, Vec3(x, y, z))
            Sensor.TYPE_MAGNETIC_FIELD -> ins.onMag(t, Vec3(x, y, z))
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    companion object {
        /** Tipo de Android -> nombre en imu.csv (ver SessionFormat). */
        val TYPES = linkedMapOf(
            Sensor.TYPE_ACCELEROMETER to "accel",
            Sensor.TYPE_GYROSCOPE to "gyro",
            Sensor.TYPE_MAGNETIC_FIELD to "mag",
            Sensor.TYPE_ACCELEROMETER_UNCALIBRATED to "accel_unc",
            Sensor.TYPE_GYROSCOPE_UNCALIBRATED to "gyro_unc",
            Sensor.TYPE_PRESSURE to "pressure",
            Sensor.TYPE_GAME_ROTATION_VECTOR to "game_rv",
            Sensor.TYPE_ROTATION_VECTOR to "rv",
        )
        private val ESSENTIAL = setOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_MAGNETIC_FIELD)
        private const val SLOW_DELAY_US = 20_000   // 50 Hz
        private const val SMOOTH_S = 0.2
        private const val JOIN_MS = 500L
    }
}
