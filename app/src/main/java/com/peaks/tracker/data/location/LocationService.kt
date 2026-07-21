package com.peaks.tracker.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import org.osmdroid.util.GeoPoint

data class GpsStatus(
    val lat: Double,
    val lon: Double,
    val altitude: Double,
    val accuracy: Float,
    val hasFix: Boolean,
    val provider: String,
    val speedMps: Float = 0f,
    val bearing: Float = 0f
)

class LocationService(private val context: Context) {
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    /** Tehran default when no fix is available (app focuses on Iran peaks). */
    val defaultLat = 35.7219
    val defaultLon = 51.3347

    @SuppressLint("MissingPermission")
    fun getLocationUpdates(intervalMs: Long = 3000L): Flow<GpsStatus> = callbackFlow {
        if (!hasPermission()) {
            trySend(
                GpsStatus(
                    lat = defaultLat,
                    lon = defaultLon,
                    altitude = 0.0,
                    accuracy = 0f,
                    hasFix = false,
                    provider = "none"
                )
            )
            close()
            return@callbackFlow
        }

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                trySend(location.toStatus())
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}

            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        val gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        val netEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

        if (gpsEnabled) {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, intervalMs, 3f, listener, Looper.getMainLooper()
            )
        }
        if (netEnabled) {
            locationManager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER, intervalMs, 20f, listener, Looper.getMainLooper()
            )
        }

        if (!gpsEnabled && !netEnabled) {
            trySend(
                GpsStatus(
                    lat = defaultLat,
                    lon = defaultLon,
                    altitude = 0.0,
                    accuracy = 0f,
                    hasFix = false,
                    provider = "disabled"
                )
            )
        }

        val last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        last?.let { trySend(it.toStatus(providerOverride = "last")) }

        awaitClose {
            locationManager.removeUpdates(listener)
        }
    }.conflate()

    @SuppressLint("MissingPermission")
    fun getLastGpsPoint(): GeoPoint? {
        if (!hasPermission()) return null
        val last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        return last?.let { GeoPoint(it.latitude, it.longitude, it.altitude) }
    }

    @SuppressLint("MissingPermission")
    fun getLastStatus(): GpsStatus? {
        if (!hasPermission()) return null
        val last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        return last?.toStatus(providerOverride = "last")
    }

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
    }

    private fun Location.toStatus(providerOverride: String? = null): GpsStatus =
        GpsStatus(
            lat = latitude,
            lon = longitude,
            altitude = if (hasAltitude()) altitude else 0.0,
            accuracy = accuracy,
            hasFix = true,
            provider = providerOverride ?: (provider ?: "gps"),
            speedMps = if (hasSpeed()) speed else 0f,
            bearing = if (hasBearing()) bearing else 0f
        )
}
