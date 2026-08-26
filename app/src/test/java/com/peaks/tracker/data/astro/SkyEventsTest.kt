package com.peaks.tracker.data.astro

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyEventsTest {

    @Test
    fun moonIlluminationIsBounded() {
        for (d in 18300L..18400L step 8) {
            val f = SkyCalculator.moonIllumination(d)
            assertTrue("moon@$d=$f", f in 0.0..1.0)
        }
    }

    @Test
    fun perseidsAppearAroundMidAugust() {
        val from = LocalDate.of(2026, 8, 1).toEpochDay()
        val events = SkyCalculator.upcoming(from, 40, ZoneOffset.UTC)
        assertTrue("no meteor events in Aug window", events.any { it.type == SkyEventType.METEOR })
    }

    @Test
    fun eventsAreSortedByDate() {
        val from = LocalDate.of(2026, 7, 1).toEpochDay()
        val events = SkyCalculator.upcoming(from, 90, ZoneOffset.UTC)
        for (i in 1 until events.size) {
            assertTrue(events[i - 1].epochDay <= events[i].epochDay)
        }
    }

    @Test
    fun upcomingWindowHasSolarAndLunarEclipses() {
        val from = LocalDate.of(2027, 8, 1).toEpochDay()
        val events = SkyCalculator.upcoming(from, 40, ZoneOffset.UTC)
        assertTrue("solar eclipse missing", events.any { it.type == SkyEventType.SOLAR_ECLIPSE })
        assertTrue("lunar eclipse missing", events.any { it.type == SkyEventType.LUNAR_ECLIPSE })
    }

    @Test
    fun planetElongationsAreBounded() {
        val from = LocalDate.of(2026, 8, 1).toEpochDay()
        for (e in from..from + 120) {
            for ((name, elon) in SkyCalculator.planetElongations(e)) {
                assertTrue("$name elongation $elon out of range", elon in -180.0..180.0)
            }
        }
    }
}