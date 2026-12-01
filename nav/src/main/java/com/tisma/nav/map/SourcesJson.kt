package com.tisma.nav.map

import android.content.Context
import org.json.JSONObject

/** Lee assets/config/sources.json (las URLs del estilo y del relieve no van fijas en el código). */
fun loadSources(context: Context): Sources {
    val text = context.assets.open("config/sources.json").bufferedReader().use { it.readText() }
    val root = JSONObject(text)
    val terrain = root.getJSONObject("terrain")
    return Sources(
        styleUrl = root.getString("style"),
        terrainUrl = terrain.getString("url"),
        terrainEncoding = terrain.optString("encoding", "terrarium"),
        terrainTileSize = terrain.optInt("tileSize", 256),
        terrainMaxZoom = terrain.optInt("maxzoom", 14),
        routingUrl = root.optString("routing", ""),
    )
}
