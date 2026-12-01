package com.tisma.nav.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tisma.nav.map.MapSettings
import com.tisma.nav.perf.FpsResult
import com.tisma.nav.perf.Quality

/** Ajustes elegidos por la persona: calidad del mapa y medidor de fluidez. */
data class UserPrefs(val quality: Quality = Quality.ALTA, val showFps: Boolean = true) {
    /** Ajustes para map.js: los de la calidad más el medidor. */
    val mapSettings: MapSettings get() = quality.settings.copy(showFps = showFps)
}

/** Guarda y lee [UserPrefs] en SharedPreferences, para que sobrevivan al WebView y a la app. */
object PrefsStore {
    private const val FILE = "nav_prefs"
    private const val KEY_QUALITY = "quality"
    private const val KEY_FPS = "showFps"

    fun load(context: Context): UserPrefs {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val q = Quality.entries.firstOrNull { it.name == p.getString(KEY_QUALITY, null) } ?: Quality.ALTA
        return UserPrefs(q, p.getBoolean(KEY_FPS, true))
    }

    fun save(context: Context, prefs: UserPrefs) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_QUALITY, prefs.quality.name)
            .putBoolean(KEY_FPS, prefs.showFps)
            .apply()
    }
}

/**
 * Último resultado del medidor de fluidez de cada calidad, para leerlo después de manejar. Se guarda
 * aparte de [PrefsStore]; medir otra vez una calidad pisa su resultado anterior.
 */
object FpsResultStore {
    private const val FILE = "nav_fps"

    fun load(context: Context): Map<Quality, FpsResult> {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return Quality.entries.mapNotNull { q -> FpsResult.decode(p.getString(q.name, null))?.let { q to it } }.toMap()
    }

    fun save(context: Context, quality: Quality, result: FpsResult) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(quality.name, result.encode())
            .apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualitySheet(
    prefs: UserPrefs,
    results: Map<Quality, FpsResult>,
    onChange: (UserPrefs) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = NavColors.Surface) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Calidad del mapa", color = NavColors.Text, fontFamily = BarlowCondensed, fontSize = 22.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Quality.entries.forEach { q ->
                    FilterChip(
                        selected = prefs.quality == q,
                        onClick = { onChange(prefs.copy(quality = q)) },
                        label = { Text(q.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Medidor de fluidez", color = NavColors.Text, fontSize = 16.sp)
                Switch(checked = prefs.showFps, onCheckedChange = { onChange(prefs.copy(showFps = it)) })
            }
            Text(
                "Baja o Media si el mapa va a saltos. El cambio se aplica al instante.",
                color = NavColors.Secondary,
                fontSize = 13.sp,
            )
            // Resultados guardados: se miden con el mapa en movimiento (siguiendo al auto o
            // moviéndolo con el dedo), por separado para cada calidad.
            Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Fluidez medida (en movimiento)", color = NavColors.Text, fontFamily = BarlowCondensed, fontSize = 18.sp)
                Quality.entries.forEach { q ->
                    Text(FpsResult.format(q, results[q]), color = NavColors.Secondary, fontSize = 14.sp)
                }
            }
        }
    }
}
