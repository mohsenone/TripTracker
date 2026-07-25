package com.peaks.tracker.data.map

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.peaks.tracker.data.network.NetworkMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Offline map manager v2.9:
 * - Fast CDN basemap (Esri World Topo) with failover to OSM FR / OpenTopoMap
 * - Resumable parallel tile download (skips cached tiles after pause/kill)
 * - Foreground service for true background download
 * - HTTP Range resume for remote MBTiles files
 */
class OfflineMapManager(
    private val context: Context,
    private val networkMonitor: NetworkMonitor
) {
    /** Set by [cancel]; Cancelled handler must not re-persist a Paused job after explicit cancel. */
    private val userCancelled = AtomicBoolean(false)

    sealed class DownloadState {
        data object Idle : DownloadState()
        data object Starting : DownloadState()
        data class Progress(
            val percent: Int,
            val downloadedBytes: Long,
            val totalBytes: Long,
            val remainingBytes: Long,
            val label: String = "",
            val countryId: String? = null,
            /** true when progress includes tiles already on disk (resume) */
            val resumable: Boolean = true
        ) : DownloadState()

        /** User paused or process interrupted mid-pack — can resume without re-download. */
        data class Paused(
            val percent: Int,
            val downloadedBytes: Long,
            val totalBytes: Long,
            val label: String = "",
            val countryId: String? = null
        ) : DownloadState()

        data class Done(
            val tiles: Int,
            val message: String = "",
            val totalBytes: Long = 0L,
            val countryId: String? = null
        ) : DownloadState()

        data class Failed(val reason: String, val countryId: String? = null) : DownloadState()
    }

    /** Persisted job so resume survives app kill. */
    data class PendingJob(
        val kind: String, // country | area
        val packId: String? = null,
        val name: String = "",
        val north: Double = 0.0,
        val south: Double = 0.0,
        val east: Double = 0.0,
        val west: Double = 0.0,
        val zoomMin: Int = 7,
        val zoomMax: Int = 12,
        val lat: Double = 0.0,
        val lon: Double = 0.0,
        val radiusMeters: Double = 0.0,
        val lastPercent: Int = 0,
        val lastBytes: Long = 0L,
        val estBytes: Long = 0L
    )

    /**
     * Downloadable country basemap. Real offline = tile cache for [bounding box] + zoom range.
     * Tiny bundled MBTiles (< [MIN_VALID_MBTILES_BYTES]) are demo stubs and are ignored.
     */
    data class CountryMapPack(
        val id: String,
        val nameFa: String,
        val flagEmoji: String,
        val description: String,
        val fileName: String,
        val assetPath: String? = null,
        val remoteUrl: String? = null,
        /** Group key for hierarchical UI (e.g. "iran", "turkey"). */
        val regionId: String = "other",
        val regionName: String = "Other",
        /** North, south, east, west (WGS84) for full-country tile download */
        val north: Double,
        val south: Double,
        val east: Double,
        val west: Double,
        val zoomMin: Int,
        val zoomMax: Int,
        val available: Boolean = true
    ) {
        fun estimateTileCount(): Int {
            var total = 0
            for (z in zoomMin..zoomMax) {
                total += tilesForZoom(z)
            }
            return total
        }

        fun estimateSizeBytes(): Long = estimateTileCount() * AVG_TILE_BYTES

        fun sizeHintFa(): String {
            val mb = estimateSizeBytes() / (1024.0 * 1024.0)
            return when {
                mb >= 1024 -> String.format(java.util.Locale.US, "~%.1f GB · zoom %d–%d", mb / 1024.0, zoomMin, zoomMax)
                else -> String.format(java.util.Locale.US, "~%.0f MB · zoom %d–%d · Wi‑Fi recommended", mb, zoomMin, zoomMax)
            }
        }

        private fun tilesForZoom(z: Int): Int {
            val n = 1 shl z
            val xMin = lonToTileX(west, z).coerceIn(0, n - 1)
            val xMax = lonToTileX(east, z).coerceIn(0, n - 1)
            val yMin = latToTileY(north, z).coerceIn(0, n - 1)
            val yMax = latToTileY(south, z).coerceIn(0, n - 1)
            val w = (max(xMin, xMax) - min(xMin, xMax) + 1)
            val h = (max(yMin, yMax) - min(yMin, yMax) + 1)
            return w * h
        }

        private fun lonToTileX(lon: Double, z: Int): Int {
            val n = 1 shl z
            return (((lon + 180.0) / 360.0) * n).toInt()
        }

        private fun latToTileY(lat: Double, z: Int): Int {
            val n = 1 shl z
            val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
            val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
            return y.toInt()
        }
    }

    data class DownloadedRegion(
        val id: String = UUID.randomUUID().toString(),
        val name: String,
        val lat: Double,
        val lon: Double,
        val radiusMeters: Double,
        val zoomMin: Int,
        val zoomMax: Int,
        val tileCount: Int,
        val sizeBytes: Long,
        val downloadedAt: Long = System.currentTimeMillis(),
        /** When set, this region is a full country pack */
        val countryId: String? = null
    )

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    private val _regions = MutableStateFlow<List<DownloadedRegion>>(emptyList())
    val regions: StateFlow<List<DownloadedRegion>> = _regions.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private val tileDownloader = ResumableTileDownloader()
    private val gson = Gson()
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var activePendingJob: PendingJob? = null

    init {
        _regions.value = loadRegions()
        // Remove tiny demo MBTiles left over from older versions so they are not treated as "installed".
        purgeDemoMbtiles()
        // Surface interrupted download as Paused so UI can offer Resume.
        loadPendingJob()?.let { job ->
            activePendingJob = job
            setState(
                DownloadState.Paused(
                    percent = job.lastPercent,
                    downloadedBytes = job.lastBytes,
                    totalBytes = job.estBytes,
                    label = "Paused download — ready to resume (cached tiles kept)",
                    countryId = job.packId
                )
            )
        }
    }

    fun hasResumableJob(): Boolean = activePendingJob != null || loadPendingJob() != null

    fun resumableCountryId(): String? =
        activePendingJob?.packId ?: loadPendingJob()?.packId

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

    fun countryFile(pack: CountryMapPack): File = File(offlineMapsDir(), pack.fileName)

    private fun isValidMbtiles(file: File): Boolean =
        file.exists() && file.length() >= MIN_VALID_MBTILES_BYTES

    private fun purgeDemoMbtiles() {
        COUNTRY_PACKS.forEach { pack ->
            val f = countryFile(pack)
            if (f.exists() && f.length() < MIN_VALID_MBTILES_BYTES) {
                Log.w(TAG, "Removing demo/placeholder MBTiles: ${f.name} (${f.length()} B)")
                f.delete()
            }
        }
        val legacy = lightMbtilesFile()
        if (legacy.exists() && legacy.length() < MIN_VALID_MBTILES_BYTES) {
            legacy.delete()
        }
        File(offlineMapsDir(), DARK_MBTILES_LEGACY).delete()
    }

    fun isCountryInstalled(pack: CountryMapPack): Boolean {
        if (isValidMbtiles(countryFile(pack))) return true
        // Full country tile pack recorded after successful download
        return _regions.value.any { it.countryId == pack.id && it.tileCount > 100 }
    }

    fun getCountrySizeBytes(pack: CountryMapPack): Long {
        val f = countryFile(pack)
        if (isValidMbtiles(f)) return f.length()
        return _regions.value
            .filter { it.countryId == pack.id }
            .sumOf { it.sizeBytes }
            .takeIf { it > 0L }
            ?: 0L
    }

    fun listCountryPacks(): List<CountryMapPack> = COUNTRY_PACKS

    /** Only real (large) MBTiles files — never the 60KB demo. */
    fun mbtilesFile(): File? =
        COUNTRY_PACKS.asSequence()
            .map { countryFile(it) }
            .firstOrNull { isValidMbtiles(it) }

    @Deprecated("Dark map removed; use mbtilesFile()", ReplaceWith("mbtilesFile()"))
    fun mbtilesFileForTheme(@Suppress("UNUSED_PARAMETER") dark: Boolean): File? = mbtilesFile()

    fun isMbtilesInstalled(): Boolean =
        mbtilesFile() != null || COUNTRY_PACKS.any { isCountryInstalled(it) }

    fun getMbtilesSizeBytes(): Long =
        COUNTRY_PACKS.sumOf { getCountrySizeBytes(it) }

    fun getMbtilesSizeMB(): Long = getMbtilesSizeBytes() / (1024 * 1024)

    fun tileCacheDir(): File = File(context.getExternalFilesDir(null), "osmdroid")

    fun getTileCacheSizeBytes(): Long {
        val cacheDir = tileCacheDir()
        if (!cacheDir.exists()) return 0L
        return cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun getCachedMapSizeMB(): Long {
        return (getMbtilesSizeBytes() + getTileCacheSizeBytes()) / (1024 * 1024)
    }

    fun listManagedMaps(): List<ManagedMapEntry> {
        val list = mutableListOf<ManagedMapEntry>()
        COUNTRY_PACKS.forEach { pack ->
            if (isCountryInstalled(pack)) {
                list += ManagedMapEntry(
                    id = "country_${pack.id}",
                    title = "Full map ${pack.nameFa}",
                    subtitle = "Offline · ${pack.sizeHintFa()}",
                    sizeBytes = getCountrySizeBytes(pack).takeIf { it > 0 }
                        ?: pack.estimateSizeBytes(),
                    kind = ManagedKind.COUNTRY,
                    countryId = pack.id
                )
            }
        }
        _regions.value.filter { it.countryId == null }.forEach { r ->
            list += ManagedMapEntry(
                id = r.id,
                title = r.name,
                subtitle = "Zoom ${r.zoomMin}–${r.zoomMax} · ${r.tileCount} tiles",
                sizeBytes = r.sizeBytes,
                kind = ManagedKind.REGION,
                region = r
            )
        }
        val cacheBytes = getTileCacheSizeBytes()
        if (cacheBytes > 0L) {
            list += ManagedMapEntry(
                id = "tile_cache",
                title = "Map tile cache",
                subtitle = "osmdroid files (primary offline source)",
                sizeBytes = cacheBytes,
                kind = ManagedKind.TILE_CACHE
            )
        }
        return list
    }

    data class ManagedMapEntry(
        val id: String,
        val title: String,
        val subtitle: String,
        val sizeBytes: Long,
        val kind: ManagedKind,
        val region: DownloadedRegion? = null,
        val countryId: String? = null
    )

    enum class ManagedKind { COUNTRY, REGION, TILE_CACHE }

    fun deleteManaged(entry: ManagedMapEntry) {
        when (entry.kind) {
            ManagedKind.COUNTRY -> {
                val pack = COUNTRY_PACKS.find { it.id == entry.countryId }
                if (pack != null) removeCountry(pack)
                else removeMbtiles()
            }
            ManagedKind.REGION -> {
                val remaining = _regions.value.filterNot { it.id == entry.id }
                saveRegions(remaining)
            }
            ManagedKind.TILE_CACHE -> clearTileCache()
        }
    }

    fun removeCountry(pack: CountryMapPack) {
        countryFile(pack).delete()
        if (pack.id == COUNTRY_IRAN) {
            lightMbtilesFile().delete()
            File(offlineMapsDir(), DARK_MBTILES_LEGACY).delete()
        }
        saveRegions(_regions.value.filterNot { it.countryId == pack.id })
        setState(DownloadState.Idle)
    }

    fun clearTileCache() {
        val cacheDir = tileCacheDir()
        if (cacheDir.exists()) {
            cacheDir.listFiles()?.forEach { child ->
                if (child.isDirectory) child.deleteRecursively() else child.delete()
            }
        }
        saveRegions(emptyList())
        setState(DownloadState.Idle)
    }

    fun installBundledMbtiles(
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit = { _, _, _ -> },
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val iran = COUNTRY_PACKS.first { it.id == COUNTRY_IRAN }
        downloadCountry(iran, mapView = null, onProgress = onProgress, onComplete = onComplete)
    }

    /**
     * Download a full country offline map via resumable parallel tile crawl (CDN + failover).
     * Ignores the old 60KB demo MBTiles in assets. Runs in a foreground service (background OK).
     */
    fun downloadCountry(
        pack: CountryMapPack,
        mapView: MapView? = null,
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit = { _, _, _ -> },
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        if (!pack.available) {
            setState(DownloadState.Failed("Map “${pack.nameFa}” is not available yet", pack.id))
            onComplete(false, "Coming soon")
            return
        }
        if (!networkMonitor.isOnline) {
            setState(DownloadState.Failed("You must be online to download ${pack.nameFa}", pack.id))
            onComplete(false, "You are offline — connect to the internet")
            return
        }

        // Prefer a real large remote MBTiles if configured and reachable; else tile crawl.
        val remote = pack.remoteUrl
        if (!remote.isNullOrBlank()) {
            downloadScope.launch {
                try {
                    setState(DownloadState.Starting)
                    if (tryRemoteMbtiles(remote, pack, onProgress)) {
                        markCountryInstalled(pack, tileCount = 1, sizeBytes = countryFile(pack).length())
                        mainHandler.post {
                            setState(
                                DownloadState.Done(
                                    1,
                                    "Full map ${pack.nameFa} downloaded ✓",
                                    countryFile(pack).length(),
                                    pack.id
                                )
                            )
                            onComplete(true, "Full map ${pack.nameFa} is ready")
                        }
                        return@launch
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Remote MBTiles unavailable, falling back to tile download", e)
                }
                mainHandler.post {
                    startCountryTileDownload(pack, mapView, onProgress, onComplete)
                }
            }
            return
        }

        startCountryTileDownload(pack, mapView, onProgress, onComplete)
    }

    private fun tryRemoteMbtiles(
        url: String,
        pack: CountryMapPack,
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit
    ): Boolean {
        val dest = countryFile(pack)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode !in 200..299) return false
            val total = conn.contentLengthLong
            // Reject tiny placeholders
            if (total in 1 until MIN_VALID_MBTILES_BYTES) return false
            downloadUrlToFile(url, dest, onProgress, pack.id, "Download ${pack.nameFa}")
            return isValidMbtiles(dest)
        } catch (e: Exception) {
            Log.w(TAG, "tryRemoteMbtiles failed", e)
            dest.delete()
            return false
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Full-country tile crawl with parallel HTTP + resume + background FGS.
     * Does not need MapView / dialogs (safe from Application context).
     */
    private fun startCountryTileDownload(
        pack: CountryMapPack,
        @Suppress("UNUSED_PARAMETER") mapView: MapView?,
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit,
        onComplete: (Boolean, String) -> Unit
    ) {
        try {
            ensureOfflineStorageReady()
        } catch (e: Exception) {
            Log.e(TAG, "storage not ready", e)
            setState(
                DownloadState.Failed(
                    "Storage unavailable: ${e.message}",
                    pack.id
                )
            )
            onComplete(false, "Storage error")
            return
        }

        val box = BoundingBox(
            pack.north.coerceIn(-85.0, 85.0),
            pack.east,
            pack.south.coerceIn(-85.0, 85.0),
            pack.west
        )
        val estTiles = pack.estimateTileCount().coerceAtLeast(1)
        val estBytes = pack.estimateSizeBytes()
        val job = PendingJob(
            kind = KIND_COUNTRY,
            packId = pack.id,
            name = pack.nameFa,
            north = pack.north,
            south = pack.south,
            east = pack.east,
            west = pack.west,
            zoomMin = pack.zoomMin,
            zoomMax = pack.zoomMax,
            estBytes = estBytes
        )
        runTileJob(
            job = job,
            box = box,
            zoomMin = pack.zoomMin,
            zoomMax = pack.zoomMax,
            countryId = pack.id,
            startLabel = "Preparing ${pack.nameFa} (~$estTiles tiles · Iran-friendly servers)…",
            onProgress = onProgress,
            onComplete = { ok, msg, tiles, size ->
                if (ok) {
                    markCountryInstalled(pack, tiles, size)
                }
                onComplete(ok, msg)
            }
        )
    }

    private fun runTileJob(
        job: PendingJob,
        box: BoundingBox,
        zoomMin: Int,
        zoomMax: Int,
        countryId: String?,
        startLabel: String,
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit = { _, _, _ -> },
        onComplete: (ok: Boolean, msg: String, tiles: Int, sizeBytes: Long) -> Unit
    ) {
        if (downloadJob?.isActive == true) {
            setState(DownloadState.Failed("Another download is already running", countryId))
            onComplete(false, "Wait for the current download to finish", 0, 0L)
            return
        }

        userCancelled.set(false)
        activePendingJob = job
        savePendingJob(job)
        setState(DownloadState.Starting)
        setState(
            DownloadState.Progress(
                percent = job.lastPercent,
                downloadedBytes = job.lastBytes,
                totalBytes = job.estBytes.coerceAtLeast(1L),
                remainingBytes = (job.estBytes - job.lastBytes).coerceAtLeast(0L),
                label = startLabel,
                countryId = countryId,
                resumable = true
            )
        )

        OfflineMapDownloadService.start(context)
        val sizeBefore = getTileCacheSizeBytes()

        downloadJob = downloadScope.launch {
            val result = tileDownloader.downloadArea(
                box = box,
                zoomMin = zoomMin,
                zoomMax = zoomMax,
                sources = MapTileSources.DOWNLOAD_CANDIDATES,
                onProgress = { p ->
                    val totalBytes = if (p.total > 0) p.total * AVG_TILE_BYTES else job.estBytes
                    val downloadedBytes = p.done * AVG_TILE_BYTES
                    val label = buildString {
                        append(job.name.ifBlank { "Map" })
                        append(" · zoom ")
                        append(p.currentZoom)
                        append(" · ")
                        append(MapTileSources.displayLabelFa(MapTileSources.byName(p.sourceName)))
                        if (p.skipped > 0) {
                            append(" · resume ")
                            append(p.skipped)
                            append(" tiles")
                        }
                    }
                    val updated = job.copy(
                        lastPercent = p.percent,
                        lastBytes = downloadedBytes,
                        estBytes = totalBytes
                    )
                    activePendingJob = updated
                    // Persist every few percent so kill → resume works.
                    if (p.percent % 3 == 0) savePendingJob(updated)

                    setState(
                        DownloadState.Progress(
                            percent = p.percent,
                            downloadedBytes = downloadedBytes,
                            totalBytes = totalBytes,
                            remainingBytes = (totalBytes - downloadedBytes).coerceAtLeast(0),
                            label = label,
                            countryId = countryId,
                            resumable = true
                        )
                    )
                    mainHandler.post {
                        onProgress(p.percent, downloadedBytes, totalBytes)
                    }
                }
            )

            when (result) {
                is ResumableTileDownloader.Result.Success -> {
                    val sizeAfter = getTileCacheSizeBytes()
                    val gained = (sizeAfter - sizeBefore).coerceAtLeast(0L)
                    val size = when {
                        result.bytesDownloaded > 0L -> result.bytesDownloaded +
                            (result.skipped * AVG_TILE_BYTES)
                        gained > 0L -> gained
                        else -> result.total * AVG_TILE_BYTES
                    }
                    clearPendingJob()
                    activePendingJob = null
                    val msg = buildString {
                        append("Download complete ✓ (")
                        append(formatBytesFa(size))
                        append(")")
                        if (result.skipped > 0) {
                            append(" — ")
                            append(result.skipped)
                            append(" tiles already cached")
                        }
                    }
                    setState(
                        DownloadState.Done(
                            tiles = result.total,
                            message = msg,
                            totalBytes = size,
                            countryId = countryId
                        )
                    )
                    mainHandler.post {
                        onComplete(true, msg, result.total, size)
                    }
                }
                is ResumableTileDownloader.Result.Cancelled -> {
                    if (userCancelled.get()) {
                        // Explicit cancel — stay Idle; do not re-save a resumable pending job.
                        clearPendingJob()
                        activePendingJob = null
                        setState(DownloadState.Idle)
                        mainHandler.post {
                            onComplete(false, "Download cancelled", 0, 0L)
                        }
                    } else {
                        val pct = activePendingJob?.lastPercent ?: 0
                        val bytes = activePendingJob?.lastBytes ?: 0L
                        val total = activePendingJob?.estBytes ?: job.estBytes
                        savePendingJob(
                            (activePendingJob ?: job).copy(lastPercent = pct, lastBytes = bytes)
                        )
                        setState(
                            DownloadState.Paused(
                                percent = pct,
                                downloadedBytes = bytes,
                                totalBytes = total,
                                label = "Paused — use Resume download without losing progress",
                                countryId = countryId
                            )
                        )
                        mainHandler.post {
                            onComplete(false, "Download paused (resumable)", 0, 0L)
                        }
                    }
                }
                is ResumableTileDownloader.Result.Failed -> {
                    val pct = if (result.total > 0) {
                        ((result.partialDone * 100L) / result.total).toInt()
                    } else {
                        activePendingJob?.lastPercent ?: 0
                    }
                    savePendingJob(
                        (activePendingJob ?: job).copy(lastPercent = pct)
                    )
                    setState(
                        DownloadState.Failed(
                            "${result.reason} — you can tap Resume download.",
                            countryId
                        )
                    )
                    mainHandler.post {
                        onComplete(false, result.reason, result.partialDone, 0L)
                    }
                }
            }
        }
    }

    private fun ensureOfflineStorageReady() {
        val cache = tileCacheDir()
        if (!cache.exists() && !cache.mkdirs()) {
            throw IllegalStateException("Cannot create tile cache dir: ${cache.absolutePath}")
        }
        // Probe write access
        val probe = File(cache, ".write_probe")
        probe.writeText("ok")
        probe.delete()

        // Raise cache ceiling so a ~1GB Iran pack is not immediately trimmed.
        Configuration.getInstance().apply {
            osmdroidTileCache = cache
            tileFileSystemCacheMaxBytes = 3L * 1024L * 1024L * 1024L // 3 GiB
            tileFileSystemCacheTrimBytes = 2L * 1024L * 1024L * 1024L
            expirationOverrideDuration = Long.MAX_VALUE
            userAgentValue = "PeaksTracker/${com.peaks.tracker.BuildConfig.VERSION_NAME} (${context.packageName})"
        }
    }

    private fun markCountryInstalled(pack: CountryMapPack, tileCount: Int, sizeBytes: Long) {
        val centerLat = (pack.north + pack.south) / 2.0
        val centerLon = (pack.east + pack.west) / 2.0
        val region = DownloadedRegion(
            name = "Full map ${pack.nameFa}",
            lat = centerLat,
            lon = centerLon,
            radiusMeters = 0.0,
            zoomMin = pack.zoomMin,
            zoomMax = pack.zoomMax,
            tileCount = tileCount,
            sizeBytes = sizeBytes,
            countryId = pack.id
        )
        val updated = listOf(region) + _regions.value.filterNot { it.countryId == pack.id }
        saveRegions(updated.take(40))
    }

    fun downloadOrInstallIranMountains(
        mapView: MapView? = null,
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit = { _, _, _ -> },
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val iran = COUNTRY_PACKS.first { it.id == COUNTRY_IRAN }
        downloadCountry(iran, mapView, onProgress, onComplete)
    }

    fun removeMbtiles() {
        COUNTRY_PACKS.forEach { countryFile(it).delete() }
        lightMbtilesFile().delete()
        File(offlineMapsDir(), DARK_MBTILES_LEGACY).delete()
        saveRegions(_regions.value.filter { it.countryId == null })
        setState(DownloadState.Idle)
    }

    /**
     * HTTP GET with Range resume into [dest].tmp → rename on success.
     */
    private fun downloadUrlToFile(
        url: String,
        dest: File,
        onProgress: (percent: Int, downloaded: Long, total: Long) -> Unit,
        countryId: String? = null,
        label: String = "MBTiles download"
    ) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.absolutePath + ".tmp")
        val existing = if (tmp.exists()) tmp.length() else 0L

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 300_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            if (existing > 0L) {
                setRequestProperty("Range", "bytes=$existing-")
            }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299 && code != 206) {
                throw IllegalStateException("HTTP $code for $url")
            }
            val append = code == 206 && existing > 0L
            val contentLen = conn.contentLengthLong.coerceAtLeast(0L)
            val total = when {
                append && contentLen > 0L -> existing + contentLen
                !append && contentLen > 0L -> contentLen
                else -> existing.coerceAtLeast(0L)
            }
            // If server ignored Range and sent full body, rewrite from start.
            val writeFromScratch = !append && existing > 0L
            if (writeFromScratch) tmp.delete()

            conn.inputStream.use { input ->
                val raf = RandomAccessFile(tmp, "rw")
                try {
                    if (append) raf.seek(existing) else raf.seek(0L)
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    var sum = if (append) existing else 0L
                    while (input.read(buf).also { read = it } != -1) {
                        raf.write(buf, 0, read)
                        sum += read
                        val t = if (total > 0) total else sum
                        val pct = if (t > 0) ((sum * 100) / t).toInt().coerceIn(0, 100) else 0
                        mainHandler.post {
                            onProgress(pct, sum, t)
                            setState(
                                DownloadState.Progress(
                                    percent = pct,
                                    downloadedBytes = sum,
                                    totalBytes = t,
                                    remainingBytes = (t - sum).coerceAtLeast(0),
                                    label = label,
                                    countryId = countryId,
                                    resumable = true
                                )
                            )
                        }
                    }
                } finally {
                    raf.close()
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
     * Download map tiles around (lat, lon). Progress reports percent + estimated size.
     * Resumable + background via [OfflineMapDownloadService].
     */
    fun downloadArea(
        mapView: MapView? = null,
        lat: Double,
        lon: Double,
        radiusMeters: Double = 12_000.0,
        zoomMin: Int = 10,
        zoomMax: Int = 14,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        @Suppress("UNUSED_VARIABLE")
        val unusedMapView = mapView

        if (!networkMonitor.isOnline) {
            setState(DownloadState.Failed("You must be online to download offline maps"))
            onComplete(false, "You are offline")
            return
        }

        try {
            ensureOfflineStorageReady()
        } catch (e: Exception) {
            setState(DownloadState.Failed("Storage: ${e.message}"))
            onComplete(false, "Storage: ${e.message}")
            return
        }

        val box = ResumableTileDownloader.boxAround(lat, lon, radiusMeters)
        val estTiles = ResumableTileDownloader.estimateTileCount(box, zoomMin, zoomMax)
        val estBytes = estTiles * AVG_TILE_BYTES
        val job = PendingJob(
            kind = KIND_AREA,
            name = "Region ${"%.2f".format(lat)}, ${"%.2f".format(lon)}",
            north = box.latNorth,
            south = box.latSouth,
            east = box.lonEast,
            west = box.lonWest,
            zoomMin = zoomMin,
            zoomMax = zoomMax,
            lat = lat,
            lon = lon,
            radiusMeters = radiusMeters,
            estBytes = estBytes
        )

        runTileJob(
            job = job,
            box = box,
            zoomMin = zoomMin,
            zoomMax = zoomMax,
            countryId = null,
            startLabel = "Saving region (~$estTiles tiles)…",
            onComplete = { ok, msg, tiles, size ->
                if (ok) {
                    val region = DownloadedRegion(
                        name = job.name,
                        lat = lat,
                        lon = lon,
                        radiusMeters = radiusMeters,
                        zoomMin = zoomMin,
                        zoomMax = zoomMax,
                        tileCount = tiles,
                        sizeBytes = size
                    )
                    val updated = listOf(region) + _regions.value.filterNot {
                        it.countryId == null &&
                            kotlin.math.abs(it.lat - lat) < 0.01 &&
                            kotlin.math.abs(it.lon - lon) < 0.01 &&
                            it.zoomMin == zoomMin && it.zoomMax == zoomMax
                    }
                    saveRegions(updated.take(40))
                }
                onComplete(ok, msg)
            }
        )
    }

    fun downloadIranMountainsMap(
        mapView: MapView? = null,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        downloadOrInstallIranMountains(
            mapView = mapView,
            onProgress = { pct, _, _ -> onProgress(pct, 100) },
            onComplete = onComplete
        )
    }

    fun isIranMountainsCached(): Boolean {
        val iran = COUNTRY_PACKS.first { it.id == COUNTRY_IRAN }
        return isCountryInstalled(iran)
    }

    fun reset() {
        // Keep Paused jobs so user can still resume after auto-dismiss timer.
        if (_state.value is DownloadState.Paused) return
        if (downloadJob?.isActive == true) return
        setState(DownloadState.Idle)
    }

    /** Cooperative pause — tiles already on disk remain; resume skips them. */
    fun pauseDownload() {
        val job = downloadJob
        if (job != null && job.isActive) {
            job.cancel()
            // State becomes Paused in runTileJob Result.Cancelled handler
        } else {
            val pending = activePendingJob ?: loadPendingJob()
            if (pending != null) {
                activePendingJob = pending
                setState(
                    DownloadState.Paused(
                        percent = pending.lastPercent,
                        downloadedBytes = pending.lastBytes,
                        totalBytes = pending.estBytes,
                        label = "Paused — ready to resume",
                        countryId = pending.packId
                    )
                )
            }
        }
    }

    /** Resume last interrupted/paused country or area pack. */
    fun resumeDownload(
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val pending = activePendingJob ?: loadPendingJob()
        if (pending == null) {
            setState(DownloadState.Failed("No paused download to resume"))
            onComplete(false, "Nothing to resume")
            return
        }
        if (!networkMonitor.isOnline) {
            setState(DownloadState.Failed("You must be online to resume", pending.packId))
            onComplete(false, "You are offline")
            return
        }
        if (downloadJob?.isActive == true) {
            onComplete(false, "Download already running")
            return
        }

        when (pending.kind) {
            KIND_COUNTRY -> {
                val pack = COUNTRY_PACKS.find { it.id == pending.packId }
                if (pack == null) {
                    clearPendingJob()
                    setState(DownloadState.Failed("Country pack not found"))
                    onComplete(false, "Invalid pack")
                    return
                }
                startCountryTileDownload(pack, null, onProgress = { _, _, _ -> }, onComplete = onComplete)
            }
            KIND_AREA -> {
                // Wait for runTileJob completion — do not report success before tiles finish.
                downloadArea(
                    mapView = null,
                    lat = pending.lat,
                    lon = pending.lon,
                    radiusMeters = pending.radiusMeters.coerceAtLeast(1_000.0),
                    zoomMin = pending.zoomMin,
                    zoomMax = pending.zoomMax,
                    onComplete = onComplete
                )
            }
            else -> {
                clearPendingJob()
                setState(DownloadState.Failed("Unknown download type"))
                onComplete(false, "Error")
            }
        }
    }

    fun cancel() {
        userCancelled.set(true)
        downloadJob?.cancel()
        downloadJob = null
        clearPendingJob()
        activePendingJob = null
        OfflineMapDownloadService.stop(context)
        setState(DownloadState.Idle)
    }

    private fun loadRegions(): List<DownloadedRegion> {
        val json = prefs.getString(KEY_REGIONS, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<DownloadedRegion>>() {}.type
            gson.fromJson<List<DownloadedRegion>>(json, type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveRegions(list: List<DownloadedRegion>) {
        _regions.value = list
        prefs.edit().putString(KEY_REGIONS, gson.toJson(list)).apply()
    }

    private fun loadPendingJob(): PendingJob? {
        val json = prefs.getString(KEY_PENDING_JOB, null) ?: return null
        return try {
            gson.fromJson(json, PendingJob::class.java)
        } catch (_: Exception) {
            null
        }
    }

    private fun savePendingJob(job: PendingJob) {
        prefs.edit().putString(KEY_PENDING_JOB, gson.toJson(job)).apply()
    }

    private fun clearPendingJob() {
        prefs.edit().remove(KEY_PENDING_JOB).apply()
    }

    companion object {
        private const val TAG = "OfflineMapManager"
        private const val OFFLINE_DIR = "offline_maps"
        private const val PREFS = "offline_map_mgr"
        private const val KEY_REGIONS = "downloaded_regions"
        private const val KEY_PENDING_JOB = "pending_download_job"
        private const val KIND_COUNTRY = "country"
        private const val KIND_AREA = "area"
        const val LIGHT_MBTILES = "iran-mountains.mbtiles"
        private const val DARK_MBTILES_LEGACY = "iran-mountains-dark.mbtiles"
        const val COUNTRY_IRAN = "iran"

        /** Demo/stub MBTiles in assets are ~60KB — never treat those as a real map. */
        private const val MIN_VALID_MBTILES_BYTES = 5L * 1024L * 1024L

        /**
         * Average tile size for estimates (Esri JPEG is often smaller than OTM PNG).
         */
        private const val AVG_TILE_BYTES = 14_000L

        /**
         * Iran-focused packs:
         * - Full Iran z7–12 for overview (hundreds of MB)
         * - Regional high-zoom packs for popular ranges (Alborz / Zagros) — smaller, trail-ready
         * Sources are Iran-friendly OSM mirrors with multi-CDN failover (see MapTileSources).
         */
        val COUNTRY_PACKS: List<CountryMapPack> = listOf(
            // ── Iran (multiple downloadable maps) ──────────────────────────
            CountryMapPack(
                id = COUNTRY_IRAN,
                nameFa = "Iran — full overview",
                flagEmoji = "🇮🇷",
                description = "Whole country z7–12 · best first download",
                fileName = LIGHT_MBTILES,
                regionId = "iran",
                regionName = "Iran",
                north = 39.8, south = 25.0, east = 63.5, west = 44.0,
                zoomMin = 7, zoomMax = 12, available = true
            ),
            CountryMapPack(
                id = "iran_detail",
                nameFa = "Iran — higher detail",
                flagEmoji = "🇮🇷",
                description = "Country-wide z8–13 · larger download",
                fileName = "iran-detail.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 39.8, south = 25.0, east = 63.5, west = 44.0,
                zoomMin = 8, zoomMax = 13, available = true
            ),
            CountryMapPack(
                id = "iran_tehran",
                nameFa = "Tehran metro",
                flagEmoji = "🏙️",
                description = "Greater Tehran z10–15 · streets & peaks",
                fileName = "iran-tehran.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 36.05, south = 35.45, east = 51.75, west = 50.95,
                zoomMin = 10, zoomMax = 15, available = true
            ),
            CountryMapPack(
                id = "iran_alborz",
                nameFa = "Alborz (Tehran–Damavand)",
                flagEmoji = "⛰️",
                description = "Central Alborz trails z9–14",
                fileName = "iran-alborz.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 36.8, south = 35.4, east = 53.2, west = 50.5,
                zoomMin = 9, zoomMax = 14, available = true
            ),
            CountryMapPack(
                id = "iran_damavand",
                nameFa = "Damavand massif",
                flagEmoji = "🗻",
                description = "Damavand & Lar area z11–15",
                fileName = "iran-damavand.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 36.05, south = 35.75, east = 52.25, west = 51.85,
                zoomMin = 11, zoomMax = 15, available = true
            ),
            CountryMapPack(
                id = "iran_caspian",
                nameFa = "Caspian / north coast",
                flagEmoji = "🌊",
                description = "Mazandaran–Gilan mountains z8–13",
                fileName = "iran-caspian.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 38.5, south = 36.2, east = 54.5, west = 48.5,
                zoomMin = 8, zoomMax = 13, available = true
            ),
            CountryMapPack(
                id = "iran_zagros",
                nameFa = "Zagros (west)",
                flagEmoji = "🏔️",
                description = "Central Zagros hiking corridor z8–13",
                fileName = "iran-zagros.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 35.2, south = 30.5, east = 51.5, west = 46.0,
                zoomMin = 8, zoomMax = 13, available = true
            ),
            CountryMapPack(
                id = "iran_northwest",
                nameFa = "Northwest (Tabriz–Sabalan)",
                flagEmoji = "🧊",
                description = "Azerbaijan peaks z8–13",
                fileName = "iran-northwest.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 39.8, south = 36.5, east = 48.5, west = 44.0,
                zoomMin = 8, zoomMax = 13, available = true
            ),
            CountryMapPack(
                id = "iran_northeast",
                nameFa = "Northeast (Mashhad–Binalud)",
                flagEmoji = "🏜️",
                description = "Khorasan mountains z8–13",
                fileName = "iran-northeast.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 38.2, south = 34.5, east = 61.5, west = 56.5,
                zoomMin = 8, zoomMax = 13, available = true
            ),
            CountryMapPack(
                id = "iran_central",
                nameFa = "Central (Isfahan–Shiraz)",
                flagEmoji = "🏛️",
                description = "Central plateau & Zagros fringe z8–13",
                fileName = "iran-central.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 34.0, south = 29.0, east = 55.0, west = 50.0,
                zoomMin = 8, zoomMax = 13, available = true
            ),
            CountryMapPack(
                id = "iran_south",
                nameFa = "South (Fars–Hormozgan)",
                flagEmoji = "🌴",
                description = "Southern ranges z8–12",
                fileName = "iran-south.mbtiles",
                regionId = "iran",
                regionName = "Iran",
                north = 30.5, south = 25.5, east = 58.0, west = 50.5,
                zoomMin = 8, zoomMax = 12, available = true
            ),
            // ── Neighbors ─────────────────────────────────────────────────
            CountryMapPack(
                id = "turkey",
                nameFa = "Turkey — overview",
                flagEmoji = "🇹🇷",
                description = "Turkey mountains z7–12",
                fileName = "turkey-mountains.mbtiles",
                regionId = "turkey",
                regionName = "Turkey",
                north = 42.3, south = 35.8, east = 44.8, west = 25.6,
                zoomMin = 7, zoomMax = 12, available = true
            ),
            CountryMapPack(
                id = "turkey_east",
                nameFa = "Turkey — east peaks",
                flagEmoji = "🇹🇷",
                description = "Ararat / Van region z9–13",
                fileName = "turkey-east.mbtiles",
                regionId = "turkey",
                regionName = "Turkey",
                north = 40.5, south = 37.5, east = 44.5, west = 41.0,
                zoomMin = 9, zoomMax = 13, available = true
            ),
            CountryMapPack(
                id = "georgia",
                nameFa = "Georgia — Caucasus",
                flagEmoji = "🇬🇪",
                description = "Caucasus range z7–12",
                fileName = "georgia-mountains.mbtiles",
                regionId = "georgia",
                regionName = "Georgia",
                north = 43.6, south = 41.0, east = 46.8, west = 39.9,
                zoomMin = 7, zoomMax = 12, available = true
            ),
            CountryMapPack(
                id = "nepal",
                nameFa = "Nepal — Himalaya",
                flagEmoji = "🇳🇵",
                description = "Himalaya overview z7–12",
                fileName = "nepal-mountains.mbtiles",
                regionId = "nepal",
                regionName = "Nepal",
                north = 30.5, south = 26.3, east = 88.3, west = 80.0,
                zoomMin = 7, zoomMax = 12, available = true
            )
        )
    }
}

/** Format bytes for UI (localized units). */
fun formatBytesFa(bytes: Long): String {
    val AS = com.peaks.tracker.ui.i18n.AppStrings
    return when {
        bytes >= 1024L * 1024L * 1024L ->
            String.format(
                java.util.Locale.US,
                AS.get(com.peaks.tracker.R.string.bytes_gb),
                bytes / (1024.0 * 1024.0 * 1024.0)
            )
        bytes >= 1024L * 1024L ->
            String.format(
                java.util.Locale.US,
                AS.get(com.peaks.tracker.R.string.bytes_mb),
                bytes / (1024.0 * 1024.0)
            )
        bytes >= 1024L ->
            String.format(
                java.util.Locale.US,
                AS.get(com.peaks.tracker.R.string.bytes_kb),
                bytes / 1024.0
            )
        else ->
            String.format(
                java.util.Locale.US,
                AS.get(com.peaks.tracker.R.string.bytes_b),
                bytes.toInt()
            )
    }
}
