package com.peaks.tracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import com.peaks.tracker.data.model.RoomTrack

@Dao
interface TrackDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(track: RoomTrack)

    @Query("SELECT * FROM tracks WHERE is_active = 1 LIMIT 1")
    suspend fun getActiveTrack(): RoomTrack?

    @Query("SELECT * FROM tracks WHERE is_active = 1 LIMIT 1")
    fun getActiveTrackFlow(): Flow<RoomTrack?>

    @Query("SELECT * FROM tracks WHERE is_active = 0 ORDER BY start_time DESC")
    suspend fun getAllTracks(): List<RoomTrack>

    @Query("SELECT * FROM tracks WHERE is_active = 0 ORDER BY start_time DESC")
    fun getAllTracksFlow(): Flow<List<RoomTrack>>

    @Query("UPDATE tracks SET is_active = 0 WHERE is_active = 1")
    suspend fun clearActiveFlag()

    @Transaction
    suspend fun setActive(track: RoomTrack?) {
        clearActiveFlag()
        if (track != null) {
            insert(track.copy(isActive = true))
        }
    }

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteById(trackId: String)
}