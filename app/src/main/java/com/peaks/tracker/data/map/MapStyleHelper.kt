package com.peaks.tracker.data.map

import android.app.Application
import android.content.Context
import android.util.Log
import org.osmdroid.mapsforge.MapsForgeTileProvider
import org.osmdroid.mapsforge.MapsForgeTileSource
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.modules.OfflineTileProvider
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import java.io.File

/**
 * Map style helper — applies user-selected basemap (topo, street, satellite, dark, …)
 * or offline packs when preferred.
 *
 * Offline modes:
 * - Real .mbtiles → [OfflineTileProvider]
 * - OpenAndroMaps .map → Mapsforge vector tiles via [MapsForgeTileProvider]
 *
 * When offline is off, [styleName] is always honored (topo / street / …).
 */
object MapStyleHelper {

    private const val TAG = "MapStyleHelper"
    private const val TAG_ROTATION = "rotation_gesture_overlay"
    private const val TAG_STYLE = "map_style_key"

    /** Primary offline-pack basemap name (download cache key). */
    val LIGHT_TOPO: OnlineTileSourceBase = MapTileSources.DEFAULT

    /** Default online display when no preference is stored. */
    val DEFAULT_DISPLAY: OnlineTileSourceBase = MapTileSources.DEFAULT_DISPLAY

    /** True only for a real MBTiles sqlite archive. */
    fun isRenderableMbtiles(file: File?): Boolean {
        if (file == null || !file.isFile || file.length() < 1024L) return false
        return file.extension.equals("mbtiles", ignoreCase = true)
    }

    /** True for OpenAndroMaps / mapsforge .map files. */
    fun isRenderableMapFile(file: File?): Boolean {
        if (file == null || !file.isFile) return false
        if (!file.extension.equals("map", ignoreCase = true)) return false
        return file.length() >= CountryMapPack.MIN_VALID_MAP_BYTES
    }

    /**
     * Apply tile provider for offline pack or online basemap for [styleName].
     *
     * [preferOfflineMbtiles] + real offline file:
     * - .mbtiles → pure offline raster
     * - .map → Mapsforge offline vector (does not change online style list when offline is off)
     *
     * When offline is not preferred / not available, [styleName] always wins.
     */
    fun applyMapStyle(
        context: Context,
        mapView: MapView,
        preferOfflineMbtiles: Boolean,
        mbtilesFile: File?,
        styleName: String? = null,
        mapFiles: Array<File> = emptyArray()
    ) {
        val source = MapTileSources.byName(styleName)
        val mbtiles = mbtilesFile?.takeIf { isRenderableMbtiles(it) }
        val maps = mapFiles.filter { isRenderableMapFile(it) }.toTypedArray()
            .ifEmpty {
                mbtilesFile?.takeIf { isRenderableMapFile(it) }?.let { arrayOf(it) } ?: emptyArray()
            }

        val offlineMode = when {
            !preferOfflineMbtiles -> "online"
            mbtiles != null -> "mbtiles:${mbtiles.absolutePath}"
            maps.isNotEmpty() -> "mapsforge:${maps.joinToString(",") { it.absolutePath }}"
            else -> "online"
        }

        val styleKey = buildString {
            // When offline, basemap is fixed; still include styleName so toggling offline
            // off immediately restores the selected online style.
            append(if (offlineMode == "online") source.name() else "offline")
            append('|')
            append(offlineMode)
        }
        if (mapView.getTag(TAG_STYLE.hashCode()) == styleKey) return

        try {
            when {
                offlineMode.startsWith("mbtiles:") && mbtiles != null -> {
                    applyOfflineMbtiles(context, mapView, mbtiles)
                }
                offlineMode.startsWith("mapsforge:") && maps.isNotEmpty() -> {
                    applyOfflineMapsforge(context, mapView, maps)
                }
                else -> {
                    applyOnlineTilesWithDiskCache(context, mapView, source)
                }
            }
            mapView.setTag(TAG_STYLE.hashCode(), styleKey)
            mapView.invalidate()
        } catch (e: Exception) {
            Log.e(TAG, "applyMapStyle failed, falling back", e)
            try {
                applyOnlineTilesWithDiskCache(context, mapView, source)
                mapView.setTag(TAG_STYLE.hashCode(), "fallback|${source.name()}")
            } catch (_: Exception) {
                try {
                    applyOnlineTilesWithDiskCache(context, mapView, MapTileSources.DEFAULT_DISPLAY)
                } catch (_: Exception) {
                    mapView.setTileSource(TileSourceFactory.MAPNIK)
                }
            }
        }
    }

    /** @deprecated Use applyMapStyle with styleName — map is no longer forced day-only. */
    @Suppress("UNUSED_PARAMETER")
    fun applyMapStyle(
        context: Context,
        mapView: MapView,
        darkTheme: Boolean,
        preferOfflineMbtiles: Boolean,
        mbtilesFile: File?
    ) {
        applyMapStyle(context, mapView, preferOfflineMbtiles, mbtilesFile, styleName = null)
    }

