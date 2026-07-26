package com.peaks.tracker.data.map

/**
 * Download state for offline map downloads.
 */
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