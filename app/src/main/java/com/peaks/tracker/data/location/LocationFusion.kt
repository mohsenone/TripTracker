package com.peaks.tracker.data.location

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure location fusion helpers for multi-provider positioning.
 *
 * When satellite GPS is jammed / degraded (common in some regions), network,
 * platform-fused and passive fixes keep the map and track usable. Selection
 * prefers fresher + more accurate fixes and rejects unrealistic jumps.
 */
object LocationFusion {

    /** Max age of a fix still considered "current" for tracking UI. */
    const val MAX_FIX_AGE_MS = 30_000L

    /** GPS (or other) accuracy above this is treated as degraded. */
    const val DEGRADED_ACCURACY_M = 50f

    /** Never accept accuracy worse than this for a "hasFix" emission. */
    const val MAX_ACCEPTABLE_ACCURACY_M = 500f

    /**
     * Max plausible speed (m/s) for jump rejection (~180 km/h).
     * Hiking / city use; intentional — filters spoofing & multipath spikes.
     */
    const val MAX_PLAUSIBLE_SPEED_MPS = 50.0

    /** Prefer a significantly newer fix even if slightly less accurate. */
    const val SIGNIFICANTLY_NEWER_MS = 15_000L

    /** Accuracy improvement required to replace a newer fix. */
    const val ACCURACY_IMPROVEMENT_M = 20f

    /**
     * Provider priority when age and accuracy are comparable.
     * Higher = preferred. Platform fused sits above raw GNSS.
     */
    fun providerRank(provider: String): Int = when (normalizeProvider(provider)) {
        "fused" -> 40
        "gps" -> 35
        "network" -> 25
        "passive" -> 15
        "last" -> 5
        else -> 10
    }

    fun normalizeProvider(provider: String?): String {
        val p = provider?.lowercase()?.trim().orEmpty()
        return when {
            p.isEmpty() || p == "none" || p == "disabled" -> p.ifEmpty { "none" }
            p.contains("fused") -> "fused"
            p == "gps" || p.contains("gps") || p.contains("gnss") -> "gps"
            p.contains("network") || p == "cell" || p == "wifi" -> "network"
            p.contains("passive") -> "passive"
            p == "last" || p.contains("cached") -> "last"
            else -> p
        }
    }

    /** Human-readable short label for HUD (English base; UI can map further). */
    fun providerLabel(provider: String?): String = when (normalizeProvider(provider)) {
        "fused" -> "fused"
        "gps" -> "gps"
        "network" -> "network"
        "passive" -> "passive"
        "last" -> "last"
        "none", "disabled" -> "none"
        else -> provider?.ifBlank { "unknown" } ?: "unknown"
    }

    fun isDegraded(accuracy: Float, provider: String?): Boolean {
        if (accuracy <= 0f) return true
        if (accuracy >= DEGRADED_ACCURACY_M) return true
        // Network / passive are inherently coarser than GNSS.
        val p = normalizeProvider(provider)
        return p == "network" || p == "passive" || p == "last"
    }

    fun qualityOf(accuracy: Float, hasFix: Boolean, provider: String?): LocationQuality {
        if (!hasFix) return LocationQuality.NONE
        if (accuracy <= 0f || accuracy > MAX_ACCEPTABLE_ACCURACY_M) return LocationQuality.NONE
        val p = normalizeProvider(provider)
        return when {
            accuracy <= 15f && (p == "gps" || p == "fused") -> LocationQuality.HIGH
            accuracy <= DEGRADED_ACCURACY_M -> LocationQuality.MEDIUM
            else -> LocationQuality.LOW
        }
    }

    /**
     * Whether [candidate] should replace [current] as the published fix.
     * [nowMs] is used when either timestamp is missing/zero.
     */
    fun isBetter(
        candidate: FixSample,
        current: FixSample?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!candidate.isUsable(nowMs)) return false
        if (current == null || !current.isUsable(nowMs)) return true

        // Reject physically impossible teleports (spoof / jam spikes).
        if (isImplausibleJump(from = current, to = candidate)) return false

        val timeDelta = candidate.timeMs - current.timeMs
        val accuracyDelta = candidate.accuracy - current.accuracy
        val isSignificantlyNewer = timeDelta > SIGNIFICANTLY_NEWER_MS
        val isSignificantlyOlder = timeDelta < -SIGNIFICANTLY_NEWER_MS
        val isMoreAccurate = accuracyDelta < 0f
        val isSignificantlyLessAccurate = accuracyDelta > ACCURACY_IMPROVEMENT_M
        val isFromPreferredProvider =
            providerRank(candidate.provider) > providerRank(current.provider)

        return when {
            isSignificantlyOlder -> false
            isSignificantlyNewer && !isSignificantlyLessAccurate -> true
            isMoreAccurate -> true
            // Same-ish accuracy: prefer better provider rank or slightly newer.
            accuracyDelta < ACCURACY_IMPROVEMENT_M &&
                (isFromPreferredProvider || timeDelta > 0L) -> true
            else -> false
        }
    }

    /**
     * True if moving from [from] to [to] implies speed above [MAX_PLAUSIBLE_SPEED_MPS].
     * Skips check when time delta is tiny or negative (clock quirks).
     */
    fun isImplausibleJump(from: FixSample, to: FixSample): Boolean {
        val dtMs = to.timeMs - from.timeMs
        if (dtMs in 1 until 60_000) {
            val dist = haversineMeters(from.lat, from.lon, to.lat, to.lon)
            val speed = dist / (dtMs / 1000.0)
            if (speed > MAX_PLAUSIBLE_SPEED_MPS) return true
        }
        // Instant huge jump with same/near timestamp (spoof reset).
        if (dtMs in 0..1_000) {
            val dist = haversineMeters(from.lat, from.lon, to.lat, to.lon)
            if (dist > MAX_PLAUSIBLE_SPEED_MPS * 2) return true
        }
        return false
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}

enum class LocationQuality {
    HIGH,
    MEDIUM,
    LOW,
    NONE
}

/**
 * Provider-agnostic fix sample used by [LocationFusion] (no Android types).
 */
data class FixSample(
    val lat: Double,
    val lon: Double,
    val altitude: Double = 0.0,
    val accuracy: Float,
    val timeMs: Long,
    val provider: String,
    val hasAltitude: Boolean = false,
    val speedMps: Float = 0f,
    val bearing: Float = 0f
) {
    fun isUsable(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (accuracy <= 0f || accuracy > LocationFusion.MAX_ACCEPTABLE_ACCURACY_M) return false
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return false
        // Live fixes: drop after a few minutes. Cached "last" may be older (cold start / GPS jam).
        val maxAgeMs = when (LocationFusion.normalizeProvider(provider)) {
            "last" -> 24L * 60 * 60 * 1000
            else -> LocationFusion.MAX_FIX_AGE_MS * 3
        }
        if (timeMs > 0L && nowMs - timeMs > maxAgeMs) return false
        return true
    }
}
