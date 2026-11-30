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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.tisma.kart.camera.VideoStatus
import com.tisma.kart.hud.GpsChip
import com.tisma.kart.hud.HudModel
import com.tisma.kart.hud.gpsChipText
import com.tisma.kart.record.LiveState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Radio del recuadro de la cámara en el HUD (la actividad recorta la vista con el mismo). */
val HUD_CAMERA_RADIUS = 16.dp

/**
 * HUD en vivo (horizontal, maqueta `Main` de 844×390): tres columnas de 170 dp | resto | 150 dp.
 * Izquierda: vuelta, delta con barra, sectores, última y mejor. Centro: la cámara en vivo con REC, GPS, la
 * aceleración tras una corrida y el estado del video. Derecha: velocidad, g y PARAR.
 *
 * La vista de la cámara no se dibuja aquí: la actividad pone la única [androidx.camera.view.PreviewView] DEBAJO
 * de esta pantalla, en el rectángulo que informa [onPreviewBounds] (así nunca se reenlaza ni se corta el video).
 * Por eso esta pantalla no pinta fondo y el recuadro del centro es transparente. Sin aviso de curva en 0.2.
 *
 * Los tamaños del HUD no siguen la escala de letra del sistema (Ajustes > Tamaño de fuente): las columnas tienen
 * ancho fijo y con letra grande los números se cortaban. Se leen de un vistazo a 80 km/h; la escala se respeta en la
 * grilla y en las sesiones.
 */
@Composable
fun HudScreen(
    model: HudModel,
    live: LiveState,
    video: VideoStatus,
    cameraGranted: Boolean,
    onStop: () -> Unit,
    onPreviewBounds: (Rect) -> Unit,
) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1f)) {
        HudRow(model, live, video, cameraGranted, onStop, onPreviewBounds)
    }
}

@Composable
private fun HudRow(
    model: HudModel, live: LiveState, video: VideoStatus, cameraGranted: Boolean,
    onStop: () -> Unit, onPreviewBounds: (Rect) -> Unit,
) {
    Row(
        Modifier
            .fillMaxSize()
            // Barras y recorte de la cámara frontal (agujero): nada tapa los datos.
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LeftColumn(model, Modifier.width(170.dp).fillMaxHeight())
        CameraCenter(model, live, video, cameraGranted, onPreviewBounds, Modifier.weight(1f).fillMaxHeight())
        RightColumn(model, onStop, Modifier.width(150.dp).fillMaxHeight())
    }
}

private fun gainColor(gain: Boolean?, neutral: Color = KartColors.Text): Color = when (gain) {
    true -> KartColors.Gain
    false -> KartColors.Loss
    null -> neutral
}

@Composable
private fun LeftColumn(model: HudModel, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        KartCard(Modifier.fillMaxWidth(), radius = 14.dp, padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), spacing = 0.dp) {
            SectionLabel(model.lapLabel, size = 11.sp)
            Text(model.currentLapText, style = numberStyle(34.sp), maxLines = 1)
        }
        KartCard(
            Modifier.fillMaxWidth(), radius = 14.dp, background = KartExtra.CenterPanel,
            padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), spacing = 4.dp,
        ) {
            SectionLabel("DELTA VS MEJOR", size = 11.sp)
            Text(model.deltaText, style = numberStyle(38.sp, color = gainColor(model.deltaGain, KartColors.Secondary)), maxLines = 1)
            DeltaBar(model.deltaBar, model.deltaGain)
        }
        KartCard(
            Modifier.fillMaxWidth().weight(1f), radius = 14.dp,
            padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), spacing = 1.dp,
        ) {
            model.sectorTexts.forEachIndexed { i, (text, gain) ->
                TimeRow("S${i + 1}", text, gainColor(gain, KartColors.Secondary), labelColor = KartColors.Text)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(KartColors.Border))
            TimeRow("ÚLTIMA", model.lastLapText, KartColors.Text)
            TimeRow("MEJOR", model.bestLapText, if (model.bestLapText == "—") KartColors.Text else KartColors.Gain)
        }
    }
}

@Composable
private fun TimeRow(label: String, value: String, valueColor: Color, labelColor: Color = KartColors.Secondary) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = numberStyle(19.sp, FontWeight.SemiBold, labelColor), maxLines = 1)
        Text(value, style = numberStyle(19.sp, FontWeight.SemiBold, valueColor), maxLines = 1)
    }
}

/** Barra centrada: verde hacia la izquierda si gana, naranja hacia la derecha si pierde; ±1 s = media barra. */
@Composable
private fun DeltaBar(fraction: Double, gain: Boolean?) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(KartColors.Border),
    ) {
        val half = maxWidth / 2
        val len = half * kotlin.math.abs(fraction).toFloat()
        if (fraction != 0.0) {
            Box(
                Modifier
                    .offset(x = if (fraction < 0) half - len else half)
                    .width(len).fillMaxHeight()
                    .background(gainColor(gain, KartColors.Secondary)),
            )
        }
        Box(Modifier.offset(x = half - 1.dp).width(2.dp).fillMaxHeight().background(KartColors.Text))
    }
}

