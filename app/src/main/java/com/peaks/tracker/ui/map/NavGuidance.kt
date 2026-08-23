package com.peaks.tracker.ui.map

import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.util.GeoUtils
import org.osmdroid.util.GeoPoint
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

enum class NavTurn {
    STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, UTURN,
    SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, ARRIVE
}

data class NavInstruction(
    val turn: NavTurn,
    val distanceM: Double,
    val etaMinutes: Int,
    val offRoute: Boolean = false
)

object NavGuidance {
    private const val EARTH_M = 6_371_000.0
    private const val OFF_ROUTE_M = 90.0

    fun headingForDrive(gps: MapGpsHudState): Float {
        return if (gps.hasGpsCourse && gps.gpsSpeedMps >= 2.2f) {
            gps.gpsCourseDeg
        } else if (gps.hasCompassHeading) {
            gps.userBearing
        } else if (gps.hasGpsCourse) {
            gps.gpsCourseDeg
        } else {
            gps.userBearing
        }
    }

    fun zoomForSpeedKmh(speedKmh: Double): Double = when {
        speedKmh < 15 -> 17.4
        speedKmh < 35 -> 16.8
        speedKmh < 55 -> 16.2
        speedKmh < 80 -> 15.5
        speedKmh < 110 -> 14.8
        else -> 14.2
    }

    /** Point ahead of the car so the user sits in the lower third, Waze-style. */
    fun lookAheadPoint(lat: Double, lon: Double, bearingDeg: Float, speedMps: Float): GeoPoint {
        val dist = (55.0 + speedMps * 9.0).coerceIn(50.0, 260.0)
        val (alat, alon) = destination(lat, lon, bearingDeg.toDouble(), dist)
        return GeoPoint(alat, alon)
    }

    fun etaMinutes(remainingM: Double?, speedMps: Float): Int? {
        if (remainingM == null || remainingM <= 0) return 0
        val kmh = (speedMps * 3.6).toDouble().coerceAtLeast(22.0)
        val hours = (remainingM / 1000.0) / kmh
        return (hours * 60.0).toInt().coerceAtLeast(1)
    }

    fun instruction(
        track: Track?,
        progressIndex: Int,
        lat: Double,
        lon: Double,
        remainingM: Double?,
        speedMps: Float,
        nearestDistM: Double
    ): NavInstruction {
        val eta = etaMinutes(remainingM, speedMps) ?: 0
        val wps = track?.waypoints.orEmpty()
        if (wps.size < 2) {
            return NavInstruction(NavTurn.STRAIGHT, remainingM ?: 0.0, eta)
        }
        val end = wps.last()
        val distEnd = GeoUtils.haversineMeters(lat, lon, end.lat, end.lon)
        if (distEnd < 35) {
            return NavInstruction(NavTurn.ARRIVE, distEnd, 0)
        }
        val off = nearestDistM > OFF_ROUTE_M
        val start = progressIndex.coerceIn(0, wps.lastIndex)
        var acc = 0.0
        var prevBearing: Double? = null
        val look = minOf(wps.lastIndex, start + 80)
        for (i in start until look) {
            val a = if (i == start) lat to lon else wps[i].lat to wps[i].lon
            val b = wps[i + 1]
            val leg = GeoUtils.bearingDegrees(a.first, a.second, b.lat, b.lon)
            val step = GeoUtils.haversineMeters(a.first, a.second, b.lat, b.lon)
            if (prevBearing != null) {
                val delta = GeoUtils.bearingDelta(prevBearing, leg)
                if (abs(delta) >= 28.0 && acc > 18.0) {
                    return NavInstruction(classifyTurn(delta), acc, eta, off)
                }
            }
            prevBearing = leg
            acc += step
            if (acc > 1800) break
        }
        return NavInstruction(NavTurn.STRAIGHT, remainingM ?: acc, eta, off)
    }

    private fun classifyTurn(delta: Double): NavTurn = when {
        delta > 150 || delta < -150 -> NavTurn.UTURN
        delta > 110 -> NavTurn.SHARP_RIGHT
        delta < -110 -> NavTurn.SHARP_LEFT
        delta > 50 -> NavTurn.RIGHT
        delta < -50 -> NavTurn.LEFT
        delta > 28 -> NavTurn.SLIGHT_RIGHT
        delta < -28 -> NavTurn.SLIGHT_LEFT
        else -> NavTurn.STRAIGHT
    }

    private fun destination(lat: Double, lon: Double, bearingDeg: Double, distanceM: Double): Pair<Double, Double> {
        val brng = Math.toRadians(bearingDeg)
        val lat1 = Math.toRadians(lat)
        val lon1 = Math.toRadians(lon)
        val ang = distanceM / EARTH_M
        val lat2 = asin(sin(lat1) * cos(ang) + cos(lat1) * sin(ang) * cos(brng))
        val lon2 = lon1 + atan2(
            sin(brng) * sin(ang) * cos(lat1),
            cos(ang) - sin(lat1) * sin(lat2)
        )
        return Math.toDegrees(lat2) to Math.toDegrees(lon2)
    }
}
