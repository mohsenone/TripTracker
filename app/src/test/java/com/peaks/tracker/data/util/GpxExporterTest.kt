package com.peaks.tracker.data.util

import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxExporterTest {

    @Test
    fun escapeXml_escapesSpecialChars() {
        val raw = """a&b<c>d"e'f"""
        val escaped = GpxExporter.escapeXml(raw)
        assertTrue(escaped.contains("&amp;"))
        assertTrue(escaped.contains("&lt;"))
        assertTrue(escaped.contains("&gt;"))
        assertTrue(escaped.contains("&quot;"))
        assertTrue(escaped.contains("&apos;"))
        assertFalse("must not leave bare &", escaped.contains("a&b"))
    }

    @Test
    fun toGpx_escapesTrackName() {
        val track = Track(
            name = "Damavand & Friends <peak>",
            waypoints = listOf(
                Waypoint(35.95, 52.10, 5671.0, "gps", 1_700_000_000_000L)
            ),
            startTime = 1_700_000_000_000L
        )
        val gpx = GpxExporter.toGpx(track)
        assertTrue(gpx.contains("&amp;"))
        assertTrue(gpx.contains("&lt;peak&gt;"))
        assertFalse(gpx.contains("<peak>"))
    }

    @Test
    fun toGpx_writesZeroAndNegativeElevation() {
        val track = Track(
            name = "Coast",
            waypoints = listOf(
                Waypoint(36.8, 53.0, 0.0, "gps", 1000L),
                Waypoint(36.81, 53.01, -28.0, "gps", 2000L)
            ),
            startTime = 1000L
        )
        val gpx = GpxExporter.toGpx(track)
        assertTrue(gpx.contains("<ele>0.0</ele>"))
        assertTrue(gpx.contains("<ele>-28.0</ele>"))
    }

    @Test
    fun fromGpx_roundTrip_preservesEndTime() {
        val track = Track(
            name = "Test track",
            waypoints = listOf(
                Waypoint(35.0, 51.0, 100.0, "gps", 1_700_000_000_000L),
                Waypoint(35.01, 51.01, 120.0, "gps", 1_700_000_360_000L)
            ),
            startTime = 1_700_000_000_000L
        )
        val gpx = GpxExporter.toGpx(track)
        val imported = GpxExporter.fromGpx(gpx)
        assertNotNull(imported)
        assertEquals(2, imported!!.waypoints.size)
        assertEquals(imported.waypoints.first().timestamp, imported.startTime)
        assertEquals(imported.waypoints.last().timestamp, imported.endTime)
        assertTrue(imported.name.contains("Test"))
    }

    @Test
    fun fromGpx_missingEle_marked() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="test">
              <trk><name>No elev</name><trkseg>
                <trkpt lat="35.0" lon="51.0"><time>2024-01-01T00:00:00Z</time></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()
        val imported = GpxExporter.fromGpx(gpx)
        assertNotNull(imported)
        assertEquals("gpx_missing_ele", imported!!.waypoints.first().source)
    }

    @Test
    fun fromGpx_fractionalSecondsAndOffset_preserved() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="test">
              <trk><name>Frac</name><trkseg>
                <trkpt lat="35.0" lon="51.0"><time>2024-01-01T10:00:00.250Z</time></trkpt>
                <trkpt lat="35.01" lon="51.01"><time>2024-01-01T10:05:00+03:30</time></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()
        val imported = GpxExporter.fromGpx(gpx)
        assertNotNull(imported)
        val first = imported!!.waypoints[0].timestamp
        val second = imported.waypoints[1].timestamp
        // 10:00:00.250Z parses to the exact millisecond (previously failed -> "now")
        assertEquals(1704103200250L, first)
        // 10:05:00+03:30 is the instant 06:35:00Z — the offset must be honored and
        // the full string consumed, not partially parsed / silently dropped
        assertEquals(1704090900000L, second)
    }

    @Test
    fun fileName_sanitizes() {
        val track = Track(name = "a/b:c*d", startTime = 1_700_000_000_000L)
        val name = GpxExporter.fileName(track)
        assertTrue(name.startsWith("PeaksTracker_"))
        assertTrue(name.endsWith(".gpx"))
        assertFalse(name.contains("/"))
        assertFalse(name.contains(":"))
    }
}
