package com.tisma.kart.record

import com.tisma.scanner.ins.GeoReference
import com.tisma.scanner.ins.InsState
import com.tisma.scanner.ins.Quat
import com.tisma.scanner.ins.StrapdownIns
import com.tisma.scanner.ins.Vec3
import com.tisma.scanner.ins.VehicleOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InsGeoTest {
    private fun nav(decl: Double) = StrapdownIns(vehicle = VehicleOptions()).apply { declinationDeg = decl }

    @Test fun insToEnuInvertsEnuToIns() {
        val n = nav(10.0)
        for ((e, no) in listOf(0.0 to 0.0, 12.5 to -3.0, -250.0 to 410.0, 1.0 to 1.0)) {
            val (e2, n2) = insToEnu(n.enuToIns(e, no, 7.0), 10.0)
            assertEquals(e, e2, 1e-9)
            assertEquals(no, n2, 1e-9)
        }
    }

    @Test fun insPositionBackToLatLon() {
        // Modelo de onGnss: posición INS = enuToIns(toEnu(fix)) + origen. Se invierte hasta lat/lon.
        val geo = GeoReference(-34.87, -56.11, 30.0)
        val n = nav(-8.0)
        val origin = Vec3(3.0, -2.0, 1.0)
        val (lat, lon) = -34.8712 to -56.1085
        val enu = geo.toEnu(lat, lon, 30.0)
        val pos = n.enuToIns(enu.x, enu.y, enu.z) + origin
        val (lat2, lon2) = insLatLon(pos, origin, geo, -8.0)
        assertEquals(lat, lat2, 1e-9)
        assertEquals(lon, lon2, 1e-9)
    }

    @Test fun yawBetweenRecoversZRotation() {
        val q = Quat.fromRotationVector(Vec3(0.1, -0.2, 0.7))
        for (a in listOf(0.3, -1.2, 2.9)) {
            val qz = Quat.fromRotationVector(Vec3(0.0, 0.0, a))
            assertEquals(a, yawBetween(q, qz * q), 1e-9)
        }
    }

    private fun st(q: Quat, p: Vec3) = InsState(0L, q, p, Vec3.ZERO, stationary = false)

    @Test fun originTrackerFollowsGeoAndAlignment() {
        val t = InsOriginTracker()
        assertNull(t.offset)
        val q0 = Quat.IDENTITY
        // Primer fix: el origen ENU queda anclado a la posición INS de ese momento.
        t.afterGnss(hadGeo = false, hasGeo = true, wasAligned = false, isAligned = false,
            before = st(q0, Vec3(5.0, 0.0, 0.0)), after = st(q0, Vec3(5.0, 0.0, 0.0)))
        assertEquals(Vec3(5.0, 0.0, 0.0), t.offset)
        // Más fixes sin alinear: no cambia.
        t.afterGnss(true, true, false, false, st(q0, Vec3(9.0, 1.0, 0.0)), st(q0, Vec3(9.0, 1.0, 0.0)))
        assertEquals(Vec3(5.0, 0.0, 0.0), t.offset)
        // Al alinear el INS gira todo su marco 90°: el origen gira igual.
        val qz = Quat.fromRotationVector(Vec3(0.0, 0.0, Math.PI / 2))
        t.afterGnss(true, true, false, true, st(q0, Vec3(9.0, 1.0, 0.0)), st(qz * q0, Vec3(-1.0, 9.0, 0.0)))
        assertEquals(0.0, t.offset!!.x, 1e-9)
        assertEquals(5.0, t.offset!!.y, 1e-9)
        // Sin geo (reinicio): sin origen.
        t.afterGnss(true, false, true, false, null, null)
        assertNull(t.offset)
    }

    @Test fun forwardHeadingFromMountAndAttitude() {
        // Kart girado 30° a la izquierda del norte (hacia el oeste): rumbo 330°. Con declinación 5° E: 335°.
        val q = Quat.fromRotationVector(Vec3(0.0, 0.0, Math.toRadians(30.0)))
        assertEquals(330.0, forwardHeadingDeg(q, Vec3(1.0, 0.0, 0.0), 0.0)!!, 1e-6)
        assertEquals(335.0, forwardHeadingDeg(q, Vec3(1.0, 0.0, 0.0), 5.0)!!, 1e-6)
        // Teléfono montado de canto: adelante del kart = −Y del teléfono.
        assertEquals(330.0, forwardHeadingDeg(q * Quat.fromRotationVector(Vec3(0.0, 0.0, Math.PI / 2)),
            Vec3(0.0, -1.0, 0.0), 0.0)!!, 1e-6)
        // Adelante casi vertical: sin rumbo.
        assertNull(forwardHeadingDeg(Quat.IDENTITY, Vec3(0.0, 0.0, 1.0), 0.0))
    }
}
