package com.tisma.nav.map

/** Ajustes del mapa que se pueden cambiar sin recargarlo. */
data class MapSettings(
    val exaggeration: Double = 1.3,
    val maxPitch: Double = 70.0,
    val buildings3d: Boolean = true,
    val showFps: Boolean = true,
    /** Tope de píxeles del lienzo por píxel CSS (map.js usa el menor entre este y el del teléfono). */
    val pixelRatio: Double = 2.0,
    /** Auto 3D (three.js) en la posición del GPS; sin él no se carga three.js. */
    val car3d: Boolean = true,
)

/** URLs de assets/config/sources.json. El relieve es terrarium de 256 px hasta el zoom 14 (MapLibre exige que el zoom máximo del relieve del terreno no pase del de la fuente). */
data class Sources(
    val styleUrl: String,
    val terrainUrl: String,
    val terrainEncoding: String = "terrarium",
    val terrainTileSize: Int = 256,
    val terrainMaxZoom: Int = 14,
    /** Base del servicio de rutas OSRM (termina en "/"); vacía si no hay ruteo. */
    val routingUrl: String = "",
)

/** Punto geográfico en grados. */
data class LatLon(val lat: Double, val lon: Double)

/** Arma los objetos JSON que recibe map.js. Sin dependencias de Android, para probarlo en la JVM. */
object MapStyle {
    /** Objeto de `init(cfg)` en map.js; `center` es la cámara inicial (MapLibre la quiere [lon, lat]). */
    fun initJson(sources: Sources, settings: MapSettings, center: LatLon): String = buildString {
        append('{')
        append("\"styleUrl\":").append(str(sources.styleUrl)).append(',')
        append("\"center\":[").append(num(center.lon)).append(',').append(num(center.lat)).append("],")
        append("\"terrain\":{")
        append("\"url\":").append(str(sources.terrainUrl)).append(',')
        append("\"encoding\":").append(str(sources.terrainEncoding)).append(',')
        append("\"tileSize\":").append(sources.terrainTileSize).append(',')
        append("\"maxzoom\":").append(sources.terrainMaxZoom).append(',')
        append("\"exaggeration\":").append(num(settings.exaggeration))
        append("},")
        append(settingsFields(settings))
        append('}')
    }

    /** Objeto de `applySettings(s)` en map.js. */
    fun settingsJson(settings: MapSettings): String =
        "{\"exaggeration\":${num(settings.exaggeration)}," + settingsFields(settings) + "}"

    private fun settingsFields(s: MapSettings): String =
        "\"maxPitch\":${num(s.maxPitch)},\"buildings3d\":${s.buildings3d},\"showFps\":${s.showFps},\"pixelRatio\":${num(s.pixelRatio)},\"car3d\":${s.car3d}"

    /** Número JSON: los enteros sin ".0" (70 y no 70.0). */
    internal fun num(d: Double): String {
        require(d.isFinite()) { "número no finito: $d" }
        return if (d == Math.rint(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()
    }

    /** Cadena JSON con comillas, barras y caracteres de control escapados. */
    internal fun str(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' || c == ' ' || c == ' ' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}
