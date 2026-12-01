package com.tisma.nav.map

/**
 * Decide si la ruta, la flecha o el destino cambiaron antes de mandarlos a map.js: cada setData de
 * MapLibre vuelve a cortar la GeoJSON en teselas en el worker y rehace todo el dibujo, así que sólo
 * se manda lo que cambió (no en cada fijo). La clave es barata: largo y puntas de la línea, la flecha
 * y su rumbo. [reset] al cargar un mapa nuevo o borrar la ruta.
 */
class RouteDrawGate {
    private data class RouteKey(val size: Int, val first: LatLon?, val last: LatLon?, val arrow: LatLon?, val bearing: Double?)

    private var route: RouteKey? = null
    private var destSent = false
    private var dest: LatLon? = null

    fun routeChanged(coords: List<LatLon>, arrow: LatLon?, bearingDeg: Double?): Boolean {
        val k = RouteKey(coords.size, coords.firstOrNull(), coords.lastOrNull(), arrow, bearingDeg)
        if (k == route) return false
        route = k
        return true
    }

    fun destChanged(p: LatLon?): Boolean {
        if (destSent && p == dest) return false
        destSent = true
        dest = p
        return true
    }

    fun reset() {
        route = null
        destSent = false
        dest = null
    }
}
