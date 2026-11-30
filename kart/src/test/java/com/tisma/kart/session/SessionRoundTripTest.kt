package com.tisma.kart.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.StringWriter
import java.io.Writer

class SessionRoundTripTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun fix(i: Int) = FixRow(
        tNs = 1_000L * i, provider = "gps", lat = -34.87 + i * 1e-6, lon = -56.11 - i * 1e-6,
        altM = if (i % 3 == 0) null else 30.0 + i / 7.0,
        hAccM = if (i % 4 == 0) null else 2.0 / 3.0,
        vAccM = null, speedMps = if (i % 2 == 0) i * 0.1 else null,
        speedAccMps = 0.2, bearingDeg = if (i % 5 == 0) null else 359.123456789,
    )

    @Test fun roundTripKeepsEveryRow() {
        val dir = tmp.newFolder("s")
        val imu = (0 until 1000).map { ImuRow(it * 2_500_000L, if (it % 2 == 0) "accel" else "gyro", it / 3.0, -it * 0.1, 9.80665 + 1e-9 * it) }
        val fixes = (0 until 10).map(::fix)
        val meta = SessionMeta("0.1.0", "Pixel \"7\", test", listOf("accel", "gyro"), listOf("pressure"), 123_456_789_012L, "2026-11-30T10:00:00Z")
        SessionWriter(dir).use { w ->
            imu.forEach { w.imu(it.tNs, it.type, it.x, it.y, it.z) }
            fixes.forEach(w::fix)
            w.event(1, "start"); w.event(2, "gps_lost", "sin, señal"); w.event(3, "stop")
            w.meta(meta)
            assertFalse(w.failed)
        }
        val r = SessionReader(dir)
        assertEquals(imu, r.imu().toList())
        assertEquals(fixes, r.fixes().toList())
        assertEquals(listOf(EventRow(1, "start", ""), EventRow(2, "gps_lost", "sin; señal"), EventRow(3, "stop", "")), r.events().toList())
        assertEquals(meta, r.meta())
    }

    @Test fun writesAfterCloseAreIgnoredAndKeepPreviousRows() {
        val dir = tmp.newFolder("closed")
        val w = SessionWriter(dir)
        w.imu(1, "accel", 1.0, 2.0, 3.0)
        w.fix(fix(1))
        w.event(1, "start")
        w.close()
        // Muestras tardías (hilo de sensores o GNSS aún vivo): no deben reabrir ni truncar.
        w.imu(2, "accel", 4.0, 5.0, 6.0)
        w.fix(fix(2))
        w.raw(RawRow(2, 1, 1, null, null, null, null, null, null, null, null, null, null, null, null, null))
        w.event(2, "late")
        w.meta(SessionMeta("0.1.0", "d", emptyList(), emptyList(), 0L, "x"))
        w.close()
        val r = SessionReader(dir)
        assertEquals(listOf(ImuRow(1, "accel", 1.0, 2.0, 3.0)), r.imu().toList())
        assertEquals(listOf(fix(1)), r.fixes().toList())
        assertEquals(listOf(EventRow(1, "start", "")), r.events().toList())
        assertFalse(File(dir, SessionFormat.RAW_FILE).exists())
        assertFalse(File(dir, SessionFormat.META_FILE).exists())
    }

    @Test fun uniqueSessionDirAddsSuffix() {
        val root = tmp.newFolder("sessions")
        assertEquals(File(root, "20261130-100000"), SessionFormat.uniqueDir(root, "20261130-100000"))
        File(root, "20261130-100000").mkdirs()
        assertEquals(File(root, "20261130-100000-2"), SessionFormat.uniqueDir(root, "20261130-100000"))
        File(root, "20261130-100000-2").mkdirs()
        assertEquals(File(root, "20261130-100000-3"), SessionFormat.uniqueDir(root, "20261130-100000"))
    }

    @Test fun metaListsMissingSensors() {
        val dir = tmp.newFolder("m")
        val meta = SessionMeta("1", "d", listOf("accel"), listOf("pressure"), 5L, "t")
        SessionWriter(dir).use { it.meta(meta) }
        assertEquals(listOf("pressure"), SessionReader(dir).meta()!!.missing)
    }

    @Test fun truncatedLastLineIsIgnored() {
        val dir = tmp.newFolder("t")
        SessionWriter(dir).use { w -> repeat(10) { w.imu(it * 100L, "accel", 1.5, 2.5, 3.5) } }
        val f = File(dir, "imu.csv")
        val bytes = f.readBytes()
        // Cortar a mitad de la última línea (que acaba en "3.5\n"): quitar "5.3\n" + algo más.
        f.writeBytes(bytes.copyOf(bytes.size - 5))
        val rows = SessionReader(dir).imu().toList()
        assertEquals(9, rows.size)
        assertEquals(800L, rows.last().tNs)
    }

    @Test fun writerStopsCleanlyOnIoError() {
        val dir = tmp.newFolder("e")
        var written = 0
        val w = SessionWriter(dir, flushEveryMs = 0, openWriter = { file ->
            object : Writer() {
                val real = file.writer()
                override fun write(cbuf: CharArray, off: Int, len: Int) {
                    if (written >= 5) throw IOException("disco lleno")
                    real.write(cbuf, off, len)
                }
                override fun flush() { real.flush() }
                override fun close() { real.close() }
            }
        })
        for (i in 0 until 20) { w.imu(i.toLong(), "accel", 1.0, 2.0, 3.0); written++ }
        assertTrue(w.failed)
        w.imu(99, "accel", 0.0, 0.0, 0.0); w.event(1, "x"); w.meta(SessionMeta("a", "b", emptyList(), emptyList(), 0, "c"))
        w.close()
        val rows = SessionReader(dir).imu().toList()
        assertTrue(rows.isNotEmpty() && rows.size < 20)
        assertEquals(rows.indices.map { it.toLong() }, rows.map { it.tNs })
    }

    @Test fun closeAfterPartialWriteDoesNotDuplicateBufferedText() {
        val dir = tmp.newFolder("p")
        var calls = 0
        val w = SessionWriter(dir, flushEveryMs = 0, openWriter = { file ->
            object : Writer() {
                val real = file.writer(Charsets.UTF_8)
                override fun write(cbuf: CharArray, off: Int, len: Int) {
                    // Disco lleno a medias: la línea 7 se escribe sólo a la mitad y luego lanza.
                    if (++calls >= 8) { real.write(cbuf, off, len / 2); real.flush(); throw IOException("disco lleno") }
                    real.write(cbuf, off, len)
                }
                override fun flush() { real.flush() }
                override fun close() { real.close() }
            }
        })
        for (i in 0 until 20) w.imu(1000L + i, "accel", 1.0, 2.0, 3.0)
        assertTrue(w.failed)
        w.close()
        val text = File(dir, "imu.csv").readText()
        // Cada línea completa aparece una sola vez y lo que sigue a la última es un resto parcial.
        val complete = text.substring(0, text.lastIndexOf('\n') + 1).lines().filter { it.isNotEmpty() }
        assertEquals(complete.size, complete.toSet().size)
        assertTrue(text.length - text.lastIndexOf('\n') - 1 < "1007,accel,1.0,2.0,3.0".length)
        val rows = SessionReader(dir).imu().toList()
        assertEquals(complete.size - 1, rows.size) // menos la cabecera
        assertEquals(rows.indices.map { 1000L + it }, rows.map { it.tNs })
    }

    @Test fun failedSecondMetaKeepsFirstMeta() {
        val dir = tmp.newFolder("f")
        var n = 0
        val first = SessionMeta("1", "d", listOf("accel"), emptyList(), 1L, "t0")
        val w = SessionWriter(dir, writeFile = { f, text ->
            if (++n == 2) { f.writeText(text.take(10)); throw IOException("disco lleno") }
            f.writeText(text)
        })
        w.meta(first)
        w.meta(SessionMeta("2", "d", listOf("accel"), listOf("pressure"), 2L, "t1"))
        assertTrue(w.failed)
        assertEquals(first, SessionReader(dir).meta())
        assertFalse(File(dir, "meta.json.tmp").exists())
    }

    @Test fun lapsAndAccelRoundTripWithTruncatedLastLine() {
        val dir = tmp.newFolder("la")
        val laps = listOf(
            LapRow(1, 10_000_000_000, 70_123_000_000, 60_123, 20_000, 20_100, 20_023),
            LapRow(2, 70_123_000_000, 129_999_000_000, 59_876, null, null, null),
            LapRow(3, 129_999_000_000, 190_000_000_000, 60_001, 19_999, 20_001, 20_001),
        )
        val accel = listOf(
            AccelRow(5_000_000_000, 10, 694, 1.25, 180.5),
            AccelRow(5_000_000_000, 100, 6_944, 1.25, 180.5),
            AccelRow(300_000_000_000, 10, 701, null, 99.0),
        )
        SessionWriter(dir).use { w -> laps.forEach(w::lap); accel.forEach(w::accel) }
        val r = SessionReader(dir)
        assertEquals(laps, r.laps().toList())
        assertEquals(accel, r.accel().toList())
        assertEquals(SessionFormat.LAPS_HEADER, File(dir, SessionFormat.LAPS_FILE).readLines().first())
        assertEquals(SessionFormat.ACCEL_HEADER, File(dir, SessionFormat.ACCEL_FILE).readLines().first())
        // Cierre brusco a mitad de la última línea: se descarta sólo ésa.
        for (name in listOf(SessionFormat.LAPS_FILE, SessionFormat.ACCEL_FILE)) {
            val f = File(dir, name)
            val b = f.readBytes()
            f.writeBytes(b.copyOf(b.size - 4))
        }
        assertEquals(laps.take(2), r.laps().toList())
        assertEquals(accel.take(2), r.accel().toList())
    }

    @Test fun lapAndAccelRowsFromTimers() {
        val lap = com.tisma.kart.laps.Lap(4, 1_000_000_000, 61_500_000_000)
        assertEquals(LapRow(4, 1_000_000_000, 61_500_000_000, 60_500, 20_000, 20_000, 20_500),
            lapRow(lap, listOf(20_000L, 20_000L, 20_500L)))
        assertEquals(LapRow(4, 1_000_000_000, 61_500_000_000, 60_500, null, null, null), lapRow(lap, null))
        val run = com.tisma.kart.accel.AccelRun(7, listOf(com.tisma.kart.accel.AccelSplit(10, 700),
            com.tisma.kart.accel.AccelSplit(20, 1_400)), 25.0, -0.5, 30.0)
        assertEquals(listOf(AccelRow(7, 10, 700, -0.5, 30.0), AccelRow(7, 20, 1_400, -0.5, 30.0)), accelRows(run))
    }
}
