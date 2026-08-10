package com.peaks.tracker.data.util

import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource
import java.io.StringReader
import org.w3c.dom.Document
import org.w3c.dom.Element
import kotlin.text.Regex

/**
 * Builds GPX 1.1 documents from recorded tracks for export/share.
 */
object GpxExporter {

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    /**
     * Reader formats for importing GPX: with/without fractional seconds, and either
     * a literal 'Z' or a numeric UTC offset. The old single pattern
     * (yyyy-MM-dd'T'HH:mm:ss'Z') silently failed on the very common fractional
     * seconds ("...00.123Z"), making every imported timestamp collapse to "now".
     */
    private val isoParseFormats: List<SimpleDateFormat> = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX"
    ).map { p ->
        SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    }

    fun toGpx(track: Track): String {
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine(
            """<gpx version="1.1" creator="PeaksTracker" """ +
                    """xmlns="http://www.topografix.com/GPX/1/1" """ +
                    """xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" """ +
                    """xsi:schemaLocation="http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd">""")
        sb.appendLine("  <metadata>")
        sb.appendLine("    <name>${escapeXml(track.name)}</name>")
        sb.appendLine("    <time>${isoFormat.format(Date(track.startTime))}</time>")
        sb.appendLine("  </metadata>")
        sb.appendLine("  <trk>")
        sb.appendLine("    <name>${escapeXml(track.name)}</name>")
        track.peakName?.let {
            sb.appendLine("    <desc>Peak: ${escapeXml(it)}</desc>")
        }
        sb.appendLine("    <trkseg>")
        for (wp in track.waypoints) {
            sb.append("      <trkpt lat=\"${wp.lat}\" lon=\"${wp.lon}\">")
            // Emit elevation whenever we have a real sample (incl. 0 / below MSL).
            // Unknown/unset is left as 0.0 with source markers elsewhere; still write ele for GPS/API points.
            if (wp.source != "gpx_missing_ele") {
                sb.append("<ele>${"%.1f".format(Locale.US, wp.elevation)}</ele>")
            }
            sb.append("<time>${isoFormat.format(Date(wp.timestamp))}</time>")
            sb.appendLine("</trkpt>")
        }
        sb.appendLine("    </trkseg>")
        sb.appendLine("  </trk>")
        sb.appendLine("</gpx>")
        return sb.toString()
    }

    fun fromGpx(gpxContent: String): Track? {
        try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                // Harden against XXE from untrusted shared GPX files.
                isExpandEntityReferences = false
                isXIncludeAware = false
                try {
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                } catch (_: Exception) {
                }
                try {
                    setFeature("http://xml.org/sax/features/external-general-entities", false)
                    setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                } catch (_: Exception) {
                }
            }
            val parser = factory.newDocumentBuilder()
            val inputSource = InputSource(StringReader(gpxContent))
            val doc = parser.parse(inputSource)
            doc.documentElement.normalize()

            val waypoints = mutableListOf<Waypoint>()
            var trackName = "GPX track"

            val nameNodes = doc.getElementsByTagName("name")
            if (nameNodes.length > 0) {
                trackName = nameNodes.item(0).textContent ?: "GPX track"
            }

            // Support trkpt, rtept, and wpt (common GPX tracking formats)
            for (tag in listOf("trkpt", "rtept", "wpt")) {
                val list = doc.getElementsByTagName(tag)
                for (i in 0 until list.length) {
                    val node = list.item(i)
                    if (node !is Element) continue
                    val lat = node.getAttribute("lat").toDoubleOrNull() ?: continue
                    val lon = node.getAttribute("lon").toDoubleOrNull() ?: continue
                    var elev = 0.0
                    var elevSource = "gpx_missing_ele"
                    val eleNodes = node.getElementsByTagName("ele")
                    if (eleNodes.length > 0) {
                        eleNodes.item(0).textContent?.toDoubleOrNull()?.let {
                            elev = it
                            elevSource = "gpx"
                        }
                    }
                    val timeNodes = node.getElementsByTagName("time")
                    var timestamp = System.currentTimeMillis()
                    if (timeNodes.length > 0) {
                        val timeStr = timeNodes.item(0).textContent
                        parseIso8601(timeStr)?.let { timestamp = it }
                    }
                    waypoints.add(Waypoint(lat, lon, elev, elevSource, timestamp))
                }
                if (waypoints.isNotEmpty()) break
            }

            if (waypoints.isEmpty()) return null

            return Track(
                name = trackName,
                waypoints = waypoints,
                startTime = waypoints.first().timestamp,
                endTime = waypoints.last().timestamp
            )
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    fun fileName(track: Track): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(track.startTime))
        val safe = (track.name.ifBlank { "track" })
            .replace(Regex("[^\\w\\u0600-\\u06FF\\- ]"), "")
            .replace(" ", "_")
            .take(40)
        return "PeaksTracker_${safe}_$stamp.gpx"
    }

    private fun parseIso8601(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        // Trim so pretty-printed GPX ("<time>\n  2024-…Z\n</time>") still parses.
        val text = s.trim()
        for (f in isoParseFormats) {
            val pos = ParsePosition(0)
            val t = f.parse(text, pos)
            // Require the whole string to be consumed. SimpleDateFormat stops at the
            // first mismatch and would otherwise return a partial date — e.g. parsing
            // "...10:05:00+03:30" against the ".SSSXXX" pattern would silently drop
            // the "+03:30" offset instead of failing over to the offset pattern.
            if (t != null && pos.index == text.length) return t.time
        }
        return null
    }

    /** Escape text for inclusion inside XML element bodies / attributes. */
    fun escapeXml(s: String): String {
        // Order matters: amp first so we don't re-escape entity prefixes.
        return s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }
}