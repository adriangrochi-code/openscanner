package com.tisma.kart.session

import com.tisma.kart.hud.lapTimeText
import java.util.Locale

/** Lo que muestra el detalle de una sesión: vueltas con sectores y la mejor aceleración por umbral. Sin android.*. */
data class SessionDetail(
    val laps: List<LapRow>,
    val bestLapNumber: Int?,
    val bestLapMs: Long?,
    val idealLapMs: Long?,
    /** Mejor tiempo de S1, S2 y S3 entre todas las vueltas; null si ninguna tiene ese sector. */
    val bestSectorsMs: List<Long?>,
    /** (km/h, mejor tiempo en ms) por umbral, de menor a mayor. */
    val accelBest: List<Pair<Int, Long>>,
)

fun sessionDetailOf(laps: List<LapRow>, accel: List<AccelRow>): SessionDetail {
    val best = laps.minByOrNull { it.timeMs }
    return SessionDetail(
        laps = laps,
        bestLapNumber = best?.lap,
        bestLapMs = best?.timeMs,
        idealLapMs = idealLapMs(laps),
        bestSectorsMs = bestSectorsMs(laps),
        accelBest = accel.groupBy { it.toKmh }.map { (k, rows) -> k to rows.minOf { it.timeMs } }.sortedBy { it.first },
    )
}

private fun bestSectorsMs(laps: List<LapRow>): List<Long?> = listOf(
    laps.mapNotNull { it.s1Ms }.minOrNull(),
    laps.mapNotNull { it.s2Ms }.minOrNull(),
    laps.mapNotNull { it.s3Ms }.minOrNull(),
)

/**
 * Vuelta ideal: suma de los mejores S1, S2 y S3 de la sesión, nunca mayor que la mejor vuelta (como en vivo).
 * null si falta algún sector en todas las vueltas.
 */
fun idealLapMs(laps: List<LapRow>): Long? {
    val s = bestSectorsMs(laps)
    if (s.any { it == null }) return null
    val sum = s.sumOf { it!! }
    return laps.minOfOrNull { it.timeMs }?.let { minOf(it, sum) } ?: sum
}

/** Lee la sesión [dir] (fuera del hilo principal). */
fun readSessionDetail(dir: java.io.File): SessionDetail {
    val r = SessionReader(dir)
    return sessionDetailOf(r.laps().toList(), r.accel().toList())
}

/** Renglón de vueltas en la lista de sesiones: «12 vueltas · mejor 0:48.312 · ideal 0:47.906»; null sin vueltas. */
fun lapsSummaryText(lapCount: Int, bestLapMs: Long?, idealLapMs: Long?): String? {
    if (lapCount <= 0) return null
    return listOfNotNull(
        if (lapCount == 1) "1 vuelta" else "$lapCount vueltas",
        bestLapMs?.let { "mejor ${lapTimeText(it)}" },
        idealLapMs?.let { "ideal ${lapTimeText(it)}" },
    ).joinToString(" · ")
}

/** Fila de la tabla de aceleración: («0-100», «6.84 s»). */
fun accelRowText(best: Pair<Int, Long>): Pair<String, String> =
    "0-${best.first}" to String.format(Locale.ROOT, "%.2f s", best.second / 1000.0)
