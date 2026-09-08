package com.peaks.tracker.data.map

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan
import kotlin.sequences.Sequence
import kotlin.sequences.sequence

/**
 * Parallel, resumable offline tile crawler.
 *
 * Resume = skip tiles already present in [SqlTileWriter] (process-safe across app restarts).
 * Pause/cancel = cooperative via coroutine cancellation.
 */
class ResumableTileDownloader(
    private val httpClient: OkHttpClient = defaultClient()
) {

    data class Progress(
        val done: Int,
        val total: Int,
        val skipped: Int,
        val downloaded: Int,
        val failed: Int,
        val currentZoom: Int,
        val sourceName: String,
        val bytesDownloaded: Long
    ) {
        val percent: Int
            get() = if (total <= 0) 0 else ((done * 100L) / total).toInt().coerceIn(0, 100)
    }

    sealed class Result {
        data class Success(
            val total: Int,
            val downloaded: Int,
            val skipped: Int,
            val failed: Int,
            val bytesDownloaded: Long,
            val sourceName: String
        ) : Result()

        data class Failed(val reason: String, val partialDone: Int, val total: Int) : Result()
        data object Cancelled : Result()
    }

    /**
     * Download all missing tiles for [box] at zoom [zoomMin]..[zoomMax].
     * Tries [sources] in order; switches to next source after too many consecutive HTTP errors.
     */
    suspend fun downloadArea(
        box: BoundingBox,
        zoomMin: Int,
        zoomMax: Int,
        sources: List<OnlineTileSourceBase>,
        onProgress: (Progress) -> Unit
    ): Result = withContext(Dispatchers.IO) {
        val writer = try {
            SqlTileWriter()
        } catch (e: Exception) {
            Log.e(TAG, "SqlTileWriter init failed", e)
            return@withContext Result.Failed("Tile cache unavailable: ${e.message}", 0, 0)
        }

        try {
            // Total is computed allocation-free and stays consistent with
            // enumerateTiles/countTiles (incl. antimeridian wrap). Tiles are
            // streamed per-zoom below so we never materialise every index for all
            // zooms at once — that was the OOM risk on-device (millions of Longs).
            val total = countTiles(box, zoomMin, zoomMax).toInt()
            if (total == 0) {
                return@withContext Result.Success(0, 0, 0, 0, 0L, sources.firstOrNull()?.name() ?: "")
            }

            val doneCounter = AtomicInteger(0)
            val skippedCounter = AtomicInteger(0)
            val downloadedCounter = AtomicInteger(0)
            val failedCounter = AtomicInteger(0)
            val bytesCounter = AtomicLong(0L)
            val progressMutex = Mutex()
            var lastEmitMs = 0L

            suspend fun emit(zoom: Int, sourceName: String) {
                val now = System.currentTimeMillis()
                // Throttle UI to ~4 Hz
                if (now - lastEmitMs < 250 && doneCounter.get() < total) return
                lastEmitMs = now
                onProgress(
                    Progress(
                        done = doneCounter.get(),
                        total = total,
                        skipped = skippedCounter.get(),
                        downloaded = downloadedCounter.get(),
                        failed = failedCounter.get(),
                        currentZoom = zoom,
                        sourceName = sourceName,
                        bytesDownloaded = bytesCounter.get()
                    )
                )
            }

            // Canonical cache key = first source (must match MapStyleHelper basemap name).
            val cacheSource = sources.first()
            val legacySources = MapTileSources.LEGACY_CACHE_SOURCES

            var activeFetch = sources.first()
            // Per-source blacklist: a source that fails its last 3 attempts is dead
            // for this run (blocked CDN / filtered domain). Without this, every tile
            // pays the full timeout penalty of dead sources — 20k tiles × 30s = days.
            // Local to this call, so the blacklist is cleared between runs.
            val sourceFails = HashMap<String, Int>()
            val blacklisted = HashSet<String>()
            val maxConcurrent = cacheSource.tileSourcePolicy.maxConcurrent.coerceIn(2, 8)
            val semaphore = Semaphore(maxConcurrent)

            // Batched, concurrent fetch for one zoom's worth of missing tiles.
            // Mirrors the original crawler: process-safe resume via SqlTileWriter,
            // source failover + dead-source blacklist, and 429/503 backoff.
            suspend fun downloadBatch(batch: List<Long>, z: Int) {
                coroutineScope {
                    batch.map { tileIndex ->
                        async {
                            semaphore.acquire()
                            try {
                                coroutineContext.ensureActive()

                                // Try active source first, then sources still alive.
                                val ordered = buildList {
                                    if (activeFetch.name() !in blacklisted) add(activeFetch)
                                    addAll(sources.filter {
                                        it.name() != activeFetch.name() && it.name() !in blacklisted
                                    })
                                }
                                var ok = false
                                var lastError: String? = null
                                for (fetchSrc in ordered) {
                                    coroutineContext.ensureActive()
                                    when (
                                        val r = fetchWithRetry(
                                            fetchSource = fetchSrc,
                                            cacheSource = cacheSource,
                                            tileIndex = tileIndex,
                                            writer = writer
                                        )
                                    ) {
                                        is Fetch.Ok -> {
                                            sourceFails[fetchSrc.name()] = 0
                                            bytesCounter.addAndGet(r.bytes)
                                            downloadedCounter.incrementAndGet()
                                            doneCounter.incrementAndGet()
                                            activeFetch = fetchSrc
                                            ok = true
                                            break
                                        }
                                        is Fetch.Skip -> {
                                            // empty / 404 — count as done (ocean / missing)
                                            skippedCounter.incrementAndGet()
                                            doneCounter.incrementAndGet()
                                            ok = true
                                            break
                                        }
                                        is Fetch.Error -> {
                                            lastError = r.message
                                            val fails = (sourceFails[fetchSrc.name()] ?: 0) + 1
                                            sourceFails[fetchSrc.name()] = fails
                                            if (fails >= 3 && fetchSrc.name() !in blacklisted) {
                                                blacklisted += fetchSrc.name()
                                                Log.i(TAG, "Blacklist ${fetchSrc.name()} (blocked; 3 fails)")
                                            }
                                            // Rate-limit: brief backoff so Iranian / shared CDNs recover
                                            if (r.message.contains("rate-limit") ||
                                                r.message.contains("429") ||
                                                r.message.contains("503")
                                            ) {
                                                try {
                                                    Thread.sleep(400L)
                                                } catch (_: InterruptedException) {
                                                }
                                            }
                                        }
                                    }
                                }
                                if (!ok) {
                                    failedCounter.incrementAndGet()
                                    doneCounter.incrementAndGet()
                                    Log.w(TAG, "tile fail z=$z ${MapTileIndex.toString(tileIndex)}: $lastError")
                                }
                                progressMutex.withLock { emit(z, activeFetch.name()) }
                            } finally {
                                semaphore.release()
                            }
                        }
                    }.awaitAll()
                }
            }

            // Stream tile indices per-zoom. Resume by skipping tiles already present
            // in SqlTileWriter (incl. legacy cache names); download the rest in
            // batches of 64 so only ONE zoom's worth of indices is ever held in
            // memory at a time. Antimeridian wrap is handled by tileIndicesForZoom.
            val batch = ArrayList<Long>(64)
            for (z in zoomMin..zoomMax) {
                coroutineContext.ensureActive()
                for (idx in tileIndicesForZoom(box, z)) {
                    val already = writer.exists(cacheSource, idx) ||
                        legacySources.any { writer.exists(it, idx) }
                    if (already) {
                        skippedCounter.incrementAndGet()
                        doneCounter.incrementAndGet()
                    } else {
                        batch.add(idx)
                        if (batch.size >= 64) {
                            downloadBatch(batch, z)
                            batch.clear()
                        }
                    }
                }
                if (batch.isNotEmpty()) {
                    downloadBatch(batch, z)
                    batch.clear()
                }
                emit(z, activeFetch.name())
            }

            // Final progress
            onProgress(
                Progress(
                    done = doneCounter.get(),
                    total = total,
                    skipped = skippedCounter.get(),
                    downloaded = downloadedCounter.get(),
                    failed = failedCounter.get(),
                    currentZoom = zoomMax,
                    sourceName = activeFetch.name(),
                    bytesDownloaded = bytesCounter.get()
                )
            )

            val failed = failedCounter.get()
            val downloaded = downloadedCounter.get()
            val skipped = skippedCounter.get()
            // Tolerate a small % of permanent tile misses
            val failRatio = if (total == 0) 0.0 else failed.toDouble() / total
            if (failRatio > 0.15 && downloaded == 0) {
                Result.Failed(
                    "Too many network errors (${failed}/${total}). Check internet or tile server.",
                    doneCounter.get(),
                    total
                )
            } else {
                Result.Success(
                    total = total,
                    downloaded = downloaded,
                    skipped = skipped,
                    failed = failed,
                    bytesDownloaded = bytesCounter.get(),
                    sourceName = cacheSource.name()
                )
            }
        } catch (e: CancellationException) {
            Result.Cancelled
        } catch (e: Exception) {
            Log.e(TAG, "downloadArea failed", e)
            Result.Failed(e.message ?: e.javaClass.simpleName, 0, 0)
        } finally {
            try {
                writer.onDetach()
            } catch (_: Exception) {
            }
        }
    }

    private sealed class Fetch {
        data class Ok(val bytes: Long) : Fetch()
        data object Skip : Fetch()
        data class Error(val message: String) : Fetch()
    }

    /**
     * Tile CDNs are slow / rate-limited from Iran, so bulk downloads run
     * through our own API host (mini-CDN with disk cache, same trick as /dem).
     * Returns null when the base URL is empty (defensive; always set in release).
     */
    private fun proxiedTileUrl(source: OnlineTileSourceBase, tileIndex: Long): String? {
        val base = com.peaks.tracker.BuildConfig.PEAKS_API_BASE_URL
        if (base.isBlank()) return null
        val z = MapTileIndex.getZoom(tileIndex)
        val x = MapTileIndex.getX(tileIndex)
        val y = MapTileIndex.getY(tileIndex)
        val encoded = java.net.URLEncoder.encode(source.name(), "UTF-8")
        return "${base}tile/$encoded/$z/$x/$y"
    }

    /**
     * Retry wrapper around [fetchAndStore] with exponential backoff.
     * Attempts: 1s → 2s → 4s. On final failure, logs and returns [Fetch.Error].
     */
    private fun fetchWithRetry(
        fetchSource: OnlineTileSourceBase,
        cacheSource: OnlineTileSourceBase,
        tileIndex: Long,
        writer: SqlTileWriter
    ): Fetch {
        val maxAttempts = 3
        val delays = longArrayOf(1000L, 2000L, 4000L)
        var lastResult: Fetch = Fetch.Error("no attempts")
        for (attempt in 0 until maxAttempts) {
            lastResult = fetchAndStore(fetchSource, cacheSource, tileIndex, writer)
            if (lastResult is Fetch.Ok || lastResult is Fetch.Skip) return lastResult
            if (attempt < maxAttempts - 1) {
                try {
                    Thread.sleep(delays[attempt])
                } catch (_: InterruptedException) {
                    return lastResult
                }
            }
        }
        Log.w(TAG, "tile ${MapTileIndex.toString(tileIndex)} failed after $maxAttempts attempts: ${(lastResult as? Fetch.Error)?.message}")
        return lastResult
    }

    /**
     * @param fetchSource used only for URL generation
     * @param cacheSource always [MapTileSources.DEFAULT] so display + offline share one cache key
     */
    private fun fetchAndStore(
        fetchSource: OnlineTileSourceBase,
        cacheSource: OnlineTileSourceBase,
        tileIndex: Long,
        writer: SqlTileWriter
    ): Fetch {
        val url = try {
            proxiedTileUrl(fetchSource, tileIndex)
                ?: fetchSource.getTileURLString(tileIndex)
        } catch (e: Exception) {
            return Fetch.Error("url: ${e.message}")
        }
        val requestBuilder = Request.Builder()
            .url(url)
            // Browser-like User-Agent: mandatory for OpenTopoMap & some CDNs
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/126.0.6478.71 Mobile Safari/537.36"
            )
            .header("Referer", "https://www.opentopomap.org/")
            .header("Accept", "image/webp,image/apng,image/png,image/*,*/*;q=0.8")
            .get()
        val request = requestBuilder.build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val body = response.body ?: return Fetch.Error("empty body")
                        val bytes = body.bytes()
                        if (bytes.isEmpty() || bytes.size < 50) {
                            // Tiny payload — treat as empty tile
                            return Fetch.Skip
                        }
                        val expires = System.currentTimeMillis() + LONG_TTL_MS
                        // Always store under the basemap cache name so MapView finds tiles offline.
                        val saved = writer.saveFile(
                            cacheSource,
                            tileIndex,
                            ByteArrayInputStream(bytes),
                            expires
                        )
                        if (saved) Fetch.Ok(bytes.size.toLong())
                        else Fetch.Error("cache write failed")
                    }
                    204, 404, 410 -> Fetch.Skip
                    429, 503 -> Fetch.Error("HTTP ${response.code} rate-limit")
                    else -> Fetch.Error("HTTP ${response.code}")
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Fetch.Error(e.message ?: "network")
        }
    }

    companion object {
        private const val TAG = "ResumableTileDL"
        private const val LONG_TTL_MS = 365L * 24 * 60 * 60 * 1000 // 1 year

        fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                // Short connect so blocked hosts (common in IR) fail over quickly
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(40, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .callTimeout(55, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .build()

        fun enumerateTiles(
            box: BoundingBox,
            zoomMin: Int,
            zoomMax: Int
        ): Map<Int, List<Long>> {
            val map = linkedMapOf<Int, List<Long>>()
            for (z in zoomMin..zoomMax) {
                val list = ArrayList<Long>()
                for (idx in tileIndicesForZoom(box, z)) list += idx
                map[z] = list
            }
            return map
        }

        fun estimateTileCount(box: BoundingBox, zoomMin: Int, zoomMax: Int): Int =
            enumerateTiles(box, zoomMin, zoomMax).values.sumOf { it.size }

        /** Lightweight tile count for size estimates — no allocation, consistent with [enumerateTiles]. */
        fun countTiles(box: BoundingBox, zoomMin: Int, zoomMax: Int): Long {
            var total = 0L
            for (z in zoomMin..zoomMax) {
                val n = 1 shl z
                val yNorth = latToTileY(box.latNorth, z).coerceIn(0, n - 1)
                val ySouth = latToTileY(box.latSouth, z).coerceIn(0, n - 1)
                val yCount = (kotlin.math.abs(ySouth - yNorth) + 1L)
                for (r in xRangesForZoom(box, z, n)) {
                    total += (r.last - r.first + 1L) * yCount
                }
            }
            return total
        }

        /**
         * Lazily yield every tile index for a single zoom, including across the
         * antimeridian when [BoundingBox.lonWest] > [BoundingBox.lonEast].
         */
        internal fun tileIndicesForZoom(box: BoundingBox, z: Int): Sequence<Long> = sequence {
            val n = 1 shl z
            val yNorth = latToTileY(box.latNorth, z).coerceIn(0, n - 1)
            val ySouth = latToTileY(box.latSouth, z).coerceIn(0, n - 1)
            val ya = min(yNorth, ySouth)
            val yb = max(yNorth, ySouth)
            for (r in xRangesForZoom(box, z, n)) {
                for (x in r) {
                    for (y in ya..yb) {
                        yield(MapTileIndex.getTileIndex(z, x, y))
                    }
                }
            }
        }

        /** X tile ranges for a zoom, splitting into two segments on antimeridian wrap. */
        private fun xRangesForZoom(box: BoundingBox, z: Int, n: Int): List<IntRange> {
            val xWest = lonToTileX(box.lonWest, z).coerceIn(0, n - 1)
            val xEast = lonToTileX(box.lonEast, z).coerceIn(0, n - 1)
            return if (box.lonWest > box.lonEast) {
                // Box crosses the antimeridian: enumerate [xWest..n-1] then [0..xEast].
                listOf(xWest..(n - 1), 0..xEast)
            } else {
                val xa = min(xWest, xEast)
                val xb = max(xWest, xEast)
                listOf(xa..xb)
            }
        }

        internal fun lonToTileX(lon: Double, z: Int): Int {
            val n = 1 shl z
            return (((lon + 180.0) / 360.0) * n).toInt()
        }

        internal fun latToTileY(lat: Double, z: Int): Int {
            val n = 1 shl z
            val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
            val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
            return y.toInt()
        }

        fun boxAround(lat: Double, lon: Double, radiusMeters: Double): BoundingBox {
            val dLat = radiusMeters / 111_320.0
            val cosLat = cos(Math.toRadians(lat)).coerceIn(0.01, 1.0)
            val dLon = radiusMeters / (111_320.0 * cosLat)
            return BoundingBox(
                (lat + dLat).coerceIn(-85.0, 85.0),
                lon + dLon,
                (lat - dLat).coerceIn(-85.0, 85.0),
                lon - dLon
            )
        }
    }
}
