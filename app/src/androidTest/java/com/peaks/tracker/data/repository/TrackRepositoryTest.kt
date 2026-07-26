package com.peaks.tracker.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runBlockingTest
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrackRepositoryTest {

    private lateinit var repo: TrackRepository
    private lateinit var context: Context
    private val testDispatcher = TestDispatcher()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        repo = TrackRepository(context)
        // Clear any existing active track
        repo.saveActiveTrack(null)
    }

    @After
    fun tearDown() {
        repo.saveActiveTrack(null)
    }

    @Test
    fun saveActiveTrack_andGetActiveTrack_roundTrip() = runBlockingTest {
        val track = Track(
            id = "active-test-1",
            name = "Active Test",
            peakName = null,
            waypoints = listOf(Waypoint(35.0, 51.0, 1000.0, System.currentTimeMillis())),
            startTime = System.currentTimeMillis(),
            endTime = null,
            trailPoints = emptyList()
        )
        repo.saveActiveTrack(track)
        val active = repo.getActiveTrack()
        assertThat(active, notNullValue())
        assertThat(active!!.id, equalTo("active-test-1"))
        assertThat(active.name, equalTo("Active Test"))
        assertThat(active.endTime, nullValue())
    }

    @Test
    fun saveActiveTrack_null_clearsActiveTrack() = runBlockingTest {
        repo.saveActiveTrack(Track("x", "x", null, emptyList(), 0, null, emptyList()))
        repo.saveActiveTrack(null)
        assertThat(repo.getActiveTrack(), nullValue())
    }

    @Test
    fun saveTrack_completedTrack_appearsInGetAllTracks() = runBlockingTest {
        val track = Track(
            id = "completed-1",
            name = "Completed",
            peakName = "Peak",
            waypoints = listOf(Waypoint(35.0, 51.0, 1000.0, System.currentTimeMillis())),
            startTime = System.currentTimeMillis() - 3600000,
            endTime = System.currentTimeMillis(),
            trailPoints = emptyList()
        )
        repo.saveTrack(track)
        val all = repo.getAllTracks()
        assertThat(all.any { it.id == "completed-1" }, is(true))
        val found = all.first { it.id == "completed-1" }
        assertThat(found.endTime, notNullValue())
        assertThat(found.peakName, equalTo("Peak"))
    }

    @Test
    fun deleteTrack_removesFromAllTracks() = runBlockingTest {
        val track = Track("to-delete", "Delete Me", null, emptyList(), 0, 1000, emptyList())
        repo.saveTrack(track)
        assertThat(repo.getAllTracks().any { it.id == "to-delete" }, is(true))
        repo.deleteTrack("to-delete")
        assertThat(repo.getAllTracks().any { it.id == "to-delete" }, is(false))
    }

    @Test
    fun activeTrackNotInGetAllTracks() = runBlockingTest {
        val active = Track("active-1", "Active", null, emptyList(), 0, null, emptyList())
        repo.saveActiveTrack(active)
        val completed = Track("completed-1", "Done", null, emptyList(), 0, 1000, emptyList())
        repo.saveTrack(completed)

        val all = repo.getAllTracks()
        assertThat(all.any { it.id == "active-1" }, is(false)) // active not in completed list
        assertThat(all.any { it.id == "completed-1" }, is(true))
    }

    @Test
    fun setActiveTrack_clearsPreviousActive() = runBlockingTest {
        val first = Track("first", "First", null, emptyList(), 0, null, emptyList())
        val second = Track("second", "Second", null, emptyList(), 0, null, emptyList())
        repo.saveActiveTrack(first)
        repo.saveActiveTrack(second)
        val active = repo.getActiveTrack()
        assertThat(active!!.id, equalTo("second"))
        // First should not be active anymore (but not saved as completed either)
        assertThat(repo.getAllTracks().any { it.id == "first" }, is(false))
    }

    @Test
    fun importTrackFromGpx_returnsTrackWithWaypoints() = runBlockingTest {
        val gpx = """<?xml version="1.0"?>
<gpx version="1.1" creator="test">
  <trk>
    <name>GPX Import Test</name>
    <trkseg>
      <trkpt lat="35.7219" lon="51.3347"><ele>1200</ele><time>2024-01-01T10:00:00Z</time></trkpt>
      <trkpt lat="35.7220" lon="51.3348"><ele>1205</ele><time>2024-01-01T10:00:10Z</time></trkpt>
    </trkseg>
  </trk>
</gpx>""".trimIndent()

        val imported = repo.importTrackFromGpx(gpx)
        assertThat(imported, notNullValue())
        assertThat(imported!!.name, equalTo("GPX Import Test"))
        assertThat(imported.waypoints.size, equalTo(2))
        assertThat(imported.waypoints[0].lat, equalTo(35.7219))
        assertThat(imported.waypoints[1].elevation, equalTo(1205.0))
    }
}