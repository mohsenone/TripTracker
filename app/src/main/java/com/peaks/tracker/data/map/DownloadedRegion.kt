package com.peaks.tracker.data.map

import java.util.UUID

/**
 * Represents a downloaded region (either a country pack or a custom area).
 */
data class DownloadedRegion(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusMeters: Double,
    val zoomMin: Int,
    val zoomMax: Int,
    val tileCount: Int,
    val sizeBytes: Long,
    val downloadedAt: Long = System.currentTimeMillis(),
    /** When set, this region is a full country pack */
    val countryId: String? = null,
    /** Kind of region: COUNTRY_PACK, TILE_CACHE, or custom */
    val kind: String = "CUSTOM"
)