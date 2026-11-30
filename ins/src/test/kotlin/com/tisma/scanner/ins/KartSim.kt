package com.tisma.scanner.ins

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Fix GNSS simulado (lat/lon en grados, alt y horizAcc en m, speed y speedAcc en m/s, bearing en grados desde el norte verdadero). */
data class GnssFix(
    val lat: Double, val lon: Double, val alt: Double, val horizAcc: Double,
    val speed: Double, val bearingDeg: Double, val speedAcc: Double,
)

/**
 * Muestra a 400 Hz. `accel`/`gyro` en el marco del TELÉFONO (ya rotados por el montaje);
 * `truePos`/`trueVel` en el marco INS (X = norte, Y = oeste, Z arriba); `gnss` sólo a 10 Hz.
 */
data class SimSample(
    val tNs: Long, val accel: Vec3, val gyro: Vec3,
    val truePos: Vec3, val trueVel: Vec3, val gnss: GnssFix?,
    /** Orientación verdadera teléfono -> marco INS (rumbo del kart · montaje). */
    val trueOrientation: Quat = Quat.IDENTITY,
    /** Velocidad de guiñada verdadera del kart (rad/s): 0 en las rectas. */
    val trueYawRate: Double = 0.0,
)

/**
 * Kart simulado. Marco del kart: x adelante, y izquierda, z arriba. `mount` rota del marco del
 * teléfono al del kart (IDENTITY = teléfono alineado con el kart). El kart sale mirando al
 * norte (X del marco INS), o `initialHeadingDeg` grados a la izquierda de él, y gira a la izquierda.
 *
 * Todo escenario es continuo y empieza con [REST_S] s parado y luego arranca desde 0.
 * GNSS: 10 Hz, ruido gaussiano de σ = 2 m en posición y σ = 0,2 m/s en velocidad, y un retraso
 * opcional `gnssLatencyS` (cada fix describe el estado de hace ese tiempo, como un receptor real).
 * Ruido: `vibrationStd` (m/s², por eje, en el teléfono) en el acelerómetro y 0,002 rad/s en el giróscopo.
 */
