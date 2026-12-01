package com.tisma.nav.route

import com.tisma.nav.map.LatLon
import kotlin.math.cos

/** Próxima maniobra (índice en [Route.steps]) y metros que faltan hasta ella por la ruta. */
data class Progress(val stepIndex: Int, val distanceM: Double)

/**
 * Avance sobre una ruta: proyecta la posición sobre el tramo más cercano y mide por la ruta hasta
 * la próxima maniobra. Puro, para probarlo en la JVM.
 */
class RouteProgress(private val route: Route) {
    // Metros acumulados desde el inicio hasta cada vértice.
    private val cum: DoubleArray = DoubleArray(route.coords.size).also { c ->
        for (i in 1 until c.size) c[i] = c[i - 1] + Geo.distance(route.coords[i - 1], route.coords[i])
    }

    // Metros desde el inicio hasta cada maniobra (su lugar proyectado sobre la ruta).
    private val stepAt: DoubleArray = DoubleArray(route.steps.size) { along(route.steps[it].location) }

    fun at(pos: LatLon): Progress {
        val here = along(pos)
        val last = route.steps.lastIndex
        if (last < 0) return Progress(0, (cum.lastOrNull() ?: 0.0) - here)
        // La salida (paso 0) ya ocurrió; la próxima es la primera que queda por delante.
        val next = (1..last).firstOrNull { stepAt[it] > here + PASSED_M } ?: last
        return Progress(next, (stepAt[next] - here).coerceAtLeast(0.0))
    }

    /** Metros desde el inicio de la ruta hasta la proyección de `p` sobre el tramo más cercano. */
    private fun along(p: LatLon): Double {
        val c = route.coords
        if (c.size < 2) return 0.0
        val kx = M_PER_DEG * cos(Math.toRadians(p.lat))
        var best = Double.MAX_VALUE
        var result = 0.0
        for (i in 0 until c.size - 1) {
            val ax = (c[i].lon - p.lon) * kx
            val ay = (c[i].lat - p.lat) * M_PER_DEG
            val dx = (c[i + 1].lon - c[i].lon) * kx
            val dy = (c[i + 1].lat - c[i].lat) * M_PER_DEG
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val x = ax + t * dx
            val y = ay + t * dy
            val d2 = x * x + y * y
            if (d2 < best) {
                best = d2
                result = cum[i] + t * (cum[i + 1] - cum[i])
            }
        }
        return result
    }

    private companion object {
        const val M_PER_DEG = 111_195.0

        /** Una maniobra a menos de esto por detrás o por delante se da por hecha. */
        const val PASSED_M = 5.0
    }
}
