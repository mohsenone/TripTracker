package com.peaks.tracker.data.location

import com.peaks.tracker.data.model.Waypoint
import com.peaks.tracker.data.util.GeoUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavNearestTest {

    /** East-going polyline: ~11 m per 0.0001° lon near 35.7°N. */
    private fun line(n: Int, lat0: Double = 35.7, lon0: Double = 51.3, dLon: Double = 0.0001): List<Waypoint> =
        List(n) { i -> Waypoint(lat = lat0, lon = lon0 + i * dLon, timestamp = i.toLong()) }

    private fun queryAt(wps: List<Waypoint>, index: Int): Pair<Double, Double> {
        val wp = wps[index]
        return wp.lat to wp.lon
    }

    @Test
    fun empty_returnsZero() {
        val hit = NavNearest.nearest(35.7, 51.3, emptyList())
        assertEquals(0, hit.index)
        assertEquals(0, hit.pointsTouched)
    }

    @Test
    fun shortPolyline_matchesNaiveAtEveryVertex() {
        val wps = line(50)
        for (i in listOf(0, 1, 12, 25, 49)) {
            val (lat, lon) = queryAt(wps, i)
            val bounded = NavNearest.nearest(lat, lon, wps, hintIndex = 0)
            val naive = NavNearest.nearestNaive(lat, lon, wps)
            assertEquals("index at vertex $i", naive.index, bounded.index)
            assertEquals(naive.distM, bounded.distM, 1e-6)
            assertEquals(wps.size, bounded.pointsTouched)
        }
    }

    @Test
    fun longPolyline_matchesNaive_andTouchesFewerPoints() {
        val wps = line(5_000)
        val targets = listOf(0, 17, 2500, 4999)
        for (i in targets) {
            val (lat, lon) = queryAt(wps, i)
            val bounded = NavNearest.nearest(lat, lon, wps, hintIndex = 0)
            val naive = NavNearest.nearestNaive(lat, lon, wps)
            assertEquals("index at vertex $i", naive.index, bounded.index)
            assertEquals(naive.distM, bounded.distM, 1e-3)
            assertTrue(
                "expected far fewer than ${wps.size} touches, got ${bounded.pointsTouched} at i=$i",
                bounded.pointsTouched < wps.size / 2
            )
        }
    }

    @Test
    fun hintNearTrueNearest_stillMatchesNaive() {
        val wps = line(4_000)
        val i = 1800
        val (lat, lon) = queryAt(wps, i)
        val bounded = NavNearest.nearest(lat, lon, wps, hintIndex = i - 10)
        val naive = NavNearest.nearestNaive(lat, lon, wps)
        assertEquals(naive.index, bounded.index)
        assertTrue(bounded.pointsTouched < wps.size / 3)
    }

    @Test
    fun offVertexQuery_picksSameIndexAsNaive() {
        val wps = line(3_000)
        val i = 1200
        // Sit slightly north of vertex i so nearest is unique.
        val lat = wps[i].lat + 0.00002
        val lon = wps[i].lon
        val bounded = NavNearest.nearest(lat, lon, wps, hintIndex = 0)
        val naive = NavNearest.nearestNaive(lat, lon, wps)
        assertEquals(naive.index, bounded.index)
        assertEquals(i, bounded.index)
        assertTrue(GeoUtils.haversineMeters(lat, lon, wps[i].lat, wps[i].lon) < 5.0)
    }
}
