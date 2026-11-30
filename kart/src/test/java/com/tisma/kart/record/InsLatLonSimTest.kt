package com.tisma.kart.record

import com.tisma.kart.laps.LocalFrame
import com.tisma.scanner.ins.KartSim
import com.tisma.scanner.ins.StrapdownIns
import com.tisma.scanner.ins.VehicleOptions
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Integración: un [StrapdownIns] real (como en el servicio) alimentado con el simulador de :ins, pasando por el
 * nivelado parado, el primer fix (origen) y el ajuste de rumbo con el GPS; la posición del INS vuelta a lat/lon con
 * [insLatLon] y el origen de [InsOriginTracker] tiene que quedar a 1–2 m de la verdad.
 */
class InsLatLonSimTest {
    // Mismo origen y escala que KartSim (privados allí): verdad en lat/lon.
    private val lat0 = -34.87
    private val lon0 = -56.11
    private val mLat = 111_132.92 - 559.82 * cos(2 * Math.toRadians(lat0))
    private val mLon = 111_412.84 * cos(Math.toRadians(lat0))
    private val frame = LocalFrame(lat0, lon0)

    @Test fun insLatLonFollowsTruthThroughLevellingFixAndHeadingSnap() {
        val sim = KartSim(seed = 7, initialHeadingDeg = 35.0)   // sale mirando lejos del norte: el ajuste de rumbo gira
        val nav = StrapdownIns(vehicle = VehicleOptions())
        val origin = InsOriginTracker()
        val errs = ArrayList<Double>()
        var alignedAtNs: Long? = null
        var snappedAfterFirstFix = false
        for (s in sim.oval(laps = 3, speed = 15.0)) {
            nav.onAccel(s.tNs, s.accel)
            nav.onGyro(s.tNs, s.gyro)
            // Sin fix hasta [FIRST_FIX_NS] (el kart ya se movió unos metros: el origen del INS no es (0, 0)) y sin rumbo
            // en los fixes hasta [FIRST_BEARING_NS]: el ajuste de rumbo llega después del primer fix y tiene que girar
            // ese origen.
            val f = s.gnss?.takeIf { s.tNs >= FIRST_FIX_NS } ?: continue
            val bearing = f.bearingDeg.takeIf { s.tNs >= FIRST_BEARING_NS }
            // Como GnssSource.onLocation: el origen se sigue alrededor de cada onGnss.
            val hadGeo = nav.geo != null; val wasAligned = nav.headingAligned; val before = nav.latest()
            nav.onGnss(f.lat, f.lon, f.alt, f.horizAcc, null, f.speed, bearing, f.speedAcc)
            origin.afterGnss(hadGeo, nav.geo != null, wasAligned, nav.headingAligned, before, nav.latest())
            if (!wasAligned && nav.headingAligned) snappedAfterFirstFix = hadGeo
            if (!nav.headingAligned) continue
            if (alignedAtNs == null) alignedAtNs = s.tNs
            val st = nav.latest() ?: continue
            val (lat, lon) = insLatLon(st.position, origin.offset!!, nav.geo!!, nav.declinationDeg)
            val got = frame.toLocal(lat, lon)
            val trueE = -s.truePos.y; val trueN = s.truePos.x
            // Verdad del simulador -> lat/lon -> plano local (misma escala que KartSim).
            val truth = frame.toLocal(lat0 + trueN / mLat, lon0 + trueE / mLon)
            errs += hypot(got.e - truth.e, got.n - truth.n)
        }
        assertTrue("el INS nunca se alineó con el rumbo del GPS", alignedAtNs != null)
        assertTrue("el ajuste de rumbo tenía que llegar después del primer fix", snappedAfterFirstFix)
        assertTrue("pocas muestras alineadas: ${errs.size}", errs.size > 300)
        val mean = errs.average()
        val p95 = errs.sorted()[(errs.size * 0.95).toInt()]
        // Hoy: medio ≈ 0,4 m, p95 ≈ 1,4 m. Sin girar el origen en el ajuste de rumbo, el medio sube a ≈ 4,8 m.
        assertTrue("error medio $mean m", mean < 1.0)
        assertTrue("error p95 $p95 m", p95 < 2.0)
    }

    private companion object {
        /** El simulador empieza en t = 1 s, quieto 2 s, y acelera a 4 m/s²: a los 5 s lleva ~8 m. */
        const val FIRST_FIX_NS = 5_000_000_000L
        const val FIRST_BEARING_NS = 6_000_000_000L
    }
}
