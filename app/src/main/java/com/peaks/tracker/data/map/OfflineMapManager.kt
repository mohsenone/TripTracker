package com.peaks.tracker.data.map

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.peaks.tracker.data.network.NetworkMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView

/**
 * Manages offline map download using osmdroid [CacheManager].
 *
 * - Online check before starting (avoids silent failures offline)
 * - Bounded default radius/zoom to limit storage and OOM risk
 * - Callbacks posted to main thread for safe StateFlow updates
 */
class OfflineMapManager(
    private val context: Context,
    private val networkMonitor: NetworkMonitor
) {

    sealed class DownloadState {
        data object Idle : DownloadState()
        data object Starting : DownloadState()
        data class Progress(val downloaded: Int, val total: Int) : DownloadState()
        data class Done(val tiles: Int) : DownloadState()
        data class Failed(val reason: String) : DownloadState()
    }

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var possibleTiles: Int = 0

    private fun setState(s: DownloadState) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            _state.value = s
        } else {
            mainHandler.post { _state.value = s }
        }
    }

    /**
     * Download map tiles for a circular area around (lat, lon).
     * @param radiusMeters radius of the area to download (default 12 km)
     * @param zoomMin / zoomMax zoom levels to cache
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
                        setState(DownloadState.Done(possibleTiles))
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

    fun reset() {
        setState(DownloadState.Idle)
    }
}
