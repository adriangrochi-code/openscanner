package com.tisma.kart.session

import com.tisma.scanner.ins.InsState
import com.tisma.scanner.ins.StrapdownIns
import com.tisma.scanner.ins.Vec3

/** Reproduce una sesión grabada por un INS nuevo (para re-sintonizarlo en casa). */
object SessionReplay {
    /** Precisión horizontal cuando el fix no la trae: "desconocida" (0 sería "perfecta"). */
    private const val UNKNOWN_ACC_M = 1000.0

    /**
     * Mezcla imu y fixes por `t_ns` (con el mismo instante, primero el imu, como en vivo) y los
     * entrega al INS. Tras cada fix llama a `onState` con el último estado del INS, si existe.
     */
    fun run(reader: SessionReader, ins: StrapdownIns, onState: (InsState) -> Unit = {}) {
        val imu = reader.imu().iterator()
        val fixes = reader.fixes().iterator()
        var nextImu = if (imu.hasNext()) imu.next() else null
        var nextFix = if (fixes.hasNext()) fixes.next() else null
        while (nextImu != null || nextFix != null) {
            val i = nextImu
            val f = nextFix
            if (i != null && (f == null || i.tNs <= f.tNs)) {
                val v = Vec3(i.x, i.y, i.z)
                when (i.type) {
                    "accel" -> ins.onAccel(i.tNs, v)
                    "gyro" -> ins.onGyro(i.tNs, v)
                    "mag" -> ins.onMag(i.tNs, v)
                }
                nextImu = if (imu.hasNext()) imu.next() else null
            } else if (f != null) {
                ins.onGnss(f.lat, f.lon, f.altM ?: 0.0, f.hAccM ?: UNKNOWN_ACC_M, f.vAccM, f.speedMps, f.bearingDeg, f.speedAccMps)
                ins.latest()?.let(onState)
                nextFix = if (fixes.hasNext()) fixes.next() else null
            }
        }
    }
}
