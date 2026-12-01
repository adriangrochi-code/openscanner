package com.tisma.nav.route

import com.tisma.nav.map.LatLon
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Un paso de la ruta (maniobra de OSRM). `maneuverType` y `modifier` son los de OSRM ("turn",
 * "right", ...); `location` es dónde ocurre la maniobra. `exit` es la salida de la rotonda y
 * `bearingAfter` el rumbo al salir de la maniobra (orienta la flecha), cuando OSRM los da.
 */
data class Step(
    val maneuverType: String,
    val modifier: String?,
    val name: String,
    val distanceM: Double,
    val location: LatLon,
    val exit: Int? = null,
    val bearingAfter: Double? = null,
)

data class Route(val coords: List<LatLon>, val distanceM: Double, val durationS: Double, val steps: List<Step>)

/** Lee la respuesta de OSRM pedida con `overview=full&geometries=geojson&steps=true`. */
object RouteParse {
    /** null si no es JSON, si OSRM no dio "Ok" o si falta la geometría. */
    fun fromOsrm(json: String): Route? = try {
        parse(MiniJson.parse(json))
    } catch (e: RuntimeException) {
        null
    }

    private fun parse(root: Any?): Route? {
        val r = root as? Map<*, *> ?: return null
        if (r["code"] != "Ok") return null
        val route = (r["routes"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: return null
        val coords = lonLatList((route["geometry"] as? Map<*, *>)?.get("coordinates")) ?: return null
        if (coords.size < 2) return null
        val steps = (route["legs"] as? List<*>).orEmpty().flatMap { leg ->
            ((leg as? Map<*, *>)?.get("steps") as? List<*>).orEmpty().mapNotNull { step(it as? Map<*, *>) }
        }
        return Route(coords, num(route["distance"]) ?: 0.0, num(route["duration"]) ?: 0.0, steps)
    }

    private fun step(s: Map<*, *>?): Step? {
        val m = s?.get("maneuver") as? Map<*, *> ?: return null
        val loc = lonLat(m["location"]) ?: return null
        return Step(
            maneuverType = m["type"] as? String ?: return null,
            modifier = m["modifier"] as? String,
            name = s["name"] as? String ?: "",
            distanceM = num(s["distance"]) ?: 0.0,
            location = loc,
            exit = num(m["exit"])?.toInt(),
            bearingAfter = num(m["bearing_after"]),
        )
    }

    private fun num(v: Any?): Double? = (v as? Number)?.toDouble()

    /** GeoJSON es [lon, lat]. */
    private fun lonLat(v: Any?): LatLon? {
        val l = v as? List<*> ?: return null
        val lon = num(l.getOrNull(0)) ?: return null
        val lat = num(l.getOrNull(1)) ?: return null
        return LatLon(lat, lon)
    }

    private fun lonLatList(v: Any?): List<LatLon>? = (v as? List<*>)?.map { lonLat(it) ?: return null }
}

/** Cuentas de distancia para tramos cortos (proyección plana local; error despreciable a < 1 km). */
object Geo {
    private const val M_PER_DEG = 111_195.0

    /** Distancia en metros de `p` a la polilínea `line`. */
    fun distanceToLine(p: LatLon, line: List<LatLon>): Double {
        if (line.isEmpty()) return Double.MAX_VALUE
        if (line.size == 1) return distance(p, line[0])
        var best = Double.MAX_VALUE
        for (i in 0 until line.size - 1) best = minOf(best, distanceToSegment(p, line[i], line[i + 1]))
        return best
    }

    fun distance(a: LatLon, b: LatLon): Double {
        val kx = M_PER_DEG * cos(Math.toRadians((a.lat + b.lat) / 2))
        val dx = (b.lon - a.lon) * kx
        val dy = (b.lat - a.lat) * M_PER_DEG
        return sqrt(dx * dx + dy * dy)
    }

    private fun distanceToSegment(p: LatLon, a: LatLon, b: LatLon): Double {
        val kx = M_PER_DEG * cos(Math.toRadians(p.lat))
        val ax = (a.lon - p.lon) * kx
        val ay = (a.lat - p.lat) * M_PER_DEG
        val bx = (b.lon - p.lon) * kx
        val by = (b.lat - p.lat) * M_PER_DEG
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        val x = ax + t * dx
        val y = ay + t * dy
        return sqrt(x * x + y * y)
    }
}
