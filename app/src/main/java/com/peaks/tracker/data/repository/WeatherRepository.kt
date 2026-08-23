package com.peaks.tracker.data.repository

import android.util.Log
import com.peaks.tracker.data.api.ApiClients
import com.peaks.tracker.data.model.WeatherSnapshot
import com.peaks.tracker.data.util.GeoUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class WeatherRepository {
    @Volatile
    private var cached: WeatherSnapshot? = null
    private val mutex = Mutex()

    suspend fun fetch(
        lat: Double,
        lon: Double,
        force: Boolean = false
    ): WeatherSnapshot? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val prev = cached
            val now = System.currentTimeMillis()
            if (!force && prev != null) {
                val age = now - prev.fetchedAtMs
                val moved = GeoUtils.haversineMeters(prev.lat, prev.lon, lat, lon)
                if (age < TTL_MS && moved < MOVE_M) return@withLock prev
            }
            try {
                val body = ApiClients.openMeteoApi.current(lat, lon)
                val cur = body.current ?: return@withLock prev
                val snap = WeatherSnapshot(
                    tempC = cur.temperature2m ?: return@withLock prev,
                    feelsLikeC = cur.apparentTemperature,
                    humidityPct = cur.humidity,
                    weatherCode = cur.weatherCode ?: 0,
                    windKmh = cur.windSpeed10m ?: 0.0,
                    windGustKmh = cur.windGusts10m,
                    windDirDeg = cur.windDirection10m ?: 0,
                    precipitationMm = cur.precipitation,
                    cloudPct = cur.cloudCover,
                    pressureHpa = cur.surfacePressure,
                    isDay = (cur.isDay ?: 1) == 1,
                    fetchedAtMs = now,
                    lat = lat,
                    lon = lon
                )
                cached = snap
                snap
            } catch (e: Exception) {
                Log.w(TAG, "weather fetch failed: ${e.message}")
                prev
            }
        }
    }

    companion object {
        private const val TAG = "WeatherRepo"
        private const val TTL_MS = 8 * 60 * 1000L
        private const val MOVE_M = 2_500.0
    }
}
