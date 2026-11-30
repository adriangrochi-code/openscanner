package com.tisma.kart.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.tisma.kart.R

/** Colores de las maquetas. */
object KartColors {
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

private val KartColorScheme = darkColorScheme(
    primary = KartColors.Info,
    onPrimary = KartColors.Background,
    secondary = KartColors.Gain,
    onSecondary = KartColors.Background,
    tertiary = KartColors.Estimated,
    background = KartColors.Background,
    onBackground = KartColors.Text,
    surface = KartColors.Surface,
    onSurface = KartColors.Text,
    surfaceVariant = KartColors.Surface,
    onSurfaceVariant = KartColors.Secondary,
    outline = KartColors.Border,
    error = KartColors.Rec,
    onError = KartColors.Text,
)

@Composable
fun KartTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = KartColorScheme, content = content)
}
