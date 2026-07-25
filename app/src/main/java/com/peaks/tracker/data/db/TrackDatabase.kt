package com.peaks.tracker.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.peaks.tracker.data.model.GeoPoint2
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint

/**
 * SQLite store for tracks (Room-compatible single-table schema).
 *
 * One row per track; waypoints as JSON. Avoids SharedPreferences size limits
 * and full-list rewrite cost for long hikes.
 */
class TrackDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val gson = Gson()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS tracks (
              id TEXT PRIMARY KEY NOT NULL,
              name TEXT NOT NULL,
              peak_name TEXT,
              start_time INTEGER NOT NULL,
              end_time INTEGER,
              waypoints_json TEXT NOT NULL,
              trail_points_json TEXT,
              is_active INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tracks_active ON tracks(is_active)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tracks_start ON tracks(start_time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 only for now
    }

    fun upsertTrack(track: Track, isActive: Boolean = false) {
        val db = writableDatabase
        db.execSQL(
            """
            INSERT OR REPLACE INTO tracks
              (id, name, peak_name, start_time, end_time, waypoints_json, trail_points_json, is_active)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            arrayOf(
                track.id,
                track.name,
                track.peakName,
                track.startTime,
                track.endTime,
                gson.toJson(track.waypoints),
                gson.toJson(track.trailPoints),
                if (isActive) 1 else 0
            )
        )
    }

    fun deleteTrack(trackId: String) {
        writableDatabase.execSQL("DELETE FROM tracks WHERE id = ?", arrayOf(trackId))
    }

    fun clearActiveFlag() {
        writableDatabase.execSQL("UPDATE tracks SET is_active = 0 WHERE is_active = 1")
    }

    fun setActiveTrack(track: Track?) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE tracks SET is_active = 0 WHERE is_active = 1")
            if (track != null) {
                upsertTrack(track, isActive = true)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getActiveTrack(): Track? {
        val c = readableDatabase.rawQuery(
            "SELECT * FROM tracks WHERE is_active = 1 LIMIT 1",
            null
        )
        c.use {
            if (!it.moveToFirst()) return null
            return rowToTrack(it)
        }
    }

    fun getAllTracks(): List<Track> {
        val c = readableDatabase.rawQuery(
            "SELECT * FROM tracks WHERE is_active = 0 ORDER BY start_time DESC",
            null
        )
        val out = mutableListOf<Track>()
        c.use {
            while (it.moveToNext()) {
                out += rowToTrack(it)
            }
        }
        return out
    }

    fun count(): Int {
        val c = readableDatabase.rawQuery("SELECT COUNT(*) FROM tracks", null)
        c.use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    private fun rowToTrack(c: android.database.Cursor): Track {
        val id = c.getString(c.getColumnIndexOrThrow("id"))
        val name = c.getString(c.getColumnIndexOrThrow("name"))
        val peakName = c.getString(c.getColumnIndexOrThrow("peak_name"))
        val startTime = c.getLong(c.getColumnIndexOrThrow("start_time"))
        val endIdx = c.getColumnIndexOrThrow("end_time")
        val endTime = if (c.isNull(endIdx)) null else c.getLong(endIdx)
        val wpJson = c.getString(c.getColumnIndexOrThrow("waypoints_json"))
        val trailJson = c.getString(c.getColumnIndexOrThrow("trail_points_json"))
        val waypoints: List<Waypoint> = try {
            val type = object : TypeToken<List<Waypoint>>() {}.type
            gson.fromJson(wpJson, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val trails: List<GeoPoint2> = try {
            if (trailJson.isNullOrBlank()) emptyList()
            else {
                val type = object : TypeToken<List<GeoPoint2>>() {}.type
                gson.fromJson(trailJson, type) ?: emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
        return Track(
            id = id,
            name = name,
            peakName = peakName,
            waypoints = waypoints,
            startTime = startTime,
            endTime = endTime,
            trailPoints = trails
        )
    }

    companion object {
        private const val DB_NAME = "peaks_tracks.db"
        private const val DB_VERSION = 1

        @Volatile
        private var instance: TrackDatabase? = null

        fun get(context: Context): TrackDatabase {
            return instance ?: synchronized(this) {
                instance ?: TrackDatabase(context).also { instance = it }
            }
        }
    }
}
