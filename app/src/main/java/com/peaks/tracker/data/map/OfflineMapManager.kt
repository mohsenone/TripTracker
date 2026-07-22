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
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Offline map manager:
 * - Area tile cache via CacheManager (online)
 * - Bundled / downloaded MBTiles for Iran mountains (airplane-mode ready)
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

    private fun setState(s: DownloadState) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            _state.value = s
        } else {
            mainHandler.post { _state.value = s }
        }
    }

    fun offlineMapsDir(): File =
        File(context.filesDir, OFFLINE_DIR).also { if (!it.exists()) it.mkdirs() }

    fun lightMbtilesFile(): File = File(offlineMapsDir(), LIGHT_MBTILES)
    fun darkMbtilesFile(): File = File(offlineMapsDir(), DARK_MBTILES)

    fun mbtilesFileForTheme(dark: Boolean): File? {
        val preferred = if (dark) darkMbtilesFile() else lightMbtilesFile()
        if (preferred.exists() && preferred.length() > 0L) return preferred
        // Fall back to the other pack so offline still works if only one is present.
        val fallback = if (dark) lightMbtilesFile() else darkMbtilesFile()
        return fallback.takeIf { it.exists() && it.length() > 0L }
    }

    /** True when at least the light (or any) MBTiles pack is installed under filesDir. */
    fun isMbtilesInstalled(): Boolean {
        val light = lightMbtilesFile()
        val dark = darkMbtilesFile()
        return (light.exists() && light.length() > 0L) || (dark.exists() && dark.length() > 0L)
    }

    fun getMbtilesSizeMB(): Long {
        var total = 0L
        val light = lightMbtilesFile()
        val dark = darkMbtilesFile()
        if (light.exists()) total += light.length()
        if (dark.exists()) total += dark.length()
        return total / (1024 * 1024)
    }

    /**
     * Install offline MBTiles from app assets (works in airplane mode).
     * Assets live under `assets/offline_maps/`.
     */
    fun installBundledMbtiles(
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        ioScope.launch {
            setState(DownloadState.Starting)
            try {
                val pairs = listOf(
                    ASSET_LIGHT to lightMbtilesFile(),
                    ASSET_DARK to darkMbtilesFile()
                )
                var copied = 0
                val total = pairs.size
                for ((assetPath, dest) in pairs) {
                    copyAssetToFile(assetPath, dest)
                    copied++
                    val progressBytes = dest.length().toInt().coerceAtLeast(1)
                    mainHandler.post {
                        onProgress(copied, total)
                        setState(DownloadState.Progress(progressBytes, progressBytes))
                    }
                }
                if (!isMbtilesInstalled()) {
                    mainHandler.post {
                        setState(DownloadState.Failed("فایل MBTiles در assets یافت نشد"))
                        onComplete(false, "فایل نقشه در برنامه موجود نیست")
                    }
                    return@launch
                }
                mainHandler.post {
                    setState(
                        DownloadState.Done(
                            tiles = 1,
                            message = "نقشه آفلاین MBTiles نصب شد ✓ (حالت هواپیما آماده است)"
                        )
                    )
                    onComplete(true, "نصب موفقیت‌آمیز — نقشه در حالت آفلاین در دسترس است")
                }
            } catch (e: Exception) {
                Log.e(TAG, "installBundledMbtiles failed", e)
                mainHandler.post {
                    setState(DownloadState.Failed(e.message ?: "خطا در نصب نقشه"))
                    onComplete(false, e.message ?: "خطای ناشناخته")
                }
            }
        }
    }

    /**
     * Optional: download full-size MBTiles from a GitHub Release when assets are too large for git.
     * Falls back to bundled assets if the download fails.
     */
    fun downloadOrInstallIranMountains(
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        ioScope.launch {
            setState(DownloadState.Starting)
            // Prefer bundled assets first so airplane mode / offline install always works.
            val am = context.assets
            val hasBundled = try {
                am.open(ASSET_LIGHT).close()
                true
            } catch (_: Exception) {
                false
            }
            if (hasBundled) {
                installBundledMbtiles(onProgress, onComplete)
                return@launch
            }

            if (!networkMonitor.isOnline) {
                mainHandler.post {
                    setState(DownloadState.Failed("برای دانلود نقشه کامل باید آنلاین باشید (یا assets داخلی نصب شود)"))
                    onComplete(false, "آفلاین هستید و assets داخلی موجود نیست")
                }
                return@launch
            }

            try {
                downloadUrlToFile(REMOTE_LIGHT_URL, lightMbtilesFile(), onProgress)
                downloadUrlToFile(REMOTE_DARK_URL, darkMbtilesFile(), onProgress)
                mainHandler.post {
                    setState(DownloadState.Done(1, "نقشه کوه‌های ایران از سرور دانلود و نصب شد ✓"))
                    onComplete(true, "دانلود و نصب موفقیت‌آمیز")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Remote MBTiles download failed", e)
                mainHandler.post {
                    setState(DownloadState.Failed(e.message ?: "خطای دانلود"))
                    onComplete(false, e.message ?: "خطای دانلود")
                }
            }
        }
    }

    fun removeMbtiles() {
        lightMbtilesFile().delete()
        darkMbtilesFile().delete()
        setState(DownloadState.Idle)
    }

    private fun copyAssetToFile(assetPath: String, dest: File) {
        dest.parentFile?.mkdirs()
        context.assets.open(assetPath).use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        }
    }

    private fun downloadUrlToFile(
        url: String,
        dest: File,
        onProgress: (Int, Int) -> Unit
    ) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.absolutePath + ".tmp")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode} for $url")
            }
            val total = conn.contentLength.coerceAtLeast(0)
            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var sum = 0
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        sum += read
                        mainHandler.post {
                            onProgress(sum, if (total > 0) total else sum)
                            setState(DownloadState.Progress(sum, if (total > 0) total else sum))
                        }
                    }
                }
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        } finally {
            conn.disconnect()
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
     * Legacy: cache OpenTopoMap tiles for Iran via network (requires online).
     * Prefer [installBundledMbtiles] / [downloadOrInstallIranMountains] for true offline.
     */
    fun downloadIranMountainsMap(
        @Suppress("UNUSED_PARAMETER") mapView: MapView? = null,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        // Route to MBTiles install path first (bundled assets work offline).
        downloadOrInstallIranMountains(onProgress, onComplete)
    }

    /**
     * Check if Iran mountains map is available (MBTiles or large tile cache).
     */
    fun isIranMountainsCached(): Boolean {
        if (isMbtilesInstalled()) return true
        val cacheDir = File(context.getExternalFilesDir(null), "osmdroid")
        if (!cacheDir.exists()) return false
        val totalSize = cacheDir.walkTopDown().sumOf { it.length() }
        return totalSize > 50 * 1024 * 1024
    }

    /**
     * Get cached map size in MB (MBTiles + osmdroid tile cache).
     */
    fun getCachedMapSizeMB(): Long {
        var total = getMbtilesSizeMB()
        val cacheDir = File(context.getExternalFilesDir(null), "osmdroid")
        if (cacheDir.exists()) {
            total += cacheDir.walkTopDown().sumOf { it.length() } / (1024 * 1024)
        }
        return total
    }

    fun reset() {
        setState(DownloadState.Idle)
    }

    fun cancel() {
        setState(DownloadState.Idle)
    }

    companion object {
        private const val TAG = "OfflineMapManager"
        private const val OFFLINE_DIR = "offline_maps"
        const val LIGHT_MBTILES = "iran-mountains.mbtiles"
        const val DARK_MBTILES = "iran-mountains-dark.mbtiles"
        private const val ASSET_LIGHT = "offline_maps/$LIGHT_MBTILES"
        private const val ASSET_DARK = "offline_maps/$DARK_MBTILES"

        // Optional full packs from GitHub Releases (v2.3-assets). Used only when assets missing.
        private const val REMOTE_LIGHT_URL =
            "https://github.com/mohsenone/PeaksTracker/releases/download/v2.3-assets/iran-mountains.mbtiles"
        private const val REMOTE_DARK_URL =
            "https://github.com/mohsenone/PeaksTracker/releases/download/v2.3-assets/iran-mountains-dark.mbtiles"
    }
}
