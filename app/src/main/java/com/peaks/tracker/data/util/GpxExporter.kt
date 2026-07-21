package com.peaks.tracker.data.util

import com.peaks.tracker.data.model.Track
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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
                    """xsi:schemaLocation="http://www.topografix.com/GPX/1/1 """ +
                    """http://www.topografix.com/GPX/1/1/gpx.xsd">"""
        )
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

    fun fileName(track: Track): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(track.startTime))
        val safe = (track.name.ifBlank { "track" })
            .replace(Regex("[^\\w\\u0600-\\u06FF\\- ]"), "")
            .replace(" ", "_")
            .take(40)
        return "PeaksTracker_${safe}_$stamp.gpx"
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
