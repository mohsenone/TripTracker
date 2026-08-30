package com.peaks.tracker.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverters
import java.util.Date

/**
 * Room entity for a hike track.
 * Column names match the legacy SQLite table for migration compatibility.
 */
@Entity(tableName = "tracks")
data class RoomTrack(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "peak_name") val peakName: String?,
    @ColumnInfo(name = "start_time") val startTime: Long,
    @ColumnInfo(name = "end_time") val endTime: Long?,
    @ColumnInfo(name = "waypoints_json")
    @TypeConverters(ListConverters::class)
    val waypoints: List<RoomWaypoint> = emptyList(),
    @ColumnInfo(name = "trail_points_json")
    @TypeConverters(ListConverters::class)
    val trailPoints: List<GeoPoint2> = emptyList(),
    @ColumnInfo(name = "media_json")
    @TypeConverters(ListConverters::class)
    val media: List<TrackMedia> = emptyList(),
    @ColumnInfo(name = "is_active")
    val isActive: Boolean = false
) {
    companion object {
        /**
         * Convert from domain Track (used by UI/ViewModel) to RoomTrack.
         */
        fun fromDomain(track: Track): RoomTrack {
            return RoomTrack(
                id = track.id,
                name = track.name,
                peakName = track.peakName,
                startTime = track.startTime,
                endTime = track.endTime,
                waypoints = track.waypoints.map { RoomWaypoint.fromDomain(track.id, it) },
                trailPoints = track.trailPoints,
                media = track.media,
                isActive = false // set explicitly when saving
            )
        }
    }

    /**
     * Convert to domain Track.
     */
    fun toDomain(): Track {
        return Track(
            id = id,
            name = name,
            peakName = peakName,
            waypoints = waypoints.map { it.toDomain() },
            startTime = startTime,
            endTime = endTime,
            trailPoints = trailPoints,
            media = media
        )
    }
}