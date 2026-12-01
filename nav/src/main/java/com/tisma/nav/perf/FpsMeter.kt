package com.tisma.nav.perf

import java.util.Locale
import kotlin.math.roundToInt

/** Resultado de medir una calidad: percentiles, veredicto y cantidad de muestras (segundos en movimiento). */
data class FpsResult(val p50: Double, val p10: Double, val verdict: String, val samples: Int) {
    /** «ALTA: Fluido · p10 34 · p50 52 (n=120)», para la hoja «Calidad». */
    fun format(quality: Quality): String =
        "${quality.name}: $verdict · p10 ${p10.roundToInt()} · p50 ${p50.roundToInt()} (n=$samples)"

    /** "p50;p10;veredicto;n", para SharedPreferences. */
    fun encode(): String = String.format(Locale.ROOT, "%.2f;%.2f;%s;%d", p50, p10, verdict, samples)

    companion object {
        fun format(quality: Quality, result: FpsResult?): String =
            result?.format(quality) ?: "${quality.name}: sin medir"

        /** Lo de [encode]; null si falta o está roto. */
        fun decode(text: String?): FpsResult? {
            val parts = text?.split(';') ?: return null
            if (parts.size != 4) return null
            val p50 = parts[0].toDoubleOrNull() ?: return null
            val p10 = parts[1].toDoubleOrNull() ?: return null
            val n = parts[3].toIntOrNull() ?: return null
            if (parts[2].isEmpty()) return null
            return FpsResult(p50, p10, parts[2], n)
        }
    }
}

/**
 * Medidor de fluidez de una calidad. map.js manda una muestra por segundo, sólo con el mapa cargado
 * y en movimiento. El chip usa los últimos [windowS] s; el resultado guardado, toda la medición
 * (hasta [sessionMax] s). Si cambia la calidad o se apaga/prende el medidor, empieza de cero:
 * nunca mezcla calidades. Puro, sin Android.
 */
class FpsMeter(
    private val minSamples: Int = 15,
    windowS: Int = 30,
    sessionMax: Int = 3600,
    private val saveEvery: Int = 5,
) {
    private val live = FpsStats(windowS)
    private val session = FpsStats(sessionMax)
    private var prefs: Pair<Quality, Boolean>? = null
    private var added = 0 // muestras sumadas en esta medición (sigue contando pasado sessionMax)

    /** Calidad que se está midiendo (la de [onPrefs]). */
    val quality: Quality get() = prefs?.first ?: Quality.ALTA

    /** Muestras de esta medición. */
    val count: Int get() = session.count

    /** Ajustes actuales; si cambiaron, borra lo medido y devuelve true. */
    fun onPrefs(quality: Quality, showFps: Boolean): Boolean {
        val next = quality to showFps
        if (next == prefs) return false
        val changed = prefs != null
        prefs = next
        live.clear()
        session.clear()
        added = 0
        return changed
    }

    /** Suma una muestra; devuelve el resultado cuando toca guardarlo (desde [minSamples], cada [saveEvery]). */
    fun add(fps: Double): FpsResult? {
        if (!fps.isFinite() || fps < 0) return null
        live.add(fps)
        session.add(fps)
        added++
        return if (added >= minSamples && (added - minSamples) % saveEvery == 0) result() else null
    }

    /** Texto del chip: fps del último segundo y veredicto, o «midiendo…» hasta tener [minSamples]. */
    fun chip(lastFps: Double): String {
        val tail = if (session.count >= minSamples) live.verdict else "midiendo…"
        return "${lastFps.roundToInt()} fps · $tail"
    }

    /** Resultado de toda la medición; null con menos de [minSamples] muestras. */
    fun result(): FpsResult? =
        if (session.count < minSamples) null
        else FpsResult(session.p50, session.p10, session.verdict, session.count)
}
