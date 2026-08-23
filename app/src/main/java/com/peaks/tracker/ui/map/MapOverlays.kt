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
            color = AndroidColor.parseColor(if (uiState.drivingMode) "#1A73E8" else "#AB47BC")
            strokeWidth = if (uiState.drivingMode) 18f else 14f
            alpha = 240
        }
        title = NAV_REMAINING_TITLE
    }
    mv.overlays.add(remainLine)
}

/** Cache place marker drawables to avoid reallocating bitmaps on every overlay rebuild. */
private val peakMarkerCache = ConcurrentHashMap<String, Drawable>()

/**
 * Compact place marker (≈ half the old 160×140 size).
 * Color/shape vary by OSM type: peak, waterfall, lake, recreation, historic.
 */
internal fun buildPeakMarkerIcon(
    context: android.content.Context,
    label: String = AppStrings.get(R.string.t_9817d4b7d49a),
    placeType: String? = null
): Drawable {
    val cat = com.peaks.tracker.data.model.PlaceCategory.fromOsmType(placeType)
    val cacheKey = "${cat.key}|${label.take(10)}"
    peakMarkerCache[cacheKey]?.let { return it }

    val w = 72
    val h = 78
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply { isAntiAlias = true }
    val cx = w / 2f

    val fillColor = when (cat) {
        com.peaks.tracker.data.model.PlaceCategory.WATERFALL -> "#1A7FA8"
        com.peaks.tracker.data.model.PlaceCategory.LAKE -> "#1B7C86"
        com.peaks.tracker.data.model.PlaceCategory.RECREATION -> "#1F6B4A"
        com.peaks.tracker.data.model.PlaceCategory.HISTORIC -> "#6B3FA0"
        else -> "#C25A12" // peak
    }

    // Soft shadow
    paint.color = AndroidColor.argb(55, 0, 0, 0)
    canvas.drawCircle(cx, 36f, 17f, paint)

    when (cat) {
        com.peaks.tracker.data.model.PlaceCategory.PEAK,
        com.peaks.tracker.data.model.PlaceCategory.ALL -> {
            // Compact mountain triangle
            paint.style = Paint.Style.FILL
            paint.color = AndroidColor.parseColor(fillColor)
            val tri = Path().apply {
                moveTo(cx, 6f)
                lineTo(w - 10f, 42f)
                lineTo(10f, 42f)
                close()
            }
            canvas.drawPath(tri, paint)
            paint.style = Paint.Style.STROKE
            paint.color = AndroidColor.WHITE
            paint.strokeWidth = 2.5f
            canvas.drawPath(tri, paint)
            // Tiny snow cap
            paint.style = Paint.Style.FILL
            paint.color = AndroidColor.WHITE
            val snow = Path().apply {
                moveTo(cx, 6f)
                lineTo(cx + 7f, 20f)
                lineTo(cx - 7f, 20f)
                close()
            }
            canvas.drawPath(snow, paint)
        }
        com.peaks.tracker.data.model.PlaceCategory.WATERFALL -> {
            paint.style = Paint.Style.FILL
            paint.color = AndroidColor.parseColor(fillColor)
            canvas.drawRoundRect(android.graphics.RectF(cx - 10f, 8f, cx + 10f, 40f), 4f, 4f, paint)
            paint.color = AndroidColor.WHITE
            canvas.drawRect(cx - 3f, 14f, cx + 3f, 38f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = AndroidColor.WHITE
            canvas.drawRoundRect(android.graphics.RectF(cx - 10f, 8f, cx + 10f, 40f), 4f, 4f, paint)
        }
        com.peaks.tracker.data.model.PlaceCategory.LAKE -> {
            paint.style = Paint.Style.FILL
            paint.color = AndroidColor.parseColor(fillColor)
            canvas.drawOval(android.graphics.RectF(cx - 16f, 12f, cx + 16f, 40f), paint)
            paint.style = Paint.Style.STROKE
            paint.color = AndroidColor.WHITE
            paint.strokeWidth = 2.5f
            canvas.drawOval(android.graphics.RectF(cx - 16f, 12f, cx + 16f, 40f), paint)
        }
        else -> {
            // Circle pin for recreation / historic
            paint.style = Paint.Style.FILL
            paint.color = AndroidColor.parseColor(fillColor)
            canvas.drawCircle(cx, 22f, 14f, paint)
            val tip = Path().apply {
                moveTo(cx - 8f, 30f)
                lineTo(cx + 8f, 30f)
                lineTo(cx, 46f)
                close()
            }
            canvas.drawPath(tip, paint)
            paint.color = AndroidColor.WHITE
            canvas.drawCircle(cx, 22f, 5f, paint)
        }
    }

    // Compact label strip
    val labelY = 50f
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#F7FAF7")
    val display = if (label.length > 10) label.take(9) + "…" else label
    paint.textSize = 11f
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textAlign = Paint.Align.CENTER
    val tw = (paint.measureText(display) + 10f).coerceIn(28f, w - 4f)
    val left = (w - tw) / 2f
    val rect = android.graphics.RectF(left, labelY, left + tw, labelY + 16f)
    canvas.drawRoundRect(rect, 5f, 5f, paint)
    paint.color = AndroidColor.parseColor(fillColor)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.2f
    canvas.drawRoundRect(rect, 5f, 5f, paint)
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor(fillColor)
    canvas.drawText(display, cx, labelY + 12f, paint)

    val drawable = BitmapDrawable(context.resources, bitmap)
    peakMarkerCache[cacheKey] = drawable
    if (peakMarkerCache.size > 120) {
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

    /**
     * osmdroid's default follow uses [IMapController.animateTo], which pans across
     * the whole country (~10s) from the Tehran default. Snap instantly instead.
     */
    override fun setLocation(location: Location) {
        val wasFollowing = mIsFollowing
        if (wasFollowing) mIsFollowing = false
        super.setLocation(location)
        if (wasFollowing) {
            mIsFollowing = true
            val mv = mMapView ?: return
            mv.controller.stopAnimation(false)
            mv.controller.setCenter(GeoPoint(location.latitude, location.longitude))
        }
    }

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

