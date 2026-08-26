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
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.SharingStarted

/**
 * Repository for track persistence.
 *
 * Now backed by Room (instead of raw SQLiteOpenHelper).
 */
class TrackRepository(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val db = TrackDatabase.getInstance(context)
    private val dao = db.trackDao()

    /** Expose active track as a cold flow, shared eagerly for multiple collectors. */
    val activeTrackFlow: Flow<Track?> = dao.getActiveTrackFlow()
        .map { it?.toDomain() }
        .shareIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            replay = 1
        )

    /** All completed tracks, as a cold flow shared eagerly. */
    val allTracksFlow: Flow<List<Track>> = dao.getAllTracksFlow()
        .map { it.map { it.toDomain() } }
        .shareIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            replay = 1
        )

    /**
     * Persist the in-progress recording. MapViewModel is the sole waypoint writer
     * (throttled ~5s); FGS notification Stop only completes/clears, it does not
     * append during recording.
     */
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
        dao.deleteById(trackId)
    }

    suspend fun getAllTracks(): List<Track> = dao.getAllTracks().map { it.toDomain() }

    suspend fun count(): Long {
        return db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM tracks").use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getLong(0)
            } else 0L
        }
    }

    /** For testing only – wipe the database. */
    suspend fun clearAllForTest() {
        db.clearAllTablesForTest()
    }
}