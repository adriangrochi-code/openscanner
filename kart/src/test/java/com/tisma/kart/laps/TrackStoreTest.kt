package com.tisma.kart.laps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TrackStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val frame = LocalFrame(40.4168, -3.7038)

    private fun at(e: Double, n: Double) = frame.toLatLon(P2(e, n))

    @Test fun nearestOfTwoTracks() {
        val f = File(tmp.root, "tracks.json")
        val (aLat, aLon) = at(0.0, 0.0)
        val (bLat, bLon) = at(5_000.0, 0.0)
        val a = FinishLine(aLat, aLon, 37.5)
        val b = FinishLine(bLat, bLon, null, halfWidthM = 12.0)
        TrackStore(f).save(a)
        TrackStore(f).save(b)

        val s = TrackStore(f)   // releído del disco
        val (nLat, nLon) = at(300.0, 200.0)
        assertEquals(a, s.nearest(nLat, nLon))
        val (mLat, mLon) = at(4_500.0, -100.0)
        assertEquals(b, s.nearest(mLat, mLon))
        val (fLat, fLon) = at(2_500.0, 3_000.0)
        assertNull(s.nearest(fLat, fLon))
        assertEquals(false, File(tmp.root, "tracks.json.tmp").exists())
    }

    @Test fun savingSameTrackReplacesIt() {
        val f = File(tmp.root, "tracks.json")
        val (lat, lon) = at(0.0, 0.0)
        TrackStore(f).save(FinishLine(lat, lon, null))
        val (lat2, lon2) = at(3.0, 1.0)
        TrackStore(f).save(FinishLine(lat2, lon2, 270.0))
        assertEquals(FinishLine(lat2, lon2, 270.0), TrackStore(f).nearest(lat, lon))
        assertEquals(1, Regex("\"lat\"").findAll(f.readText()).count())
    }

    @Test fun twoTracks300mApartAreKeptApart() {
        // Dos circuitos vecinos (p. ej. pista larga y pista de alquiler del mismo predio): no se pisan.
        val f = File(tmp.root, "tracks.json")
        val (aLat, aLon) = at(0.0, 0.0)
        val (bLat, bLon) = at(300.0, 0.0)
        TrackStore(f).save(FinishLine(aLat, aLon, 10.0))
        TrackStore(f).save(FinishLine(bLat, bLon, 200.0))
        assertEquals(FinishLine(aLat, aLon, 10.0), TrackStore(f).nearest(aLat, aLon))
        assertEquals(FinishLine(bLat, bLon, 200.0), TrackStore(f).nearest(bLat, bLon))
        // A menos de 150 m sí es el mismo circuito: se reemplaza.
        val (cLat, cLon) = at(100.0, 0.0)
        TrackStore(f).save(FinishLine(cLat, cLon, 15.0))
        assertEquals(2, Regex("\"lat\"").findAll(f.readText()).count())
        assertEquals(FinishLine(cLat, cLon, 15.0), TrackStore(f).nearest(aLat, aLon))
    }

    @Test fun truncatedFileDoesNotThrow() {
        val f = File(tmp.root, "tracks.json")
        val (lat, lon) = at(0.0, 0.0)
        TrackStore(f).save(FinishLine(lat, lon, 90.0))
        val text = f.readText()
        f.writeText(text.substring(0, text.length / 2))
        assertNull(TrackStore(f).nearest(lat, lon))
        File(tmp.root, "missing.json").let { assertNull(TrackStore(it).nearest(lat, lon)) }
    }

    @Test fun savingOverUnreadableFileKeepsItAsBak() {
        val f = File(tmp.root, "tracks.json")
        f.writeText("{\"lines\": [{\"lat\": 1.0, \"lo")
        val (lat, lon) = at(0.0, 0.0)
        TrackStore(f).save(FinishLine(lat, lon, 90.0))
        assertEquals("{\"lines\": [{\"lat\": 1.0, \"lo", File(tmp.root, "tracks.json.bak").readText())
        assertEquals(FinishLine(lat, lon, 90.0), TrackStore(f).nearest(lat, lon))
        // Un archivo bueno no genera .bak.
        File(tmp.root, "tracks.json.bak").delete()
        TrackStore(f).save(FinishLine(at(9_000.0, 0.0).first, at(9_000.0, 0.0).second, null))
        assertEquals(false, File(tmp.root, "tracks.json.bak").exists())
    }
}
