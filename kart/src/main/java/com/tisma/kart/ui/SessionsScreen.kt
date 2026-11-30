package com.tisma.kart.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.tisma.kart.record.RecordingService
import com.tisma.kart.session.SessionSummary
import com.tisma.kart.session.durationText
import com.tisma.kart.session.lapsSummaryText
import com.tisma.kart.session.listSessions
import com.tisma.kart.session.sizeText
import com.tisma.kart.session.zipDir
import com.tisma.kart.session.zipSpaceError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Lista de sesiones grabadas (vertical), de la más nueva a la más vieja, con «Compartir». */
@Composable
fun SessionsScreen(
    activeSessionDir: String?,
    /** Sesión cuyo zip se está armando (lo arma la actividad, para que siga al cambiar de pantalla). */
    sharingName: String?,
    shareError: String?,
    onShare: (SessionSummary) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var sessions by remember { mutableStateOf<List<SessionSummary>?>(null) }
    var selected by remember { mutableStateOf<SessionSummary?>(null) }
    LaunchedEffect(Unit) {
        sessions = withContext(Dispatchers.IO) { listSessions(RecordingService.sessionsRoot(context)) }
    }
    selected?.let { s ->
        // «Atrás» en el detalle vuelve a la lista (registrado después que el de la actividad: tiene prioridad).
        BackHandler { selected = null }
        SessionDetailScreen(s, onBack = { selected = null })
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(KartColors.Background)   // opaco: tapa la vista de la cámara que queda debajo
            .systemBarsPadding()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionLabel("SESIONES")
                Text("Grabaciones", style = numberStyle(34.sp))
            }
            OutlineButton("Volver", onClick = onBack)
        }
        shareError?.let { Text(it, color = KartColors.Loss, fontSize = 14.sp) }
        val list = sessions
        when {
            list == null -> Text("Leyendo…", color = KartColors.Secondary, fontSize = 14.sp)
            list.isEmpty() -> Text("Todavía no hay sesiones grabadas.", color = KartColors.Secondary, fontSize = 16.sp)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list, key = { it.name }) { s ->
                    val active = s.dir.absolutePath == activeSessionDir
                    SessionRow(s, active = active, busy = sharingName == s.name, enabled = sharingName == null && !active,
                        onOpen = { selected = s }) {
                        onShare(s)
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRow(
    s: SessionSummary, active: Boolean, busy: Boolean, enabled: Boolean, onOpen: () -> Unit, onShare: () -> Unit,
) {
    // Tocar la sesión abre el detalle (la que se está grabando, no: sus archivos siguen creciendo).
    KartCard(Modifier.clickable(enabled = !active, onClick = onOpen), radius = 16.dp, padding = PaddingValues(14.dp), spacing = 2.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(dateText(s.dateMillis), style = numberStyle(26.sp, FontWeight.SemiBold))
                Text(
                    listOf(durationText(s.durationMs), sizeText(s.sizeBytes)).joinToString(" · ") +
                        if (active) " · grabando" else "",
                    color = KartColors.Secondary, fontSize = 13.sp,
                )
                lapsSummaryText(s.lapCount, s.bestLapMs, s.idealLapMs)?.let {
                    Text(it, color = KartColors.Text, fontSize = 13.sp)
                }
            }
            OutlineButton(if (busy) "Preparando…" else "Compartir", enabled = enabled, onClick = onShare)
        }
    }
}

@Composable
internal fun OutlineButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .height(44.dp)
            .clip(shape)
            .border(1.dp, KartExtra.OutlineStrong, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) KartColors.Text else KartColors.Secondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

internal fun dateText(millis: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(millis))

/**
 * Comprime la sesión en cacheDir/share (fuera del hilo principal) y abre el selector de Android.
 * Lanza con un mensaje claro si no hay espacio o no se pudo.
 */
suspend fun shareSession(context: Context, s: SessionSummary) {
    val dir = File(context.cacheDir, "share")
    val zip = File(dir, "kart-${s.name}.zip")
    withContext(Dispatchers.IO) {
        // Sólo se guarda el último zip: con video pueden ser varios GB.
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        zipSpaceError(s.sizeBytes, dir.usableSpace)?.let { throw IllegalStateException(it) }
        try {
            zipDir(s.dir, zip)
        } catch (e: java.io.IOException) {
            dir.listFiles()?.forEach { it.delete() }   // no dejar un zip a medias ocupando espacio
            throw IllegalStateException("No se pudo preparar el zip: ${e.message}", e)
        }
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", zip)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/zip")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "Sesión de kart ${s.name}")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(zip.name, uri)
    try {
        context.startActivity(Intent.createChooser(send, "Compartir sesión"))
    } catch (e: ActivityNotFoundException) {
        throw IllegalStateException("no hay ninguna app para compartir", e)
    }
}
