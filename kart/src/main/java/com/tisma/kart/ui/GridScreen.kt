package com.tisma.kart.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tisma.kart.hud.LocationAccess
import com.tisma.kart.hud.elapsedText
import com.tisma.kart.hud.finishLineChecklistText
import com.tisma.kart.hud.finishMarkText
import com.tisma.kart.record.FinishLineMark
import com.tisma.kart.hud.gpsChecklistText
import com.tisma.kart.record.GpsStatus
import com.tisma.kart.record.LiveState

/** Lo que la grilla sabe de la cámara. */
data class CameraUi(
    /** Permiso de cámara concedido. */
    val granted: Boolean,
    /** Calidad elegida (p. ej. «1080p 60»); vacía mientras se enlaza o si falló. */
    val quality: String,
)

/**
 * Pantalla de la grilla (vertical). La vista de la cámara no se dibuja aquí: la actividad pone la
 * única [androidx.camera.view.PreviewView] DEBAJO de esta pantalla, en el rectángulo que informa
 * [onPreviewBounds]; por eso esta pantalla no pinta fondo y el recuadro de la cámara es transparente.
 */
@Composable
fun GridScreen(
    live: LiveState,
    camera: CameraUi,
    location: LocationAccess,
    mounted: Boolean,
    onMountedChange: (Boolean) -> Unit,
    onStart: () -> Unit,
    /** false mientras se arma un zip para compartir. */
    startEnabled: Boolean,
    onSessions: () -> Unit,
    onPreviewBounds: (Rect) -> Unit,
    /** Hay una línea de meta guardada a ≤ 2 km de la última ubicación conocida. */
    finishLineSaved: Boolean,
    onMarkFinishLine: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionLabel("SESIÓN")
            Text("Sesión nueva", style = numberStyle(34.sp))
            Text("Se guarda en Sesiones al parar", color = KartColors.Secondary, fontSize = 14.sp)
        }

        CameraBox(live, camera, onPreviewBounds)

        if (live.diskFull && !live.recording) {
            KartCard(background = KartExtra.EstimatedBg, border = KartColors.Estimated, padding = PaddingValues(14.dp)) {
                Text(
                    "La última sesión se paró: el almacenamiento está lleno. Lo grabado hasta ahí quedó guardado.",
                    color = KartColors.Estimated, fontSize = 14.sp,
                )
            }
        }

        KartCard {
            SectionLabel("ANTES DE SALIR")
            CheckRow(
                if (mounted) CheckState.DONE else CheckState.PENDING,
                "Teléfono montado y fijo",
                hint = if (mounted) null else "Tocá para confirmar",
                modifier = Modifier.clickable { onMountedChange(!mounted) },
            )
            GpsRow(live, location)
            CameraRow(camera)
            StillRow(live)
            CheckRow(
                if (finishLineSaved) CheckState.DONE else CheckState.PENDING,
                finishLineChecklistText(finishLineSaved),
                hint = if (finishLineSaved) null else "Se fija sola al cerrar la primera vuelta; mejor marcala",
            )
        }

        FinishLineButton(live.finishLineMark, onMark = onMarkFinishLine)

        Spacer(Modifier.height(8.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (startEnabled) KartColors.Gain else KartColors.Border)
                    .clickable(enabled = startEnabled, onClick = onStart),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (startEnabled) "EMPEZAR A GRABAR" else "PREPARANDO ZIP…",
                    style = numberStyle(28.sp, color = if (startEnabled) KartColors.Background else KartColors.Secondary),
                    letterSpacing = 1.7.sp,
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, KartExtra.OutlineStrong, RoundedCornerShape(16.dp))
                    .clickable(onClick = onSessions),
                contentAlignment = Alignment.Center,
            ) {
                Text("Sesiones", color = KartColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** «ESTOY EN LA LÍNEA DE META»: hasta 15 s de GPS preciso con el kart quieto sobre la línea; debajo, el resultado. */
@Composable
private fun FinishLineButton(mark: FinishLineMark, onMark: () -> Unit) {
    val measuring = mark == FinishLineMark.Measuring
    val active = !measuring
    val shape = RoundedCornerShape(16.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(shape)
                .border(1.dp, if (active) KartColors.Info else KartColors.Border, shape)
                .clickable(enabled = active, onClick = onMark),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "ESTOY EN LA LÍNEA DE META",
                style = numberStyle(22.sp, FontWeight.SemiBold, if (active) KartColors.Info else KartColors.Secondary),
                letterSpacing = 1.sp,
            )
        }
        finishMarkText(mark)?.let { text ->
            val color = when (mark) {
                FinishLineMark.Saved -> KartColors.Gain
                FinishLineMark.Measuring -> KartColors.Info
                else -> KartColors.Estimated
            }
            Text(text, color = color, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

/** Recuadro de 170 dp: transparente donde va la cámara, con tercios y chips encima. */
@Composable
private fun CameraBox(live: LiveState, camera: CameraUi, onPreviewBounds: (Rect) -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(170.dp)
            // Posición y tamaño enteros (no recortados por el desplazamiento): la vista de abajo se mueve con el recuadro.
            .onGloballyPositioned { onPreviewBounds(Rect(it.positionInRoot(), it.size.toSize())) }
            .clip(shape)
            .then(if (camera.granted) Modifier else Modifier.background(KartExtra.Placeholder))
            .border(1.dp, KartColors.Border, shape),
    ) {
        if (!camera.granted) {
            Text(
                "SIN PERMISO DE CÁMARA", Modifier.align(Alignment.Center), color = KartExtra.PlaceholderText,
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.3.sp,
            )
        }
        ThirdsGrid(Modifier.fillMaxSize())
        val rec = live.recording
        val parts = listOfNotNull(if (rec) "REC ${elapsedText(live.elapsedMs).substringBefore('.')}" else "LISTO",
            camera.quality.ifEmpty { null })
        KartChip(
            parts.joinToString(" · "), dot = if (rec) KartColors.Rec else KartColors.Secondary,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
            background = KartExtra.ChipOverlay, border = null, fontSize = 17.sp,
        )
        Text(
            "Cámara trasera",
            Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .background(KartExtra.ChipOverlay, RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            color = KartColors.Secondary, fontSize = 12.sp,
        )
    }
}

@Composable
private fun CheckRow(
    state: CheckState, text: String, hint: String? = null, modifier: Modifier = Modifier, textColor: Color = KartColors.Text,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CheckMark(state)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text, color = textColor, fontSize = 16.sp)
            if (hint != null) Text(hint, color = KartColors.Secondary, fontSize = 13.sp)
        }
    }
}

@Composable
private fun GpsRow(live: LiveState, location: LocationAccess) {
    when {
        // Grabando, el estado es el del servicio; antes de grabar el GNSS aún no está encendido.
        live.recording -> CheckRow(
            when (live.gpsStatus) {
                is GpsStatus.Ok -> CheckState.DONE
                GpsStatus.Searching -> CheckState.PENDING
                else -> CheckState.WARNING
            },
            gpsChecklistText(live.gpsStatus),
        )
        // Con «aproximada» GnssSource no arranca: el HUD dirá «GPS APAGADO».
        location == LocationAccess.APPROXIMATE ->
            CheckRow(CheckState.WARNING, "Ubicación aproximada: activá \"precisa\"", "Sin GPS hasta activarla en Ajustes",
                textColor = KartColors.Estimated)
        location == LocationAccess.NONE ->
            CheckRow(CheckState.WARNING, gpsChecklistText(GpsStatus.Off), "Sin permiso de ubicación")
        else -> CheckRow(CheckState.PENDING, "GPS listo para buscar señal", "Se enciende al empezar a grabar")
    }
}

@Composable
private fun CameraRow(camera: CameraUi) {
    when {
        !camera.granted -> CheckRow(CheckState.WARNING, "Sin cámara: se graba sin video", "Sin permiso de cámara")
        camera.quality.isEmpty() -> CheckRow(CheckState.PENDING, "Preparando la cámara")
        else -> CheckRow(CheckState.DONE, "Cámara lista · ${camera.quality}")
    }
}

/** «Quieto en la grilla»: el INS se nivela con el kart quieto; sólo corre mientras se graba. */
@Composable
private fun StillRow(live: LiveState) {
    val state = if (live.recording && live.stillReady) CheckState.DONE else CheckState.PENDING
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CheckMark(state)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Quieto en la grilla", color = KartColors.Text, fontSize = 16.sp)
            StillProgress(live, Modifier.fillMaxWidth())
            Text(stillHint(live), color = KartColors.Secondary, fontSize = 13.sp)
        }
    }
}

/** Barra del «quieto»: llena con el INS listo, en movimiento mientras mide, vacía sin grabar. */
@Composable
fun StillProgress(live: LiveState, modifier: Modifier = Modifier) {
    val m = modifier.height(8.dp).clip(RoundedCornerShape(4.dp))
    when {
        live.recording && live.stillReady ->
            LinearProgressIndicator(progress = { 1f }, m, color = KartColors.Gain, trackColor = KartColors.Border, gapSize = 0.dp, drawStopIndicator = {})
        live.recording ->
            LinearProgressIndicator(m, color = KartColors.Info, trackColor = KartColors.Border, gapSize = 0.dp)
        else ->
            LinearProgressIndicator(progress = { 0f }, m, color = KartColors.Info, trackColor = KartColors.Border, gapSize = 0.dp, drawStopIndicator = {})
    }
}

fun stillHint(live: LiveState): String = when {
    live.recording && live.stillReady -> "Sensores nivelados"
    live.recording -> "Midiendo los sensores: no muevas el kart"
    else -> "Se mide al empezar: dejá el kart quieto unos segundos"
}
