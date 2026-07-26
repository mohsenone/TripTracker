package com.peaks.tracker.data.map

import android.content.Context
import android.util.Log
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.modules.OfflineTileProvider
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import java.io.File

/**
 * Map style helper — applies user-selected basemap (topo, street, satellite, dark, …).
 * Default display: OpenTopoMap. Offline MBTiles override when preferred.
 * App dark theme does NOT force map tiles; user may pick Carto Dark explicitly.
 */
object MapStyleHelper {

    private const val TAG = "MapStyleHelper"
    private const val TAG_ROTATION = "rotation_gesture_overlay"
    private const val TAG_STYLE = "map_style_key"

    /** Primary offline-pack basemap name (download cache key). */
    val LIGHT_TOPO: OnlineTileSourceBase = MapTileSources.DEFAULT

    /** Default online display when no preference is stored. */
    val DEFAULT_DISPLAY: OnlineTileSourceBase = MapTileSources.DEFAULT_DISPLAY

    /**
     * Apply tile provider for offline MBTiles or online basemap for [styleName].
     * [preferOfflineMbtiles] uses pure offline provider when file exists (fast pan).
     */
    fun applyMapStyle(
        context: Context,
        mapView: MapView,
        preferOfflineMbtiles: Boolean,
        mbtilesFile: File?,
        styleName: String? = null
    ) {
        val source = MapTileSources.byName(styleName)
        val styleKey = buildString {
            append(source.name())
            append('|')
            append(
                if (preferOfflineMbtiles && mbtilesFile?.exists() == true) {
                    "mbtiles:${mbtilesFile.absolutePath}"
                } else {
                    "online_cache"
                }
            )
        }
        if (mapView.getTag(TAG_STYLE.hashCode()) == styleKey) return

        try {
            if (preferOfflineMbtiles && mbtilesFile != null && mbtilesFile.exists() && mbtilesFile.length() > 0L) {
                applyOfflineMbtiles(context, mapView, mbtilesFile)
            } else {
                applyOnlineTilesWithDiskCache(context, mapView, source)
            }
            mapView.setTag(TAG_STYLE.hashCode(), styleKey)
            mapView.invalidate()
        } catch (e: Exception) {
            Log.e(TAG, "applyMapStyle failed, falling back", e)
            try {
                applyOnlineTilesWithDiskCache(context, mapView, MapTileSources.DEFAULT)
            } catch (_: Exception) {
                mapView.setTileSource(TileSourceFactory.MAPNIK)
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

    /**
     * Standard provider: filesystem tile cache first, then network for [source].
     */
    private fun applyOnlineTilesWithDiskCache(
        context: Context,
        mapView: MapView,
        source: OnlineTileSourceBase
    ) {
        val current = mapView.tileProvider
        if (current is OfflineTileProvider || current !is MapTileProviderBasic) {
            try {
                current.detach()
            } catch (_: Exception) {
            }
            mapView.setTileProvider(MapTileProviderBasic(context.applicationContext))
        }
        mapView.setTileSource(source)
        Log.i(TAG, "Basemap + disk cache: ${source.name()}")
    }

    /**
     * 3D-style interaction: two-finger rotation + multi-touch.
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
