package com.peaks.tracker.data.util

import com.peaks.tracker.R
import com.peaks.tracker.ui.i18n.AppStrings
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared geospatial math used across map, distance estimator, and tracking.
 */
object GeoUtils {

    private const val EARTH_RADIUS_M = 6_371_000.0

    /** Great-circle distance in meters between two WGS84 points. */
    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).let { it * it } +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2).let { it * it }
        return EARTH_RADIUS_M * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    /**
     * Initial bearing (degrees 0–360, clockwise from true north)
     * from point A to point B.
     */
    fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val φ1 = Math.toRadians(lat1)
        val φ2 = Math.toRadians(lat2)
        val Δλ = Math.toRadians(lon2 - lon1)
        val y = sin(Δλ) * cos(φ2)
        val x = cos(φ1) * sin(φ2) - sin(φ1) * cos(φ2) * cos(Δλ)
        val θ = Math.toDegrees(atan2(y, x))
        return (θ + 360.0) % 360.0
    }

    /** Shortest angular difference between two bearings (−180…+180). */
    fun bearingDelta(from: Double, to: Double): Double {
        var d = (to - from + 540.0) % 360.0 - 180.0
        if (d <= -180.0) d += 360.0
        return d
    }

    /** Format meters as human-readable distance (localized units). */
    fun formatDistance(meters: Double): String = when {
        meters < 1000 -> "${meters.toInt()} ${AppStrings.get(R.string.unit_m)}"
        else -> String.format(
            "%.1f %s",
            meters / 1000.0,
            AppStrings.get(R.string.unit_km)
        )
    }

    /** Format duration minutes as human-readable localized string. */
    fun formatDurationMinutes(mins: Int): String {
        val minU = AppStrings.get(R.string.unit_min)
        val hU = AppStrings.get(R.string.unit_h)
        if (mins < 60) return "$mins $minU"
        val h = mins / 60
        val m = mins % 60
        return if (m == 0) "$h$hU" else "$h$hU $m$minU"
    }

    /** Estimated walking time in minutes given distance and speed km/h. */
    fun walkingMinutes(distanceMeters: Double, speedKmh: Double = 4.0): Int {
        if (speedKmh <= 0 || distanceMeters < 0) return 0
        val hours = (distanceMeters / 1000.0) / speedKmh
        return (hours * 60).toInt().coerceAtLeast(0)
    }

    /**
     * Naismith-adjusted hiking time (minutes):
     * base walking time + 1 hour per 600 m elevation gain.
     */
    fun naismithMinutes(
        distanceMeters: Double,
        elevationGainM: Double = 0.0,
        speedKmh: Double = 4.0
    ): Int {
        val base = walkingMinutes(distanceMeters, speedKmh)
        val climb = ((elevationGainM.coerceAtLeast(0.0) / 600.0) * 60.0).toInt()
        return base + climb
    }

    /** Pace as min/km for a given distance and elapsed milliseconds. */
    fun paceMinPerKm(distanceMeters: Double, elapsedMs: Long): Double? {
        if (distanceMeters < 10 || elapsedMs < 1000) return null
        val km = distanceMeters / 1000.0
        val minutes = elapsedMs / 60_000.0
        return minutes / km
    }

    fun formatPace(minPerKm: Double): String {
        val m = floor(minPerKm).toInt()
        val s = ((minPerKm - m) * 60).toInt().coerceIn(0, 59)
        return String.format("%d:%02d %s", m, s, AppStrings.get(R.string.unit_pace_per_km))
    }

    /** Cardinal direction label for a bearing (localized). */
    fun cardinalFa(bearing: Double): String {
        val dirs = listOf(
            R.string.cardinal_n, R.string.cardinal_ne, R.string.cardinal_e, R.string.cardinal_se,
            R.string.cardinal_s, R.string.cardinal_sw, R.string.cardinal_w, R.string.cardinal_nw
        )
        val idx = ((bearing + 22.5) / 45.0).toInt() % 8
        return AppStrings.get(dirs[idx])
    }

    /** Decimal degrees → degrees° minutes′ seconds″ */
    fun toDms(decimal: Double, isLat: Boolean): String {
        val abs = kotlin.math.abs(decimal)
        val deg = floor(abs).toInt()
        val minFull = (abs - deg) * 60.0
        val min = floor(minFull).toInt()
        val sec = (minFull - min) * 60.0
        val hemi = when {
            isLat && decimal >= 0 -> "N"
            isLat -> "S"
            decimal >= 0 -> "E"
            else -> "W"
        }
        return String.format("%d°%02d′%05.2f″ %s", deg, min, sec, hemi)
    }

    fun metersToFeet(m: Double): Double = m * 3.28084
    fun feetToMeters(ft: Double): Double = ft / 3.28084
    fun kmToMiles(km: Double): Double = km * 0.621371
    fun milesToKm(mi: Double): Double = mi / 0.621371
}