class KartSim(
    seed: Int = 1,
    private val mount: Quat = Quat.IDENTITY,
    private val vibrationStd: Double = 0.05,
    private val accelBias: Vec3 = Vec3.ZERO,
    /** Rumbo inicial del kart (grados, hacia la izquierda desde el norte = X del marco INS). */
    private val initialHeadingDeg: Double = 0.0,
    /** Retraso del GNSS (s). 0 = sin retraso (las salidas de siempre). */
    private val gnssLatencyS: Double = 0.0,
) {
    private val rnd = Random(seed)
    private fun gauss() = sqrt(-2 * ln(rnd.nextDouble(1e-12, 1.0))) * cos(2 * PI * rnd.nextDouble())

    private val lat0 = -34.87; private val lon0 = -56.11
    private val mLat = 111_132.92 - 559.82 * cos(2 * Math.toRadians(lat0))
    private val mLon = 111_412.84 * cos(Math.toRadians(lat0))

    /** Tramo: duración (s), aceleración tangencial (m/s²) y velocidad de guiñada (rad/s). */
    private class Seg(val seconds: Double, val tangential: Double, val yawRate: Double)

    /** Rest 2 s + arranque a `accel` hasta `toSpeed`. */
    fun launch(toSpeed: Double, accel: Double): Sequence<SimSample> =
        run(listOf(Seg(REST_S, 0.0, 0.0), Seg(toSpeed / accel, accel, 0.0)))

    /** Rest, arranque a `accel` (por defecto 4 m/s²) hasta `speed`, y `seconds` a velocidad constante. */
    fun straight(speed: Double, seconds: Double, accel: Double = LAUNCH_ACCEL): Sequence<SimSample> =
        run(listOf(Seg(REST_S, 0.0, 0.0), Seg(speed / accel, accel, 0.0), Seg(seconds, 0.0, 0.0)))

    /**
     * Rest, arranque a lo largo de la primera recta (100 m en total) y `laps` vueltas: dos rectas
     * de 100 m y dos semicírculos de 30 m de radio a la izquierda.
     */
    fun oval(laps: Int, speed: Double): Sequence<SimSample> {
        val segs = ArrayList<Seg>()
        segs += launchSegs(speed)
        val launchDist = speed * speed / (2 * LAUNCH_ACCEL)
        val semi = Seg(PI * RADIUS / speed, 0.0, speed / RADIUS)
        repeat(laps) { lap ->
            val first = if (lap == 0) (STRAIGHT - launchDist).coerceAtLeast(0.0) else STRAIGHT
            segs += Seg(first / speed, 0.0, 0.0); segs += semi
            segs += Seg(STRAIGHT / speed, 0.0, 0.0); segs += semi
        }
        return run(segs)
    }

    /**
     * Rest, `curveSeconds` acelerando a `accel` mientras gira a `yawRate` rad/s, y luego
     * `straightSeconds` acelerando a `accel` en recta.
     */
    fun launchInCurve(accel: Double, yawRate: Double, curveSeconds: Double, straightSeconds: Double): Sequence<SimSample> =
        run(listOf(Seg(REST_S, 0.0, 0.0), Seg(curveSeconds, accel, yawRate), Seg(straightSeconds, accel, 0.0)))

    /** Rest y luego `seconds` de empuje hacia atrás (aceleración `-accel` en el eje del kart), sin girar. */
    fun pushBackwards(accel: Double, seconds: Double): Sequence<SimSample> =
        run(listOf(Seg(REST_S, 0.0, 0.0), Seg(seconds, -accel, 0.0)))

    private fun launchSegs(speed: Double) =
        listOf(Seg(REST_S, 0.0, 0.0), Seg(speed / LAUNCH_ACCEL, LAUNCH_ACCEL, 0.0))

    private fun run(segs: List<Seg>): Sequence<SimSample> = sequence {
        var heading = Math.toRadians(initialHeadingDeg); var speed = 0.0
        var p = Vec3.ZERO
        var i = 0L
        val dt = 1.0 / RATE
        // Estados pasados (posición, velocidad) para el GNSS con retraso.
        val latencySamples = Math.round(gnssLatencyS * RATE).toInt()
        val past = ArrayDeque<Pair<Vec3, Vec3>>()
        val g = MahonyFilter.GRAVITY
        for (seg in segs) {
            val n = Math.round(seg.seconds * RATE).toInt()
            repeat(n) {
                val dir = Vec3(cos(heading), sin(heading), 0.0)
                val left = Vec3(-sin(heading), cos(heading), 0.0)
                // Aceleración verdadera (INS): tangencial + centrípeta.
                val aWorld = dir * seg.tangential + left * (speed * seg.yawRate)
                // Orientación teléfono -> mundo = giro de rumbo · montaje.
                val qWorldKart = Quat.fromRotationVector(Vec3(0.0, 0.0, heading))
                val qPhone = qWorldKart * mount
                val specific = qPhone.conj().rotate(aWorld + Vec3(0.0, 0.0, g))
                val noise = Vec3(gauss(), gauss(), gauss()) * vibrationStd
                val accel = specific + accelBias + noise
                val gyro = mount.conj().rotate(Vec3(0.0, 0.0, seg.yawRate)) +
                    Vec3(gauss(), gauss(), gauss()) * GYRO_STD
                val vel = dir * speed
                val t = 1_000_000_000L + i * (1_000_000_000L / RATE)
                past.addLast(p to vel)
                while (past.size > latencySamples + 1) past.removeFirst()
                val fix = if (i % (RATE / GNSS_HZ) == 0L) past.first().let { (pp, vv) -> makeFix(pp, vv) } else null
                yield(SimSample(t, accel, gyro, p, vel, fix, qPhone, seg.yawRate))
                // Avanzar (punto medio para el rumbo).
                val v1 = speed + seg.tangential * dt
                val h1 = heading + seg.yawRate * dt
                val hm = heading + seg.yawRate * dt / 2
                p = p + Vec3(cos(hm), sin(hm), 0.0) * ((speed + v1) / 2 * dt)
                speed = v1; heading = h1; i++
            }
        }
    }

    private fun makeFix(p: Vec3, v: Vec3): GnssFix {
        // INS (X norte, Y oeste) -> ENU, declinación 0.
        val e = -p.y + gauss() * POS_STD; val nn = p.x + gauss() * POS_STD
        val sp = sqrt(v.x * v.x + v.y * v.y)
        val bearing = (Math.toDegrees(atan2(-v.y, v.x)) + 360) % 360
        return GnssFix(lat0 + nn / mLat, lon0 + e / mLon, 30.0 + gauss(), 2.0,
            (sp + gauss() * SPEED_STD).coerceAtLeast(0.0), bearing, 0.2)
    }

    companion object {
        const val RATE = 400
        const val GNSS_HZ = 10
        const val REST_S = 2.0
        const val LAUNCH_ACCEL = 4.0
        const val STRAIGHT = 100.0
        const val RADIUS = 30.0
        private const val POS_STD = 2.0
        private const val SPEED_STD = 0.2
        private const val GYRO_STD = 0.002
    }
}

/** Alimenta el INS con una muestra (acelerómetro, giróscopo y, si lo hay, GNSS). */
fun StrapdownIns.feed(s: SimSample) {
    onAccel(s.tNs, s.accel)
    onGyro(s.tNs, s.gyro)
    s.gnss?.let { onGnss(it.lat, it.lon, it.alt, it.horizAcc, null, it.speed, it.bearingDeg, it.speedAcc) }
}
