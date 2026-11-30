package com.tisma.kart.accel

/** Tiempo (ms desde t0) en que se cruzó el umbral [toKmh] km/h. */
data class AccelSplit(val toKmh: Int, val timeMs: Long)

data class AccelRun(
    val startNs: Long,
    val splits: List<AccelSplit>,
    val maxKmh: Double,
    val altDeltaM: Double?,     // altitud final − inicial; null sin altitud
    val distanceM: Double,
)

/**
 * Medición de aceleración 0-100 y cada 10 km/h. Puro JVM.
 *
 * - Se arma tras ≥ 0,5 s quieto: `stationary` del INS, o velocidad < 0,3 m/s sin aceleración (> 0,5 m/s²). Lo
 *   segundo cubre la vibración fuerte del motor en ralentí, con la que el `stationary` del INS parpadea y nunca dura
 *   0,5 s seguidos. Una arrancada sin haber estado armado (ya en movimiento) no se mide.
 * - t0 = primer instante con aceleración longitudinal > 0,5 m/s² que desemboca en velocidad > 0,3 m/s (sin rollout);
 *   si la aceleración cae antes de moverse (vibración), no hay corrida. Si ese instante tiene más de 1 s cuando
 *   la velocidad pasa de 0,3 m/s (empujón o pendiente parado), tampoco: hay que volver a pararse.
 * - Cada umbral (10, 20 … 150 km/h) se interpola linealmente entre las dos muestras que lo cruzan.
 * - Termina cuando la velocidad lleva 1 s sin superar su máximo, o al llegar a 150 km/h.
 * - Sólo se devuelve si llegó a 10 km/h.
 */
class AccelTimer {
    var armed: Boolean = false
        private set
    var current: AccelRun? = null
        private set
    private val bestMs = HashMap<Int, Long>()
    val best: Map<Int, Long> get() = bestMs.toMap()

    private var stationarySinceNs: Long? = null
    private var candidateNs: Long? = null
    private var candidateAlt: Double? = null

    private var running = false
    private var t0 = 0L
    private var startAlt: Double? = null
    private var lastAlt: Double? = null
    private var prevNs = 0L
    private var prevSpeed = 0.0
    private var havePrev = false
    private var maxSpeed = 0.0
    private var maxNs = 0L
    private var distM = 0.0
    private val splits = ArrayList<AccelSplit>()

    fun onSample(tNs: Long, speedMps: Double, longitudinalAccel: Double, stationary: Boolean, altM: Double?): AccelRun? {
        var result: AccelRun? = null
        if (running) {
            result = stepRun(tNs, speedMps, altM)
        } else {
            stepIdle(tNs, speedMps, longitudinalAccel, stationary, altM)
        }
        prevNs = tNs; prevSpeed = speedMps; havePrev = true
        return result
    }

    private fun stepIdle(tNs: Long, speed: Double, accel: Double, stationary: Boolean, altM: Double?) {
        if (!armed) {
            if (stationary || (speed < START_SPEED_MPS && accel <= START_ACCEL_MPS2)) {
                val since = stationarySinceNs ?: tNs.also { stationarySinceNs = it }
                if (tNs - since >= ARM_NS) armed = true
            } else {
                stationarySinceNs = null
            }
        }
        if (!armed) return

        if (accel > START_ACCEL_MPS2) {
            if (candidateNs == null) { candidateNs = tNs; candidateAlt = altM }
        } else {
            candidateNs = null; candidateAlt = null
        }
        if (speed > START_SPEED_MPS) {
            // Una candidata de más de 1 s no es una arrancada (empujón, pendiente parado): no se fecha t0 hacia atrás.
            val c = candidateNs?.takeIf { tNs - it <= MAX_CANDIDATE_AGE_NS }
            if (c != null) {
                startRun(c, candidateAlt ?: altM, tNs, speed, altM)
            } else {
                // Se movió sin una arrancada limpia: no se mide, hay que volver a pararse.
                disarm()
            }
        }
    }

    private fun startRun(t0Ns: Long, alt0: Double?, tNs: Long, speed: Double, altM: Double?) {
        running = true
        armed = false
        t0 = t0Ns
        startAlt = alt0
        lastAlt = altM ?: alt0
        maxSpeed = speed; maxNs = tNs
        distM = 0.0
        splits.clear()
        candidateNs = null; candidateAlt = null; stationarySinceNs = null
        // Tramo desde la muestra anterior (parado o casi) hasta esta.
        advance(tNs, speed)
        publish()
    }

    private fun stepRun(tNs: Long, speed: Double, altM: Double?): AccelRun? {
        if (tNs <= prevNs) return null
        advance(tNs, speed)
        if (speed > maxSpeed) {
            maxSpeed = speed; maxNs = tNs
            if (altM != null) lastAlt = altM
        }
        val done = speed * 3.6 >= MAX_KMH || tNs - maxNs >= PLATEAU_NS
        if (!done) { publish(); return null }
        val run = snapshot()
        running = false
        current = null
        stationarySinceNs = null
        if (run.splits.isEmpty()) return null
        for (s in run.splits) bestMs.merge(s.toKmh, s.timeMs) { a, b -> minOf(a, b) }
        return run
    }

    /** Integra distancia e interpola los umbrales cruzados entre la muestra anterior y esta. */
    private fun advance(tNs: Long, speed: Double) {
        if (!havePrev) return
        val dt = tNs - prevNs
        if (dt <= 0) return
        distM += (prevSpeed + speed) / 2.0 * dt / 1e9
        if (speed <= prevSpeed) return
        var k = (splits.lastOrNull()?.toKmh ?: 0) + STEP_KMH
        while (k <= MAX_KMH && k / 3.6 <= speed) {
            val v = k / 3.6
            if (v > prevSpeed) {
                val f = (v - prevSpeed) / (speed - prevSpeed)
                val cross = prevNs + (f * dt).toLong()
                splits += AccelSplit(k, Math.round((cross - t0) / 1e6))
            }
            k += STEP_KMH
        }
    }

    private fun snapshot(): AccelRun {
        val a0 = startAlt; val a1 = lastAlt
        return AccelRun(t0, splits.toList(), maxSpeed * 3.6, if (a0 != null && a1 != null) a1 - a0 else null, distM)
    }

    private fun publish() { current = snapshot() }

    private fun disarm() {
        armed = false
        stationarySinceNs = null
        candidateNs = null; candidateAlt = null
    }

    companion object {
        /**
         * Suavizado (s) de la aceleración que recibe [onSample] (`SensorSource.accelLaunch`): más corto que el de la
         * G en pantalla (0,2 s), porque su retraso atrasa t0; lo bastante largo para que la vibración del motor no
         * pase el umbral de 0,5 m/s².
         */
        const val LAUNCH_ACCEL_SMOOTH_S = 0.1
        const val ARM_NS = 500_000_000L
        const val PLATEAU_NS = 1_000_000_000L
        /** Antigüedad máxima de la candidata a t0 cuando la velocidad pasa de 0,3 m/s. */
        const val MAX_CANDIDATE_AGE_NS = 1_000_000_000L
        const val START_ACCEL_MPS2 = 0.5
        const val START_SPEED_MPS = 0.3
        const val STEP_KMH = 10
        const val MAX_KMH = 150
    }
}
