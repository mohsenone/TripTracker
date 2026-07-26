package com.peaks.tracker.data.model

import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.reflect.TypeToken
import java.lang.reflect.Type
import java.util.List

/**
 * Room TypeConverters for List<Waypoint> and List<GeoPoint2> stored as JSON.
 */
class ListConverters {
    private val gson = Gson()

    @TypeConverter
    fun waypointsToString(value: List<RoomWaypoint>?): String {
        return gson.toJson(value)
    }

    @TypeConverter
    fun waypointsFromString(value: String?): List<RoomWaypoint> {
        val type = object : TypeToken<List<RoomWaypoint>>() {}.type
        return gson.fromJson(value, type) ?: emptyList()
    }

    @TypeConverter
    fun geoPointsToString(value: List<GeoPoint2>?): String {
        return gson.toJson(value)
    }

    @TypeConverter
    fun geoPointsFromString(value: String?): List<GeoPoint2> {
        val type = object : TypeToken<List<GeoPoint2>>() {}.type
        return gson.fromJson(value, type) ?: emptyList()
    }
}