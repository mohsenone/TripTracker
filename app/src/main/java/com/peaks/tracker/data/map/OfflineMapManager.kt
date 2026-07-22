package com.peaks.tracker.data.map

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.peaks.tracker.data.network.NetworkMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.util.concurrent.Executors

/**
 * Manages offline map download using osmdroid's CacheManager (online caching)
 * and supports offline tile sources (like OpenTopoMap for offline use).
 */
class OfflineMapManager(
    private val context: Context,
    private val networkMonitor: NetworkMonitor
) {

    sealed class DownloadState {
        data object Idle : DownloadState()
        data object Starting : DownloadState()
        data class Progress(val downloaded: Int, val total: Int) : DownloadState()
        data class Done(val tiles: Int, val message: String = "") : DownloadState()
        data class Failed(val reason: String) : DownloadState()
    }

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var possibleTiles = 0
    private val ioScope = CoroutineScope(Dispatchers.IO)
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private fun setState(s: DownloadState) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            _state.value = s
        } else {
            mainHandler.post { _state.value = s }
        }
    }

    /**
     * Download map tiles for a circular area around (lat, lon) using osmdroid's CacheManager.
     * This caches tiles online for offline use.
     */
    fun downloadArea(
        mapView: MapView,
        lat: Double,
        lon: Double,
        radiusMeters: Double = 12_000.0,
        zoomMin: Int = 10,
        zoomMax: Int = 14
    ) {
        if (!networkMonitor.isOnline) {
            setState(DownloadState.Failed("برای دانلود نقشه آفلاین باید آنلاین باشید"))
            return
        }

        setState(DownloadState.Starting)
        possibleTiles = 0

        try {
            val cacheManager = CacheManager(mapView)

            val dLat = radiusMeters / 111_320.0
            val cosLat = kotlin.math.cos(Math.toRadians(lat)).coerceIn(0.01, 1.0)
            val dLon = radiusMeters / (111_320.0 * cosLat)

            val box = BoundingBox(
                /* north */ (lat + dLat).coerceIn(-85.0, 85.0),
                /* east  */ lon + dLon,
                /* south */ (lat - dLat).coerceIn(-85.0, 85.0),
                /* west  */ lon - dLon
            )

            cacheManager.downloadAreaAsync(
                context,
                box,
                zoomMin,
                zoomMax,
                object : CacheManager.CacheManagerCallback {
                    override fun onTaskComplete() {
                        setState(DownloadState.Done(possibleTiles, "نقشه آفلاین ذخیره شد ✓"))
                    }

                    override fun updateProgress(
                        progress: Int,
                        currentZoomLevel: Int,
                        zoomMin: Int,
                        zoomMax: Int
                    ) {
                        setState(DownloadState.Progress(progress, possibleTiles))
                    }

                    override fun downloadStarted() {
                        setState(DownloadState.Progress(0, possibleTiles))
                    }

                    override fun setPossibleTilesInArea(total: Int) {
                        possibleTiles = total
                    }

                    override fun onTaskFailed(errors: Int) {
                        setState(DownloadState.Failed("خطای دانلود (کد: $errors)"))
                    }
                }
            )
        } catch (e: Exception) {
            setState(DownloadState.Failed(e.message ?: "خطای ناشناخته در دانلود"))
        }
    }

    /**
     * Download a pre-built offline map (MBTiles or similar) for Iran mountains.
     * This is a placeholder for future MBTiles integration.
     * For now, we'll use the CacheManager approach with OpenTopoMap tiles.
     */
    fun downloadIranMountainsMap(
        mapView: MapView,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        ioScope.launch {
            setState(DownloadState.Starting)
            try {
                // Use OpenTopoMap tile source for offline caching (better for mountains/hiking)
                val tileSource = TileSourceFactory.getTileSource("OpenTopoMap")
                    ?: XYTileSource("OpenTopoMap", 0, 18, 256, ".png", arrayOf("https://a.tile.opentopomap.org/"))

                // Set tile source temporarily for download
                val originalSource = mapView.tileProvider.tileSource
                mapView.tileProvider.tileSource = tileSource

                val cacheManager = CacheManager(mapView)

                // Iran bounding box: covers Alborz, Zagros, Central mountains
                // Lat: 25.0 to 39.8, Lon: 44.0 to 63.5
                // We'll download in chunks to avoid OOM
                val iranBox = BoundingBox(39.8, 63.5, 25.0, 44.0)

                // Download zoom levels 8-15 (good for hiking, reasonable size)
                cacheManager.downloadAreaAsync(
                    context,
                    iranBox,
                    8,
                    15,
                    object : CacheManager.CacheManagerCallback {
                        override fun onTaskComplete() {
                            mapView.tileProvider.tileSource = originalSource
                            mainHandler.post {
                                setState(DownloadState.Done(possibleTiles, "نقشه کوه‌های ایران (OpenTopoMap) ذخیره شد ✓"))
                                onComplete(true, "نصب موفقیت‌آمیز")
                            }
                        }

                        override fun updateProgress(
                            progress: Int,
                            currentZoomLevel: Int,
                            zoomMin: Int,
                            zoomMax: Int
                        ) {
                            mainHandler.post {
                                onProgress(progress, possibleTiles)
                                setState(DownloadState.Progress(progress, possibleTiles))
                            }
                        }

                        override fun downloadStarted() {
                            mainHandler.post {
                                setState(DownloadState.Progress(0, possibleTiles))
                            }
                        }

                        override fun setPossibleTilesInArea(total: Int) {
                            possibleTiles = total
                        }

                        override fun onTaskFailed(errors: Int) {
                            mapView.tileProvider.tileSource = originalSource
                            mainHandler.post {
                                setState(DownloadState.Failed("خطای دانلود (کد: $errors)"))
                                onComplete(false, "خطای دانلود: $errors")
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                Log.e("OfflineMapManager", "Iran map download failed", e)
                mainHandler.post {
                    setState(DownloadState.Failed(e.message ?: "خطا در دانلود نقشه ایران"))
                    onComplete(false, e.message ?: "خطای ناشناخته")
                }
            }
        }
    }

    /**
     * Check if Iran mountains map is cached (heuristic: check cache size)
     */
    fun isIranMountainsCached(): Boolean {
        val cacheDir = File(context.getExternalFilesDir(null), "osmdroid")
        if (!cacheDir.exists()) return false
        val totalSize = cacheDir.walkTopDown().sumOf { it.length() }
        // > 50MB suggests significant offline map data
        return totalSize > 50 * 1024 * 1024
    }

    /**
     * Get cached map size in MB
     */
    fun getCachedMapSizeMB(): Long {
        val cacheDir = File(context.getExternalFilesDir(null), "osmdroid")
        if (!cacheDir.exists()) return 0
        return cacheDir.walkTopDown().sumOf { it.length() } / (1024 * 1024)
    }

    fun reset() {
        setState(DownloadState.Idle)
    }

    fun cancel() {
        setState(DownloadState.Idle)
    }
}