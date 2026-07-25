package com.peaks.tracker.data.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationFusionTest {

    private val now = 1_700_000_000_000L

    private fun fix(
        lat: Double = 35.72,
        lon: Double = 51.33,
        accuracy: Float = 10f,
        timeMs: Long = now,
        provider: String = "gps",
        altitude: Double = 1200.0,
        hasAltitude: Boolean = true
    ) = FixSample(
        lat = lat,
        lon = lon,
        altitude = altitude,
        accuracy = accuracy,
        timeMs = timeMs,
        provider = provider,
        hasAltitude = hasAltitude
    )

    @Test
    fun firstUsableCandidate_isAccepted() {
        assertTrue(LocationFusion.isBetter(fix(), null, now))
    }

    @Test
    fun unusableAccuracy_rejected() {
        assertFalse(LocationFusion.isBetter(fix(accuracy = 0f), null, now))
        assertFalse(LocationFusion.isBetter(fix(accuracy = 900f), null, now))
    }

    @Test
    fun moreAccurateGps_beatsNetwork() {
        val network = fix(accuracy = 80f, provider = "network", timeMs = now - 2_000)
        val gps = fix(accuracy = 12f, provider = "gps", timeMs = now)
        assertTrue(LocationFusion.isBetter(gps, network, now))
    }

    @Test
    fun goodNetwork_beatsDegradedGps() {
        val badGps = fix(accuracy = 120f, provider = "gps", timeMs = now - 1_000)
        val network = fix(accuracy = 40f, provider = "network", timeMs = now)
        assertTrue(LocationFusion.isBetter(network, badGps, now))
    }

    @Test
    fun fused_preferredOverGpsWhenSimilar() {
        val gps = fix(accuracy = 15f, provider = "gps", timeMs = now - 500)
        val fused = fix(accuracy = 14f, provider = "fused", timeMs = now)
        assertTrue(LocationFusion.isBetter(fused, gps, now))
    }

    @Test
    fun implausibleJump_rejected() {
        // ~1 km in 1 second → impossible for a hiker
        val a = fix(lat = 35.72, lon = 51.33, timeMs = now - 1_000, accuracy = 8f)
        val b = fix(lat = 35.73, lon = 51.34, timeMs = now, accuracy = 8f)
        assertTrue(LocationFusion.isImplausibleJump(a, b))
        assertFalse(LocationFusion.isBetter(b, a, now))
    }

    @Test
    fun normalWalkStep_accepted() {
        // ~5 m in 1 s at walking pace
        val a = fix(lat = 35.72000, lon = 51.33000, timeMs = now - 1_000)
        val b = fix(lat = 35.72004, lon = 51.33002, timeMs = now)
        assertFalse(LocationFusion.isImplausibleJump(a, b))
        assertTrue(LocationFusion.isBetter(b, a, now))
    }

    @Test
    fun significantlyNewer_winsUnlessMuchWorse() {
        val old = fix(accuracy = 10f, timeMs = now - 20_000)
        val newerOk = fix(accuracy = 25f, timeMs = now)
        assertTrue(LocationFusion.isBetter(newerOk, old, now))

        val newerBad = fix(accuracy = 80f, timeMs = now)
        assertFalse(LocationFusion.isBetter(newerBad, old, now))
    }

    @Test
    fun quality_bands() {
        assertEquals(LocationQuality.HIGH, LocationFusion.qualityOf(8f, true, "gps"))
        assertEquals(LocationQuality.MEDIUM, LocationFusion.qualityOf(30f, true, "network"))
        assertEquals(LocationQuality.LOW, LocationFusion.qualityOf(120f, true, "gps"))
        assertEquals(LocationQuality.NONE, LocationFusion.qualityOf(10f, false, "gps"))
    }

    @Test
    fun normalizeProvider_aliases() {
        assertEquals("gps", LocationFusion.normalizeProvider("gps"))
        assertEquals("gps", LocationFusion.normalizeProvider("GNSS"))
        assertEquals("network", LocationFusion.normalizeProvider("network"))
        assertEquals("fused", LocationFusion.normalizeProvider("fused"))
        assertEquals("passive", LocationFusion.normalizeProvider("passive"))
    }

    @Test
    fun degraded_flagsCoarseProviders() {
        assertTrue(LocationFusion.isDegraded(10f, "network"))
        assertFalse(LocationFusion.isDegraded(10f, "gps"))
        assertTrue(LocationFusion.isDegraded(80f, "gps"))
    }
}
