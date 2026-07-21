package com.peaks.tracker.data.map

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.peaks.tracker.data.network.NetworkMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView

/**
 * Manages offline map download using osmdroid CacheManager.
 * Improvements:
 * - Smaller default radius and zoomMax to prevent OOM/crash
 * - Online check before starting
 * - Runs setup in coroutine + better error handling
 */
class OfflineMapManager(
    private val context: Context,
    private val networkMonitor: NetworkMonitor
) {

    sealed class DownloadState {
        object Idle : DownloadState()
        object Starting : DownloadState()
        data class Progress(val downloaded: Int, val total: Int) : DownloadState()
        data class Done(val tiles: Int) : DownloadState()
        data class Failed(val reason: String) : DownloadState()
    }

    private val _state = kotlinx.coroutines.flow.MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: kotlinx.coroutines.flow.StateFlow<DownloadState> = _state.asStateFlow()

    fun downloadArea(
        mapView: MapView,
        lat: Double,
        lon: Double,
        radiusMeters: Double = 12000.0,   // Reduced from 20km
        zoomMin: Int = 10,
        zoomMax: Int = 14                 // Reduced from 15 (safer)
    ) {
        if (!networkMonitor.isOnline) {
            _state.value = DownloadState.Failed("برای دانلود نقشه آفلاین باید آنلاین باشید")
            return
        }

        _state.value = DownloadState.Starting

        // Run the heavy work in background
        kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) {
            try {
                val cacheManager = CacheManager(mapView)

                val dLat = radiusMeters / 111320.0
                val dLon = radiusMeters / (111320.0 * kotlin.math.cos(Math.toRadians(lat)).coerceAtLeast(0.01))

                val box = BoundingBox(
                    lat + dLat,
                    lon + dLon,
                    lat - dLat,
                    lon - dLon
                )

                cacheManager.downloadAreaAsync(
                    context,
                    box,
                    zoomMin,
                    zoomMax,
                    object : CacheManager.CacheManagerCallback {
                        override fun onTaskComplete() {
                            _state.value = DownloadState.Done(0)
                        }

                        override fun updateProgress(progress: Int, currentZoom: Int, zoomMin: Int, zoomMax: Int) {
                            _state.value = DownloadState.Progress(progress, 0)
                        }

                        override fun downloadStarted() {}
                        override fun setPossibleTilesInArea(total: Int) {}
                        override fun onTaskFailed(errorCode: Int) {
                            _state.value = DownloadState.Failed("خطای دانلود کد: $errorCode")
                        }
                    }
                )
            } catch (e: Exception) {
                _state.value = DownloadState.Failed(e.message ?: "خطای ناشناخته در دانلود")
            }
        }
    }

    fun reset() {
        _state.value = DownloadState.Idle
    }
}
