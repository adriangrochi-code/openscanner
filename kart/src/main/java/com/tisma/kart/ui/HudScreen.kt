package com.tisma.kart.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tisma.kart.camera.VideoStatus
import com.tisma.kart.hud.GpsChip
import com.tisma.kart.hud.HudModel
import com.tisma.kart.hud.gpsChipText
import com.tisma.kart.record.LiveState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * HUD en vivo (horizontal, 844×390 en la maqueta `Main`). En 0.1 no hay vueltas, delta, sectores
 * ni aviso de curva (plan 3): el centro, que luego llevará el delta, muestra la velocidad y la g.
 * Sin imagen de la cámara mientras se maneja: sólo el punto REC y el tiempo de sesión.
 */
@Composable
fun HudScreen(model: HudModel, live: LiveState, video: VideoStatus, onStop: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(KartColors.Background)   // opaco: tapa la vista de la cámara que queda debajo
            // Barras y recorte de la cámara frontal (agujero): nada tapa REC ni el tiempo.
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TopBar(model, live)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.width(190.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KartCard(radius = 14.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), spacing = 2.dp) {
                    SectionLabel("TIEMPO DE SESIÓN", size = 12.sp)
                    Text(model.elapsedText, style = numberStyle(46.sp), maxLines = 1)
                }
                StatusCard(live, video, Modifier.weight(1f).fillMaxWidth())
            }
            CenterPanel(model, Modifier.weight(1f).fillMaxHeight())
            HoldToStopButton(onStop, Modifier.width(210.dp).fillMaxHeight())
        }
    }
}

@Composable
private fun TopBar(model: HudModel, live: LiveState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Dot(if (model.recDot) KartColors.Rec else KartColors.Secondary, 12.dp)
            Text(
                if (model.recDot) "REC" else "SIN GRABAR",
                style = numberStyle(22.sp, FontWeight.SemiBold, if (model.recDot) KartColors.Text else KartColors.Secondary),
                letterSpacing = 0.9.sp,
            )
            Text(model.elapsedText, style = numberStyle(22.sp, FontWeight.SemiBold, KartColors.Secondary))
        }
        when (model.gpsChip) {
            GpsChip.OK -> KartChip(gpsChipText(live.gpsStatus), KartColors.Gain)
            GpsChip.SEARCHING -> KartChip(gpsChipText(live.gpsStatus), KartColors.Info, textColor = KartColors.Secondary)
            GpsChip.ESTIMATED, GpsChip.OFF -> KartChip(
                if (model.gpsChip == GpsChip.OFF) "GPS APAGADO · ESTIMADO" else gpsChipText(live.gpsStatus),
                KartColors.Estimated, background = KartExtra.EstimatedBg, border = KartColors.Estimated,
                textColor = KartColors.Estimated,
            )
        }
    }
}

/** Centro: velocidad grande y g. Aquí irá el delta contra la mejor vuelta (plan 3). */
@Composable
private fun CenterPanel(model: HudModel, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .background(KartExtra.CenterPanel, shape)
            .border(1.dp, KartColors.Border, shape)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        SectionLabel("VELOCIDAD")
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(model.speedText, style = numberStyle(132.sp).copy(lineHeight = 120.sp), maxLines = 1)
            Text("km/h", Modifier.padding(bottom = 18.dp), color = KartColors.Secondary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(model.gText, style = numberStyle(32.sp, FontWeight.SemiBold, KartColors.Info))
    }
}

/** Estado de la grabación: nivelado, rumbo, video, sensores que faltan, disco. */
@Composable
private fun StatusCard(live: LiveState, video: VideoStatus, modifier: Modifier) {
    KartCard(modifier, radius = 14.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), spacing = 6.dp) {
        SectionLabel("ESTADO", size = 12.sp)
        StatusLine(if (live.stillReady) "Sensores listos" else "Quieto: midiendo", if (live.stillReady) KartColors.Gain else KartColors.Info)
        if (!live.stillReady) StillProgress(live, Modifier.fillMaxWidth())
        StatusLine(if (live.headingAligned) "Rumbo con GPS" else "Rumbo: falta GPS en marcha",
            if (live.headingAligned) KartColors.Gain else KartColors.Secondary)
        StatusLine(video.text, if (video.ok) KartColors.Gain else KartColors.Estimated)
        if (live.missingSensors.isNotEmpty()) StatusLine("Falta: " + live.missingSensors.joinToString(), KartColors.Estimated)
        if (live.diskFull) StatusLine("Almacenamiento lleno", KartColors.Loss)
    }
}

@Composable
private fun StatusLine(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Dot(color, 8.dp)
        Text(text, color = KartColors.Text, fontSize = 13.sp, maxLines = 2)
    }
}

/**
 * «PARAR» se dispara tras mantenerlo pulsado 1 s: un toque accidental no corta la sesión. El disparo
 * va por tiempo (delay); la animación sólo pinta el relleno, así funciona aunque las animaciones
 * del sistema estén desactivadas (con escala 0 la animación termina al instante).
 */
@Composable
private fun HoldToStopButton(onStop: () -> Unit, modifier: Modifier) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val stop by rememberUpdatedState(onStop)
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(KartExtra.LossBg)
            .border(1.dp, KartColors.Loss, shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    var fired = false
                    val job = scope.launch {
                        launch {
                            progress.snapTo(0f)
                            progress.animateTo(1f, tween(HOLD_MS, easing = LinearEasing))
                        }
                        delay(HOLD_MS.toLong())
                        fired = true
                        stop()
                    }
                    waitForUpOrCancellation()
                    if (!fired) {
                        job.cancel()
                        scope.launch { progress.animateTo(0f, tween(150)) }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Relleno que crece de abajo hacia arriba mientras se mantiene pulsado.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(progress.value)
                .background(KartColors.Loss.copy(alpha = 0.55f)),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("PARAR", style = numberStyle(40.sp, color = Color(0xFFFFB3A1)), letterSpacing = 2.4.sp)
            Text("Mantené pulsado 1 s", color = KartColors.Secondary, fontSize = 13.sp)
        }
    }
}

private const val HOLD_MS = 1000
