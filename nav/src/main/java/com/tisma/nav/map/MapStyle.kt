package com.tisma.nav.map

/** Ajustes del mapa que se pueden cambiar sin recargarlo. */
data class MapSettings(
    val exaggeration: Double = 1.3,
    val maxPitch: Double = 70.0,
    val buildings3d: Boolean = true,
    val showFps: Boolean = true,
)

/** URLs de assets/config/sources.json. El relieve es terrarium de 256 px hasta el zoom 15. */
data class Sources(
    val styleUrl: String,
    val terrainUrl: String,
    val terrainEncoding: String = "terrarium",
    val terrainTileSize: Int = 256,
    val terrainMaxZoom: Int = 15,
)

/** Arma los objetos JSON que recibe map.js. Sin dependencias de Android, para probarlo en la JVM. */
object MapStyle {
    /** Objeto de `init(cfg)` en map.js. */
    fun initJson(sources: Sources, settings: MapSettings): String = buildString {
        append('{')
        append("\"styleUrl\":").append(str(sources.styleUrl)).append(',')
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
        "\"maxPitch\":${num(s.maxPitch)},\"buildings3d\":${s.buildings3d},\"showFps\":${s.showFps}"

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
