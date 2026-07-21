package com.peaks.tracker.data.util

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/**
 * Approximate sunrise / sunset / golden-hour times using NOAA solar equations.
 * Accurate enough for trail planning (±1–2 min).
 */
object SunCalculator {

    data class SunTimes(
        val sunriseMs: Long?,
        val sunsetMs: Long?,
        val solarNoonMs: Long?,
        val goldenHourMorningMs: Long?,
        val goldenHourEveningMs: Long?,
        val dayLengthMinutes: Int?,
        val isPolarDay: Boolean = false,
        val isPolarNight: Boolean = false
    )

    fun forDate(
        lat: Double,
        lon: Double,
        dayMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): SunTimes {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = dayMs }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)

        val n = julianDay(year, month, day) - 2451545.0 + 0.0008
        val jStar = n - lon / 360.0
        val m = (357.5291 + 0.98560028 * jStar) % 360.0
        val mRad = Math.toRadians(m)
        val c = 1.9148 * sin(mRad) + 0.0200 * sin(2 * mRad) + 0.0003 * sin(3 * mRad)
        val lambda = (m + c + 180.0 + 102.9372) % 360.0
        val lambdaRad = Math.toRadians(lambda)
        val jTransit = 2451545.5 + jStar + 0.0053 * sin(mRad) - 0.0069 * sin(2 * lambdaRad)
        val sinDec = sin(lambdaRad) * sin(Math.toRadians(23.4397))
        val dec = asin(sinDec)
        val latRad = Math.toRadians(lat)
        val cosOmega = (sin(Math.toRadians(-0.833)) - sin(latRad) * sin(dec)) /
                (cos(latRad) * cos(dec))

        if (cosOmega < -1.0) {
            return SunTimes(null, null, julianToMs(jTransit), null, null, 24 * 60, isPolarDay = true)
        }
        if (cosOmega > 1.0) {
            return SunTimes(null, null, julianToMs(jTransit), null, null, 0, isPolarNight = true)
        }

        val omega = acos(cosOmega)
        val jRise = jTransit - Math.toDegrees(omega) / 360.0
        val jSet = jTransit + Math.toDegrees(omega) / 360.0

        // Golden hour ~ when sun is 6° above horizon (approx ±1h from rise/set at mid-latitudes)
        val cosOmegaGold = (sin(Math.toRadians(6.0)) - sin(latRad) * sin(dec)) /
                (cos(latRad) * cos(dec))
        val omegaGold = if (cosOmegaGold in -1.0..1.0) acos(cosOmegaGold) else omega * 0.75
        val jGoldMorn = jTransit - Math.toDegrees(omegaGold) / 360.0
        val jGoldEve = jTransit + Math.toDegrees(omegaGold) / 360.0

        val riseMs = julianToMs(jRise)
        val setMs = julianToMs(jSet)
        val dayLen = ((setMs - riseMs) / 60_000L).toInt().coerceAtLeast(0)

        return SunTimes(
            sunriseMs = riseMs,
            sunsetMs = setMs,
            solarNoonMs = julianToMs(jTransit),
            goldenHourMorningMs = julianToMs(jGoldMorn),
            goldenHourEveningMs = julianToMs(jGoldEve),
            dayLengthMinutes = dayLen
        )
    }

    private fun julianDay(year: Int, month: Int, day: Int): Double {
        var y = year
        var m = month
        if (m <= 2) {
            y -= 1
            m += 12
        }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
    }

    /** Julian day → Unix epoch ms (JD 2440587.5 = 1970-01-01 00:00 UTC). */
    private fun julianToMs(jd: Double): Long =
        ((jd - 2440587.5) * 86_400_000.0).toLong()

    fun formatTime(ms: Long?, timeZone: TimeZone = TimeZone.getDefault()): String {
        if (ms == null) return "—"
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = ms }
        return String.format(
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )
    }
}
