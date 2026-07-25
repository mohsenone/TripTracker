package com.peaks.tracker.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.location.Location
import com.peaks.tracker.R
import com.peaks.tracker.ui.i18n.AppStrings
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.IMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.util.concurrent.ConcurrentHashMap

/**
 * Map overlay helpers extracted from MapScreen (god-module split, phase 3).
 */

internal const val NAV_REMAINING_TITLE = "nav_remaining"

/** Light GPS tick: replace only the bright remaining-nav polyline without rebuilding markers. */
internal fun updateRemainingNavPolyline(
    mv: MapView,
    uiState: MapUiState,
    gps: MapGpsHudState
) {
    val applied = uiState.appliedTrack ?: return
    if (applied.waypoints.size < 2) return
    val geoPoints = applied.waypoints.map { GeoPoint(it.lat, it.lon, it.elevation) }
    val progressIdx = gps.navProgressIndex.coerceIn(0, geoPoints.lastIndex)

    mv.overlays.removeAll { it is Polyline && it.title == NAV_REMAINING_TITLE }

    if (progressIdx >= geoPoints.lastIndex) return
    val remainingPts = buildList {
        if (gps.gpsHasFix) add(GeoPoint(gps.userLat, gps.userLon))
        addAll(geoPoints.subList(progressIdx, geoPoints.size))
    }
    if (remainingPts.size < 2) return
    val remainLine = Polyline().apply {
        setPoints(remainingPts)
        outlinePaint.apply {
            color = AndroidColor.parseColor("#AB47BC")
            strokeWidth = 14f
            alpha = 240
        }
        title = NAV_REMAINING_TITLE
    }
    mv.overlays.add(remainLine)
}

/** Cache peak marker drawables to avoid reallocating bitmaps on every overlay rebuild. */
private val peakMarkerCache = ConcurrentHashMap<String, Drawable>()

internal fun buildPeakMarkerIcon(context: android.content.Context, label: String = AppStrings.get(R.string.t_9817d4b7d49a)): Drawable {
    val cacheKey = label.take(14)
    peakMarkerCache[cacheKey]?.let { return it }

    val w = 160
    val h = 140
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply { isAntiAlias = true }

    val cx = w / 2f
    val triTop = 18f
    val triBottom = 104f

    paint.color = AndroidColor.argb(50, 0, 0, 0)
    canvas.drawCircle(cx, triBottom - 4f, 20f, paint)

    paint.color = AndroidColor.parseColor("#FF5722")
    paint.style = Paint.Style.FILL
    val path = Path().apply {
        moveTo(cx, triTop)
        lineTo(w - 22f, triBottom)
        lineTo(22f, triBottom)
        close()
    }
    canvas.drawPath(path, paint)

    paint.style = Paint.Style.STROKE
    paint.color = AndroidColor.WHITE
    paint.strokeWidth = 4f
    canvas.drawPath(path, paint)

    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.WHITE
    val snow = Path().apply {
        moveTo(cx, triTop)
        lineTo(cx + 16f, 50f)
        lineTo(cx + 5f, 44f)
        lineTo(cx - 5f, 52f)
        lineTo(cx - 16f, 44f)
        close()
    }
    canvas.drawPath(snow, paint)

    val labelY = triBottom + 20f
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#FFF3E0")
    val tw = if (label.length > 8) w - 16f else w - 40f
    val left = (w - tw) / 2f
    val rect = android.graphics.RectF(left, labelY, left + tw, labelY + 26f)
    canvas.drawRoundRect(rect, 8f, 8f, paint)
    paint.color = AndroidColor.parseColor("#E65100")
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f
    canvas.drawRoundRect(rect, 8f, 8f, paint)

    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#E65100")
    paint.textSize = 22f
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textAlign = Paint.Align.CENTER
    val display = if (label.length > 14) label.take(13) + "…" else label
    canvas.drawText(display, cx, labelY + 19f, paint)

    val drawable = BitmapDrawable(context.resources, bitmap)
    peakMarkerCache[cacheKey] = drawable
    // Cap cache size for memory safety
    if (peakMarkerCache.size > 80) {
        val first = peakMarkerCache.keys.firstOrNull()
        if (first != null) peakMarkerCache.remove(first)
    }
    return drawable
}

internal fun buildDotMarker(context: android.content.Context): Drawable {
    val size = 48
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply { isAntiAlias = true }
    paint.color = AndroidColor.parseColor("#E91E63")
    canvas.drawCircle(size / 2f, size / 2f, 16f, paint)
    paint.color = AndroidColor.WHITE
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 4f
    canvas.drawCircle(size / 2f, size / 2f, 16f, paint)
    return BitmapDrawable(context.resources, bitmap)
}

/** Start marker for a community trail (blue pin; orange when selected). */
internal fun buildCommunityTrailIcon(
    context: android.content.Context,
    selected: Boolean = false
): Drawable {
    val w = 56
    val h = 72
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply { isAntiAlias = true }
    val cx = w / 2f
    val fill = if (selected) "#E65100" else "#0288D1"
    // pin body
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor(fill)
    canvas.drawCircle(cx, 28f, 18f, paint)
    val path = Path().apply {
        moveTo(cx - 12f, 36f)
        lineTo(cx + 12f, 36f)
        lineTo(cx, 66f)
        close()
    }
    canvas.drawPath(path, paint)
    paint.color = AndroidColor.WHITE
    canvas.drawCircle(cx, 28f, 7f, paint)
    return BitmapDrawable(context.resources, bitmap)
}

