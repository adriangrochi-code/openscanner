package com.tisma.kart.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tisma.kart.hud.lapTimeText
import com.tisma.kart.session.LapRow
import com.tisma.kart.session.SessionDetail
import com.tisma.kart.session.SessionSummary
import com.tisma.kart.session.accelRowText
import com.tisma.kart.session.readSessionDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fondo de la fila de la mejor vuelta (maqueta `Sesion`). */
private val BestRowBg = Color(0xFF12301F)

/**
 * Detalle de una sesión (vertical, maqueta `Sesion` en simple): mejor vuelta e ideal, la lista de vueltas con sus
 * tres sectores (la mejor resaltada, el mejor de cada sector en verde) y la tabla de aceleración.
 */
@Composable
fun SessionDetailScreen(s: SessionSummary, onBack: () -> Unit) {
    var detail by remember(s.dir) { mutableStateOf<SessionDetail?>(null) }
    var error by remember(s.dir) { mutableStateOf<String?>(null) }
    LaunchedEffect(s.dir) {
        // Una sesión dañada (archivo cortado, disco lleno) no tira la app: se avisa y se puede volver.
        withContext(Dispatchers.IO) { runCatching { readSessionDetail(s.dir) } }
            .onSuccess { detail = it }
            .onFailure {
                if (it is CancellationException) throw it   // salir de la pantalla no es un error
                error = "No se pudo leer la sesión: ${it.message ?: it.javaClass.simpleName}"
            }
    }
    val d = detail
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(KartColors.Background)   // opaco: tapa la vista de la cámara que queda debajo
            .systemBarsPadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionLabel(if (d == null) "SESIÓN" else "SESIÓN · ${lapsLabel(d.laps.size)}")
                    Text(dateText(s.dateMillis), style = numberStyle(30.sp))
                }
                OutlineButton("Volver", onClick = onBack)
            }
        }
        when {
            error != null -> item { Text(error!!, color = KartColors.Estimated, fontSize = 14.sp) }
            d == null -> item { Text("Leyendo…", color = KartColors.Secondary, fontSize = 14.sp) }
            else -> {
                item { SummaryCards(d) }
                item { LapsTable(d) }
                if (d.accelBest.isNotEmpty()) item { AccelTable(d) }
            }
        }
    }
}

private fun lapsLabel(n: Int) = if (n == 1) "1 VUELTA" else "$n VUELTAS"

@Composable
private fun SummaryCards(d: SessionDetail) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatCard("MEJOR VUELTA", d.bestLapMs?.let(::lapTimeText) ?: "—", d.bestLapNumber?.let { "vuelta $it" } ?: " ",
            KartColors.Gain, Modifier.weight(1f))
        StatCard("IDEAL", d.idealLapMs?.let(::lapTimeText) ?: "—", "mejores sectores", KartColors.Text, Modifier.weight(1f))
    }
}

@Composable
private fun StatCard(label: String, value: String, hint: String, color: Color, modifier: Modifier) {
    KartCard(modifier, radius = 16.dp, padding = PaddingValues(14.dp), spacing = 2.dp) {
        SectionLabel(label, size = 12.sp)
        Text(value, style = numberStyle(34.sp, color = color), maxLines = 1)
        Text(hint, color = KartColors.Secondary, fontSize = 13.sp)
    }
}

@Composable
private fun LapsTable(d: SessionDetail) {
    KartCard(Modifier.fillMaxWidth(), radius = 18.dp, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), spacing = 4.dp) {
        if (d.laps.isEmpty()) {
            Text("Sin vueltas: no se cruzó la línea de meta dos veces.", color = KartColors.Secondary, fontSize = 14.sp)
            return@KartCard
        }
        LapLine("#", "TIEMPO", listOf("S1", "S2", "S3"), header = true)
        Box(Modifier.fillMaxWidth().height(1.dp).background(KartColors.Border))
        for (lap in d.laps) LapRowView(lap, d)
    }
}

@Composable
private fun LapRowView(lap: LapRow, d: SessionDetail) {
    val best = lap.lap == d.bestLapNumber
    val sectors = listOf(lap.s1Ms, lap.s2Ms, lap.s3Ms)
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (best) BestRowBg else Color.Transparent, RoundedCornerShape(8.dp))
            .padding(vertical = 3.dp),
    ) {
        LapLine(
            lap.lap.toString(), lapTimeText(lap.timeMs),
            sectors.map { it?.let(::sectorText) ?: "—" },
            timeColor = if (best) KartColors.Gain else KartColors.Text,
            sectorColors = sectors.mapIndexed { i, v -> if (v != null && v == d.bestSectorsMs[i]) KartColors.Gain else KartColors.Secondary },
        )
    }
}

/** Sector en segundos con milésimas: «16.204». */
private fun sectorText(ms: Long) = String.format(java.util.Locale.ROOT, "%d.%03d", ms / 1000, ms % 1000)

@Composable
private fun LapLine(
    n: String, time: String, sectors: List<String>, header: Boolean = false,
    timeColor: Color = KartColors.Text, sectorColors: List<Color> = List(3) { KartColors.Secondary },
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LapCell(n, KartColors.Secondary, header, Modifier.width(30.dp), TextAlign.Start)
        LapCell(time, timeColor, header, Modifier.weight(1.4f), TextAlign.Start)
        sectors.forEachIndexed { i, t -> LapCell(t, sectorColors[i], header, Modifier.weight(1f)) }
    }
}

@Composable
private fun LapCell(text: String, color: Color, header: Boolean, modifier: Modifier, align: TextAlign = TextAlign.End) {
    if (header) Text(text, modifier, color = KartColors.Secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = align)
    else Text(text, modifier, style = numberStyle(20.sp, FontWeight.SemiBold, color), textAlign = align, maxLines = 1)
}

@Composable
private fun AccelTable(d: SessionDetail) {
    KartCard(Modifier.fillMaxWidth(), radius = 18.dp, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), spacing = 4.dp) {
        SectionLabel("ACELERACIÓN · MEJOR DE LA SESIÓN", size = 12.sp)
        for (b in d.accelBest) {
            val (label, time) = accelRowText(b)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, style = numberStyle(20.sp, FontWeight.SemiBold, if (b.first == 100) KartColors.Text else KartColors.Secondary))
                Text(time, style = numberStyle(20.sp, FontWeight.SemiBold, if (b.first == 100) KartColors.Info else KartColors.Text))
            }
        }
    }
}
