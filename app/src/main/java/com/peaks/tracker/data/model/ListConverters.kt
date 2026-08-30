package com.peaks.tracker.data.model

import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * Room TypeConverters for List<Waypoint>, List<GeoPoint2>, List<TrackMedia> stored as JSON.
 */
class ListConverters {
    private val gson = Gson()

    @TypeConverter
    fun waypointsToString(value: List<RoomWaypoint>?): String {
        return gson.toJson(value)
    }

    @TypeConverter
    fun waypointsFromString(value: String?): List<RoomWaypoint> {
        val type = TypeToken.getParameterized(List::class.java, RoomWaypoint::class.java).type
        return gson.fromJson(value, type) ?: emptyList()
    }

    @TypeConverter
    fun geoPointsToString(value: List<GeoPoint2>?): String {
        return gson.toJson(value)
    }

    @TypeConverter
    fun geoPointsFromString(value: String?): List<GeoPoint2> {
        val type = TypeToken.getParameterized(List::class.java, GeoPoint2::class.java).type
        return gson.fromJson(value, type) ?: emptyList()
    }

    @TypeConverter
    fun trackMediaToString(value: List<TrackMedia>?): String {
        return gson.toJson(value)
    }

    @TypeConverter
    fun trackMediaFromString(value: String?): List<TrackMedia> {
        val type = TypeToken.getParameterized(List::class.java, TrackMedia::class.java).type
        return gson.fromJson(value, type) ?: emptyList()
    }
}