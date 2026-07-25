package com.peaks.tracker.data.map

import com.peaks.tracker.BuildConfig

/**
 * Map.ir (نقشهٔ مپ) endpoints and API key.
 *
 * The key is injected at build time via [BuildConfig.MAPIR_API_KEY]
 * (gradle property / env `MAPIR_API_KEY` or `local.properties`).
 * Never hardcode a live JWT in source — it will leak in every APK.
 *
 * Register / renew keys at https://corp.map.ir
 */
object MapIrConfig {

    /**
     * Publisher API key for Map.ir basic scope.
     * Empty when not configured — callers must check [isConfigured].
     */
    val API_KEY: String
        get() = BuildConfig.MAPIR_API_KEY.trim()

    val isConfigured: Boolean
        get() = API_KEY.isNotBlank()

    const val HEADER_API_KEY = "x-api-key"

    const val BASE_URL = "https://map.ir/"

    /**
     * Raster XYZ basemap (EPSG:3857). Path uses z/x/y like OSM.
     * Docs: https://help.map.ir/documentation/tile-docs/
     */
    const val TILE_BASE =
        "https://map.ir/shiveh/xyz/1.0.0/Shiveh:Shiveh@EPSG:3857@png/"
}
