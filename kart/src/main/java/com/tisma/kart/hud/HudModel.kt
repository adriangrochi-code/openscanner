package com.tisma.kart.hud

import com.tisma.kart.record.GpsStatus
import com.tisma.kart.record.LiveState
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Estado del chip de GPS del HUD. */
enum class GpsChip { OK, SEARCHING, ESTIMATED, OFF }

/** Textos ya formateados que pinta el HUD. Sin vueltas, delta ni sectores hasta el plan 3. */
data class HudModel(
    val speedText: String,
    val elapsedText: String,
    val gText: String,
    val gpsChip: GpsChip,
    val recDot: Boolean,
)

/** Lógica pura (sin android.*): de [LiveState] a lo que se muestra. */
fun hudModelOf(s: LiveState): HudModel = HudModel(
    speedText = s.speedKmh?.let { it.roundToInt().coerceAtLeast(0).toString() } ?: "—",
    elapsedText = elapsedText(s.elapsedMs),
    // La g sólo vale con el montaje listo: antes no se sabe dónde está "adelante".
    gText = if (s.stillReady) String.format(Locale.ROOT, "%.1f g", hypot(s.lateralG, s.longitudinalG)) else "— g",
    gpsChip = gpsChipOf(s.gpsStatus),
    recDot = s.recording,
)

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
