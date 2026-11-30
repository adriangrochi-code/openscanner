package com.tisma.kart.session

import com.tisma.kart.accel.AccelRun
import com.tisma.kart.laps.Lap
import java.io.File

/** Formato de una sesión: una carpeta con CSV por flujo de datos y un `meta.json`. Sin android.*. */
object SessionFormat {
    const val VERSION = 1
    const val IMU_FILE = "imu.csv"
    const val FIX_FILE = "gnss_fix.csv"
    const val RAW_FILE = "gnss_raw.csv"
    const val EVENTS_FILE = "events.csv"
    const val META_FILE = "meta.json"
    const val VIDEO_FILE = "video.mp4"
    const val LAPS_FILE = "laps.csv"
    const val ACCEL_FILE = "accel.csv"

    val IMU_HEADER = "t_ns,type,x,y,z"
    val FIX_HEADER = "t_ns,provider,lat,lon,alt_m,h_acc_m,v_acc_m,speed_mps,speed_acc_mps,bearing_deg"
    val RAW_HEADER = "t_ns,svid,constellation,cn0_dbhz,pseudorange_rate_mps,pseudorange_rate_unc_mps," +
        "accumulated_delta_range_m,adr_state,carrier_hz,time_offset_ns,state,received_sv_time_ns," +
        "received_sv_time_unc_ns,full_bias_ns,bias_ns,drift_nsps"
    val EVENTS_HEADER = "t_ns,event,detail"
    val LAPS_HEADER = "lap,start_ns,end_ns,time_ms,s1_ms,s2_ms,s3_ms"
    val ACCEL_HEADER = "start_ns,to_kmh,time_ms,alt_delta_m,distance_m"

    fun file(dir: File, name: String) = File(dir, name)

    /**
     * Carpeta de todas las sesiones dentro de [appFilesDir] (los archivos externos de la app, o los
     * internos si no hay). La única definición: la usan la grabación y la lista de Sesiones.
     */
    fun sessionsRoot(appFilesDir: File): File = File(appFilesDir, "sessions")

    /** Carpeta `root/name`; si ya existe, `name-2`, `name-3`…: una sesión nunca pisa a otra. */
    fun uniqueDir(root: File, name: String): File {
        var dir = File(root, name)
        var n = 2
        while (dir.exists()) dir = File(root, "$name-${n++}")
        return dir
    }
}

data class ImuRow(val tNs: Long, val type: String, val x: Double, val y: Double, val z: Double)

data class FixRow(
    val tNs: Long, val provider: String, val lat: Double, val lon: Double,
    val altM: Double?, val hAccM: Double?, val vAccM: Double?,
    val speedMps: Double?, val speedAccMps: Double?, val bearingDeg: Double?,
)

data class RawRow(
    val tNs: Long, val svid: Int, val constellation: Int, val cn0DbHz: Double?,
    val pseudorangeRateMps: Double?, val pseudorangeRateUncMps: Double?,
    val accumulatedDeltaRangeM: Double?, val adrState: Int?, val carrierHz: Double?,
    val timeOffsetNs: Double?, val state: Int?, val receivedSvTimeNs: Long?,
    val receivedSvTimeUncNs: Long?, val fullBiasNs: Long?, val biasNs: Double?, val driftNsps: Double?,
)

data class EventRow(val tNs: Long, val event: String, val detail: String)

/** Una vuelta cerrada; sectores vacíos si la vuelta no los tiene. */
data class LapRow(
    val lap: Int, val startNs: Long, val endNs: Long, val timeMs: Long,
    val s1Ms: Long?, val s2Ms: Long?, val s3Ms: Long?,
)

/**
 * Un umbral de una corrida de aceleración: una fila por cada 10 km/h alcanzado. [altDeltaM] y [distanceM] son los
 * de la corrida entera (se repiten en sus filas); [startNs] agrupa las filas de una misma corrida.
 */
data class AccelRow(val startNs: Long, val toKmh: Int, val timeMs: Long, val altDeltaM: Double?, val distanceM: Double)

fun lapRow(lap: Lap, sectorsMs: List<Long>?): LapRow =
    LapRow(lap.number, lap.startNs, lap.endNs, lap.timeMs, sectorsMs?.getOrNull(0), sectorsMs?.getOrNull(1), sectorsMs?.getOrNull(2))

fun accelRows(run: AccelRun): List<AccelRow> =
    run.splits.map { AccelRow(run.startNs, it.toKmh, it.timeMs, run.altDeltaM, run.distanceM) }

data class SessionMeta(
    val appVersion: String, val device: String, val sensors: List<String>, val missing: List<String>,
    val startedNs: Long, val wallClockIso: String,
)
