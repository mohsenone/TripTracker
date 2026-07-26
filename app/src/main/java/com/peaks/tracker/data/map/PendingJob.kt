package com.peaks.tracker.data.map

/**
 * Persisted job so resume survives app kill.
 */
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