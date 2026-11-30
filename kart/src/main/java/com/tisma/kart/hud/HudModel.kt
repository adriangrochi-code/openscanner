package com.tisma.kart.hud

import com.tisma.kart.accel.AccelRun
import com.tisma.kart.laps.LapState
import com.tisma.kart.record.FinishLineMark
import com.tisma.kart.record.GpsStatus
import com.tisma.kart.record.LiveState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Estado del chip de GPS del HUD. */
enum class GpsChip { OK, SEARCHING, ESTIMATED, OFF }

/** Textos ya formateados que pinta el HUD. */
data class HudModel(
    val speedText: String,
    val elapsedText: String,
    val gText: String,
    val gpsChip: GpsChip,
    val recDot: Boolean,
    /** «VUELTA 7», o «VUELTA —» antes de cruzar la línea. */
    val lapLabel: String = NO_LAP_LABEL,
    val currentLapText: String = DASH,
    val lastLapText: String = DASH,
    val bestLapText: String = DASH,
    val idealText: String = DASH,
    /** Delta contra la mejor vuelta: «−0.24» / «+0.06» / «—». */
    val deltaText: String = DASH,
    /** true si gana (verde), false si pierde (naranja), null sin delta. */
    val deltaGain: Boolean? = null,
    /** Largo de la barra del delta, −1 (gana 1 s o más) … +1 (pierde 1 s o más); 0 sin delta. */
    val deltaBar: Double = 0.0,
    /** S1–S3: texto del delta contra el mejor de cada sector y si gana (null: «—», sin color). */
    val sectorTexts: List<Pair<String, Boolean?>> = NO_SECTORS,
    /** «0-100 6.84 s» (o el umbral más alto alcanzado) mientras dura la corrida y 10 s después; null si no. */
    val accelChip: String? = null,
)

private const val DASH = "—"
private const val NO_LAP_LABEL = "VUELTA —"
private val NO_SECTORS = List(3) { DASH to null }

/** Lógica pura (sin android.*): de [LiveState] a lo que se muestra. */
fun hudModelOf(s: LiveState): HudModel {
    val laps = s.laps
    val lapOn = laps != null && laps.lapNumber > 0
    val delta = laps?.deltaMs?.takeIf { lapOn }
    return HudModel(
        speedText = s.speedKmh?.let { it.roundToInt().coerceAtLeast(0).toString() } ?: "—",
        elapsedText = elapsedText(s.elapsedMs),
        // La g sólo vale con el montaje listo: antes no se sabe dónde está "adelante".
        gText = if (s.stillReady) String.format(Locale.ROOT, "%.1f g", hypot(s.lateralG, s.longitudinalG)) else "— g",
        gpsChip = gpsChipOf(s.gpsStatus),
        recDot = s.recording,
        lapLabel = if (lapOn) "VUELTA ${laps!!.lapNumber}" else NO_LAP_LABEL,
        currentLapText = laps?.currentLapMs?.takeIf { lapOn }?.let(::lapTimeText) ?: DASH,
        lastLapText = laps?.lastLapMs?.let(::lapTimeText) ?: DASH,
        bestLapText = laps?.bestLapMs?.let(::lapTimeText) ?: DASH,
        idealText = laps?.idealLapMs?.let(::lapTimeText) ?: DASH,
        deltaText = delta?.let(::deltaText) ?: DASH,
        deltaGain = delta?.let(::gainOf),
        deltaBar = delta?.let { (it / 1000.0).coerceIn(-1.0, 1.0) } ?: 0.0,
        sectorTexts = laps?.let(::sectorTextsOf) ?: NO_SECTORS,
        accelChip = s.accel?.let(::accelChipText),
    )
}

/**
 * S1–S3 de la vuelta en curso; mientras S1 no se cerró, los de la última vuelta (si no, S3 nunca llegaría a verse:
 * se cierra justo al cruzar la línea).
 */
private fun sectorTextsOf(l: LapState): List<Pair<String, Boolean?>> {
    val shown = if (l.sectors.none { it.done } && l.lastLapSectors.isNotEmpty()) l.lastLapSectors else l.sectors
    if (shown.isEmpty()) return NO_SECTORS
    return (0 until 3).map { i ->
        val d = shown.getOrNull(i)?.takeIf { it.done }?.deltaMs
        if (d == null) DASH to null else deltaText(d) to gainOf(d)
    }
}

/** Gana con un delta negativo; con «0.00» (menos de 5 ms) no hay color. */
private fun gainOf(deltaMs: Long): Boolean? {
    val c = centis(deltaMs)
    return if (c == 0L) null else c < 0
}

