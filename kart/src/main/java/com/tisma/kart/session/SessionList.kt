package com.tisma.kart.session

import java.io.File
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Resumen de una sesión para la lista de «Sesiones». */
data class SessionSummary(
    val dir: File, val name: String, val dateMillis: Long, val durationMs: Long?, val sizeBytes: Long,
    val bestLapMs: Long? = null, val lapCount: Int = 0, val idealLapMs: Long? = null,
)

/**
 * Archivo para el siguiente tramo de video de la sesión: `video.mp4` el primero y, si la grabación
 * se cortó y se reanuda o pasó a otro segmento de 5 min, `video-2.mp4`, `video-3.mp4`… (nunca se pisa uno anterior).
 */
fun nextVideoFile(dir: File): File {
    var f = File(dir, SessionFormat.VIDEO_FILE)
    var n = 2
    while (f.exists()) f = File(dir, "video-${n++}.mp4")
    return f
}

/** De `start` a `stop` en events.csv; sin `stop` (cierre brusco), [fallbackMs]. */
fun durationMs(events: List<EventRow>, fallbackMs: Long?): Long? {
    val start = events.firstOrNull { it.event == "start" }?.tNs
    val stop = events.lastOrNull { it.event == "stop" }?.tNs
    return if (start != null && stop != null && stop >= start) (stop - start) / 1_000_000 else fallbackMs
}

/** Fecha del nombre de la carpeta (`yyyyMMdd-HHmmss`, quizá con `-N`), o null si no lo es. */
fun sessionDateMillis(name: String, tz: TimeZone = TimeZone.getDefault()): Long? {
    if (!Regex("""\d{8}-\d{6}(-\d+)?""").matches(name)) return null
    val f = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).apply { timeZone = tz; isLenient = false }
    return try { f.parse(name.substring(0, 15))?.time } catch (e: ParseException) { null }
}

/** «12:34» por debajo de una hora; «1 h 02 min» por encima. */
fun durationText(ms: Long?): String {
    if (ms == null) return "—"
    val s = ms / 1000
    return if (s < 3600) String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    else String.format(Locale.ROOT, "%d h %02d min", s / 3600, (s % 3600) / 60)
}

fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
    else -> String.format(Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
}

/** Carpetas de sesión bajo [root], de la más nueva a la más vieja. Lee archivos: fuera del hilo principal. */
fun listSessions(root: File): List<SessionSummary> {
    val dirs = root.listFiles { f -> f.isDirectory }?.toList() ?: return emptyList()
    return dirs.map { d ->
        val files = d.walk().filter { it.isFile }.toList()
        val times = files.map { it.lastModified() }
        // Respaldo sin `stop`: del primer al último archivo tocado (meta.json se escribe al empezar).
        val fallback = if (times.size >= 2) times.max() - times.min() else null
        val laps = SessionReader(d).laps().toList()
        SessionSummary(
            dir = d, name = d.name,
            dateMillis = sessionDateMillis(d.name) ?: d.lastModified(),
            durationMs = durationMs(SessionReader(d).events().toList(), fallback),
            sizeBytes = files.sumOf { it.length() },
            bestLapMs = laps.minOfOrNull { it.timeMs }, lapCount = laps.size, idealLapMs = idealLapMs(laps),
        )
    }.sortedWith(compareByDescending<SessionSummary> { it.dateMillis }.thenByDescending { it.name })
}

/** Comprime [dir] en [out] (las entradas van bajo `<nombre de la carpeta>/`). El video va sin comprimir. */
fun zipDir(dir: File, out: File) {
    out.parentFile?.mkdirs()
    val tmp = File(out.parentFile, out.name + ".part")
    ZipOutputStream(tmp.outputStream().buffered()).use { z ->
        for (f in dir.walk().filter { it.isFile }.sortedBy { it.path }) {
            // El mp4 ya está comprimido: desinflarlo de nuevo sólo gasta batería.
            z.setLevel(if (f.extension == "mp4") Deflater.NO_COMPRESSION else Deflater.DEFAULT_COMPRESSION)
            z.putNextEntry(ZipEntry(dir.name + "/" + f.relativeTo(dir).invariantSeparatorsPath).apply { time = f.lastModified() })
            f.inputStream().use { it.copyTo(z) }
            z.closeEntry()
        }
    }
    out.delete()
    if (!tmp.renameTo(out)) error("No se pudo crear ${out.name}")
}

/** Margen libre que se deja además del zip. */
private const val ZIP_MARGIN_BYTES = 50L * 1024 * 1024

/** Mensaje si no entra el zip de una sesión de [sessionBytes] en [usableBytes] libres; null si entra. */
fun zipSpaceError(sessionBytes: Long, usableBytes: Long): String? {
    val need = sessionBytes + ZIP_MARGIN_BYTES
    return if (usableBytes >= need) null
    else "No hay espacio para armar el zip: hacen falta ${sizeText(need)} y quedan ${sizeText(usableBytes)} libres."
}
