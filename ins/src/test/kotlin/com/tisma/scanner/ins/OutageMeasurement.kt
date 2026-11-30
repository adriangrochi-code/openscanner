package com.tisma.scanner.ins
import org.junit.Ignore
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
/**
 * Mediciones (no pruebas): errores con cortes de GNSS y error de rumbo con GNSS retrasado en
 * varios circuitos. Tarda; se lanza a mano quitando @Ignore:
 *   ./gradlew --no-daemon :ins:test --tests '*OutageMeasurement*' -i | grep -E 'MEAS|LAT'
 * MEAS: circuito, montaje, semilla, corte (s), restricción, error final horizontal y vertical,
 * deriva horizontal durante el corte (total, a lo largo y a través de la trayectoria) y vertical.
 * LAT: circuito, semilla, error de rumbo máximo en rectas y en todo (grados) tras 30 s.
 */
@Ignore("medición manual")
class OutageMeasurement {
    private val rotated = Quat.fromRotationVector(Vec3(0.0, 0.0, Math.toRadians(40.0))) *
        Quat.fromRotationVector(Vec3(Math.PI / 2, 0.0, 0.0)) * Quat.fromRotationVector(Vec3(0.0, Math.toRadians(70.0), 0.0))
    private val noC = VehicleOptions(lateralSigma = Double.POSITIVE_INFINITY, verticalSigma = Double.POSITIVE_INFINITY)
    private fun sim(sc: String, seed: Int, mount: Quat, vib: Double, bias: Vec3, lat: Double = 0.0): List<SimSample> = when (sc) {
        "oval-r30" -> KartSim(seed = seed, mount = mount, vibrationStd = vib, accelBias = bias, gnssLatencyS = lat).oval(7, 20.0)
        "oval-r20" -> KartSim(seed = seed, mount = mount, vibrationStd = vib, accelBias = bias, gnssLatencyS = lat, radius = 20.0).oval(8, 20.0)
        "oval-r20-slip3" -> KartSim(seed = seed, mount = mount, vibrationStd = vib, accelBias = bias, gnssLatencyS = lat, radius = 20.0, slipDeg = 3.0).oval(8, 20.0)
        else -> KartSim(seed = seed, mount = mount, vibrationStd = vib, accelBias = bias, gnssLatencyS = lat).track(6)
    }.toList()
    @Test fun outages() {
        val bias = Vec3(0.05, -0.04, 0.03)
        for (sc in listOf("oval-r30", "oval-r20", "oval-r20-slip3", "track")) for (mountName in listOf("identity", "rotated")) for (seed in listOf(11, 12)) {
            val samples = sim(sc, seed, if (mountName == "rotated") rotated else Quat.IDENTITY, 1.5, bias)
            for (out in listOf(10, 20, 30, 60)) for (c in listOf(true, false)) {
                val cut = samples.last().tNs - out * 1_000_000_000L
                val ins = StrapdownIns(vehicle = if (c) VehicleOptions() else noC)
                var e0: Vec3? = null
                for (s in samples) {
                    ins.feed(if (s.tNs >= cut) s.copy(gnss = null) else s)
                    if (e0 == null && s.tNs >= cut) e0 = ins.latest()!!.position - s.truePos
                }
                val last = samples.last()
                val e = ins.latest()!!.position - last.truePos
                val d = e - e0!!
                val dir = last.trueVel.normalized()
                val along = d.x * dir.x + d.y * dir.y
                val cross = -d.x * dir.y + d.y * dir.x
                println(String.format("MEAS\t%s\t%s\t%d\t%d\t%s\t%.2f\t%.2f\t%.2f\t%.2f\t%.2f\t%.2f\t%s", sc, mountName, seed, out,
                    if (c) "with" else "without", hypot(e.x, e.y), abs(e.z), hypot(d.x, d.y), along, cross, d.z, ins.headingAligned))
            }
        }
    }
    private fun hErr(ins: Quat, truth: Quat): Double { val d = (ins * truth.conj()).rotate(Vec3(1.0, 0.0, 0.0)); return Math.toDegrees(atan2(d.y, d.x)) }
    @Test fun latency() {
        for (sc in listOf("oval-r30", "oval-r20", "oval-r20-slip3", "track")) for (seed in listOf(21, 31)) {
            val samples = sim(sc, seed, Quat.IDENTITY, 0.5, Vec3.ZERO, 0.15)
            val ins = StrapdownIns(vehicle = VehicleOptions())
            val after = samples.first().tNs + 30_000_000_000L
            var ms = 0.0; var ma = 0.0
            for (s in samples) { ins.feed(s); if (s.tNs >= after) { val e = abs(hErr(ins.filter.q, s.trueOrientation)); ma = maxOf(ma, e); if (s.trueYawRate == 0.0) ms = maxOf(ms, e) } }
            println(String.format("LAT\t%s\t%d\t%.2f\t%.2f", sc, seed, ms, ma))
        }
    }
}