/**
 * [MyLocationNewOverlay] that always rotates the direction arrow from the device
 * compass (not GPS course). Compass updates call [setCompassAzimuth] at sensor rate
 * so the blue marker turns as fast as the HUD compass rose.
 */
internal class CompassMyLocationOverlay(
    provider: IMyLocationProvider,
    mapView: MapView
) : MyLocationNewOverlay(provider, mapView) {
    @Volatile
    private var compassAzimuth: Float? = null

    /** Degrees clockwise from north (same convention as [android.location.Location.getBearing]). */
    fun setCompassAzimuth(degrees: Float) {
        val normalized = ((degrees % 360f) + 360f) % 360f
        val prev = compassAzimuth
        // Skip tiny no-op invalidates (sensor noise under ~0.3°)
        if (prev != null) {
            var d = normalized - prev
            while (d > 180f) d -= 360f
            while (d < -180f) d += 360f
            if (kotlin.math.abs(d) < 0.3f) {
                compassAzimuth = normalized
                return
            }
        }
        compassAzimuth = normalized
        mMapView?.postInvalidate()
    }

    override fun drawMyLocation(canvas: Canvas, pj: Projection, lastFix: Location) {
        val az = compassAzimuth
        if (az != null) {
            // Clone so we don't permanently mutate the provider's Location instance.
            val oriented = Location(lastFix)
            oriented.bearing = az
            super.drawMyLocation(canvas, pj, oriented)
        } else {
            super.drawMyLocation(canvas, pj, lastFix)
        }
    }
}

/**
 * Third-person user icon (top-down): body circle + head. Used when standing still.
 * [CompassMyLocationOverlay] rotates the direction bitmap with compass heading.
 */
internal fun buildThirdPersonIcon(): Bitmap {
    val size = 96
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint().apply { isAntiAlias = true }
    val cx = size / 2f
    val cy = size / 2f + 6f

    // Soft shadow
    paint.color = AndroidColor.argb(60, 0, 0, 0)
    canvas.drawCircle(cx, cy + 2f, 28f, paint)

    // Body (torso)
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#1565C0")
    canvas.drawCircle(cx, cy, 22f, paint)
    paint.color = AndroidColor.WHITE
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 4f
    canvas.drawCircle(cx, cy, 22f, paint)

    // Head (slightly toward top = facing "forward" when not rotated)
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#42A5F5")
    canvas.drawCircle(cx, cy - 18f, 12f, paint)
    paint.color = AndroidColor.WHITE
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 3f
    canvas.drawCircle(cx, cy - 18f, 12f, paint)

    // Tiny facing notch
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#0D47A1")
    val notch = Path().apply {
        moveTo(cx, cy - 36f)
        lineTo(cx - 8f, cy - 24f)
        lineTo(cx + 8f, cy - 24f)
        close()
    }
    canvas.drawPath(notch, paint)
    return bmp
}

/** Direction chevron for third-person while moving (points up = heading). */
internal fun buildThirdPersonDirectionIcon(): Bitmap {
    val size = 96
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint().apply { isAntiAlias = true }
    val cx = size / 2f

    // Outer glow
    paint.color = AndroidColor.argb(80, 13, 71, 161)
    canvas.drawCircle(cx, size / 2f, 36f, paint)

    // Chevron / arrow pointing up
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#0D47A1")
    val arrow = Path().apply {
        moveTo(cx, 10f)
        lineTo(cx + 28f, 52f)
        lineTo(cx + 12f, 52f)
        lineTo(cx + 12f, 86f)
        lineTo(cx - 12f, 86f)
        lineTo(cx - 12f, 52f)
        lineTo(cx - 28f, 52f)
        close()
    }
    canvas.drawPath(arrow, paint)
    paint.style = Paint.Style.STROKE
    paint.color = AndroidColor.WHITE
    paint.strokeWidth = 4f
    canvas.drawPath(arrow, paint)

    // Center person dot
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#42A5F5")
    canvas.drawCircle(cx, 62f, 10f, paint)
    return bmp
}

internal fun buildNavEndpointIcon(context: android.content.Context, isStart: Boolean): Drawable {
    val size = 56
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply { isAntiAlias = true }
    paint.color = if (isStart) AndroidColor.parseColor("#2E7D32") else AndroidColor.parseColor("#C62828")
    canvas.drawCircle(size / 2f, size / 2f, 18f, paint)
    paint.color = AndroidColor.WHITE
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 4f
    canvas.drawCircle(size / 2f, size / 2f, 18f, paint)
    paint.style = Paint.Style.FILL
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = 22f
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.color = AndroidColor.WHITE
    canvas.drawText(if (isStart) "A" else "B", size / 2f, size / 2f + 8f, paint)
    return BitmapDrawable(context.resources, bitmap)
}

