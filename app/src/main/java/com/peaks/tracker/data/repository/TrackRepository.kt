package com.peaks.tracker.data.repository

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.util.GpxExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TrackRepository(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("tracks", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val lock = Any()

    fun saveTrack(track: Track) {
        synchronized(lock) {
            val allTracks = getAllTracksUnlocked().toMutableList()
            val existing = allTracks.indexOfFirst { it.id == track.id }
            if (existing >= 0) {
                allTracks[existing] = track
            } else {
                allTracks.add(track)
            }
            prefs.edit().putString(KEY_TRACKS, gson.toJson(allTracks)).apply()
        }
    }

    fun getAllTracks(): List<Track> = synchronized(lock) { getAllTracksUnlocked() }

    private fun getAllTracksUnlocked(): List<Track> {
        val json = prefs.getString(KEY_TRACKS, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<Track>>() {}.type
            gson.fromJson<List<Track>>(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun deleteTrack(trackId: String) {
        synchronized(lock) {
            val allTracks = getAllTracksUnlocked().toMutableList()
            allTracks.removeAll { it.id == trackId }
            prefs.edit().putString(KEY_TRACKS, gson.toJson(allTracks)).apply()
        }
    }

    fun getActiveTrack(): Track? {
        val json = prefs.getString(KEY_ACTIVE, null) ?: return null
        return try {
            gson.fromJson(json, Track::class.java)
        } catch (_: Exception) {
            null
        }
    }

    fun saveActiveTrack(track: Track?) {
        prefs.edit()
            .putString(KEY_ACTIVE, if (track != null) gson.toJson(track) else null)
            .apply()
    }

    suspend fun importTrackFromGpx(gpxContent: String): Track? = withContext(Dispatchers.IO) {
        GpxExporter.fromGpx(gpxContent)
    }

    companion object {
        private const val KEY_TRACKS = "tracks_list"
        private const val KEY_ACTIVE = "active_track"
    }
}