    private fun applyOfflineMbtiles(context: Context, mapView: MapView, file: File) {
        detachCurrentProvider(mapView)
        val receiver = SimpleRegisterReceiver(context.applicationContext)
        val provider = OfflineTileProvider(receiver, arrayOf(file))
        provider.archives.forEach { archive ->
            try {
                archive.setIgnoreTileSource(true)
            } catch (_: Exception) {
            }
        }
        mapView.setTileProvider(provider)
        mapView.setTileSource(provider.tileSource)
        Log.i(TAG, "Offline MBTiles active: ${file.name} (${file.length() / 1024} KB)")
    }

    private fun applyOfflineMapsforge(context: Context, mapView: MapView, files: Array<File>) {
        // createInstance is idempotent-ish; safe to call if Application already did.
        try {
            val app = context.applicationContext as? Application
            if (app != null) {
                MapsForgeTileSource.createInstance(app)
            }
        } catch (e: Exception) {
            Log.w(TAG, "MapsForgeTileSource.createInstance", e)
        }

        detachCurrentProvider(mapView)

        val forgeSource = MapsForgeTileSource.createFromFiles(files)
        val receiver = SimpleRegisterReceiver(context.applicationContext)
        // null filesystem cache → rendered tiles live in memory/osmdroid default cache path
        val provider = MapsForgeTileProvider(receiver, forgeSource, null)
        mapView.setTileProvider(provider)
        mapView.setTileSource(forgeSource)
        // Reasonable outdoor zoom for vector maps
        try {
            mapView.minZoomLevel = 4.0
            mapView.maxZoomLevel = 20.0
        } catch (_: Exception) {
        }
        Log.i(
            TAG,
            "Offline Mapsforge active: ${files.joinToString { it.name }} " +
                "(${files.sumOf { it.length() } / 1024} KB)"
        )
    }

    private fun detachCurrentProvider(mapView: MapView) {
        val current = mapView.tileProvider
        try {
            // Dispose Mapsforge sources so file handles / render threads release.
            val ts = current?.tileSource
            if (ts is MapsForgeTileSource) {
                try {
                    ts.dispose()
                } catch (_: Exception) {
                }
            }
            current?.detach()
        } catch (_: Exception) {
        }
    }

    /**
     * Standard provider: filesystem tile cache first, then network for [source].
     */
    private fun applyOnlineTilesWithDiskCache(
        context: Context,
        mapView: MapView,
        source: OnlineTileSourceBase
    ) {
        val current = mapView.tileProvider
        if (current is OfflineTileProvider ||
            current is MapsForgeTileProvider ||
            current !is MapTileProviderBasic
        ) {
            detachCurrentProvider(mapView)
            mapView.setTileProvider(MapTileProviderBasic(context.applicationContext))
        }
        mapView.setTileSource(source)
        Log.i(TAG, "Basemap + disk cache: ${source.name()}")
    }

    /**
     * 3D / navigation-style interaction: two-finger rotation + multi-touch zoom.
     * When combined with heading-up during live nav, this feels closer to car/hike navigation apps.
     * (True pitch/tilt needs a GL engine; osmdroid rotation is the practical 3D mode.)
     */
    fun applyTerrain3d(mapView: MapView, enabled: Boolean) {
        val existing = mapView.overlays
            .filterIsInstance<RotationGestureOverlay>()
            .firstOrNull()

        if (enabled) {
            if (existing == null) {
                val overlay = RotationGestureOverlay(mapView).apply {
                    isEnabled = true
                }
                mapView.overlays.add(overlay)
                mapView.setTag(TAG_ROTATION.hashCode(), overlay)
            } else {
                existing.isEnabled = true
            }
            mapView.setMultiTouchControls(true)
            // Slightly denser tiles / higher max zoom for nav feel
            mapView.maxZoomLevel = 20.0
        } else {
            existing?.let {
                it.isEnabled = false
                mapView.overlays.remove(it)
            }
            mapView.mapOrientation = 0f
            mapView.maxZoomLevel = 19.0
        }
        mapView.invalidate()
    }

    /**
     * Navigation heading-up orientation (0 = north-up).
     * Call every compass/GPS tick while navigating for a 3D-nav look.
     */
    private var lastNavHeadingMs: Long = 0L

    fun applyNavHeading(mapView: MapView, bearingDegrees: Float, enabled: Boolean) {
        if (!enabled) return
        val now = System.currentTimeMillis()
        // Cap orientation updates ~12 Hz — avoids redraw thrash while panning
        if (now - lastNavHeadingMs < 80) return
        lastNavHeadingMs = now
        val target = -bearingDegrees
        val current = mapView.mapOrientation
        var delta = target - current
        while (delta > 180f) delta -= 360f
        while (delta < -180f) delta += 360f
        if (kotlin.math.abs(delta) < 0.8f) return
        mapView.mapOrientation = current + delta * 0.35f
    }
}
