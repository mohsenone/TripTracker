package com.peaks.tracker.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import org.osmdroid.util.GeoPoint

/**
 * Multi-provider location status for map, tracking and tools.
 *
 * When satellite GPS is disrupted, [network], platform [fused] (API 31+) and
 * [passive] fixes keep positioning alive. [LocationFusion] picks the best sample.
 *
 * Collectors share one provider stack via [sharedUpdates] (map + tracking FGS).
 * Missing permission no longer permanently closes the flow — it retries.
 */
data class GpsStatus(
    val lat: Double,
    val lon: Double,
    val altitude: Double,
    val accuracy: Float,
    val hasFix: Boolean,
    val provider: String,
    val speedMps: Float = 0f,
    val bearing: Float = 0f,
    /** True when the provider reported a real altitude (may be ≤ 0, e.g. below MSL). */
    val hasAltitude: Boolean = false,
    /** Coarse / alternate provider or poor accuracy. */
    val isDegraded: Boolean = false,
    val quality: LocationQuality = LocationQuality.NONE,
    /** Epoch ms of the underlying system fix (0 if unknown). */
    val timeMs: Long = 0L
)

class LocationService(private val context: Context) {
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val shareScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Tehran default when no fix is available (app focuses on Iran peaks). */
    val defaultLat = 35.7219
    val defaultLon = 51.3347

    /**
     * Process-wide shared stream (1s). Map + tracking FGS both collect this so we only
     * register one multi-provider listener stack.
     */
    private val sharedUpdates: SharedFlow<GpsStatus> by lazy {
        createRetryingUpdates(intervalMs = 1_000L)
            .shareIn(
                shareScope,
                started = SharingStarted.WhileSubscribed(5_000),
                replay = 1
            )
    }

    /** Expose as StateFlow for easy access from TrackingLocationService. */
    val statusFlow: kotlinx.coroutines.flow.StateFlow<GpsStatus> = sharedUpdates
        .stateIn(shareScope, SharingStarted.WhileSubscribed(5_000), noFixStatus("init"))

    /**
     * Location updates. [intervalMs] is accepted for API compatibility; collectors share
     * a single ~1s multi-provider stream (see [sharedUpdates]).
     */
    fun getLocationUpdates(intervalMs: Long = 3000L): Flow<GpsStatus> {
        // Touch intervalMs so call sites keep compiling; shared stream is fixed-rate.
        @Suppress("UNUSED_VARIABLE")
        val ignored = intervalMs
        return sharedUpdates
    }

    /**
     * Retries when permission is missing or the provider stack ends, instead of
     * permanently closing (which left map GPS dead after a late permission grant).
     */
    private fun createRetryingUpdates(intervalMs: Long): Flow<GpsStatus> = flow {
        while (currentCoroutineContext().isActive) {
            if (!hasPermission()) {
                emit(noFixStatus(provider = "none"))
                delay(1_500L)
                continue
            }
            try {
                emitAll(rawProviderUpdates(intervalMs))
            } catch (e: Exception) {
                Log.w(TAG, "location stream ended: ${e.message}")
            }
            if (!currentCoroutineContext().isActive) break
            delay(1_000L)
        }
    }.conflate()

    @SuppressLint("MissingPermission")
    private fun rawProviderUpdates(intervalMs: Long): Flow<GpsStatus> = callbackFlow {
        if (!hasPermission()) {
            trySend(noFixStatus(provider = "none"))
            close()
            return@callbackFlow
        }

        var best: FixSample? = null
        val minDistanceGps = 3f
        val minDistanceNetwork = 15f

        fun publish(sample: FixSample) {
            if (!LocationFusion.isBetter(sample, best)) return
            best = sample
            trySend(sample.toStatus())
        }

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val sample = location.toSample()
                if (!sample.isUsable()) {
                    Log.d(TAG, "ignore unusable fix from ${sample.provider} ±${sample.accuracy}m")
                    return
                }
                publish(sample)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

            override fun onProviderEnabled(provider: String) {
                Log.i(TAG, "provider enabled: $provider")
            }

            override fun onProviderDisabled(provider: String) {
                Log.i(TAG, "provider disabled: $provider")
            }
        }

        val requested = mutableListOf<String>()

        fun tryRequest(provider: String, minDistance: Float) {
            if (!locationManager.allProviders.contains(provider)) return
            if (!locationManager.isProviderEnabled(provider)) return
            try {
                locationManager.requestLocationUpdates(
                    provider,
                    intervalMs,
                    minDistance,
                    listener,
                    Looper.getMainLooper()
                )
                requested += provider
                Log.i(TAG, "subscribed: $provider")
            } catch (e: SecurityException) {
                Log.w(TAG, "no permission for $provider", e)
            } catch (e: Exception) {
                Log.w(TAG, "request failed for $provider: ${e.message}")
            }
        }

