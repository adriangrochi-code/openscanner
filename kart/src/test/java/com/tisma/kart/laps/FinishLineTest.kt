package com.tisma.kart.laps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.hypot

class FinishLineTest {
    private val frame = LocalFrame(40.4168, -3.7038)

    @Test fun standingFixesNeedFive() {
        val fixes = (0 until 4).map { frame.toLatLon(P2(it * 0.5, 0.0)) }
        assertNull(FinishLines.fromStandingFixes(fixes))
    }

    @Test fun standingFixesAverageNoisy() {
        val real = P2(12.0, -7.0)
        val rnd = Random(7)
        val fixes = (0 until 10).map { frame.toLatLon(P2(real.e + rnd.nextGaussian() * 2.0, real.n + rnd.nextGaussian() * 2.0)) }
        val line = FinishLines.fromStandingFixes(fixes)!!
        assertNull(line.headingDeg)
        assertEquals(10.0, line.halfWidthM, 0.0)
        val p = frame.toLocal(line.lat, line.lon)
        val err = hypot(p.e - real.e, p.n - real.n)
        assertTrue("error $err m", err < 1.5)
    }

    @Test fun withHeadingKeepsPoint() {
        val l = FinishLines.withHeading(FinishLine(1.0, 2.0, null), 90.0)
        assertEquals(FinishLine(1.0, 2.0, 90.0), l)
    }

    @Test fun autoNeedsMoreThan5mps() {
        assertNull(FinishLines.auto(0, 40.0, -3.0, 4.0, 90.0))
        val l = FinishLines.auto(0, 40.0, -3.0, 6.0, 90.0)
        assertNotNull(l)
        assertEquals(FinishLine(40.0, -3.0, 90.0), l)
    }

    @Test fun localFrameRoundTrip() {
        val (lat, lon) = frame.toLatLon(P2(100.0, -250.0))
        val p = frame.toLocal(lat, lon)
        assertEquals(100.0, p.e, 1e-6)
        assertEquals(-250.0, p.n, 1e-6)
        // 1° de latitud ≈ 111,2 km
        assertEquals(111_195.0, frame.toLocal(41.4168, -3.7038).n, 200.0)
    }
}
