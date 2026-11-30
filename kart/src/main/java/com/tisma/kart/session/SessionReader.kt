package com.tisma.kart.session

import java.io.File
import java.io.Reader

/**
 * Lee una sesión. Una línea sólo cuenta si termina en `\n` (la última puede haber quedado
 * cortada por un cierre brusco) y las que no se pueden interpretar se descartan sin lanzar.
 */
class SessionReader(private val dir: File) {
    fun imu(): Sequence<ImuRow> = rows(SessionFormat.IMU_FILE, 5) { f ->
        ImuRow(f[0].toLong(), f[1], f[2].toDouble(), f[3].toDouble(), f[4].toDouble())
    }

    fun fixes(): Sequence<FixRow> = rows(SessionFormat.FIX_FILE, 10) { f ->
        FixRow(f[0].toLong(), f[1], f[2].toDouble(), f[3].toDouble(), d(f[4]), d(f[5]), d(f[6]),
            d(f[7]), d(f[8]), d(f[9]))
    }

    fun events(): Sequence<EventRow> = rows(SessionFormat.EVENTS_FILE, 3) { f -> EventRow(f[0].toLong(), f[1], f[2]) }

    fun laps(): Sequence<LapRow> = rows(SessionFormat.LAPS_FILE, 7) { f ->
        LapRow(f[0].toInt(), f[1].toLong(), f[2].toLong(), f[3].toLong(), l(f[4]), l(f[5]), l(f[6]))
    }

    fun accel(): Sequence<AccelRow> = rows(SessionFormat.ACCEL_FILE, 5) { f ->
        AccelRow(f[0].toLong(), f[1].toInt(), f[2].toLong(), d(f[3]), f[4].toDouble())
    }

    fun meta(): SessionMeta? {
        val f = File(dir, SessionFormat.META_FILE)
        return if (f.isFile) MetaJson.read(f.readText(Charsets.UTF_8)) else null
    }

    private fun d(s: String): Double? = if (s.isEmpty()) null else s.toDouble()
    private fun l(s: String): Long? = if (s.isEmpty()) null else s.toLong()

    private fun <T> rows(name: String, columns: Int, parse: (List<String>) -> T): Sequence<T> = sequence {
        val file = File(dir, name)
        if (!file.isFile) return@sequence
        var first = true
        file.bufferedReader(Charsets.UTF_8).use { r ->
            for (line in completeLines(r)) {
                if (first) { first = false; continue } // cabecera
                if (line.isEmpty()) continue
                val f = line.split(',', limit = columns + 1)
                if (f.size != columns) continue
                val row = try { parse(f) } catch (e: NumberFormatException) { null }
                if (row != null) yield(row)
            }
        }
    }

    /** Líneas terminadas en `\n`; el resto final sin terminar se descarta. */
    private fun completeLines(r: Reader): Sequence<String> = sequence {
        val sb = StringBuilder()
        val buf = CharArray(8192)
        while (true) {
            val n = r.read(buf)
            if (n < 0) break
            for (k in 0 until n) {
                val c = buf[k]
                if (c == '\n') { yield(sb.toString().trimEnd('\r')); sb.setLength(0) } else sb.append(c)
            }
        }
    }
}
