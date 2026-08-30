package com.peaks.tracker.data.model

import com.peaks.tracker.data.util.GeoUtils
import java.util.UUID

/**
 * Category for map POIs / live search filters.
 * Values are stored on [Peak.type] when known.
 */
enum class PlaceCategory(val key: String) {
    ALL("all"),
    PEAK("peak"),
    WATERFALL("waterfall"),
    LAKE("lake"),
    RECREATION("recreation"),
    HISTORIC("historic");

    companion object {
        fun fromKey(key: String?): PlaceCategory =
            values().firstOrNull { it.key.equals(key, ignoreCase = true) } ?: ALL

        /** Map OSM / Nominatim type strings onto a coarse category. */
        fun fromOsmType(type: String?, klass: String? = null): PlaceCategory {
            val t = (type ?: "").lowercase()
            val c = (klass ?: "").lowercase()
            return when {
                t in setOf("peak", "volcano", "ridge", "saddle") ||
                    c == "natural" && t in setOf("peak", "volcano") -> PEAK
                t in setOf("waterfall", "falls") -> WATERFALL
                t in setOf("lake", "reservoir", "pond", "water") ||
                    (c == "natural" && t == "water") -> LAKE
                t in setOf(
                    "attraction", "viewpoint", "picnic_site", "camp_site",
                    "tourism", "park", "nature_reserve", "recreation_ground"
                ) || c == "tourism" || c == "leisure" -> RECREATION
                t in setOf(
                    "monument", "memorial", "ruins", "archaeological_site",
                    "castle", "fort", "historic", "tomb", "wayside_shrine"
                ) || c == "historic" -> HISTORIC
                else -> PEAK // legacy default for mountain app
            }
        }
    }
}

data class Peak(
    val id: Long,
    val name: String?,
    val lat: Double,
    val lon: Double,
    val elevation: Double?,
    val type: String?,
    val wikipedia: String?,
    val wikidata: String?
) {
    val category: PlaceCategory
        get() = PlaceCategory.fromOsmType(type)
}

data class Trail(
    val id: Long,
    val name: String?,
    val points: List<GeoPoint2>,
    val highway: String? = null,
    val isHikingRoute: Boolean = false
)

data class GeoPoint2(
    val lat: Double,
    val lon: Double
)

data class Waypoint(
    val lat: Double,
    val lon: Double,
    val elevation: Double = 0.0,
    val source: String = "gps", // "gps" or "api"
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Type of media attached to a track.
 */
enum class TrackMediaType { PHOTO, VIDEO }

/**
 * A photo or video captured during track recording.
 * Stored as a file path relative to the track media directory.
 */
data class TrackMedia(
    val type: TrackMediaType,
    val path: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class Track(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Route",
    val peakName: String? = null,
    val waypoints: List<Waypoint> = emptyList(),
    val startTime: Long = System.currentTimeMillis(),
    val endTime: Long? = null,
    /** Optional suggested trail points (from OSM/OSRM) linked to a peak. */
    val trailPoints: List<GeoPoint2> = emptyList(),
    /** Media (photos/videos) captured during this track. */
    val media: List<TrackMedia> = emptyList()
) {
    val distance: Double
        get() {
            if (waypoints.size < 2) return 0.0
            var total = 0.0
            for (i in 1 until waypoints.size) {
                total += GeoUtils.haversineMeters(
                    waypoints[i - 1].lat, waypoints[i - 1].lon,
                    waypoints[i].lat, waypoints[i].lon
                )
            }
            return total
        }

    /**
     * Cumulative positive elevation change between consecutive waypoints.
     * Only counts climbs (ignores descent). Filters tiny noise under 2 m.
     */
    val elevationGain: Double
        get() {
            if (waypoints.size < 2) return 0.0
            var gain = 0.0
            for (i in 1 until waypoints.size) {
                val prevWp = waypoints[i - 1]
                val curWp = waypoints[i]
                // Count any known elev samples (incl. ≤0 MSL); skip only points with no elev data.
                if (prevWp.source == "gpx_missing_ele" || curWp.source == "gpx_missing_ele") continue
                val diff = curWp.elevation - prevWp.elevation
                if (diff > 2.0) gain += diff
            }
            return gain
        }

    val elevationLoss: Double
        get() {
            if (waypoints.size < 2) return 0.0
            var loss = 0.0
            for (i in 1 until waypoints.size) {
                val prevWp = waypoints[i - 1]
                val curWp = waypoints[i]
                if (prevWp.source == "gpx_missing_ele" || curWp.source == "gpx_missing_ele") continue
                val diff = prevWp.elevation - curWp.elevation
                if (diff > 2.0) loss += diff
            }
            return loss
        }

    val currentElevation: Double
        get() = waypoints.lastOrNull()?.elevation ?: 0.0

    val startElevation: Double
        get() = waypoints.firstOrNull()?.elevation ?: 0.0

    val duration: Long
        get() = (endTime ?: System.currentTimeMillis()) - startTime

    fun withWaypoint(wp: Waypoint): Track = copy(waypoints = waypoints + wp)
}

/** Result of live peak search with optional distance from user. */
data class SearchResult(
    val peak: Peak,
    val distanceMeters: Double? = null
)