/** Centro: recuadro transparente donde la actividad pone la vista de la cámara, con los chips encima. */
@Composable
private fun CameraCenter(
    model: HudModel, live: LiveState, video: VideoStatus, cameraGranted: Boolean,
    onPreviewBounds: (Rect) -> Unit, modifier: Modifier,
) {
    val shape = RoundedCornerShape(HUD_CAMERA_RADIUS)
    Box(
        modifier
            .onGloballyPositioned { onPreviewBounds(Rect(it.positionInRoot(), it.size.toSize())) }
            .clip(shape)
            .then(if (cameraGranted) Modifier else Modifier.background(KartExtra.Placeholder))
            .border(1.dp, KartColors.Border, shape),
    ) {
        if (!video.ok) {
            // Sin video: el aviso va sobre la imagen (o sobre el recuadro vacío si no hay cámara).
            Text(
                video.text, Modifier.align(Alignment.Center)
                    .background(KartExtra.ChipOverlay, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                style = numberStyle(22.sp, FontWeight.SemiBold, KartColors.Estimated),
            )
        }
        Column(
            Modifier.align(Alignment.TopStart).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KartChip(
                if (model.recDot) "REC ${model.elapsedText.substringBefore('.')}" else "SIN GRABAR",
                dot = if (model.recDot) KartColors.Rec else KartColors.Secondary,
                background = KartExtra.ChipOverlay, border = null, fontSize = 17.sp,
            )
            StatusChips(live)
        }
        GpsChipView(model, live, Modifier.align(Alignment.TopEnd).padding(10.dp))
        model.accelChip?.let {
            Text(
                it, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
                    .background(KartExtra.ChipOverlay, RoundedCornerShape(10.dp))
                    .border(1.dp, KartColors.Info, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                style = numberStyle(22.sp, FontWeight.SemiBold), maxLines = 1,
            )
        }
    }
}

/** Avisos que antes iban en la tarjeta de estado: nivelando, sensores que faltan, disco lleno. */
@Composable
private fun StatusChips(live: LiveState) {
    if (live.recording && !live.stillReady) {
        KartChip("NIVELANDO · NO MUEVAS", KartColors.Info, background = KartExtra.ChipOverlay, border = null,
            textColor = KartColors.Text, fontSize = 15.sp)
    }
    if (live.missingSensors.isNotEmpty()) {
        KartChip("FALTA: " + live.missingSensors.joinToString().uppercase(), KartColors.Estimated,
            background = KartExtra.ChipOverlay, border = null, textColor = KartColors.Estimated, fontSize = 15.sp)
    }
    if (live.diskFull) {
        KartChip("ALMACENAMIENTO LLENO", KartColors.Loss, background = KartExtra.ChipOverlay, border = null,
            textColor = KartColors.Loss, fontSize = 15.sp)
    }
}

@Composable
private fun GpsChipView(model: HudModel, live: LiveState, modifier: Modifier) {
    when (model.gpsChip) {
        GpsChip.OK -> KartChip(gpsChipText(live.gpsStatus), KartColors.Gain, modifier,
            background = KartExtra.ChipOverlay, border = null, fontSize = 16.sp)
        GpsChip.SEARCHING -> KartChip(gpsChipText(live.gpsStatus), KartColors.Info, modifier,
            background = KartExtra.ChipOverlay, border = null, textColor = KartColors.Secondary, fontSize = 16.sp)
        GpsChip.ESTIMATED, GpsChip.OFF -> KartChip(
            if (model.gpsChip == GpsChip.OFF) "GPS APAGADO · ESTIMADO" else gpsChipText(live.gpsStatus),
            KartColors.Estimated, modifier, background = KartExtra.EstimatedBg.copy(alpha = 0.9f),
            border = KartColors.Estimated, textColor = KartColors.Estimated, fontSize = 16.sp,
        )
    }
}

@Composable
private fun RightColumn(model: HudModel, onStop: () -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        KartCard(
            Modifier.fillMaxWidth().weight(1f), radius = 14.dp, padding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            spacing = 0.dp,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // 80 sp si cabe; con 3 cifras en una columna angosta, lo que entre (cifra de Barlow Condensed ≈ 0,5 em).
                val fit = (maxWidth.value / (model.speedText.length.coerceAtLeast(1) * 0.56f)).coerceAtMost(80f)
                val byHeight = (maxHeight.value - 20f).coerceAtLeast(24f)
                val size = minOf(fit, byHeight).sp
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(model.speedText, style = numberStyle(size), maxLines = 1, overflow = TextOverflow.Clip)
                    Text("km/h", color = KartColors.Secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        KartCard(Modifier.fillMaxWidth(), radius = 14.dp, padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), spacing = 0.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("G", size = 11.sp)
                Text(model.gText, style = numberStyle(28.sp, color = KartColors.Info), maxLines = 1)
            }
        }
        HoldToStopButton(onStop, Modifier.fillMaxWidth().height(72.dp))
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
    val shape = RoundedCornerShape(14.dp)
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
        // Relleno que crece de izquierda a derecha mientras se mantiene pulsado.
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(progress.value)
                .background(KartColors.Loss.copy(alpha = 0.55f)),
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("PARAR", style = numberStyle(26.sp, color = Color(0xFFFFB3A1)), letterSpacing = 1.6.sp)
            Text("Mantené 1 s", color = KartColors.Secondary, fontSize = 12.sp)
        }
    }
}

private const val HOLD_MS = 1000
