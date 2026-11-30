package com.tisma.kart.record

import com.tisma.kart.accel.AccelRun
import com.tisma.kart.laps.LapState
import com.tisma.scanner.ins.InsState
import com.tisma.scanner.ins.MahonyFilter
import com.tisma.scanner.ins.Vec3
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.hypot

/** Lo que muestra la pantalla mientras se graba. El servicio lo publica a ~10 Hz en [LiveStateBus]. */
data class LiveState(
    val recording: Boolean, val sessionDir: String?, val elapsedMs: Long,
    val speedKmh: Double?,           // del INS; null hasta nivelar
    val gpsStatus: GpsStatus,        // OFF, SEARCHING, OK(hz, accM), LOST
    val estimated: Boolean,          // true si no hay fix GNSS en los últimos 2 s
    val lateralG: Double, val longitudinalG: Double,
    val stillReady: Boolean,         // INS nivelado y montaje listo (mount.isReady)
    val headingAligned: Boolean,
    val missingSensors: List<String>, val diskFull: Boolean,
    val laps: LapState? = null,      // null sin línea de meta (todavía)
    val finishLineSet: Boolean = false,  // línea guardada o marcada (false: ninguna o la automática)
    val accel: AccelRun? = null,     // en curso, o la última durante [ACCEL_SHOW_NS]
    val bestAccel: Map<Int, Long> = emptyMap(),  // km/h -> mejor tiempo (ms) de la sesión
    val finishLineMark: FinishLineMark = FinishLineMark.Idle,
) {
    companion object {
        val IDLE = LiveState(
            recording = false, sessionDir = null, elapsedMs = 0, speedKmh = null, gpsStatus = GpsStatus.Off,
            estimated = true, lateralG = 0.0, longitudinalG = 0.0, stillReady = false, headingAligned = false,
            missingSensors = emptyList(), diskFull = false,
        )
    }
}

sealed interface GpsStatus {
    /** Sin permiso de ubicación o con el GPS apagado. */
    object Off : GpsStatus { override fun toString() = "Off" }
    /** Con permiso y GPS encendido, pero aún sin ningún fix en esta sesión. */
    object Searching : GpsStatus { override fun toString() = "Searching" }
    /** Fixes en los últimos 2 s: frecuencia medida en esa ventana y precisión del último. */
    data class Ok(val hz: Double, val accM: Double) : GpsStatus
    /** Hubo fixes, pero ninguno en los últimos 2 s. */
    object Lost : GpsStatus { override fun toString() = "Lost" }
}

/** Estado de «estoy en la línea de meta» ([RecordingService.markFinishLine]). */
enum class FinishLineMark {
    Idle,
    /** Juntando fixes con el kart quieto (hasta 15 s). */
    Measuring,
    /** Línea guardada para esta pista (y en uso si se graba). */
    Saved,
    /** Sin permiso, GPS apagado o ningún fix en 15 s: no se marcó. */
    NoGps,
    /** Hubo fixes pero no 5 precisos (≤ 8 m) y juntos (≤ 4 m) en 15 s: no se marcó. */
    Imprecise,
    /** No se pudo escribir tracks.json (la línea igual se usa si se graba). */
    SaveFailed,
}

/** Canal entre el servicio (publica) y la interfaz (observa). */
object LiveStateBus {
    private val flow = MutableStateFlow(LiveState.IDLE)
    val state: StateFlow<LiveState> = flow.asStateFlow()
    fun publish(s: LiveState) { flow.value = s }
}

/** Entradas de [liveStateOf]: una foto de lo que saben el servicio, las fuentes y el INS. */
data class LiveInputs(
    val nowNs: Long,
    val recording: Boolean,
    val sessionDir: String?,
    val startedNs: Long,
    val locationPermission: Boolean,
    val gpsEnabled: Boolean,
    /** Instantes (elapsedRealtimeNanos) de los fixes recientes, en orden. */
    val fixTimesNs: List<Long>,
    /** Precisión horizontal del último fix (m). */
    val lastFixAccM: Double?,
    /** [com.tisma.scanner.ins.StrapdownIns.latest]: null mientras nivela. */
    val ins: InsState? = null,
    val mountReady: Boolean = false,
    val forwardBody: Vec3 = Vec3.ZERO,
    val leftBody: Vec3 = Vec3.ZERO,
    /** Acelerómetro suavizado (marco del teléfono, m/s², con gravedad). */
    val accelBody: Vec3? = null,
    /** Sesgo del acelerómetro estimado por el INS. */
    val accelBias: Vec3 = Vec3.ZERO,
    val headingAligned: Boolean = false,
    val missingSensors: List<String> = emptyList(),
    val diskFull: Boolean = false,
    val laps: LapState? = null,
    val finishLineSet: Boolean = false,
    /** [com.tisma.kart.accel.AccelTimer.current]. */
    val accelCurrent: AccelRun? = null,
    /** Última corrida terminada y su instante de fin (mismo reloj que [nowNs]). */
    val lastAccel: AccelRun? = null,
    val lastAccelEndNs: Long? = null,
    val bestAccel: Map<Int, Long> = emptyMap(),
    val finishLineMark: FinishLineMark = FinishLineMark.Idle,
)

