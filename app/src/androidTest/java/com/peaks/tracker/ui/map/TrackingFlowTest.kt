package com.peaks.tracker.ui.map

import android.content.Context
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.peaks.tracker.PeaksApplication
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
import com.peaks.tracker.data.repository.TrackRepository
import com.peaks.tracker.data.location.TrackingLocationService
import com.peaks.tracker.ui.theme.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runBlockingTest
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrackingFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule()

    private val testDispatcher = TestDispatcher()
    private lateinit var trackRepository: TrackRepository
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        val app = PeaksApplication.from(context)
        trackRepository = app.container.trackRepository

        // Clear any active track before test
        trackRepository.saveActiveTrack(null)
    }

    @After
    fun tearDown() {
        trackRepository.saveActiveTrack(null)
        TrackingLocationService.stop(context)
    }

    @Test
    fun trackingFlow_startStop_savesTrackWithWaypoints() = runBlockingTest {
        // 1. Start tracking via FGS (this also sets isTracking=true in MapViewModel via DI)
        TrackingLocationService.start(context)
        delay(500) // let FGS bind

        // 2. Simulate GPS waypoints being added (what MapViewModel.addWaypointFromGps does internally)
        val activeTrack = trackRepository.getActiveTrack()
        assertThat("Active track should exist after start", activeTrack, notNullValue())

        val initialWaypoints = activeTrack!!.waypoints.size

        // Simulate 3 GPS fixes during tracking
        val testWaypoints = listOf(
            Waypoint(35.7219, 51.3347, 1200.0, System.currentTimeMillis()),
            Waypoint(35.7220, 51.3348, 1205.0, System.currentTimeMillis() + 1000),
            Waypoint(35.7221, 51.3349, 1210.0, System.currentTimeMillis() + 2000)
        )

        for (wp in testWaypoints) {
            val current = trackRepository.getActiveTrack()!!
            val updated = current.copy(waypoints = current.waypoints + wp)
            trackRepository.saveActiveTrack(updated)
        }

        // 3. Verify waypoints accumulated in active track
        val duringTracking = trackRepository.getActiveTrack()!!
        assertThat("Waypoints should accumulate during tracking", duringTracking.waypoints.size, equalTo(initialWaypoints + testWaypoints.size))

        // 4. Stop tracking via notification action (simulates user tapping "Stop" in shade)
        // This triggers finalizeActiveTrackFromNotification() which saves completed track & clears active
        TrackingLocationService.stop(context)
        delay(500) // let FGS finalize

        // 5. Verify: active track cleared, completed track saved
        val activeAfterStop = trackRepository.getActiveTrack()
        assertThat("Active track should be cleared after stop", activeAfterStop, nullValue())

        val allTracks = trackRepository.getAllTracks()
        assertThat("Should have at least one completed track", allTracks.size, greaterThanOrEqualTo(1))

        val latest = allTracks.first()
        assertThat("Completed track should have endTime", latest.endTime, notNullValue())
        assertThat("Completed track should have waypoints", latest.waypoints.size, greaterThanOrEqualTo(testWaypoints.size))
        assertThat("Completed track name should be set", latest.name, notNullValue())
        assertThat("Completed track name should not be empty", latest.name, not(emptyString()))

        // 6. Verify track structure integrity
        assertThat("Track ID should be valid", latest.id, notNullValue())
        assertThat("Start time should be set", latest.startTime, greaterThan(0L))
        assertThat("End time should be after start", latest.endTime!!, greaterThan(latest.startTime))
    }

    @Test
    fun trackRepository_persistsAcrossProcessDeath() = runBlockingTest {
        // Save a completed track
        val track = Track(
            id = "test-persist-${System.currentTimeMillis()}",
            name = "Persisted Track",
            peakName = "Test Peak",
            waypoints = listOf(
                Waypoint(35.7219, 51.3347, 1200.0, System.currentTimeMillis()),
                Waypoint(35.7220, 51.3348, 1205.0, System.currentTimeMillis() + 1000)
            ),
            startTime = System.currentTimeMillis() - 3600000,
            endTime = System.currentTimeMillis(),
            trailPoints = emptyList()
        )
        trackRepository.saveTrack(track)

        // Create new repository instance (simulates process restart)
        val newRepo = TrackRepository(context)
        val all = newRepo.getAllTracks()
        val found = all.firstOrNull { it.id == track.id }

        assertThat("Track should survive repository recreation", found, notNullValue())
        assertThat("Waypoints should persist", found!!.waypoints.size, equalTo(2))
        assertThat("Peak name should persist", found.peakName, equalTo("Test Peak"))
    }

    @Test
    fun gpxRoundTrip_importExport_preservesWaypoints() = runBlockingTest {
        val original = Track(
            id = "gpx-test-${System.currentTimeMillis()}",
            name = "GPX Round Trip",
            peakName = "GPX Peak",
            waypoints = listOf(
                Waypoint(35.7219, 51.3347, 1200.0, 1_700_000_000_000L),
                Waypoint(35.7220, 51.3348, 1205.0, 1_700_000_001_000L),
                Waypoint(35.7221, 51.3349, 1210.0, 1_700_000_002_000L)
            ),
            startTime = 1_700_000_000_000L,
            endTime = 1_700_000_002_000L,
            trailPoints = emptyList()
        )

        // Export to GPX
        val gpx = com.peaks.tracker.data.util.GpxExporter.toGpx(original)
        assertThat("GPX should not be empty", gpx, notNullValue())
        assertThat("GPX should contain waypoints", gpx!!, containsString("trkpt"))

        // Import back
        val imported = com.peaks.tracker.data.util.GpxExporter.fromGpx(gpx!!)
        assertThat("Imported track should not be null", imported, notNullValue())
        assertThat("Waypoint count preserved", imported!!.waypoints.size, equalTo(original.waypoints.size))

        for (i in original.waypoints.indices) {
            val o = original.waypoints[i]
            val imp = imported.waypoints[i]
            assertThat("Lat preserved", imp.lat, equalTo(o.lat))
            assertThat("Lon preserved", imp.lon, equalTo(o.lon))
            assertThat("Elevation preserved", imp.elevation, equalTo(o.elevation))
        }
    }
}