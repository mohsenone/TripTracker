package com.peaks.tracker.data.repository

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.peaks.tracker.data.db.TrackDatabase
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.util.GpxExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Track persistence backed by [TrackDatabase] (SQLite).
 * Migrates legacy SharedPreferences JSON once on first open.
 */
class TrackRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = TrackDatabase.get(appContext)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val lock = Any()

    init {
        migrateFromPrefsIfNeeded()
    }

    fun saveTrack(track: Track) {
        synchronized(lock) {
            // Saved completed tracks are never the "active" recording row.
            db.upsertTrack(track, isActive = false)
        }
    }

    fun getAllTracks(): List<Track> = synchronized(lock) {
        db.getAllTracks()
    }

    fun deleteTrack(trackId: String) {
        synchronized(lock) {
            db.deleteTrack(trackId)
        }
    }

    fun getActiveTrack(): Track? = synchronized(lock) {
        db.getActiveTrack()
    }

    fun saveActiveTrack(track: Track?) {
        synchronized(lock) {
            db.setActiveTrack(track)
        }
    }

    suspend fun importTrackFromGpx(gpxContent: String): Track? = withContext(Dispatchers.IO) {
        GpxExporter.fromGpx(gpxContent)
    }

    private fun migrateFromPrefsIfNeeded() {
        if (prefs.getBoolean(KEY_MIGRATED, false)) return
        synchronized(lock) {
            if (prefs.getBoolean(KEY_MIGRATED, false)) return@synchronized
            try {
                // Already have SQLite data — just mark migrated.
                if (db.count() == 0) {
                    val listJson = prefs.getString(KEY_TRACKS, null)
                    if (!listJson.isNullOrBlank()) {
                        val type = object : TypeToken<List<Track>>() {}.type
                        val tracks: List<Track> = gson.fromJson(listJson, type) ?: emptyList()
                        for (t in tracks) {
                            db.upsertTrack(t, isActive = false)
                        }
                        Log.i(TAG, "Migrated ${tracks.size} tracks from SharedPreferences")
                    }
                    val activeJson = prefs.getString(KEY_ACTIVE, null)
                    if (!activeJson.isNullOrBlank()) {
                        try {
                            val active: Track? = gson.fromJson(activeJson, Track::class.java)
                            if (active != null) {
                                db.setActiveTrack(active)
                            }
                        } catch (_: Exception) {
                            // corrupt active track JSON — ignore
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "prefs migration failed", e)
            } finally {
                prefs.edit().putBoolean(KEY_MIGRATED, true).apply()
            }
        }
    }

    companion object {
        private const val TAG = "TrackRepository"
        private const val PREFS_NAME = "tracks"
        private const val KEY_TRACKS = "tracks_list"
        private const val KEY_ACTIVE = "active_track"
        private const val KEY_MIGRATED = "tracks_sqlite_migrated_v1"
    }
}
