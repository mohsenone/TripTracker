package com.peaks.tracker.data.map

import android.content.Context
import android.database.sqlite.SQLiteDatabase

/**
 * Downloadable offline map pack — plain HTTP file URL with Range/resume support.
 *
 * Sources: OpenAndroMaps free maps (mapsforge .map inside ZIP) hosted on GWDG FTP.
 * Accept-Ranges: bytes is supported so pause/resume works on normal servers.
 */
data class CountryMapPack(
    val id: String,
    val nameFa: String,
    val flagEmoji: String,
    val description: String,
    val fileName: String,
    /** Direct download URL (ZIP or MBTiles). Must support HTTP Range for resume. */
    val remoteUrl: String,
    val regionId: String = "other",
    val regionName: String = "Other",
    /** Approximate / declared size for UI (bytes). Prefer Content-Length when known. */
    val declaredSizeBytes: Long = 0L,
    val north: Double = 0.0,
    val south: Double = 0.0,
    val east: Double = 0.0,
    val west: Double = 0.0,
    val zoomMin: Int = 0,
    val zoomMax: Int = 17,
    val available: Boolean = true
) {
    fun estimateTileCount(): Int = 0

    fun estimateSizeBytes(): Long = declaredSizeBytes

    fun sizeHintFa(): String {
        val b = declaredSizeBytes
        if (b <= 0L) return "Wi‑Fi recommended · resumable"
        val mb = b / (1024.0 * 1024.0)
        return when {
            mb >= 1024 -> String.format(java.util.Locale.US, "~%.1f GB · resumable", mb / 1024.0)
            else -> String.format(java.util.Locale.US, "~%.0f MB · resumable · Wi‑Fi recommended", mb)
        }
    }

    companion object {
        const val MIN_VALID_MBTILES_BYTES = 1024 * 1024 // 1 MB
        const val MIN_VALID_MAP_BYTES = 5 * 1024 * 1024 // 5 MB mapsforge

        private const val OAM_V5 = "https://ftp.gwdg.de/pub/misc/openstreetmap/openandromaps/mapsV5"

        val ALL_PACKS = listOf(
            // ── Iran ─────────────────────────────────────────────────────
            CountryMapPack(
                id = "iran",
                nameFa = "ایران (کامل)",
                flagEmoji = "🇮🇷",
                description = "Full Iran offline map · OpenAndroMaps",
                fileName = "Iran.zip",
                remoteUrl = "$OAM_V5/asia/Iran.zip",
                regionId = "iran",
                regionName = "Iran",
                declaredSizeBytes = 1_056_583_494L,
                north = 40.0, south = 25.0, east = 63.5, west = 44.0
            ),
            // ── Turkey ───────────────────────────────────────────────────
            CountryMapPack(
                id = "turkey",
                nameFa = "ترکیه",
                flagEmoji = "🇹🇷",
                description = "Turkey offline map · OpenAndroMaps",
                fileName = "Turkey.zip",
                remoteUrl = "$OAM_V5/europe/Turkey.zip",
                regionId = "turkey",
                regionName = "Turkey",
                declaredSizeBytes = 1_201_309_088L,
                north = 42.5, south = 35.5, east = 45.0, west = 25.5
            ),
            // ── Neighbors / hiking regions ───────────────────────────────
            CountryMapPack(
                id = "georgia",
                nameFa = "گرجستان",
                flagEmoji = "🇬🇪",
                description = "Georgia offline map",
                fileName = "Georgia.zip",
                remoteUrl = "$OAM_V5/asia/Georgia.zip",
                regionId = "georgia",
                regionName = "Georgia",
                declaredSizeBytes = 497_220_648L,
                north = 43.6, south = 41.0, east = 46.8, west = 40.0
            ),
            CountryMapPack(
                id = "nepal",
                nameFa = "نپال",
                flagEmoji = "🇳🇵",
                description = "Nepal Himalaya offline map",
                fileName = "Nepal.zip",
                remoteUrl = "$OAM_V5/asia/Nepal.zip",
                regionId = "nepal",
                regionName = "Nepal",
                declaredSizeBytes = 618_697_161L,
                north = 31.0, south = 26.0, east = 88.5, west = 80.0
            ),
            CountryMapPack(
                id = "pakistan",
                nameFa = "پاکستان",
                flagEmoji = "🇵🇰",
                description = "Pakistan offline map",
                fileName = "Pakistan.zip",
                remoteUrl = "$OAM_V5/asia/Pakistan.zip",
                regionId = "pakistan",
                regionName = "Pakistan",
                declaredSizeBytes = 1_042_116_349L,
                north = 37.0, south = 23.5, east = 77.0, west = 60.5
            ),
            CountryMapPack(
                id = "afghanistan",
                nameFa = "افغانستان",
                flagEmoji = "🇦🇫",
                description = "Afghanistan offline map",
                fileName = "Afghanistan.zip",
                remoteUrl = "$OAM_V5/asia/Afghanistan.zip",
                regionId = "afghanistan",
                regionName = "Afghanistan",
                declaredSizeBytes = 916_031_847L,
                north = 38.5, south = 29.0, east = 75.0, west = 60.5
            ),
            CountryMapPack(
                id = "iraq",
                nameFa = "عراق",
                flagEmoji = "🇮🇶",
                description = "Iraq offline map",
                fileName = "Iraq.zip",
                remoteUrl = "$OAM_V5/asia/Iraq.zip",
                regionId = "iraq",
                regionName = "Iraq",
                declaredSizeBytes = 218_042_177L,
                north = 37.5, south = 29.0, east = 49.0, west = 38.5
            ),
            CountryMapPack(
                id = "arab_peninsular",
                nameFa = "شبه‌جزیره عرب",
                flagEmoji = "🇸🇦",
                description = "Arabian Peninsula offline map (~1.2 GB)",
                fileName = "Arab-Peninsular.zip",
                remoteUrl = "$OAM_V5/asia/Arab-Peninsular.zip",
                regionId = "arab",
                regionName = "Arabian Peninsula",
                declaredSizeBytes = 1_227_769_270L,
                north = 32.5, south = 12.0, east = 60.0, west = 32.0
            ),
            // ── Europe / mountains ───────────────────────────────────────
            CountryMapPack(
                id = "alps",
                nameFa = "آلپ (کامل)",
                flagEmoji = "🏔️",
                description = "Full Alps offline map · ~2.9 GB",
                fileName = "Alps.zip",
                remoteUrl = "$OAM_V5/europe/Alps.zip",
                regionId = "alps",
                regionName = "Alps",
                declaredSizeBytes = 2_924_529_692L,
                north = 48.5, south = 43.5, east = 16.5, west = 5.0
            ),
            CountryMapPack(
                id = "alps_east",
                nameFa = "آلپ شرقی",
                flagEmoji = "🏔️",
                description = "Eastern Alps · ~1.5 GB",
                fileName = "Alps-East.zip",
                remoteUrl = "$OAM_V5/europe/Alps-East.zip",
                regionId = "alps",
                regionName = "Alps",
                declaredSizeBytes = 1_480_866_246L,
                north = 48.5, south = 45.5, east = 16.5, west = 10.0
            ),
            CountryMapPack(
                id = "alps_west",
                nameFa = "آلپ غربی",
                flagEmoji = "🏔️",
                description = "Western Alps · ~1.5 GB",
                fileName = "Alps-West.zip",
                remoteUrl = "$OAM_V5/europe/Alps-West.zip",
                regionId = "alps",
                regionName = "Alps",
                declaredSizeBytes = 1_509_755_669L,
                north = 47.0, south = 43.5, east = 10.0, west = 5.0
            ),
            CountryMapPack(
                id = "greece",
                nameFa = "یونان",
                flagEmoji = "🇬🇷",
                description = "Greece offline map",
                fileName = "Greece.zip",
                remoteUrl = "https://ftp.gwdg.de/pub/misc/openstreetmap/openandromaps/mapsV4/europe/Greece.zip",
                regionId = "greece",
                regionName = "Greece",
                declaredSizeBytes = 402_980_094L,
                north = 41.8, south = 34.8, east = 29.7, west = 19.3
            ),
            CountryMapPack(
                id = "france_south",
                nameFa = "فرانسه جنوبی",
                flagEmoji = "🇫🇷",
                description = "Southern France · ~2.0 GB",
                fileName = "France-South.zip",
                remoteUrl = "$OAM_V5/europe/France-South.zip",
                regionId = "france",
                regionName = "France",
                declaredSizeBytes = 2_010_057_478L,
                north = 47.0, south = 42.0, east = 8.0, west = -2.0
            ),
            CountryMapPack(
                id = "france_north",
                nameFa = "فرانسه شمالی",
                flagEmoji = "🇫🇷",
                description = "Northern France · ~1.8 GB",
                fileName = "France-North.zip",
                remoteUrl = "$OAM_V5/europe/France-North.zip",
                regionId = "france",
                regionName = "France",
                declaredSizeBytes = 1_763_491_092L,
                north = 51.2, south = 46.5, east = 8.5, west = -5.5
            ),
            // ── More Asia hiking ─────────────────────────────────────────
            CountryMapPack(
                id = "japan",
                nameFa = "ژاپن",
                flagEmoji = "🇯🇵",
                description = "Japan offline map · ~1.6 GB",
                fileName = "Japan.zip",
                remoteUrl = "$OAM_V5/asia/Japan.zip",
                regionId = "japan",
                regionName = "Japan",
                declaredSizeBytes = 1_582_178_722L,
                north = 45.6, south = 24.0, east = 146.0, west = 122.9
            ),
            CountryMapPack(
                id = "india_nw",
                nameFa = "هند شمال‌غربی",
                flagEmoji = "🇮🇳",
                description = "India North-West · Himalaya side · ~1.1 GB",
                fileName = "India-North-West.zip",
                remoteUrl = "$OAM_V5/asia/India-North-West.zip",
                regionId = "india",
                regionName = "India",
                declaredSizeBytes = 1_104_556_182L,
                north = 35.5, south = 20.0, east = 80.0, west = 68.0
            ),
            CountryMapPack(
                id = "tibet",
                nameFa = "تبت",
                flagEmoji = "🏔️",
                description = "Tibet plateau · ~1.3 GB",
                fileName = "Tibet.zip",
                remoteUrl = "$OAM_V5/asia/Tibet.zip",
                regionId = "tibet",
                regionName = "Tibet",
                declaredSizeBytes = 1_297_191_102L,
                north = 36.5, south = 27.0, east = 99.0, west = 78.0
            ),
            CountryMapPack(
                id = "mongolia",
                nameFa = "مغولستان",
                flagEmoji = "🇲🇳",
                description = "Mongolia offline map · ~0.8 GB",
                fileName = "Mongolia.zip",
                remoteUrl = "$OAM_V5/asia/Mongolia.zip",
                regionId = "mongolia",
                regionName = "Mongolia",
                declaredSizeBytes = 814_229_787L,
                north = 52.2, south = 41.5, east = 120.0, west = 87.5
            ),
            CountryMapPack(
                id = "kazakhstan",
                nameFa = "قزاقستان",
                flagEmoji = "🇰🇿",
                description = "Kazakhstan offline map · ~0.9 GB",
                fileName = "Kazakhstan.zip",
                remoteUrl = "$OAM_V5/asia/Kazakhstan.zip",
                regionId = "kazakhstan",
                regionName = "Kazakhstan",
                declaredSizeBytes = 857_619_184L,
                north = 55.5, south = 40.5, east = 87.5, west = 46.5
            ),
            CountryMapPack(
                id = "thailand",
                nameFa = "تایلند",
                flagEmoji = "🇹🇭",
                description = "Thailand offline map · ~1.4 GB",
                fileName = "Thailand.zip",
                remoteUrl = "$OAM_V5/asia/Thailand.zip",
                regionId = "thailand",
                regionName = "Thailand",
                declaredSizeBytes = 1_441_081_328L,
                north = 20.5, south = 5.5, east = 105.7, west = 97.3
            )
        )

        fun fromFile(context: Context, file: java.io.File): CountryMapPack? {
            // Match by filename first (zip extracts or mbtiles)
            val byName = ALL_PACKS.firstOrNull {
                it.fileName.equals(file.name, true) ||
                    it.fileName.removeSuffix(".zip").equals(file.nameWithoutExtension, true) ||
                    it.id.equals(file.nameWithoutExtension, true)
            }
            if (byName != null) return byName

            if (file.extension.equals("mbtiles", true) &&
                file.length() >= MIN_VALID_MBTILES_BYTES
            ) {
                return try {
                    val db = SQLiteDatabase.openDatabase(
                        file.absolutePath, null, SQLiteDatabase.OPEN_READONLY
                    )
                    var id: String? = null
                    db.rawQuery("SELECT value FROM metadata WHERE name='id'", null).use { c ->
                        if (c.moveToFirst()) id = c.getString(0)
                    }
                    db.close()
                    ALL_PACKS.firstOrNull { it.id == id }
                        ?: ALL_PACKS.firstOrNull { it.fileName == file.name }
                } catch (_: Exception) {
                    null
                }
            }
            return null
        }
    }
}
