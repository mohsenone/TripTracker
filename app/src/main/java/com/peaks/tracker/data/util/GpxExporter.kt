package com.peaks.tracker.data.util

import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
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
            if (wp.elevation > 0) {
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
            val factory = DocumentBuilderFactory.newInstance()
            val parser = factory.newDocumentBuilder()
            val inputSource = InputSource(StringReader(gpxContent))
            val doc = parser.parse(inputSource)
            doc.documentElement.normalize()

            val trkptList = doc.getElementsByTagName("trkpt")
            val waypoints = mutableListOf<Waypoint>()
            var trackName = "مسیر GPX"

            val nameNodes = doc.getElementsByTagName("name")
            if (nameNodes.length > 0) {
                trackName = nameNodes.item(0).textContent ?: "مسیر GPX"
            }

            for (i in 0 until trkptList.length) {
                val node = trkptList.item(i)
                if (node !is Element) continue
                val lat = node.getAttribute("lat").toDoubleOrNull() ?: continue
                val lon = node.getAttribute("lon").toDoubleOrNull() ?: continue
                var elev = 0.0
                val eleNodes = node.getElementsByTagName("ele")
                if (eleNodes.length > 0) {
                    eleNodes.item(0).textContent?.toDoubleOrNull()?.let { elev = it }
                }
                val timeNodes = node.getElementsByTagName("time")
                var timestamp = System.currentTimeMillis()
                if (timeNodes.length > 0) {
                    val timeStr = timeNodes.item(0).textContent
                    parseIso8601(timeStr)?.let { timestamp = it }
                }
                waypoints.add(Waypoint(lat, lon, elev, "gpx", timestamp))
            }

            if (waypoints.isEmpty()) return null

            return Track(
                name = trackName,
                waypoints = waypoints,
                startTime = waypoints.first().timestamp,
                endTime = System.currentTimeMillis()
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
        return try {
            isoFormat.parse(s)?.time
        } catch (e: Exception) {
            null
        }
    }

    private fun escapeXml(s: String): String {
        return s.replace("&", "&")
            .replace("<", "<")
            .replace(">", ">")
            .replace("\"", "\"")
            .replace("'", "&apos;")
    }
}