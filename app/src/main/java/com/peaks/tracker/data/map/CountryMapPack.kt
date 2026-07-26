package com.peaks.tracker.data.map

import android.content.Context
import android.database.sqlite.SQLiteDatabase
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
        val w = (maxOf(xMin, xMax) - minOf(xMin, xMax) + 1)
        val h = (maxOf(yMin, yMax) - minOf(yMin, yMax) + 1)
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

    companion object {
        private const val AVG_TILE_BYTES = 5000L
        const val MIN_VALID_MBTILES_BYTES = 1024 * 1024 // 1 MB

        val ALL_PACKS = listOf(
            CountryMapPack(
                id = "iran",
                nameFa = "ایران",
                flagEmoji = "🇮🇷",
                description = "Complete Iran basemap with contours and POIs",
                fileName = "iran.mbtiles",
                remoteUrl = "https://peaks.doona.online/offline/iran.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 40.0,
                south = 25.0,
                east = 63.5,
                west = 44.0,
                zoomMin = 0,
                zoomMax = 15
            ),
            CountryMapPack(
                id = "turkey",
                nameFa = "ترکیه",
                flagEmoji = "🇹🇷",
                description = "Turkey topographic basemap",
                fileName = "turkey.mbtiles",
                remoteUrl = "https://peaks.doona.online/offline/turkey.mbtiles",
                regionId = "turkey",
                regionName = "Turkey",
                north = 42.5,
                south = 35.5,
                east = 45.0,
                west = 25.5,
                zoomMin = 0,
                zoomMax = 14
            ),
            CountryMapPack(
                id = "georgia",
                nameFa = "گرجستان",
                flagEmoji = "🇬🇪",
                description = "Georgia mountain basemap",
                fileName = "georgia.mbtiles",
                remoteUrl = "https://peaks.doona.online/offline/georgia.mbtiles",
                regionId = "georgia",
                regionName = "Georgia",
                north = 43.6,
                south = 41.0,
                east = 46.8,
                west = 40.0,
                zoomMin = 0,
                zoomMax = 14
            ),
            CountryMapPack(
                id = "nepal",
                nameFa = "نپال",
                flagEmoji = "🇳🇵",
                description = "Nepal Himalaya trekking basemap",
                fileName = "nepal.mbtiles",
                remoteUrl = "https://peaks.doona.online/offline/nepal.mbtiles",
                regionId = "nepal",
                regionName = "Nepal",
                north = 31.0,
                south = 26.0,
                east = 88.5,
                west = 80.0,
                zoomMin = 0,
                zoomMax = 14
            )
        )

        fun fromFile(context: Context, file: java.io.File): CountryMapPack? {
            if (file.length() < MIN_VALID_MBTILES_BYTES) return null
            val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val cursor = db.rawQuery("SELECT * FROM metadata WHERE name='name'", null)
            var name: String? = null
            if (cursor.moveToFirst()) {
                name = cursor.getString(cursor.getColumnIndexOrThrow("value"))
            }
            cursor.close()
            val cursor2 = db.rawQuery("SELECT * FROM metadata WHERE name='id'", null)
            var id: String? = null
            if (cursor2.moveToFirst()) {
                id = cursor2.getString(cursor2.getColumnIndexOrThrow("value"))
            }
            cursor2.close()
            db.close()
            return ALL_PACKS.firstOrNull { it.id == id } ?: ALL_PACKS.firstOrNull { it.fileName == file.name }
        }
    }
}