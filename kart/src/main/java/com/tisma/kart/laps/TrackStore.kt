package com.tisma.kart.laps

import com.tisma.kart.session.MetaJson
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Líneas de meta guardadas, una por circuito, en un JSON propio:
 * `{"lines":[{"lat":..,"lon":..,"heading":..|null,"half_width":..}]}`.
 * Escritura atómica (.tmp con fsync + move). Un archivo ausente o dañado se lee como vacío; al guardar, uno dañado
 * se aparta a `.bak` en vez de pisarlo. Sin android.*.
 */
class TrackStore(private val file: File) {

    /** La línea guardada más cercana a (lat, lon), o null si ninguna está a menos de [maxDistM]. */
    fun nearest(lat: Double, lon: Double, maxDistM: Double = 2000.0): FinishLine? {
        val frame = LocalFrame(lat, lon)
        return (load() ?: emptyList())
            .map { it to frame.toLocal(it.lat, it.lon).let { p -> Math.hypot(p.e, p.n) } }
            .filter { it.second <= maxDistM }
            .minByOrNull { it.second }?.first
    }

    /** Guarda [line]; sustituye la que hubiera del mismo circuito (a menos de [SAME_TRACK_M]). */
    fun save(line: FinishLine) {
        val frame = LocalFrame(line.lat, line.lon)
        val existing = load()
        if (existing == null) {
            // No se pisa un archivo que no se entiende: se aparta para poder recuperarlo a mano.
            Files.move(file.toPath(), File(file.path + ".bak").toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        val others = (existing ?: emptyList())
            .filter { o -> frame.toLocal(o.lat, o.lon).let { Math.hypot(it.e, it.n) } > SAME_TRACK_M }
        val tmp = File(file.path + ".tmp")
        try {
            file.parentFile?.mkdirs()
            FileOutputStream(tmp).use { out ->
                out.write(write(others + line).toByteArray(Charsets.UTF_8))
                out.fd.sync()   // que el contenido esté en disco antes del rename
            }
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: IOException) {
            tmp.delete()
            throw e
        }
    }

    /** Líneas guardadas; vacío si no hay archivo, null si el archivo existe pero no se puede leer. */
    private fun load(): List<FinishLine>? = try {
        if (!file.isFile) emptyList() else {
            val o = MetaJson.Parser(file.readText(Charsets.UTF_8)).parseObject()
            (o["lines"] as List<*>).map {
                val m = it as Map<*, *>
                FinishLine(
                    lat = (m["lat"] as String).toDouble(),
                    lon = (m["lon"] as String).toDouble(),
                    headingDeg = (m["heading"] as String).let { h -> if (h == "null") null else h.toDouble() },
                    halfWidthM = (m["half_width"] as String).toDouble(),
                )
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun write(lines: List<FinishLine>): String = buildString {
        append("{\n  \"lines\": [")
        lines.forEachIndexed { i, l ->
            if (i > 0) append(",")
            // Double.toString no depende del Locale.
            append("\n    {\"lat\": ${l.lat}, \"lon\": ${l.lon}, \"heading\": ${l.headingDeg}, \"half_width\": ${l.halfWidthM}}")
        }
        append("\n  ]\n}\n")
    }

    companion object {
        /**
         * Dos líneas a menos de esto son del mismo circuito (se reemplaza la vieja). 150 m: una línea re-marcada
         * cae a pocos metros de la anterior, y dos pistas vecinas del mismo predio no se pisan.
         */
        const val SAME_TRACK_M = 150.0
    }
}
