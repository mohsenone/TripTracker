package com.peaks.tracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.peaks.tracker.data.model.ListConverters
import com.peaks.tracker.data.model.RoomTrack
import com.peaks.tracker.data.model.RoomWaypoint

@Database(entities = [RoomTrack::class, RoomWaypoint::class], version = 1, exportSchema = false)
@TypeConverters(ListConverters::class)
abstract class TrackDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao

    companion object {
        @Volatile
        private var INSTANCE: TrackDatabase? = null

        fun getInstance(context: Context): TrackDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    TrackDatabase::class.java,
                    "peaks_tracks.db"
                ).build()
                INSTANCE = instance
                return instance
            }
        }
    }

    /** For testing only – wipe all tables. */
    suspend fun clearAllTablesForTest() {
        openHelper.writableDatabase.delete("waypoints", null, null)
        openHelper.writableDatabase.delete("tracks", null, null)
    }
}