package com.tisma.kart.session

import com.tisma.scanner.ins.KartSim
import com.tisma.scanner.ins.StrapdownIns
import com.tisma.scanner.ins.VehicleOptions
import com.tisma.scanner.ins.feed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SessionReplayTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun replayMatchesLiveIns() {
        val samples = KartSim(seed = 3).oval(laps = 1, speed = 15.0).take(400 * 20).toList()
        val live = StrapdownIns(vehicle = VehicleOptions())
        samples.forEach(live::feed)

        val dir = tmp.newFolder("r")
        var fixes = 0
        SessionWriter(dir).use { w ->
            for (s in samples) {
                w.imu(s.tNs, "accel", s.accel.x, s.accel.y, s.accel.z)
                w.imu(s.tNs, "gyro", s.gyro.x, s.gyro.y, s.gyro.z)
                s.gnss?.let {
                    fixes++
                    w.fix(FixRow(s.tNs, "gps", it.lat, it.lon, it.alt, it.horizAcc, null, it.speed, it.speedAcc, it.bearingDeg))
                }
            }
        }
        assertTrue(fixes > 10)
        val replay = StrapdownIns(vehicle = VehicleOptions())
        var states = 0
        SessionReplay.run(SessionReader(dir), replay) { states++ }

        val a = live.latest()!!.position; val b = replay.latest()!!.position
        assertEquals(0.0, Math.sqrt((a.x - b.x).let { it * it } + (a.y - b.y).let { it * it } + (a.z - b.z).let { it * it }), 1e-6)
        // onState sólo se llama si el INS ya tiene estado (los primeros fixes llegan antes de inicializarse).
        assertTrue("estados=$states fixes=$fixes", states > fixes / 2 && states <= fixes)
        assertTrue(a.x != 0.0 || a.y != 0.0)
    }
}
