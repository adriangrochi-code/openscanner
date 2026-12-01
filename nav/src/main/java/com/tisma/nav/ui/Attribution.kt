package com.tisma.nav.ui

/**
 * Atribución que exigen los datos y servicios, siempre visible sobre el mapa. Con una ruta en
 * pantalla se agrega el servicio de rutas (política de routing.openstreetmap.de, de FOSSGIS) y el
 * enlace para corregir el mapa.
 */
object Attribution {
    private const val BASE = "© OpenStreetMap contributors · © OpenMapTiles · OpenFreeMap · Mapzen/AWS Terrain Tiles"
    private const val ROUTING = " · Rutas: OSRM/FOSSGIS"

    /** Abre la página de derechos de autor de OSM. */
    const val URL = "https://www.openstreetmap.org/copyright"

    /** «Corregí el mapa»: lo pide la política del servidor de rutas mientras se muestra una ruta. */
    const val FIX_THE_MAP_URL = "https://www.openstreetmap.org/fixthemap"

    fun text(routing: Boolean): String = if (routing) BASE + ROUTING else BASE
}
