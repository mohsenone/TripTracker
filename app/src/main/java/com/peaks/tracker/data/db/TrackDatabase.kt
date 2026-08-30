package com.peaks.tracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.peaks.tracker.data.model.ListConverters
import com.peaks.tracker.data.model.RoomTrack
import com.peaks.tracker.data.model.RoomWaypoint

@Database(entities = [RoomTrack::class, RoomWaypoint::class], version = 2, exportSchema = false)
@TypeConverters(ListConverters::class)
abstract class TrackDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao

    companion object {
        @Volatile
        private var INSTANCE: TrackDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE tracks ADD COLUMN media_json TEXT NOT NULL DEFAULT '[]'")
            }
        }

        fun getInstance(context: Context): TrackDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    TrackDatabase::class.java,
                    "peaks_tracks.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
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