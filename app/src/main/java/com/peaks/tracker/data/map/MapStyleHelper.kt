package com.peaks.tracker.data.map

import android.content.Context
import android.util.Log
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.modules.OfflineTileProvider
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import java.io.File

/**
 * Applies theme-aware online tile sources, offline MBTiles providers,
 * and optional rotation gestures (osmdroid "3D terrain" mode).
 */
object MapStyleHelper {

    private const val TAG = "MapStyleHelper"
    private const val TAG_ROTATION = "rotation_gesture_overlay"
    private const val TAG_STYLE = "map_style_key"

    /** CartoDB Dark Matter — good dark basemap for night hiking UI. */
    val DARK_TILES: XYTileSource = XYTileSource(
        "CartoDark",
        0, 19, 256, ".png",
        arrayOf(
            "https://a.basemaps.cartocdn.com/dark_all/",
            "https://b.basemaps.cartocdn.com/dark_all/",
            "https://c.basemaps.cartocdn.com/dark_all/"
        ),
        "© OpenStreetMap © CARTO"
    )

    /** OpenTopoMap — light terrain-friendly basemap for mountains. */
    val LIGHT_TOPO: XYTileSource = XYTileSource(
        "OpenTopoMap",
        0, 17, 256, ".png",
        arrayOf(
            "https://a.tile.opentopomap.org/",
            "https://b.tile.opentopomap.org/",
            "https://c.tile.opentopomap.org/"
        ),
        "© OpenStreetMap © OpenTopoMap (CC-BY-SA)"
    )

    /**
     * Apply the correct tile provider/source for the current theme and offline preference.
     * Safe to call repeatedly; skips work when the style key is unchanged.
     */
    fun applyMapStyle(
        context: Context,
        mapView: MapView,
        darkTheme: Boolean,
        preferOfflineMbtiles: Boolean,
        mbtilesFile: File?
    ) {
        val styleKey = buildString {
            append(if (darkTheme) "dark" else "light")
            append('|')
            append(if (preferOfflineMbtiles && mbtilesFile?.exists() == true) "mbtiles:${mbtilesFile.absolutePath}" else "online")
        }
        if (mapView.getTag(TAG_STYLE.hashCode()) == styleKey) return

        try {
            if (preferOfflineMbtiles && mbtilesFile != null && mbtilesFile.exists() && mbtilesFile.length() > 0L) {
                applyOfflineMbtiles(context, mapView, mbtilesFile)
            } else {
                applyOnlineTiles(context, mapView, darkTheme)
            }
            mapView.setTag(TAG_STYLE.hashCode(), styleKey)
            mapView.invalidate()
        } catch (e: Exception) {
            Log.e(TAG, "applyMapStyle failed, falling back to MAPNIK", e)
            try {
                applyOnlineTiles(context, mapView, darkTheme = false)
            } catch (_: Exception) {
                mapView.setTileSource(TileSourceFactory.MAPNIK)
            }
        }
    }

    private fun applyOfflineMbtiles(context: Context, mapView: MapView, file: File) {
        val receiver = SimpleRegisterReceiver(context.applicationContext)
        val provider = OfflineTileProvider(receiver, arrayOf(file))
        // Ignore archive tile-source name mismatch so any MBTiles schema works.
        provider.archives.forEach { archive ->
            try {
                archive.setIgnoreTileSource(true)
            } catch (_: Exception) {
                // older archives may not support ignore flag
            }
        }
        mapView.setTileProvider(provider)
        mapView.setTileSource(provider.tileSource)
        Log.i(TAG, "Offline MBTiles active: ${file.name}")
    }

    private fun applyOnlineTiles(context: Context, mapView: MapView, darkTheme: Boolean) {
        // Restore a standard network+cache provider when leaving pure offline mode.
        val current = mapView.tileProvider
        if (current is OfflineTileProvider || current !is MapTileProviderBasic) {
            try {
                current.detach()
            } catch (_: Exception) {
            }
            mapView.setTileProvider(MapTileProviderBasic(context.applicationContext))
        }
        val source = if (darkTheme) DARK_TILES else LIGHT_TOPO
        mapView.setTileSource(source)
        Log.i(TAG, "Online tiles: ${source.name()}")
    }

    /**
     * Enable/disable two-finger rotation gestures (osmdroid "3D terrain" mode).
     * True pitch/tilt requires a 3D engine; rotation is the zero-dependency equivalent.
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
        } else {
            existing?.let {
                it.isEnabled = false
                mapView.overlays.remove(it)
            }
            mapView.mapOrientation = 0f
        }
        mapView.invalidate()
    }
}
