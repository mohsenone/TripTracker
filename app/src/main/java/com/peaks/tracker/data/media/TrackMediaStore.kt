package com.peaks.tracker.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/**
 * Helpers for track media files.
 */
object TrackMediaStore {

    /**
     * Get the media directory for a track. Creates it if needed.
     */
    fun getTrackMediaDir(context: Context, trackId: String): File {
        val baseDir = File(context.getExternalFilesDir(null), "tracks_media")
        val trackDir = File(baseDir, trackId)
        if (!trackDir.exists()) trackDir.mkdirs()
        return trackDir
    }

    /**
     * Generate a photo file path in the track's media directory.
     */
    fun createPhotoFile(context: Context, trackId: String): File {
        val dir = getTrackMediaDir(context, trackId)
        return File(dir, "photo_${System.currentTimeMillis()}.jpg")
    }

    /**
     * Generate a video file path in the track's media directory.
     */
    fun createVideoFile(context: Context, trackId: String): File {
        val dir = getTrackMediaDir(context, trackId)
        return File(dir, "video_${System.currentTimeMillis()}.mp4")
    }

    /**
     * Generate a recap video file path in the track's media directory.
     */
    fun createRecapFile(context: Context, trackId: String): File {
        val dir = getTrackMediaDir(context, trackId)
        return File(dir, "recap_${System.currentTimeMillis()}.mp4")
    }

    /**
     * Decode a bitmap from a file, scaled down to maxPx (longest edge).
     * Returns null if the file cannot be decoded.
     */
    fun decodeScaledBitmap(file: File, maxPx: Int = 1280): Bitmap? {
        if (!file.exists()) return null
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            val scale = calculateInSampleSize(options.outWidth, options.outHeight, maxPx)
            options.inJustDecodeBounds = false
            options.inSampleSize = scale
            return BitmapFactory.decodeFile(file.absolutePath, options)
        } catch (_: Exception) {
            return null
        }
    }

    /**
     * Calculate the optimal sample size for decoding a bitmap.
     */
    private fun calculateInSampleSize(width: Int, height: Int, maxPx: Int): Int {
        var inSampleSize = 1
        var w = width
        var h = height
        while (w > maxPx || h > maxPx) {
            w /= 2
            h /= 2
            inSampleSize *= 2
        }
        return inSampleSize
    }

    /**
     * List all media files for a track from disk (fallback if DB metadata is missing).
     */
    fun listMediaFromDisk(context: Context, trackId: String): List<TrackMediaFile> {
        val dir = getTrackMediaDir(context, trackId)
        if (!dir.exists()) return emptyList()
        val files = dir.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && (it.extension == "jpg" || it.extension == "mp4") }
            .map { TrackMediaFile(it) }
            .sortedBy { it.timestampMs }
    }

    data class TrackMediaFile(
        val file: File,
        val type: TrackMediaType,
        val timestampMs: Long
    ) {
        constructor(file: File) : this(
            file = file,
            type = if (file.extension == "jpg") TrackMediaType.PHOTO else TrackMediaType.VIDEO,
            timestampMs = file.nameWithoutExtension.split("_").lastOrNull()?.toLongOrNull() ?: file.lastModified()
        )
    }

    fun File.get extension: String = name.substringAfterLast(".", "").lowercase()
    fun File.get nameWithoutExtension: String = name.substringBeforeLast(".")
}