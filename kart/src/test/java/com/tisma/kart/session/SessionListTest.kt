package com.tisma.kart.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.TimeZone
import java.util.zip.ZipFile

class SessionListTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun primerVideoEsVideoMp4YLuegoNumerados() {
        val dir = tmp.newFolder("s")
        assertEquals("video.mp4", nextVideoFile(dir).name)
        File(dir, "video.mp4").writeText("x")
        assertEquals("video-2.mp4", nextVideoFile(dir).name)
        File(dir, "video-2.mp4").writeText("x")
        assertEquals("video-3.mp4", nextVideoFile(dir).name)
    }

    /** Grabación y lista usan la misma carpeta: `<archivos de la app>/sessions`. */
    @Test fun carpetaDeSesiones() =
        assertEquals(File("/data/files", "sessions"), SessionFormat.sessionsRoot(File("/data/files")))

    @Test fun duracionDeStartAStop() {
        val ev = listOf(EventRow(1_000_000_000, "start", "x"), EventRow(5_000_000_000, "gps_lost", ""),
            EventRow(126_000_000_000, "stop", ""))
        assertEquals(125_000L, durationMs(ev, fallbackMs = 7))
    }

    @Test fun sinStopUsaElRespaldo() {
        assertEquals(7L, durationMs(listOf(EventRow(1, "start", "")), fallbackMs = 7))
        assertNull(durationMs(emptyList(), fallbackMs = null))
    }

    @Test fun fechaDelNombreDeCarpeta() {
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals(1_796_047_505_000L, sessionDateMillis("20261130-140505", utc))
        assertEquals(1_796_047_505_000L, sessionDateMillis("20261130-140505-2", utc))
        assertNull(sessionDateMillis("otra", utc))
    }

    @Test fun textos() {
        assertEquals("12:34", durationText(754_000))
        assertEquals("1 h 02 min", durationText(3_725_000))
        assertEquals("—", durationText(null))
        assertEquals("512 B", sizeText(512))
        assertEquals("12 KB", sizeText(12 * 1024))
        assertEquals("340 MB", sizeText(340L * 1024 * 1024))
        assertEquals("1.2 GB", sizeText(1_288_490_189L))
    }

    @Test fun listaLasSesionesDeLaMasNuevaALaMasVieja() {
        val root = tmp.newFolder("sessions")
        for (name in listOf("20261130-100000", "20261130-120000", "20261129-235959")) {
            val d = File(root, name).apply { mkdirs() }
            File(d, SessionFormat.EVENTS_FILE).writeText(
                "${SessionFormat.EVENTS_HEADER}\n1000000000,start,$name\n61000000000,stop,\n")
            File(d, SessionFormat.IMU_FILE).writeText("12345")
        }
        File(root, "suelto.txt").writeText("no es sesión")
        val list = listSessions(root)
        assertEquals(listOf("20261130-120000", "20261130-100000", "20261129-235959"), list.map { it.name })
        assertEquals(60_000L, list[0].durationMs)
        assertEquals(File(root, "20261130-120000").walk().filter { it.isFile }.sumOf { it.length() }, list[0].sizeBytes)
        assertEquals(emptyList<SessionSummary>(), listSessions(File(tmp.root, "no-existe")))
    }

    @Test fun resumenConMejorVueltaYCantidad() {
        val root = tmp.newFolder("conVueltas")
        val d = File(root, "20261130-100000").apply { mkdirs() }
        SessionWriter(d).use { w ->
            w.lap(LapRow(1, 0, 61_000_000_000, 61_000, null, null, null))
            w.lap(LapRow(2, 61_000_000_000, 120_500_000_000, 59_500, 19_000, 20_000, 20_500))
        }
        File(root, "20261130-110000").mkdirs()
        val list = listSessions(root)
        assertEquals(0, list[0].lapCount)
        assertNull(list[0].bestLapMs)
        assertEquals(2, list[1].lapCount)
        assertEquals(59_500L, list[1].bestLapMs)
        assertNull(list[0].idealLapMs)
        assertEquals(59_500L, list[1].idealLapMs)   // la única vuelta con sectores
    }

    @Test fun zipConTodosLosArchivosDeLaCarpeta() {
        val d = tmp.newFolder("20261130-120000")
        File(d, "imu.csv").writeText("a,b\n1,2\n")
        File(d, "video.mp4").writeBytes(ByteArray(1000) { it.toByte() })
        val out = File(tmp.root, "out/s.zip")
        zipDir(d, out)
        ZipFile(out).use { z ->
            val names = z.entries().toList().map { it.name }.sorted()
            assertEquals(listOf("20261130-120000/imu.csv", "20261130-120000/video.mp4"), names)
            assertEquals("a,b\n1,2\n", z.getInputStream(z.getEntry("20261130-120000/imu.csv")).reader().readText())
            assertEquals(1000, z.getInputStream(z.getEntry("20261130-120000/video.mp4")).readBytes().size)
        }
    }

    @Test fun espacioParaElZip() {
        val mb = 1024L * 1024
        assertNull(zipSpaceError(sessionBytes = 300 * mb, usableBytes = 2048 * mb))
        assertEquals("No hay espacio para armar el zip: hacen falta 350 MB y quedan 200 MB libres.",
            zipSpaceError(sessionBytes = 300 * mb, usableBytes = 200 * mb))
    }
}