/** Ventana para medir la frecuencia de fixes y decidir si el GNSS se perdió. */
const val GPS_WINDOW_NS = 2_000_000_000L

/** Cuánto se sigue mostrando la última corrida de aceleración terminada. */
const val ACCEL_SHOW_NS = 10_000_000_000L

/**
 * Aceleración lineal (m/s², sin gravedad ni sesgo) proyectada en adelante y a la izquierda del vehículo;
 * null sin INS nivelado, sin montaje listo o sin acelerómetro (antes no se sabe dónde está "adelante").
 */
fun linearAccelFwdLeft(ins: InsState?, mountReady: Boolean, accelBody: Vec3?, accelBias: Vec3,
                       forwardBody: Vec3, leftBody: Vec3): Pair<Double, Double>? {
    if (ins == null || !mountReady || accelBody == null) return null
    // La orientación rota del teléfono al mundo: la gravedad en el teléfono es la inversa.
    val gravityBody = ins.orientation.conj().rotate(Vec3(0.0, 0.0, MahonyFilter.GRAVITY))
    val linear = accelBody - accelBias - gravityBody
    return Pair(linear dot forwardBody, linear dot leftBody)
}

/**
 * Aceleración longitudinal para [com.tisma.kart.accel.AccelTimer] (m/s²). Con el montaje listo, la de adelante.
 * Sin montaje (la primera arrancada de la sesión es justo la que lo enseña: «adelante» sale de ese empuje) se usa
 * el módulo de la aceleración lineal horizontal: desde parado, el empuje es hacia adelante. 0 sin INS nivelado.
 */
fun launchAccel(ins: InsState?, mountReady: Boolean, accelBody: Vec3?, accelBias: Vec3,
                forwardBody: Vec3, leftBody: Vec3): Double {
    if (mountReady) return linearAccelFwdLeft(ins, true, accelBody, accelBias, forwardBody, leftBody)?.first ?: 0.0
    if (ins == null || accelBody == null) return 0.0
    val up = ins.orientation.conj().rotate(Vec3(0.0, 0.0, 1.0))
    val linear = accelBody - accelBias - up * MahonyFilter.GRAVITY
    return (linear - up * (linear dot up)).norm()
}

/** Lógica pura (sin android.*) que convierte las entradas en lo que se muestra. */
fun liveStateOf(i: LiveInputs): LiveState {
    val recent = i.fixTimesNs.filter { it > i.nowNs - GPS_WINDOW_NS && it <= i.nowNs }
    val gps = when {
        !i.locationPermission || !i.gpsEnabled -> GpsStatus.Off
        recent.isNotEmpty() -> GpsStatus.Ok(fixRateHz(recent), i.lastFixAccM ?: Double.NaN)
        i.fixTimesNs.isNotEmpty() -> GpsStatus.Lost
        else -> GpsStatus.Searching
    }
    val ins = i.ins
    val fl = linearAccelFwdLeft(ins, i.mountReady, i.accelBody, i.accelBias, i.forwardBody, i.leftBody)
    val lon = (fl?.first ?: 0.0) / MahonyFilter.GRAVITY
    val lat = (fl?.second ?: 0.0) / MahonyFilter.GRAVITY
    val lastEnd = i.lastAccelEndNs
    val accel = i.accelCurrent
        ?: i.lastAccel?.takeIf { lastEnd != null && i.nowNs - lastEnd < ACCEL_SHOW_NS }
    return LiveState(
        recording = i.recording, sessionDir = i.sessionDir,
        elapsedMs = ((i.nowNs - i.startedNs) / 1_000_000).coerceAtLeast(0),
        speedKmh = ins?.let { hypot(it.velocity.x, it.velocity.y) * 3.6 },
        gpsStatus = gps, estimated = gps !is GpsStatus.Ok,
        lateralG = lat, longitudinalG = lon,
        stillReady = ins != null && i.mountReady,
        headingAligned = i.headingAligned, missingSensors = i.missingSensors, diskFull = i.diskFull,
        laps = i.laps, finishLineSet = i.finishLineSet, accel = accel, bestAccel = i.bestAccel,
        finishLineMark = i.finishLineMark,
    )
}

/** Frecuencia de los fixes de la ventana: intervalos / tiempo entre el primero y el último. */
private fun fixRateHz(times: List<Long>): Double {
    if (times.size < 2) return times.size * 1e9 / GPS_WINDOW_NS
    val span = (times.last() - times.first()) * 1e-9
    return if (span > 0) (times.size - 1) / span else 0.0
}

/** Evento para events.csv al cambiar el estado del GNSS (`gps_lost` / `gps_back`), o null. */
fun gpsEvent(prev: GpsStatus, now: GpsStatus): String? = when {
    prev is GpsStatus.Ok && now !is GpsStatus.Ok -> "gps_lost"
    // Del primer fix (Searching -> Ok) no se avisa: sólo de la vuelta tras perderlo o apagarlo.
    (prev == GpsStatus.Lost || prev == GpsStatus.Off) && now is GpsStatus.Ok -> "gps_back"
    else -> null
}