        // 1) Platform fused (Android 12+) — multi-constellation GNSS + network blend
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            tryRequest(LocationManager.FUSED_PROVIDER, minDistanceGps)
        }
        // 2) Raw GNSS (GPS + GLONASS/Galileo/BeiDou on modern chips)
        tryRequest(LocationManager.GPS_PROVIDER, minDistanceGps)
        // 3) Cell / Wi‑Fi — works when satellite signal is jammed or indoors
        tryRequest(LocationManager.NETWORK_PROVIDER, minDistanceNetwork)
        // 4) Passive — reuse fixes produced by other apps / system services
        tryRequest(LocationManager.PASSIVE_PROVIDER, 0f)

        if (requested.isEmpty()) {
            trySend(noFixStatus(provider = "disabled"))
        }

        // Seed with best last-known across providers (helps cold start / GPS outage).
        seedLastKnown()?.let { publish(it.copy(provider = "last")) }

        awaitClose {
            try {
                locationManager.removeUpdates(listener)
            } catch (_: Exception) {
            }
            Log.i(TAG, "unsubscribed providers=$requested")
        }
    }.conflate()

    @SuppressLint("MissingPermission")
    fun getLastGpsPoint(): GeoPoint? {
        if (!hasPermission()) return null
        val last = seedLastKnown() ?: return null
        return GeoPoint(last.lat, last.lon, last.altitude)
    }

    @SuppressLint("MissingPermission")
    fun getLastStatus(): GpsStatus? {
        if (!hasPermission()) return null
        return seedLastKnown()?.toStatus(providerOverride = "last")
    }

    /**
     * Enabled alternate / primary providers (for diagnostics UI).
     */
    fun enabledProviders(): List<String> {
        val out = mutableListOf<String>()
        val all = locationManager.allProviders
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            all.contains(LocationManager.FUSED_PROVIDER) &&
            locationManager.isProviderEnabled(LocationManager.FUSED_PROVIDER)
        ) {
            out += "fused"
        }
        if (all.contains(LocationManager.GPS_PROVIDER) &&
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        ) {
            out += "gps"
        }
        if (all.contains(LocationManager.NETWORK_PROVIDER) &&
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        ) {
            out += "network"
        }
        if (all.contains(LocationManager.PASSIVE_PROVIDER) &&
            locationManager.isProviderEnabled(LocationManager.PASSIVE_PROVIDER)
        ) {
            out += "passive"
        }
        return out
    }

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    private fun seedLastKnown(): FixSample? {
        if (!hasPermission()) return null
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                safeLast(LocationManager.FUSED_PROVIDER)?.let { add(it) }
            }
            safeLast(LocationManager.GPS_PROVIDER)?.let { add(it) }
            safeLast(LocationManager.NETWORK_PROVIDER)?.let { add(it) }
            safeLast(LocationManager.PASSIVE_PROVIDER)?.let { add(it) }
        }
        if (candidates.isEmpty()) return null
        var best: FixSample? = null
        val now = System.currentTimeMillis()
        for (c in candidates) {
            if (LocationFusion.isBetter(c, best, now)) best = c
        }
        return best
    }

    @SuppressLint("MissingPermission")
    private fun safeLast(provider: String): FixSample? {
        return try {
            if (!locationManager.allProviders.contains(provider)) return null
            locationManager.getLastKnownLocation(provider)?.toSample()
        } catch (_: Exception) {
            null
        }
    }

    private fun noFixStatus(provider: String): GpsStatus =
        GpsStatus(
            lat = defaultLat,
            lon = defaultLon,
            altitude = 0.0,
            accuracy = 0f,
            hasFix = false,
            provider = provider,
            hasAltitude = false,
            isDegraded = true,
            quality = LocationQuality.NONE
        )

    private fun Location.toSample(): FixSample {
        val t = when {
            time > 0L -> time
            else -> System.currentTimeMillis()
        }
        return FixSample(
            lat = latitude,
            lon = longitude,
            altitude = if (hasAltitude()) altitude else 0.0,
            accuracy = if (hasAccuracy()) accuracy else Float.MAX_VALUE,
            timeMs = t,
            provider = LocationFusion.normalizeProvider(provider),
            hasAltitude = hasAltitude(),
            speedMps = if (hasSpeed()) speed else 0f,
            bearing = if (hasBearing()) bearing else 0f
        )
    }

    private fun FixSample.toStatus(providerOverride: String? = null): GpsStatus {
        val p = providerOverride ?: provider
        val acc = if (accuracy.isFinite() && accuracy < Float.MAX_VALUE / 2) accuracy else 0f
        val degraded = LocationFusion.isDegraded(acc, p)
        val q = LocationFusion.qualityOf(acc, hasFix = true, p)
        return GpsStatus(
            lat = lat,
            lon = lon,
            altitude = if (hasAltitude) altitude else 0.0,
            accuracy = acc,
            hasFix = true,
            provider = LocationFusion.providerLabel(p),
            speedMps = speedMps,
            bearing = bearing,
            hasAltitude = hasAltitude,
            isDegraded = degraded,
            quality = q,
            timeMs = timeMs
        )
    }

    companion object {
        private const val TAG = "LocationService"
    }
}
