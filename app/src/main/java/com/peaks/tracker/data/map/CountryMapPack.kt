package com.peaks.tracker.data.map

import java.util.UUID

/**
 * Downloadable country basemap. Real offline = tile cache for [bounding box] + zoom range.
 * Tiny bundled MBTiles (< [MIN_VALID_MBTILES_BYTES]) are demo stubs and are ignored.
 */
data class CountryMapPack(
    val id: String,
    val nameFa: String,
    val flagEmoji: String,
    val description: String,
    val fileName: String,
    val assetPath: String? = null,
    val remoteUrl: String? = null,
    /** Group key for hierarchical UI (e.g. "iran", "turkey"). */
    val regionId: String = "other",
    val regionName: String = "Other",
    /** North, south, east, west (WGS84) for full-country tile download */
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double,
    val zoomMin: Int,
    val zoomMax: Int,
    val available: Boolean = true
) {
    fun estimateTileCount(): Int {
        var total = 0
        for (z in zoomMin..zoomMax) {
            total += tilesForZoom(z)
        }
        return total
    }

    fun estimateSizeBytes(): Long = estimateTileCount() * AVG_TILE_BYTES

    fun sizeHintFa(): String {
        val mb = estimateSizeBytes() / (1024.0 * 1024.0)
        return when {
            mb >= 1024 -> String.format(java.util.Locale.US, "~%.1f GB · zoom %d–%d", mb / 1024.0, zoomMin, zoomMax)
            else -> String.format(java.util.Locale.US, "~%.0f MB · zoom %d–%d · Wi‑Fi recommended", mb, zoomMin, zoomMax)
        }
    }

    private fun tilesForZoom(z: Int): Int {
        val n = 1 shl z
        val xMin = lonToTileX(west, z).coerceIn(0, n - 1)
        val xMax = lonToTileX(east, z).coerceIn(0, n - 1)
        val yMin = latToTileY(north, z).coerceIn(0, n - 1)
        val yMax = latToTileY(south, z).coerceIn(0, n - 1)
        val w = (max(xMin, xMax) - min(xMin, xMax) + 1)
        val h = (max(yMin, yMax) - min(yMin, yMax) + 1)
        return w * h
    }

    private fun lonToTileX(lon: Double, z: Int): Int {
        val n = 1 shl z
        return (((lon + 180.0) / 360.0) * n).toInt()
    }

    private fun latToTileY(lat: Double, z: Int): Int {
        val n = 1 shl z
        val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        val y = (1.0 - Math.log(Math.tan(latRad) + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * n
        return y.toInt()
    }
}