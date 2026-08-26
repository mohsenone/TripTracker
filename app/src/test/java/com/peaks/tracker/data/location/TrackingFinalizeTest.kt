package com.peaks.tracker.data.location

import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure decision logic for notification-shade Stop:
 * prefer the in-memory live snapshot (last ~5s of GPS appends) over Room.
 */
class TrackingFinalizeTest {

    private fun track(id: String, n: Int, t0: Long = 1_700_000_000_000L): Track {
        val wps = List(n) { i ->
            Waypoint(
                lat = 35.72 + i * 0.0001,
                lon = 51.33,
                elevation = 1200.0 + i,
                timestamp = t0 + i * 1_000L
            )
        }
        return Track(id = id, name = id, waypoints = wps, startTime = t0)
    }

    @Test
    fun prefersLiveWhenBothPresent() {
        val live = track("live", n = 10)
        val room = track("room", n = 7)
        val chosen = selectTrackToFinalize(live, room)
        assertSame(live, chosen)
        assertEquals(10, chosen!!.waypoints.size)
    }

    @Test
    fun fallsBackToRoomWhenLiveNull() {
        val room = track("room", n = 4)
        val chosen = selectTrackToFinalize(null, room)
        assertSame(room, chosen)
    }

    @Test
    fun bothNull_returnsNull() {
        assertNull(selectTrackToFinalize(null, null))
    }

    @Test
    fun liveAlone_usedEvenIfRoomEmpty() {
        val live = track("live", n = 3)
        assertSame(live, selectTrackToFinalize(live, null))
    }

    @Test
    fun appendNewerFix_addsWhenTimestampNewer() {
        val t = track("a", n = 2, t0 = 1000L)
        val out = appendNewerFix(
            track = t,
            lat = 35.8,
            lon = 51.4,
            elevation = 1300.0,
            source = "gps",
            timeMs = 5000L
        )
        assertEquals(3, out.waypoints.size)
        assertEquals(35.8, out.waypoints.last().lat, 1e-9)
        assertEquals(5000L, out.waypoints.last().timestamp)
    }

    @Test
    fun appendNewerFix_skipsWhenNotNewerOrZero() {
        val t = track("a", n = 2, t0 = 1000L)
        val lastTs = t.waypoints.last().timestamp
        assertEquals(2, appendNewerFix(t, 0.0, 0.0, 0.0, "gps", lastTs).waypoints.size)
        assertEquals(2, appendNewerFix(t, 0.0, 0.0, 0.0, "gps", lastTs - 1).waypoints.size)
        assertEquals(2, appendNewerFix(t, 0.0, 0.0, 0.0, "gps", 0L).waypoints.size)
        assertTrue(appendNewerFix(t, 0.0, 0.0, 0.0, "gps", 0L) === t)
    }
}
