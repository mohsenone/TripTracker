package com.peaks.tracker.data.map

/**
 * Persisted job so resume survives app kill.
 */
data class PendingJob(
    val id: String,
    val countryId: String? = null,
    val url: String,
    val totalBytes: Long,
    val resumeOffset: Long = 0L,
    val outputFile: java.io.File
)