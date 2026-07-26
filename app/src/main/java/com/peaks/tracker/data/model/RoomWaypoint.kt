package com.peaks.tracker.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "waypoints")
data class RoomWaypoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "lat") val lat: Double,
    @ColumnInfo(name = "lon") val lon: Double,
    @ColumnInfo(name = "altitude") val altitude: Double? = null,
    @ColumnInfo(name = "source") val source: String? = null,
    @ColumnInfo(name = "timestamp") val timestamp: Long = 0
) {
    fun toDomain(): Waypoint {
        return Waypoint(
            lat = lat,
            lon = lon,
            altitude = altitude ?: 0.0,
            source = source ?: "unknown",
            timestamp = timestamp
        )
    }

    companion object {
        fun fromDomain(trackId: String, wp: Waypoint): RoomWaypoint {
            return RoomWaypoint(
                trackId = trackId,
                lat = wp.lat,
                lon = wp.lon,
                altitude = wp.altitude,
                source = wp.source,
                timestamp = wp.timestamp
            )
        }
    }
}