package com.peaks.tracker.data.model

import com.peaks.tracker.data.util.GeoUtils
import java.util.UUID

data class Peak(
    val id: Long,
    val name: String?,
    val lat: Double,
    val lon: Double,
    val elevation: Double?,
    val type: String?,
    val wikipedia: String?,
    val wikidata: String?
)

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

data class Track(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Route",
    val peakName: String? = null,
    val waypoints: List<Waypoint> = emptyList(),
    val startTime: Long = System.currentTimeMillis(),
    val endTime: Long? = null,
    /** Optional suggested trail points (from OSM/OSRM) linked to a peak. */
    val trailPoints: List<GeoPoint2> = emptyList()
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
