package com.peaks.tracker.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
import com.peaks.tracker.data.util.GpxExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.notNullValue
import org.hamcrest.Matchers.nullValue
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented tests for [TrackRepository] (Room-backed).
 *
 * The repository exposes a suspend API: [TrackRepository.saveActiveTrack] /
 * [TrackRepository.getActiveTrack] / [TrackRepository.saveTrack] /
 * [TrackRepository.getAllTracks] / [TrackRepository.deleteTrack] / [TrackRepository.count].
 * GPX import itself lives in [GpxExporter.fromGpx] (driven by TrackingViewModel);
 * the repository contract for imported tracks is `saveTrack` + `getAllTracks`,
 * which is what these tests exercise.
 */
@RunWith(AndroidJUnit4::class)
class TrackRepositoryTest {

    private lateinit var repo: TrackRepository
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
        repo = TrackRepository(context, scope)
        // Wipe the DB (test-only API) so count()/list assertions are deterministic.
        runTest { repo.clearAllForTest() }
    }

    @After
    fun tearDown() {
        runTest { repo.clearAllForTest() }
    }

    @Test
    fun saveActiveTrack_andGetActiveTrack_roundTrip() = runTest {
        val track = Track(
            id = "active-test-1",
            name = "Active Test",
            peakName = null,
            waypoints = listOf(Waypoint(35.0, 51.0, 1000.0, timestamp = System.currentTimeMillis())),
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
    fun saveActiveTrack_null_clearsActiveTrack() = runTest {
        repo.saveActiveTrack(Track("x", "x", null, emptyList(), 0, null, emptyList()))
        repo.saveActiveTrack(null)
        assertThat(repo.getActiveTrack(), nullValue())
    }

    @Test
    fun saveTrack_completedTrack_appearsInGetAllTracks() = runTest {
        val track = Track(
            id = "completed-1",
            name = "Completed",
            peakName = "Peak",
            waypoints = listOf(Waypoint(35.0, 51.0, 1000.0, timestamp = System.currentTimeMillis())),
            startTime = System.currentTimeMillis() - 3600000,
            endTime = System.currentTimeMillis(),
            trailPoints = emptyList()
        )
        repo.saveTrack(track)
        val all = repo.getAllTracks()
        assertTrue(all.any { it.id == "completed-1" })
        val found = all.first { it.id == "completed-1" }
        assertThat(found.endTime, notNullValue())
        assertThat(found.peakName, equalTo("Peak"))
        assertThat(repo.count(), equalTo(1L))
    }

    @Test
    fun deleteTrack_removesFromAllTracks() = runTest {
        val track = Track("to-delete", "Delete Me", null, emptyList(), 0, 1000, emptyList())
        repo.saveTrack(track)
        assertTrue(repo.getAllTracks().any { it.id == "to-delete" })
        repo.deleteTrack("to-delete")
        assertFalse(repo.getAllTracks().any { it.id == "to-delete" })
        assertThat(repo.count(), equalTo(0L))
    }

    @Test
    fun activeTrackNotInGetAllTracks() = runTest {
        val active = Track("active-1", "Active", null, emptyList(), 0, null, emptyList())
        repo.saveActiveTrack(active)
        val completed = Track("completed-1", "Done", null, emptyList(), 0, 1000, emptyList())
        repo.saveTrack(completed)

        val all = repo.getAllTracks()
        // Active track lives separately from the completed list (is_active flag).
        assertFalse(all.any { it.id == "active-1" })
        assertTrue(all.any { it.id == "completed-1" })
    }

    @Test
    fun setActiveTrack_clearsPreviousActive() = runTest {
        val first = Track("first", "First", null, emptyList(), 0, null, emptyList())
        val second = Track("second", "Second", null, emptyList(), 0, null, emptyList())
        repo.saveActiveTrack(first)
        repo.saveActiveTrack(second)
        val active = repo.getActiveTrack()
        assertThat(active!!.id, equalTo("second"))
        // First should not be active anymore (but not saved as completed either).
        assertFalse(repo.getAllTracks().any { it.id == "first" })
    }

    @Test
    fun gpxImport_parsesThenSaveTrack_persistsImportedTrack() = runTest {
        // This mirrors the real import path: TrackingViewModel.importTrackFromGpx
        // parses with GpxExporter.fromGpx and persists through TrackRepository.saveTrack.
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

        val imported = GpxExporter.fromGpx(gpx)
        assertThat(imported, notNullValue())
        assertThat(imported!!.name, equalTo("GPX Import Test"))
        assertThat(imported.waypoints.size, equalTo(2))
        assertThat(imported.waypoints[0].lat, equalTo(35.7219))
        assertThat(imported.waypoints[1].elevation, equalTo(1205.0))

        repo.saveTrack(imported)

        val persisted = repo.getAllTracks().firstOrNull { it.id == imported.id }
        assertThat(persisted, notNullValue())
        assertThat(persisted!!.name, equalTo("GPX Import Test"))
        assertThat(persisted.waypoints.size, equalTo(2))
        assertThat(persisted.waypoints[0].lat, equalTo(35.7219))
        assertThat(persisted.waypoints[1].lon, equalTo(51.3348))
        // Imported tracks are completed tracks with start/end derived from waypoints.
        assertThat(persisted.endTime, notNullValue())
        assertThat(persisted.startTime, equalTo(imported.startTime))
        assertThat(repo.count(), equalTo(1L))
    }
}
