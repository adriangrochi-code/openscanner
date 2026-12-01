package com.tisma.nav.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.tisma.nav.R

/** Colores de las maquetas (copia del tema de :kart). */
object NavColors {
    val Background = Color(0xFF0B0D10)
    val Surface = Color(0xFF15191E)
    val Border = Color(0xFF252B33)
    val Text = Color(0xFFF2F4F5)
    val Secondary = Color(0xFF9AA4AE)
    val Gain = Color(0xFF34D27B)
    val Loss = Color(0xFFFF6B4A)
    val Info = Color(0xFF4DA3FF)
    val Estimated = Color(0xFFF5B83D)
    val Rec = Color(0xFFFF4D4D)
}

/** Barlow Condensed (OFL) para las cifras. */
val BarlowCondensed: FontFamily = FontFamily(
    Font(R.font.barlow_condensed_regular, FontWeight.Normal),
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

private val NavColorScheme = darkColorScheme(
    primary = NavColors.Info,
    onPrimary = NavColors.Background,
    secondary = NavColors.Gain,
    onSecondary = NavColors.Background,
    tertiary = NavColors.Estimated,
    background = NavColors.Background,
    onBackground = NavColors.Text,
    surface = NavColors.Surface,
    onSurface = NavColors.Text,
    surfaceVariant = NavColors.Surface,
    onSurfaceVariant = NavColors.Secondary,
    outline = NavColors.Border,
    error = NavColors.Rec,
    onError = NavColors.Text,
)

@Composable
fun NavTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NavColorScheme, content = content)
}
