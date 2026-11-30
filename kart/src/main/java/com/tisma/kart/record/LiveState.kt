package com.tisma.kart.record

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
)

/** Ventana para medir la frecuencia de fixes y decidir si el GNSS se perdió. */
const val GPS_WINDOW_NS = 2_000_000_000L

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
    // G sólo con el montaje listo: antes no se sabe dónde está "adelante".
    var lat = 0.0; var lon = 0.0
    if (ins != null && i.mountReady && i.accelBody != null) {
        // La orientación rota del teléfono al mundo: la gravedad en el teléfono es la inversa.
        val gravityBody = ins.orientation.conj().rotate(Vec3(0.0, 0.0, MahonyFilter.GRAVITY))
        val linear = i.accelBody - i.accelBias - gravityBody
        lon = (linear dot i.forwardBody) / MahonyFilter.GRAVITY
        lat = (linear dot i.leftBody) / MahonyFilter.GRAVITY
    }
    return LiveState(
        recording = i.recording, sessionDir = i.sessionDir,
        elapsedMs = ((i.nowNs - i.startedNs) / 1_000_000).coerceAtLeast(0),
        speedKmh = ins?.let { hypot(it.velocity.x, it.velocity.y) * 3.6 },
        gpsStatus = gps, estimated = gps !is GpsStatus.Ok,
        lateralG = lat, longitudinalG = lon,
        stillReady = ins != null && i.mountReady,
        headingAligned = i.headingAligned, missingSensors = i.missingSensors, diskFull = i.diskFull,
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
