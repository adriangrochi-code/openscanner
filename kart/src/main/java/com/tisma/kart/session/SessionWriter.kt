package com.tisma.kart.session

import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStreamWriter
import java.io.Writer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Escribe una sesión en `dir`. Un `BufferedWriter` por archivo, con `flush()` cada
 * `flushEveryMs` y al cerrar. Tras un [IOException] (p. ej. disco lleno) deja de escribir y
 * marca [failed]; las llamadas siguientes no lanzan. Los números salen con `toString()`
 * (independiente del idioma, round trip exacto).
 *
 * `openWriter` existe para inyectar un `Writer` en las pruebas.
 */
class SessionWriter(
    private val dir: File,
    private val flushEveryMs: Long = 500,
    private val openWriter: (File) -> Writer = { OutputStreamWriter(java.io.FileOutputStream(it), StandardCharsets.UTF_8) },
    /** Escribe el contenido de un archivo pequeño (meta.json.tmp); inyectable en las pruebas. */
    private val writeFile: (File, String) -> Unit = { f, text -> f.writeText(text, StandardCharsets.UTF_8) },
) : Closeable {
    @Volatile var failed: Boolean = false
        private set

    /** Tras [close] no se escribe nada más: reabrir un CSV lo truncaría (FileOutputStream sin append). */
    private var closed = false

    private val writers = HashMap<String, BufferedWriter>()
    // El Writer crudo de cada archivo: tras un fallo se cierra éste y se descarta el búfer.
    private val rawWriters = HashMap<String, Writer>()
    private var lastFlushNs = System.nanoTime()

    init {
        try { dir.mkdirs() } catch (e: Exception) { failed = true }
    }

    @Synchronized fun imu(tNs: Long, type: String, x: Double, y: Double, z: Double) =
        line(SessionFormat.IMU_FILE, SessionFormat.IMU_HEADER, "$tNs,$type,$x,$y,$z")

    @Synchronized fun fix(f: FixRow) = line(
        SessionFormat.FIX_FILE, SessionFormat.FIX_HEADER,
        listOf(f.tNs.toString(), f.provider, f.lat.toString(), f.lon.toString(), s(f.altM), s(f.hAccM),
            s(f.vAccM), s(f.speedMps), s(f.speedAccMps), s(f.bearingDeg)).joinToString(","),
    )

    @Synchronized fun raw(r: RawRow) = line(
        SessionFormat.RAW_FILE, SessionFormat.RAW_HEADER,
        listOf(r.tNs.toString(), r.svid.toString(), r.constellation.toString(), s(r.cn0DbHz),
            s(r.pseudorangeRateMps), s(r.pseudorangeRateUncMps), s(r.accumulatedDeltaRangeM),
            s(r.adrState), s(r.carrierHz), s(r.timeOffsetNs), s(r.state), s(r.receivedSvTimeNs),
            s(r.receivedSvTimeUncNs), s(r.fullBiasNs), s(r.biasNs), s(r.driftNsps)).joinToString(","),
    )

    @Synchronized fun event(tNs: Long, event: String, detail: String = "") =
        line(SessionFormat.EVENTS_FILE, SessionFormat.EVENTS_HEADER, "$tNs,${clean(event)},${clean(detail)}")

    @Synchronized fun lap(r: LapRow) = line(
        SessionFormat.LAPS_FILE, SessionFormat.LAPS_HEADER,
        listOf(r.lap.toString(), r.startNs.toString(), r.endNs.toString(), r.timeMs.toString(),
            s(r.s1Ms), s(r.s2Ms), s(r.s3Ms)).joinToString(","),
    )

    @Synchronized fun accel(r: AccelRow) = line(
        SessionFormat.ACCEL_FILE, SessionFormat.ACCEL_HEADER,
        listOf(r.startNs.toString(), r.toKmh.toString(), r.timeMs.toString(), s(r.altDeltaM), r.distanceM.toString())
            .joinToString(","),
    )

    /** Escribe `meta.json` entero (se puede llamar al empezar y de nuevo al cerrar). */
    @Synchronized fun meta(m: SessionMeta) {
        if (failed || closed) return
        // Se escribe a un temporal y se renombra: si falla a medias, el meta.json anterior sigue intacto.
        val tmp = File(dir, SessionFormat.META_FILE + ".tmp")
        val target = File(dir, SessionFormat.META_FILE)
        try {
            writeFile(tmp, MetaJson.write(m))
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: IOException) {
            failed = true
            tmp.delete()
        }
    }

    @Synchronized override fun close() {
        closed = true
        if (!failed) {
            for (w in writers.values) {
                try { w.flush() } catch (e: IOException) { failed = true; break }
            }
        }
        // Tras un fallo NO se vacía el BufferedWriter (un flush que lanza no limpia su búfer y
        // volvería a añadir todo el texto): se descarta y sólo se cierran los Writer crudos.
        for (w in rawWriters.values) {
            try { w.close() } catch (e: IOException) { failed = true }
        }
        writers.clear(); rawWriters.clear()
    }

    private fun line(file: String, header: String, row: String) {
        if (failed || closed) return
        try {
            val w = writers.getOrPut(file) {
                val raw = openWriter(File(dir, file))
                rawWriters[file] = raw
                BufferedWriter(raw).also { it.write(header); it.write("\n") }
            }
            w.write(row); w.write("\n")
            val now = System.nanoTime()
            if ((now - lastFlushNs) / 1_000_000 >= flushEveryMs) {
                lastFlushNs = now
                for (x in writers.values) x.flush()
            }
        } catch (e: IOException) {
            failed = true
        }
    }

    private fun s(v: Any?) = v?.toString() ?: ""

    /** Los CSV no llevan comas ni saltos de línea dentro de un campo. */
    private fun clean(v: String) = v.replace(',', ';').replace('\n', ' ').replace('\r', ' ')
}
