package com.advguard.app.ui

/** Estilos de mapa disponíveis. Nenhum precisa de chave nem de conta. */
enum class MapStyle(val label: String) {
    STREETS("Mapa"),
    TOPO("Topo"),
    SATELLITE("Satélite");

    fun next(): MapStyle = entries[(ordinal + 1) % entries.size]
}

object MapStyleSources {
    /** Mapa vetorial OpenStreetMap servido pelo OpenFreeMap (gratuito, sem chave). */
    const val STREETS_URL = "https://tiles.openfreemap.org/styles/liberty"

    /** Mapa topográfico com curvas de nível e caminhos de terra (OpenTopoMap). */
    val TOPO_JSON = rasterStyle(
        tiles = listOf(
            "https://a.tile.opentopomap.org/{z}/{x}/{y}.png",
            "https://b.tile.opentopomap.org/{z}/{x}/{y}.png",
            "https://c.tile.opentopomap.org/{z}/{x}/{y}.png",
        ),
        maxZoom = 17,
        attribution = "© OpenStreetMap contributors, SRTM | © OpenTopoMap (CC-BY-SA)",
    )

    /** Imagem de satélite (Esri World Imagery). */
    val SATELLITE_JSON = rasterStyle(
        tiles = listOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"),
        maxZoom = 19,
        attribution = "Imagens © Esri, Maxar, Earthstar Geographics",
    )

    private fun rasterStyle(tiles: List<String>, maxZoom: Int, attribution: String): String {
        val tileArray = tiles.joinToString(",") { "\"$it\"" }
        return """
            {
              "version": 8,
              "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
              "sources": {
                "raster": {
                  "type": "raster",
                  "tiles": [$tileArray],
                  "tileSize": 256,
                  "maxzoom": $maxZoom,
                  "attribution": "$attribution"
                }
              },
              "layers": [ { "id": "raster", "type": "raster", "source": "raster" } ]
            }
        """.trimIndent()
    }
}
