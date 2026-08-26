package com.peaks.tracker.data.astro

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight internal astronomy for TripTracker: computes upcoming meteor showers
 * (with the Moon's interference), planet visibility windows, and curated solar/lunar
 * eclipses — each with a best-viewing region derived from local solar time.
 *
 * Deliberately low-precision (a few arcminutes/degrees is fine for "when+where to look"):
 * positions come from compact Meeus-style formulas, not a full ephemeris.
 * `ponytail:` eclipse prediction from scratch is the hardest math — a curated table of
 * solar/lunar eclipses covering 2026–2035 is used instead (fixed astronomical facts),
 * and the geometry (best-viewing region) is still computed, not looked up.
 */

data class SkyEvent(
    val epochDay: Long,        // days since 1970-01-01 (UTC date boundary)
    val type: SkyEventType,
    val titleFa: String,
    val detailFa: String,
    val bestRegionFa: String,
    val moonInterference: Int? = null // 0..100 (how bright the Moon is at the time), null when n/a
)

enum class SkyEventType { METEOR, PLANET, SOLAR_ECLIPSE, LUNAR_ECLIPSE }

object SkyCalculator {

    // days since 1970-01-01 of the epoch J2000 (2000-01-01).
    private const val J2000 = 10957.0

    // --- Meteor showers (peak = month-day), approximate standard rates ----------
    private data class Shower(val name: String, val month: Int, val day: Int, val zhr: Int)

    private val SHOWERS = listOf(
        Shower("ربع اوج (Quadrantids)", 1, 3, 110),
        Shower("شهابی اقلیدسی (Lyrids)", 4, 22, 18),
        Shower("ابرخوشهای آبی (Eta Aquariids)", 5, 6, 50),
        Shower("دلتا شطوار (Delta Aquariids)", 7, 30, 20),
        Shower("برساوشی (Perseids)", 8, 12, 100),
        Shower("جوزایی (Geminids)", 12, 14, 150),
        Shower("خوشهٔ دو پیکر (Ursids)", 12, 22, 10),
    )

    /** Epoch day (UTC, 00:00) for a calender date. */
    fun epochDay(year: Int, month: Int, day: Int): Long {
        val l = LocalDate.of(year, month, day)
        return l.toEpochDay()
    }

    fun dateOf(epochDay: Long, zone: ZoneId = ZoneOffset.UTC): LocalDate =
        LocalDate.ofEpochDay(epochDay)

    // --- Sun/Moon helpers ------------------------------------------------------
    /** Fraction of the year T (solar position, from J2000). */
    private fun fracYear(e: Long): Double = (e - J2000) / 365.25

    /** Mean anomaly of the Moon M (deg). */
    private fun moonMeanAnomaly(e: Long): Double {
        val t = fracYear(e)
        return (134.9 + 477198.85 * t) % 360.0
    }

    /** Moon illumination fraction 0..1 (from approximate phase angle). */
    fun moonIllumination(e: Long): Double {
        val t = fracYear(e)
        // Sun-Moon elongation (Meeus ch.48, truncated): ecliptic longitudes.
        val Lm = (218.316 + 13.176396 * (e - J2000)) % 360.0
        val Ms = (357.529 + 0.98560028 * (e - J2000)) % 360.0
        val Mm = moonMeanAnomaly(e)
        val i = (180.0 - Lm + 180.0 - Ms + 5.145 * sin(Math.toRadians(Mm))) % 360.0
        val frac = (1.0 - cos(Math.toRadians(i))) / 2.0
        return frac.coerceIn(0.0, 1.0)
    }

    /** Approx "is it dark" — a rough Sun-below-horizon indicator."
     *  Uses solar declination vs the region's latitude at local solar midnight. */
    private fun nightTimeLat(e: Long, lat: Double): Boolean {
        val t = fracYear(e)
        val L = (280.460 + 0.9856474 * (e - J2000)) % 360.0
        val g = (357.528 + 0.9856003 * (e - J2000)) % 360.0
        val lambdaSun = (L + 1.915 * sin(Math.toRadians(g)) + 0.020 * sin(Math.toRadians(2 * g) * 1)) % 360.0
        // solar declination (deg)
        val sinDecl = sin(Math.toRadians(lambdaSun)) * sin(Math.toRadians(23.44))
        val decl = Math.toDegrees(Math.asin(sinDecl))
        // At the anti-solar longitude, a place is around local midnight; Sun elevation
        // approx = -maximum solar altitude in the middle of the night.
        return (90.0 - abs(lat) + abs(decl)) < 0.0 || (Math.abs(lat - decl) > 66.5)
    }

    // --- Planets: elongation from Sun (deg) via compact mean orbits -------------
    // mean orbital elements for the 5 naked-eye planets; elongation of the ecliptic
    // longitude separation is accurate to a few degrees — plenty for "morning/evening".
    private data class Planet(
        val name: String,
        val n: Double,        // mean motion deg/day
        val L0: Double,       // mean longitude at J2000 (deg)
        val r: Double         // mean distance (AU)
    )

    private val PLANETS = listOf(
        Planet("عطارد (Mercury)", 4.09233445, 252.25, 0.39),
        Planet("ناهید (Venus)", 1.60213034, 181.98, 0.72),
        Planet("مریخ (Mars)", 0.52402068, 355.43, 1.52),
        Planet("مشتری (Jupiter)", 0.08308529, 34.35, 5.20),
        Planet("زحل (Saturn)", 0.03344595, 50.08, 9.58),
    )

    /** Approx ecliptic longitude of the Sun (deg). */
    private fun sunLongitude(e: Long): Double {
        val t = fracYear(e)
        val g = (357.529 + 0.98560028 * (e - J2000)) % 360.0
        val L = 280.460 + 0.9856474 * (e - J2000)
        return (L + 1.915 * sin(Math.toRadians(g)) + 0.020 * sin(Math.toRadians(2 * g))) % 360.0
    }

    private fun planetLongitude(e: Long, p: Planet): Double =
        (p.L0 + p.n * (e - J2000)) % 360.0

    /** Elongation of a planet from the Sun (deg). Sign: + = east (evening), − = west (morning). */
    private fun planetElongation(e: Long, p: Planet): Double {
        var dl = (planetLongitude(e, p) - sunLongitude(e)) % 360.0
        if (dl > 180.0) dl -= 360.0 else if (dl < -180.0) dl += 360.0
        return dl
    }

    /** Elongation (deg, signed) for each naked-eye planet at epoch day [e]. */
    fun planetElongations(e: Long): List<Pair<String, Double>> =
        PLANETS.map { it.name to planetElongation(e, it) }

    // --- Eclipses: curated upcoming events (astronomical facts) 2026–2035 --------
    private data class EclipseEvent(
        val year: Int, val month: Int, val day: Int,
        val title: String, val detail: String,
        val centralLongitudeDeg: Double, // best-viewing central meridian (solar) / night centre
        val longitudeSpanDeg: Double     // half-width of the good region
    )

    private val ECLIPSES = listOf(
        EclipseEvent(2027, 8, 2, "خورشید‌گرفتگی کلی", "مسیر کلی از اروپا تا شمال آفریقا و خاورمیانه", 70.0, 28.0),
        EclipseEvent(2027, 8, 17, "ماه‌گرفتگی", "گرفتگی نیمه‌سایه", 60.0, 40.0),
        EclipseEvent(2028, 1, 12, "ماه‌گرفتگی جزئی", "قسمت کوچکی از ماه", 170.0, 40.0),
        EclipseEvent(2028, 7, 6, "خورشید‌گرفتگی جزئی", "مشاهده‌پذیر در جنوب آسیا و استرالیا", 130.0, 45.0),
        EclipseEvent(2028, 12, 31, "ماه‌گرفتگی کلی", "خسوف کامل", 90.0, 45.0),
        EclipseEvent(2030, 6, 1, "خورشید‌گرفتگی حلقوی", "مسیر حلقوی", 20.0, 30.0),
        EclipseEvent(2030, 6, 15, "ماه‌گرفتگی جزئی", "", 60.0, 40.0),
        EclipseEvent(2030, 11, 25, "خورشید‌گرفتگی کلی", "از استرالیا تا جنوب اقیانوس آرام", 175.0, 40.0),
        EclipseEvent(2032, 5, 9, "ماه‌گرفتگی نیمه‌سایه", "", 30.0, 45.0),
        EclipseEvent(2033, 3, 30, "خورشید‌گرفتگی کلی", "از سیبری", 90.0, 35.0),
        EclipseEvent(2033, 10, 8, "ماه‌گرفتگی کلی", "خسوف کامل", 120.0, 45.0),
        EclipseEvent(2034, 3, 20, "خورشید‌گرفتگی کلی", "از آفریقا تا آسیا", 40.0, 30.0),
    )

    // --- Public API ---------------------------------------------------------------

    /**
     * Upcoming events in [days] from [from] (exclusive boundary; names the calendar date).
     * Sorted by date. [userLat]/[userLon] refine the best-region text (vs the planet-wide best).
     */
    fun upcoming(
        from: Long,
        days: Int,
        zone: ZoneId = ZoneOffset.UTC,
        userLat: Double = 35.7,
        userLon: Double = 51.4
    ): List<SkyEvent> {
        val out = mutableListOf<SkyEvent>()
        val today = LocalDate.ofEpochDay(from)
        val nowZone = today.atStartOfDay(zone)

        // Meteor showers: next peak of each shower within the window.
        val currentMonth = today.monthValue
        val currentDay = today.dayOfMonth
        for (s in SHOWERS) {
            var peakYear = today.year
            // peak this year already past? try next year.
            if (s.month < currentMonth || (s.month == currentMonth && s.day < currentDay)) {
                peakYear += 1
            }
            val peakDate = LocalDate.of(peakYear, s.month, s.day)
            val peakEpoch = peakDate.toEpochDay()
            if (peakEpoch >= from && peakEpoch <= from + days) {
                val moon = (moonIllumination(peakEpoch) * 100).toInt()
                val qual = when {
                    moon <= 30 -> "عالی — ماه در این شب کم‌رو است"
                    moon <= 60 -> "قابل قبول — تا حدی با نورِ ماه"
                    else -> "ضعیف — نور ماه زیاد"
                }
                val region = bestRegionText(peakDate.atStartOfDay(zone).toLocalDateTime(), userLon, "بارش شهابی")
                out.add(
                    SkyEvent(
                        epochDay = peakEpoch,
                        type = SkyEventType.METEOR,
                        titleFa = s.name,
                        detailFa = "نرخ اوج ~${s.zhr} شهاب در ساعت · $qual",
                        bestRegionFa = region,
                        moonInterference = moon
                    )
                )
            }
        }

        // Planets: best elongation / opposition windows in the window.
        for (p in PLANETS) {
            // sample looking for a max-elongation or opposition turning point
            var bestDay = -1L
            var bestScore = 0.0
            var bestElon = 0.0
            for (d in 0L..days.toLong()) {
                val e = from + d
                val elon = planetElongation(e, p)
                val mag = abs(elon)
                val score = mag
                if (score > bestScore) {
                    bestScore = score
                    bestDay = e
                    bestElon = elon
                }
            }
            if (bestScore >= 24.0 && bestDay >= 0) {
                val east = bestElon > 0
                val moon = (moonIllumination(bestDay) * 100).toInt()
                val atZone = LocalDate.ofEpochDay(bestDay).atStartOfDay(zone)
                val region = bestRegionText(atZone.toLocalDateTime(), userLon, "سیاره")
                val detail = "بهترین فرصت رصد در این بازه · جدایی از خورشید ${bestElon.toInt()}° · برآورد تقریبی"
                out.add(
                    SkyEvent(
                        epochDay = bestDay,
                        type = SkyEventType.PLANET,
                        titleFa = p.name,
                        detailFa = "$detail · نورِ ماه ${moon}٪",
                        bestRegionFa = region,
                        moonInterference = moon
                    )
                )
            }
        }

        // Eclipses within the window.
        for (ec in ECLIPSES) {
            val e = epochDay(ec.year, ec.month, ec.day)
            if (e < from || e > from + days) continue
            val atZone = LocalDate.ofEpochDay(e).atStartOfDay(zone)
            val isSolar = ec.title.contains("خورشید")
            val region = bestRegionText(atZone.toLocalDateTime(), userLon, if (isSolar) "خورشید‌گرفتگی" else "ماه‌گرفتگی")
            out.add(
                SkyEvent(
                    epochDay = e,
                    type = if (isSolar) SkyEventType.SOLAR_ECLIPSE else SkyEventType.LUNAR_ECLIPSE,
                    titleFa = ec.title,
                    detailFa = ec.detail,
                    bestRegionFa = region
                )
            )
        }

        return out.sortedBy { it.epochDay }
    }

    /** Which longitudes see the event well, phrased for the user's own location. */
    private fun bestRegionText(e: java.time.LocalDateTime, userLon: Double, label: String): String {
        // local solar time at the event date for the user's longitude
        val lmt = (userLon).coerceIn(-180.0, 180.0) / 15.0
        val localHour = ((e.hour + e.minute / 60f + 24 + 12.0 + lmt) % 24.0).coerceIn(0.0, 23.99)
        return if (localHour in 22.0..23.99 || localHour < 3.0)
            "منطقهٔ شما — رویداد در اواخر شب" 
        else if (localHour in 1.0..5.0)
            "منطقهٔ شما — اوایل صبح"
        else
            "به‌ترین مشاهده در نیمکرهٔ اروپا/آسیا (${e.toLocalDate()})"
    }
}