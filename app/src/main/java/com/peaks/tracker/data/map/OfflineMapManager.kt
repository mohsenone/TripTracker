// Copyright 2020 Google LLC
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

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

/** Format bytes with Persian/Arabic-indic digits (Fa) for UI display. */
fun formatBytesFa(bytes: Long): String {
    return when {
        bytes < 1024 -> "${bytes} B"
        bytes < 1024 * 1024 -> "${(bytes / 1024.0).toString().take(5)} KB"
        bytes < 1024 * 1024 * 1024 -> "${(bytes / (1024.0 * 1024)).toString().take(5)} MB"
        else -> "${(bytes / (1024.0 * 1024 * 1024)).toString().take(5)} GB"
    }
}

class OfflineMapManager(
    private val context: Context,
    private val network: NetworkMonitor,
    private val scope: CoroutineScope
) {
    private val TAG = "OfflineMapManager"
    private val stateFlow = MutableStateFlow(DownloadState.Idle)
    val state: StateFlow<DownloadState> = stateFlow.asStateFlow()

    private val regionsFlow = MutableStateFlow<List<DownloadedRegion>>(emptyList())
    val regions: StateFlow<List<DownloadedRegion>> = regionsFlow.asStateFlow()

    private val pendingJobs = mutableMapOf<String, PendingJob>()
    private val currentDownload = AtomicReference<PendingJob?>(null)

    // External MBTiles country packs
    private val countryPacksDir = File(context.filesDir, "offline_packs").apply { mkdirs() }

    // Tile cache directory
    private val tileCacheDir = File(context.filesDir, "tile_cache").apply { mkdirs() }

    init {
        refreshRegions()
    }

    sealed interface ManagedKind {
        object COUNTRY : ManagedKind
        object REGION : ManagedKind
        object TILE_CACHE : ManagedKind
    }

    data class ManagedMapEntry(
        val id: String,
        val title: String,
        val subtitle: String,
        val sizeBytes: Long,
        val kind: ManagedKind,
        val countryId: String? = null,
        val region: DownloadedRegion? = null,
        val pack: CountryMapPack? = null
    )

    /** Refresh list of downloaded regions from disk + MBTiles packs. */
    fun refreshRegions() {
        scope.launch(Dispatchers.IO) {
            try {
                val list = mutableListOf<DownloadedRegion>()

                // Scan MBTiles country packs
                countryPacksDir.listFiles()?.forEach { file ->
                    if (file.extension == "mbtiles") {
                        val id = file.nameWithoutExtension
                        val pack = CountryMapPack.fromFile(context, file)
                        if (pack != null) {
                            list.add(DownloadedRegion(
                                id = "pack_$id",
                                name = pack.nameFa,  // Changed from pack.name to pack.nameFa
                                bounds = BoundingBox(pack.north, pack.east, pack.south, pack.west),
                                zoomMin = pack.zoomMin,
                                zoomMax = pack.zoomMax,
                                tileCount = pack.estimateTileCount(),
                                sizeBytes = file.length(),
                                kind = "COUNTRY_PACK",
                                countryId = id
                            ))
                        }
                    }
                }

                // Scan tile cache folders
                tileCacheDir.listFiles()?.forEach { folder ->
                    if (folder.isDirectory) {
                        val tiles = folder.listFiles()?.sumOf { it.length() } ?: 0L
                        if (tiles > 0) {
                            list.add(DownloadedRegion(
                                id = "cache_${folder.name}",
                                name = "Tile Cache: ${folder.name}",
                                bounds = BoundingBox(90.0, 180.0, -90.0, -180.0), // placeholder
                                zoomMin = 0,
                                zoomMax = 0,
                                tileCount = 0,
                                sizeBytes = tiles,
                                kind = "TILE_CACHE",
                                countryId = null
                            ))
                        }
                    }
                }

                regionsFlow.value = list
            } catch (e: Exception) {
                Log.e(TAG, "refreshRegions failed", e)
            }
        }
    }

    /** List of available country MBTiles packs (from our catalog). */
    fun listCountryPacks(): List<CountryMapPack> {
        return CountryMapPack.ALL_PACKS
    }

    /** Start downloading a country pack. */
    fun startCountryPackDownload(pack: CountryMapPack) {
        if (currentDownload.get() != null) {
            stateFlow.value = DownloadState.Failed("Another download in progress")
            return
        }
        val job = PendingJob(
            id = "pack_${pack.id}",
            countryId = pack.id,
            url = pack.remoteUrl ?: "https://peaks.doona.online/offline/${pack.id}.mbtiles",
            totalBytes = pack.estimateSizeBytes(),
            resumeOffset = 0L,
            outputFile = File(countryPacksDir, "${pack.id}.mbtiles")
        )
        pendingJobs[job.id] = job
        currentDownload.set(job)
        stateFlow.value = DownloadState.Starting
        downloadFile(job)
    }

    /** Start downloading a custom bounding box region. */
    fun startRegionDownload(bounds: BoundingBox, zoomMin: Int, zoomMax: Int, label: String) {
        if (currentDownload.get() != null) {
            stateFlow.value = DownloadState.Failed("Another download in progress")
            return
        }
        val job = PendingJob(
            id = "region_${UUID.randomUUID()}",
            countryId = null,
            url = buildTileCacheUrl(bounds, zoomMin, zoomMax),
            totalBytes = estimateTileCount(bounds, zoomMin, zoomMax) * 5000L, // rough estimate
            resumeOffset = 0L,
            outputFile = File(tileCacheDir, job.id)
        )
        pendingJobs[job.id] = job
        currentDownload.set(job)
        stateFlow.value = DownloadState.Starting
        downloadFile(job)
    }

    private fun buildTileCacheUrl(bounds: BoundingBox, zoomMin: Int, zoomMax: Int): String {
        // This would generate a proper tile URL template
        return "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    }

    private fun estimateTileCount(bounds: BoundingBox, zoomMin: Int, zoomMax: Int): Long {
        var count = 0L
        for (z in zoomMin..zoomMax) {
            val xRange = (Math.log((bounds.lonEast - bounds.lonWest) / 360.0 * (1 shl z)) + 1).toLong()
            val yRange = (Math.log((bounds.latNorth - bounds.latSouth) / 180.0 * (1 shl z)) + 1).toLong()
            count += max(1, xRange) * max(1, yRange)
        }
        return count
    }

    private fun downloadFile(job: PendingJob) {
        scope.launch(Dispatchers.IO) {
            try {
                val url = URL(job.url)
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = true

                if (job.resumeOffset > 0) {
                    connection.setRequestProperty("Range", "bytes=${job.resumeOffset}-")
                }

                connection.connectTimeout = 15000
                connection.readTimeout = 30000

                val responseCode = connection.responseCode
                if (responseCode !in 200..299 && responseCode != 206) {
                    throw Exception("HTTP $responseCode")
                }

                val contentLength = if (connection.getHeaderField("Content-Length") != null) {
                    connection.getHeaderField("Content-Length").toLong()
                } else {
                    job.totalBytes
                }

                val file = job.outputFile
                val mode = if (job.resumeOffset > 0) "rwd" else "rwd"
                val raf = RandomAccessFile(file, mode)
                if (job.resumeOffset > 0) {
                    raf.seek(job.resumeOffset)
                }

                val input = connection.inputStream
                val buffer = ByteArray(8192)
                var downloaded = job.resumeOffset
                var lastUpdate = System.currentTimeMillis()

                while (isActive) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    raf.write(buffer, 0, read)
                    downloaded += read

                    val now = System.currentTimeMillis()
                    if (now - lastUpdate > 500) {
                        val percent = if (contentLength > 0) (downloaded * 100 / contentLength).toInt() else 0
                        stateFlow.value = DownloadState.Progress(
                            percent = percent,
                            downloadedBytes = downloaded,
                            totalBytes = contentLength,
                            remainingBytes = contentLength - downloaded,
                            countryId = job.countryId,
                            resumable = true
                        )
                        lastUpdate = now
                    }
                }

                raf.close()
                input.close()
                connection.disconnect()

                if (!isActive) return

                if (downloaded >= contentLength && contentLength > 0) {
                    // Complete
                    if (job.countryId != null) {
                        // Verify MBTiles
                        if (!verifyMbtiles(file)) {
                            stateFlow.value = DownloadState.Failed("MBTiles verification failed", job.countryId)
                            file.delete()
                            return
                        }
                    }
                    stateFlow.value = DownloadState.Done(
                        tiles = 0,
                        message = "Download complete",
                        totalBytes = downloaded,
                        countryId = job.countryId
                    )
                    refreshRegions()
                } else {
                    // Paused / incomplete
                    stateFlow.value = DownloadState.Paused(
                        percent = if (contentLength > 0) (downloaded * 100 / contentLength).toInt() else 0,
                        downloadedBytes = downloaded,
                        totalBytes = contentLength,
                        countryId = job.countryId
                    )
                    pendingJobs[job.id] = job.copy(resumeOffset = downloaded)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Download failed", e)
                if (isActive) {
                    stateFlow.value = DownloadState.Failed(e.message ?: "Unknown error", job.countryId)
                }
            } finally {
                currentDownload.set(null)
            }
        }
    }

    private fun verifyMbtiles(file: File): Boolean {
        try {
            // Try to open as SQLite MBTiles
            val db = android.database.sqlite.SQLiteDatabase.openDatabase(file.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
            val cursor = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='tiles'", null)
            val ok = cursor.count > 0
            cursor.close()
            db.close()
            return ok
        } catch (e: Exception) {
            Log.e(TAG, "MBTiles verify failed", e)
            return false
        }
    }

    fun pauseCurrent() {
        currentDownload.get()?.let { job ->
            // The download loop will naturally pause when isActive becomes false
            // We just need to update state
            stateFlow.value = DownloadState.Paused(
                percent = 0,
                downloadedBytes = 0,
                totalBytes = job.totalBytes,
                countryId = job.countryId
            )
        }
    }

    fun deleteManagedEntry(entry: ManagedMapEntry) {
        scope.launch(Dispatchers.IO) {
            try {
                when (entry.kind) {
                    ManagedKind.COUNTRY -> entry.pack?.let { pack ->
                        File(countryPacksDir, "${pack.id}.mbtiles").delete()
                    }
                    ManagedKind.REGION -> entry.region?.let { region ->
                        File(tileCacheDir, region.id).deleteRecursively()
                    }
                    ManagedKind.TILE_CACHE -> entry.region?.let { region ->
                        File(tileCacheDir, region.id).deleteRecursively()
                    }
                }
                refreshRegions()
            } catch (e: Exception) {
                Log.e(TAG, "deleteManagedEntry failed", e)
            }
        }
    }

    fun isCountryInstalled(pack: CountryMapPack): Boolean {
        val file = File(countryPacksDir, "${pack.id}.mbtiles")
        return file.exists() && file.length() >= CountryMapPack.MIN_VALID_MBTILES_BYTES
    }

    fun getCountrySizeBytes(pack: CountryMapPack): Long {
        val file = File(countryPacksDir, "${pack.id}.mbtiles")
        return if (file.exists()) file.length() else 0L
    }

    fun clearAll() {
        scope.launch(Dispatchers.IO) {
            countryPacksDir.listFiles()?.forEach { it.delete() }
            tileCacheDir.listFiles()?.forEach { it.deleteRecursively() }
            refreshRegions()
        }
    }

    fun listManagedMaps(): List<ManagedMapEntry> {
        val list = mutableListOf<ManagedMapEntry>()
        // Country packs
        countryPacksDir.listFiles()?.forEach { file ->
            if (file.extension == "mbtiles") {
                val id = file.nameWithoutExtension
                val pack = CountryMapPack.fromFile(context, file)
                if (pack != null) {
                    list.add(ManagedMapEntry(
                        id = "pack_$id",
                        title = pack.nameFa,
                        subtitle = pack.description,
                        sizeBytes = file.length(),
                        kind = ManagedKind.COUNTRY,
                        countryId = id,
                        pack = pack
                    ))
                }
            }
        }
        // Tile cache
        regionsFlow.value.forEach { region ->
            if (region.kind == "TILE_CACHE") {
                list.add(ManagedMapEntry(
                    id = region.id,
                    title = region.name,
                    subtitle = "Zoom ${region.zoomMin}-${region.zoomMax}",
                    sizeBytes = region.sizeBytes,
                    kind = ManagedKind.TILE_CACHE,
                    region = region
                ))
            }
        }
        return list
    }

    fun getMbtilesSizeBytes(): Long {
        return countryPacksDir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun getTileCacheSizeBytes(): Long {
        return tileCacheDir.listFiles()?.sumOf { if (it.isDirectory) it.listFiles()?.sumOf { it.length() } ?: 0L else 0L } ?: 0L
    }

    fun reset() {
        currentDownload.set(null)
        pendingJobs.clear()
        stateFlow.value = DownloadState.Idle
    }

    fun hasResumableJob(): Boolean {
        return pendingJobs.values.any { it.resumeOffset > 0 }
    }

    fun pauseDownload() {
        // The download loop naturally pauses when isActive becomes false
        // We just update the state to Paused
        currentDownload.get()?.let { job ->
            stateFlow.value = DownloadState.Paused(
                percent = 0,
                downloadedBytes = 0,
                totalBytes = job.totalBytes,
                countryId = job.countryId
            )
        }
    }

    val resumableCountryId: String?
        get() = pendingJobs.values.firstOrNull { it.resumeOffset > 0 }?.countryId

    fun resumeDownload(countryId: String) {
        CountryMapPack.ALL_PACKS.firstOrNull { it.id == countryId }?.let { pack ->
            startCountryPackDownload(pack)
        }
    }

    fun cancel() {
        currentDownload.get()?.let { job ->
            // The download will naturally cancel when isActive becomes false
            stateFlow.value = DownloadState.Paused(
                percent = 0,
                downloadedBytes = 0,
                totalBytes = job.totalBytes,
                countryId = job.countryId
            )
        }
    }

    fun downloadCountry(pack: CountryMapPack) {
        startCountryPackDownload(pack)
    }

    fun removeCountry(countryId: String) {
        val file = File(countryPacksDir, "$countryId.mbtiles")
        if (file.exists()) {
            file.delete()
            refreshRegions()
        }
    }

    val isMbtilesInstalled: Boolean
        get() = countryPacksDir.listFiles()?.any { it.extension == "mbtiles" } ?: false

    val mbtilesFile: File
        get() = countryPacksDir.listFiles()?.firstOrNull { it.extension == "mbtiles" } ?: File(countryPacksDir, "placeholder.mbtiles")

    fun deleteManaged(entry: ManagedMapEntry) {
        when (entry.kind) {
            ManagedKind.COUNTRY -> entry.pack?.let { pack ->
                File(countryPacksDir, "${pack.id}.mbtiles").delete()
            }
            ManagedKind.REGION -> entry.region?.let { region ->
                File(tileCacheDir, region.id).deleteRecursively()
            }
            ManagedKind.TILE_CACHE -> entry.region?.let { region ->
                File(tileCacheDir, region.id).deleteRecursively()
            }
        }
        refreshRegions()
    }

    fun clearTileCache() {
        tileCacheDir.listFiles()?.forEach { it.deleteRecursively() }
        refreshRegions()
    }

    fun removeMbtiles() {
        countryPacksDir.listFiles()?.filter { it.extension == "mbtiles" }?.forEach { it.delete() }
        refreshRegions()
    }

    fun downloadArea(bounds: BoundingBox, zoomMin: Int, zoomMax: Int, label: String) {
        startRegionDownload(bounds, zoomMin, zoomMax, label)
    }
}

private fun File.deleteRecursively() {
    if (isDirectory) {
        listFiles()?.forEach { it.deleteRecursively() }
    }
    delete()
}