private fun centis(ms: Long): Long = Math.round(ms / 10.0)

/** Delta en segundos con centésimas y signo: «−0.24» (signo menos tipográfico), «+0.06», «0.00». */
fun deltaText(ms: Long): String {
    val c = centis(ms)
    val sign = when { c < 0 -> "\u2212"; c > 0 -> "+"; else -> "" }
    val a = abs(c)
    return String.format(Locale.ROOT, "%s%d.%02d", sign, a / 100, a % 100)
}

/** Tiempo de vuelta «m:ss.mmm», p. ej. 48 312 ms → «0:48.312». */
fun lapTimeText(ms: Long): String {
    val t = ms.coerceAtLeast(0)
    return String.format(Locale.ROOT, "%d:%02d.%03d", t / 60_000, (t / 1000) % 60, t % 1000)
}

/** «0-100 6.84 s»; sin 100 km/h, el umbral más alto alcanzado; null sin ninguno. */
fun accelChipText(run: AccelRun): String? {
    val split = run.splits.firstOrNull { it.toKmh == 100 } ?: run.splits.maxByOrNull { it.toKmh } ?: return null
    return String.format(Locale.ROOT, "0-%d %.2f s", split.toKmh, split.timeMs / 1000.0)
}

fun gpsChipOf(g: GpsStatus): GpsChip = when (g) {
    GpsStatus.Off -> GpsChip.OFF
    GpsStatus.Searching -> GpsChip.SEARCHING
    GpsStatus.Lost -> GpsChip.ESTIMATED
    is GpsStatus.Ok -> GpsChip.OK
}

/** «m:ss.d» con las décimas truncadas, p. ej. 125 300 ms → «2:05.3». */
fun elapsedText(ms: Long): String {
    val t = ms.coerceAtLeast(0)
    val tenths = (t / 100) % 10
    val sec = (t / 1000) % 60
    val min = t / 60_000
    return String.format(Locale.ROOT, "%d:%02d.%d", min, sec, tenths)
}

/** Texto del chip de GPS del HUD. */
fun gpsChipText(g: GpsStatus): String = when (g) {
    is GpsStatus.Ok -> "GPS ${g.hz.roundToInt()} Hz"
    GpsStatus.Lost -> "SIN GPS · ESTIMADO"
    GpsStatus.Searching -> "BUSCANDO GPS"
    GpsStatus.Off -> "GPS APAGADO"
}

/** Renglón del GPS en la lista «Antes de salir». */
fun gpsChecklistText(g: GpsStatus): String = when (g) {
    is GpsStatus.Ok ->
        if (g.accM.isNaN()) "GPS con señal · ${g.hz.roundToInt()} Hz"
        else "GPS con señal · ${g.hz.roundToInt()} Hz · ±${g.accM.roundToInt()} m"
    GpsStatus.Lost -> "GPS sin señal ahora: posición estimada"
    GpsStatus.Searching -> "Buscando señal de GPS"
    GpsStatus.Off -> "Sin GPS: se graba igual, con posición estimada"
}

/** Permiso de ubicación concedido, tal como lo usa la grabación. */
enum class LocationAccess {
    /** Ubicación precisa: hay GPS. */
    PRECISE,
    /** Sólo aproximada (Android 12+ deja elegirla): GnssSource necesita la precisa, así que no hay GPS. */
    APPROXIMATE,
    NONE,
}

fun locationAccess(fine: Boolean, coarse: Boolean): LocationAccess = when {
    fine -> LocationAccess.PRECISE
    coarse -> LocationAccess.APPROXIMATE
    else -> LocationAccess.NONE
}

/** Aviso de «ESTOY EN LA LÍNEA DE META» en la grilla; null si no hay nada que decir. */
fun finishMarkText(m: FinishLineMark): String? = when (m) {
    FinishLineMark.Idle -> null
    FinishLineMark.Measuring -> "Midiendo… quedate quieto (hasta 15 s)"
    FinishLineMark.Saved -> "Meta guardada para esta pista"
    FinishLineMark.NoGps -> "Sin GPS: no se pudo marcar"
    FinishLineMark.Imprecise -> "GPS impreciso, esperá y volvé a marcar"
    FinishLineMark.SaveFailed -> "No se pudo guardar la meta"
}

/** Renglón de la lista «Antes de salir»: hay línea guardada cerca (≤ 2 km) o se fijará sola. */
fun finishLineChecklistText(saved: Boolean): String =
    if (saved) "Línea de meta: guardada" else "Línea de meta: automática"
