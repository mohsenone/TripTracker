package com.peaks.tracker.data.repository

import android.content.Context
import com.peaks.tracker.data.db.TrackDatabase
import com.peaks.tracker.data.db.TrackDao
import com.peaks.tracker.data.model.RoomTrack
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sharedIn
import kotlinx.coroutines.shareIn
import kotlinx.coroutines.sharing.Eagerly
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Repository for track persistence.
 *
 * Now backed by Room (instead of raw SQLiteOpenHelper).
 */
@Singleton
class TrackRepository @Inject constructor(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val db = TrackDatabase.getInstance(context)
    private val dao = db.trackDao()

    /** Expose active track as a cold flow, shared eagerly for multiple collectors. */
    val activeTrackFlow: Flow<Track?> = dao.getActiveTrack()
        .map { it?.toDomain() }
        .shareIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            replay = 1
        )

    /** All completed tracks, as a cold flow shared eagerly. */
    val allTracksFlow: Flow<List<Track>> = dao.getAllTracks()
        .map { it.map { it.toDomain() } }
        .shareIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            replay = 1
        )

    suspend fun saveActiveTrack(track: Track?) {
        if (track == null) {
            dao.clearActiveFlag()
            return
        }
        val roomTrack = RoomTrack.fromDomain(track).copy(isActive = true)
        dao.insert(roomTrack)
    }

    suspend fun getActiveTrack(): Track? = dao.getActiveTrack()?.toDomain()

    suspend fun saveTrack(track: Track) {
        val roomTrack = RoomTrack.fromDomain(track).copy(isActive = false)
        dao.insert(roomTrack)
    }

    suspend fun deleteTrack(trackId: String) {
        // We need to get the track to delete by id; Room doesn't have a deleteById by default.
        // We'll load it then delete.
        val track = dao.getAllTracks().firstOrNull { it.id == trackId }
        track?.let { dao.delete(it) }
    }

    suspend fun getAllTracks(): List<Track> = dao.getAllTracks().map { it.toDomain() }

    suspend fun count(): Long = db.query { query("SELECT COUNT(*) FROM tracks") }.single()[0] as Long

    /** For testing only – wipe the database. */
    @VisibleForTesting
    suspend fun clearAll() {
        db.clearAllTables()
    }
}