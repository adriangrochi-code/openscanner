package com.tisma.kart.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colores de las maquetas que no están en [KartColors]. */
object KartExtra {
    val CenterPanel = Color(0xFF101418)
    val OutlineStrong = Color(0xFF3A424C)
    val EstimatedBg = Color(0xFF3A2A0A)
    val LossBg = Color(0xFF3A1A12)
    val ChipOverlay = Color(0xCC0B0D10)
    val Placeholder = Color(0xFF1C2127)
    val PlaceholderText = Color(0xFF5C6670)
}

/** Cifra en Barlow Condensed. */
fun numberStyle(size: TextUnit, weight: FontWeight = FontWeight.Bold, color: Color = KartColors.Text) =
    TextStyle(fontFamily = BarlowCondensed, fontWeight = weight, fontSize = size, color = color, lineHeight = size)

/** Rótulo pequeño en mayúsculas (p. ej. «ANTES DE SALIR»). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, size: TextUnit = 13.sp) {
    Text(
        text, modifier = modifier, color = KartColors.Secondary, fontSize = size,
        fontWeight = FontWeight.SemiBold, letterSpacing = size * 0.1f,
    )
}

/** Tarjeta de las maquetas: fondo #15191E, borde #252B33, esquinas de 14–18 dp. */
@Composable
fun KartCard(
    modifier: Modifier = Modifier,
    radius: Dp = 18.dp,
    background: Color = KartColors.Surface,
    border: Color = KartColors.Border,
    padding: PaddingValues = PaddingValues(18.dp),
    spacing: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier
            .background(background, shape)
            .border(1.dp, border, shape)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/** Punto de color (REC, GPS). */
@Composable
fun Dot(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).background(color, CircleShape))
}

/** Chip redondeado con punto y texto en Barlow (barra superior del HUD, chips sobre la cámara). */
@Composable
fun KartChip(
    text: String,
    dot: Color?,
    modifier: Modifier = Modifier,
    background: Color = KartColors.Surface,
    border: Color? = KartColors.Border,
    textColor: Color = KartColors.Text,
    fontSize: TextUnit = 18.sp,
) {
    val shape = RoundedCornerShape(999.dp)
    var m = modifier.background(background, shape)
    if (border != null) m = m.border(1.dp, border, shape)
    Row(
        m.padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (dot != null) Dot(dot)
        Text(text, style = numberStyle(fontSize, FontWeight.SemiBold, textColor), letterSpacing = fontSize * 0.04f)
    }
}

/** Estado de un renglón de la lista «Antes de salir». */
enum class CheckState { DONE, PENDING, WARNING }

/** Círculo de 28 dp: tilde verde (hecho), aro azul (pendiente) o «!» ámbar (aviso). */
@Composable
fun CheckMark(state: CheckState) {
    when (state) {
        CheckState.DONE -> Box(
            Modifier.size(28.dp).background(KartColors.Gain, CircleShape), contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(16.dp)) {
                val s = size.width / 24f
                val p = Path().apply { moveTo(20 * s, 6 * s); lineTo(9 * s, 17 * s); lineTo(4 * s, 12 * s) }
                drawPath(p, KartColors.Background, style = Stroke(3 * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        CheckState.PENDING -> Box(Modifier.size(28.dp).border(3.dp, KartColors.Info, CircleShape))
        CheckState.WARNING -> Box(
            Modifier.size(28.dp).background(KartColors.Estimated, CircleShape), contentAlignment = Alignment.Center,
        ) {
            Text("!", style = numberStyle(20.sp, FontWeight.Bold, KartColors.Background))
        }
    }
}

/** Líneas de tercios sobre la vista de la cámara. */
@Composable
fun ThirdsGrid(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Color(0x2EF2F4F5)
        for (k in 1..2) {
            val x = size.width * k / 3f
            val y = size.height * k / 3f
            drawLine(c, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            drawLine(c, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
    }
}
