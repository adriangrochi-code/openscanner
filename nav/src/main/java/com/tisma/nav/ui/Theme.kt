package com.tisma.nav.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.tisma.nav.R

/** Paleta del escáner (copia de Tisma en :app): grises oscuros con acento violeta. */
object NavColors {
    val Bar = Color(0xFF1E1E22)
    val Bg = Color(0xFF26262B)
    val Panel = Color(0xFF2C2C31)
    val Field = Color(0xFF3A3A40)
    val Divider = Color(0xFF3F3F46)
    val Purple = Color(0xFF8B2FE0)
    val PurpleDim = Color(0xFF4E2577)
    val PurpleText = Color(0xFFB36BFF)
    val Ok = Color(0xFF5BD47A)
    val Warn = Color(0xFFF2B84B)
    val Text = Color(0xFFE8E8EC)
    val TextDim = Color(0xFF9C9CA6)
    val TextOff = Color(0xFF66666F)

    // Alias para el código que ya existía.
    val Surface = Panel
    val Background = Bg
}

/** Barlow Condensed (OFL) para las cifras. */
val BarlowCondensed: FontFamily = FontFamily(
    Font(R.font.barlow_condensed_regular, FontWeight.Normal),
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

private val NavColorScheme = darkColorScheme(
    primary = NavColors.Purple,
    onPrimary = Color.White,
    secondary = NavColors.PurpleText,
    onSecondary = NavColors.Bg,
    tertiary = NavColors.Warn,
    background = NavColors.Bg,
    onBackground = NavColors.Text,
    surface = NavColors.Panel,
    onSurface = NavColors.Text,
    surfaceVariant = NavColors.Field,
    onSurfaceVariant = NavColors.TextDim,
    outline = NavColors.Divider,
    secondaryContainer = NavColors.PurpleDim,
    onSecondaryContainer = Color.White,
)

@Composable
fun NavTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NavColorScheme, content = content)
}
