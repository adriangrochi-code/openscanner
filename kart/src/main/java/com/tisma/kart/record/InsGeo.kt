package com.tisma.kart.record

import com.tisma.scanner.ins.GeoReference
import com.tisma.scanner.ins.InsState
import com.tisma.scanner.ins.Quat
import com.tisma.scanner.ins.Vec3
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Inversa de [com.tisma.scanner.ins.StrapdownIns.enuToIns]: del marco INS (X = norte magnético, Y = oeste)
 * a (este, norte) verdaderos, con la declinación [declinationDeg] (positiva al este).
 */
fun insToEnu(p: Vec3, declinationDeg: Double): Pair<Double, Double> {
    val d = Math.toRadians(declinationDeg)
    val nMag = p.x
    val eMag = -p.y
    return Pair(eMag * cos(d) + nMag * sin(d), nMag * cos(d) - eMag * sin(d))
}

/**
 * Rumbo (grados desde el norte verdadero, sentido horario) del morro del kart: adelante del montaje
 * ([forwardBody], marco del teléfono) llevado al marco INS con [orientation], en horizontal y pasado a ENU.
 * Sólo vale con el rumbo del INS alineado. null si adelante queda casi vertical.
 */
fun forwardHeadingDeg(orientation: Quat, forwardBody: Vec3, declinationDeg: Double): Double? {
    val f = orientation.rotate(forwardBody)
    if (kotlin.math.hypot(f.x, f.y) < 0.3) return null
    val (e, n) = insToEnu(Vec3(f.x, f.y, 0.0), declinationDeg)
    return (Math.toDegrees(atan2(e, n)) + 360.0) % 360.0
}

/** Inversa de [GeoReference.toEnu] en horizontal (es lineal: la escala sale de un grado de cada eje). */
fun enuToLatLon(geo: GeoReference, e: Double, n: Double): Pair<Double, Double> {
    val mPerDegLat = geo.toEnu(geo.lat0 + 1.0, geo.lon0, geo.alt0).y
    val mPerDegLon = geo.toEnu(geo.lat0, geo.lon0 + 1.0, geo.alt0).x
    return Pair(geo.lat0 + n / mPerDegLat, geo.lon0 + e / mPerDegLon)
}

/**
 * Lat/lon de una posición del INS. En `onGnss` el INS mide `enuToIns(toEnu(fix)) + origen`, donde el origen es su
 * posición al llegar el primer fix ([InsOriginTracker]); aquí se deshace ese camino.
 */
fun insLatLon(pos: Vec3, origin: Vec3, geo: GeoReference, declinationDeg: Double): Pair<Double, Double> {
    val (e, n) = insToEnu(pos - origin, declinationDeg)
    return enuToLatLon(geo, e, n)
}

/** Giro alrededor de Z (rad) que lleva la orientación [before] a [after] (`after = qz · before`). */
fun yawBetween(before: Quat, after: Quat): Double {
    val qz = after * before.conj()
    // qz = (cos a/2, 0, 0, sin a/2) salvo signo global: el signo de w no cambia el ángulo resultante.
    val s = if (qz.w < 0) -1.0 else 1.0
    return 2 * atan2(s * qz.z, s * qz.w)
}

fun rotateZ(v: Vec3, angleRad: Double): Vec3 {
    val c = cos(angleRad); val s = sin(angleRad)
    return Vec3(c * v.x - s * v.y, s * v.x + c * v.y, v.z)
}

/**
 * Sigue el origen ENU del INS en su marco (privado en `StrapdownIns`): se ancla a la posición INS del primer fix
 * y gira con el marco cuando el INS se alinea de golpe con el rumbo GNSS (el historial gira con él, así que el giro
 * se mide entre la orientación de [InsState] antes y después). Llamar tras cada `onGnss`, bajo el cerrojo del INS.
 */
class InsOriginTracker {
    var offset: Vec3? = null
        private set

    fun afterGnss(hadGeo: Boolean, hasGeo: Boolean, wasAligned: Boolean, isAligned: Boolean,
                  before: InsState?, after: InsState?) {
        if (!hasGeo) { offset = null; return }
        if (!hadGeo) {
            // Ese mismo fix pudo además alinear: `after` ya está en el marco girado, igual que el origen.
            offset = after?.position ?: Vec3.ZERO
            return
        }
        if (!wasAligned && isAligned && before != null && after != null) {
            offset = offset?.let { rotateZ(it, yawBetween(before.orientation, after.orientation)) }
        }
    }
}
