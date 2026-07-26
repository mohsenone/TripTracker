package com.peaks.tracker.data.model

import androidx.room.ColumnInfo:room? Not needed.

data class RoomWaypoint(
    val lat: Double,
    val lon: Double,
    val altitude: Double? = null,
    val source: String? = null,
    val timestamp: Long = 0
) {
    fun fromDomain(wp: Waypoint): RoomWaypoint {
        return copy(
            lat = wp.lat,
            lon = wp.lon,
            altitude = wp.altitude,
            source = wp.source,
            timestamp = wp.timestamp
        )
    }

    fun toDomain(): Waypoint {
        return Waypoint(
            lat = lat,
            lon = lon,
            altitude = altitude ?: 0.0,
            source = source ?: "unknown",
            timestamp = timestamp
        )
    }
}