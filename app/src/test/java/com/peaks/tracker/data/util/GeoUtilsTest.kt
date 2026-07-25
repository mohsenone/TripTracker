package com.peaks.tracker.data.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Pure math unit tests — no Android runtime required.
 */
class GeoUtilsTest {

    @Test
    fun haversine_samePoint_isZero() {
        assertEquals(0.0, GeoUtils.haversineMeters(35.72, 51.33, 35.72, 51.33), 0.01)
    }

    @Test
    fun haversine_tehranToDamavand_approx() {
        // Tehran ~35.6892,51.3890 → Damavand summit ~35.9559,52.1092 ≈ 55–65 km
        val m = GeoUtils.haversineMeters(35.6892, 51.3890, 35.9559, 52.1092)
        assertTrue("expected ~60km, got $m", m in 50_000.0..75_000.0)
    }

    @Test
    fun bearing_north_isNearZero() {
        val b = GeoUtils.bearingDegrees(35.0, 51.0, 36.0, 51.0)
        assertTrue("bearing north should be ~0, got $b", b < 1.0 || b > 359.0)
    }

    @Test
    fun bearing_east_isNear90() {
        val b = GeoUtils.bearingDegrees(35.0, 51.0, 35.0, 52.0)
        assertEquals(90.0, b, 1.0)
    }

    @Test
    fun bearingDelta_wrapsCorrectly() {
        assertEquals(10.0, GeoUtils.bearingDelta(350.0, 0.0), 0.01)
        assertEquals(-10.0, GeoUtils.bearingDelta(0.0, 350.0), 0.01)
        assertEquals(0.0, GeoUtils.bearingDelta(45.0, 45.0), 0.01)
    }

    @Test
    fun walkingMinutes_basic() {
        // 4 km at 4 km/h → 60 min
        assertEquals(60, GeoUtils.walkingMinutes(4000.0, 4.0))
        assertEquals(0, GeoUtils.walkingMinutes(100.0, 0.0))
    }

    @Test
    fun naismith_addsClimb() {
        val flat = GeoUtils.naismithMinutes(4000.0, elevationGainM = 0.0, speedKmh = 4.0)
        val climb = GeoUtils.naismithMinutes(4000.0, elevationGainM = 600.0, speedKmh = 4.0)
        assertEquals(flat + 60, climb)
    }

    @Test
    fun paceMinPerKm_requiresMinimumDistance() {
        assertNull(GeoUtils.paceMinPerKm(5.0, 60_000L))
        val pace = GeoUtils.paceMinPerKm(1000.0, 360_000L) // 6 min over 1 km
        requireNotNull(pace)
        assertEquals(6.0, pace, 0.05)
    }

    @Test
    fun toDms_hemisphere() {
        val n = GeoUtils.toDms(35.5, isLat = true)
        assertTrue(n.contains("N"))
        val w = GeoUtils.toDms(-51.3, isLat = false)
        assertTrue(w.contains("W"))
    }

    @Test
    fun unitConversions_roundTrip() {
        val m = 100.0
        assertEquals(m, GeoUtils.feetToMeters(GeoUtils.metersToFeet(m)), 1e-6)
        val km = 10.0
        assertEquals(km, GeoUtils.milesToKm(GeoUtils.kmToMiles(km)), 1e-6)
        assertTrue(abs(GeoUtils.metersToFeet(1.0) - 3.28084) < 1e-4)
    }
}
