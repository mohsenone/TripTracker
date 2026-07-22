package com.peaks.tracker.data.repository

import android.content.Context
import com.peaks.tracker.data.api.ApiClients
import com.peaks.tracker.data.model.GeoPoint2
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.data.model.SearchResult
import com.peaks.tracker.data.model.Trail
import com.peaks.tracker.data.util.GeoUtils
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow
import kotlin.math.roundToInt

class PeakRepository(context: Context) {
    private val prefs = context.getSharedPreferences("peak_repo", Context.MODE_PRIVATE)
    private val gson = Gson()

    // ==================== In-Memory Cache with TTL ====================
    private val memoryCache = ConcurrentHashMap<String, CacheEntry<Any>>()

    private data class CacheEntry<T>(val value: T, val expiryTime: Long)

    @Suppress("UNCHECKED_CAST")
    private fun <T> getFromCache(key: String): T? {
        val entry = memoryCache[key] as? CacheEntry<T> ?: return null
        if (System.currentTimeMillis() > entry.expiryTime) {
            memoryCache.remove(key)
            return null
        }
        return entry.value
    }

    private fun <T> putToCache(key: String, value: T, ttlMinutes: Int = 5) {
        val expiry = System.currentTimeMillis() + ttlMinutes * 60 * 1000L
        memoryCache[key] = CacheEntry(value as Any, expiry)
    }

    /** Call this from settings or refresh button if you want to clear cache */
    fun clearMemoryCache() {
        memoryCache.clear()
    }

    private fun locationKey(lat: Double, lon: Double, precision: Int = 3): String {
        val factor = 10.0.pow(precision)
        val rLat = (lat * factor).roundToInt() / factor
        val rLon = (lon * factor).roundToInt() / factor
        return "%.${precision}f,%.${precision}f".format(rLat, rLon)
    }

    private fun searchKey(query: String, lat: Double, lon: Double): String {
        val q = query.lowercase().trim().take(40)
        // Distinct prefix from liveSearchKey to avoid List<Peak> / List<SearchResult> collisions
        return "peaks_search:$q:${locationKey(lat, lon)}"
    }

    private fun liveSearchKey(query: String, lat: Double, lon: Double): String {
        val q = query.lowercase().trim().take(40)
        return "live_search:$q:${locationKey(lat, lon)}"
    }

    private fun routeKey(profile: String, sLat: Double, sLon: Double, eLat: Double, eLon: Double): String {
        return "route:$profile:${locationKey(sLat, sLon, 4)}:${locationKey(eLat, eLon, 4)}"
    }

    // ============================================================

    private fun viewboxAround(lat: Double, lon: Double, spanKm: Double = 60.0): String {
        val dLat = spanKm / 111.0
        val dLon = spanKm / (111.0 * kotlin.math.cos(Math.toRadians(lat)).coerceAtLeast(0.01))
        val lat1 = lat - dLat
        val lat2 = lat + dLat
        val lon1 = lon - dLon
        val lon2 = lon + dLon
        return "$lon1,$lat2,$lon2,$lat1"
    }

    suspend fun getPeaksNearby(lat: Double, lon: Double): List<Peak> = withContext(Dispatchers.IO) {
        val key = "peaks_nearby:${locationKey(lat, lon)}"
        getFromCache<List<Peak>>(key)?.let { return@withContext it }

        try {
            val results = ApiClients.nominatimApi.searchNearby(
                q = "peak",
                limit = 60,
                countrycodes = "ir",
                viewbox = viewboxAround(lat, lon)
            )
            val peaks = results.mapNotNull { it.toPeak() }
                .sortedBy { GeoUtils.haversineMeters(lat, lon, it.lat, it.lon) }

            putToCache(key, peaks, ttlMinutes = 5)
            peaks
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun searchPeaks(query: String, lat: Double, lon: Double): List<Peak> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val q = query.trim()
            val key = searchKey(q, lat, lon)
            getFromCache<List<Peak>>(key)?.let { return@withContext it }

            try {
                val results = ApiClients.nominatimApi.searchByName(q = q, limit = 25)
                val peaks = results.mapNotNull { it.toPeak() }
                    .sortedBy { GeoUtils.haversineMeters(lat, lon, it.lat, it.lon) }

                putToCache(key, peaks, ttlMinutes = 3)
                peaks
            } catch (_: Exception) {
                emptyList()
            }
        }

    /**
     * Advanced live search with cache + more Overpass servers for trails later.
     */
    suspend fun liveSearch(
        query: String,
        lat: Double,
        lon: Double,
        preferNearby: Boolean = true
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()

        val key = liveSearchKey(q, lat, lon)
        getFromCache<List<SearchResult>>(key)?.let { return@withContext it }

        try {
            val viewbox = if (preferNearby) viewboxAround(lat, lon, 120.0) else null
            val remote = ApiClients.nominatimApi.liveSearch(
                q = q, limit = 20, viewbox = viewbox, bounded = 0
            )
            val peakBiased = try {
                ApiClients.nominatimApi.searchByName(q = "$q peak", limit = 10)
            } catch (_: Exception) { emptyList() }

            val merged = (remote + peakBiased)
                .mapNotNull { it.toPeak() }
                .distinctBy { it.id to (it.name ?: "") }

            val results = merged.map { peak ->
                SearchResult(
                    peak = peak,
                    distanceMeters = GeoUtils.haversineMeters(lat, lon, peak.lat, peak.lon)
                )
            }.sortedWith(
                compareBy<SearchResult> { it.distanceMeters ?: Double.MAX_VALUE }
                    .thenBy { it.peak.name ?: "" }
            )

            putToCache(key, results, ttlMinutes = 3)
            results
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun getRoute(
        profile: String,
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double
    ): List<GeoPoint2>? = withContext(Dispatchers.IO) {
        val key = routeKey(profile, startLat, startLon, endLat, endLon)
        getFromCache<List<GeoPoint2>>(key)?.let { return@withContext it }

        try {
            val coords = "$startLon,$startLat;$endLon,$endLat"
            val resp = ApiClients.osrmApi.getRoute(profile, coords)
            if (resp.code == "Ok" && resp.routes?.isNotEmpty() == true) {
                val geom = resp.routes[0].geometry?.coordinates ?: return@withContext null
                val route = geom.mapNotNull { pair ->
                    if (pair.size >= 2) GeoPoint2(pair[1], pair[0]) else null
                }
                putToCache(key, route, ttlMinutes = 10)
                route
            } else null
        } catch (_: Exception) {
            null
        }
    }

    // Get route with offline cache support (for offline use)
    suspend fun getRouteWithOfflineCache(
        profile: String,
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double
    ): List<GeoPoint2>? {
        // First try cache
        val key = routeKey(profile, startLat, startLon, endLat, endLon)
        val cached = getFromCache<List<GeoPoint2>>(key)
        if (cached != null) return cached

        // Try online
        val route = getRoute(profile, startLat, startLon, endLat, endLon)
        if (route != null) return route

        // Try local database for offline routes
        return withContext(Dispatchers.IO) {
            try {
                val json = prefs.getString("offline_routes", null) ?: return@withContext null
                val type = object : TypeToken<Map<String, String>>() {}.type
                val map = gson.fromJson<Map<String, String>>(json, type) ?: return@withContext null
                val key = routeKey(profile, startLat, startLon, endLat, endLon)
                map[key]?.let {
                    val type = object : TypeToken<List<GeoPoint2>>() {}.type
                    gson.fromJson<List<GeoPoint2>>(it, type)
                }
            } catch (_: Exception) { null }
        }
    }

    // Save route for offline use
    suspend fun saveRouteForOffline(
        profile: String,
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double,
        route: List<GeoPoint2>
    ) {
        withContext(Dispatchers.IO) {
            try {
                val json = prefs.getString("offline_routes", null) ?: "{}"
                val type = object : TypeToken<Map<String, String>>() {}.type
                val map = gson.fromJson<Map<String, String>>(json, type)?.toMutableMap() ?: mutableMapOf()
                val key = routeKey(profile, startLat, startLon, endLat, endLon)
                map[key] = gson.toJson(route)
                prefs.edit().putString("offline_routes", gson.toJson(map)).apply()
            } catch (_: Exception) { }
        }
    }

    suspend fun getWalkingRoute(
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double
    ): List<GeoPoint2>? = getRoute("foot", startLat, startLon, endLat, endLon)

    suspend fun getWalkingRouteWithOfflineCache(
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double
    ): List<GeoPoint2>? = getRouteWithOfflineCache("foot", startLat, startLon, endLat, endLon)

    suspend fun getDrivingRoute(
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double
    ): List<GeoPoint2>? = getRoute("driving", startLat, startLon, endLat, endLon)

    suspend fun getDrivingRouteWithOfflineCache(
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double
    ): List<GeoPoint2>? = getRouteWithOfflineCache("driving", startLat, startLon, endLat, endLon)

    suspend fun getTrails(lat: Double, lon: Double, radiusMeters: Double = 8000.0): List<Trail> =
        withContext(Dispatchers.IO) {
            val key = "trails:${locationKey(lat, lon)}:${radiusMeters.toInt()}"
            getFromCache<List<Trail>>(key)?.let { return@withContext it }

            val q = "[out:json][timeout:30];" +
                    "(way[\"route\"=\"hiking\"](around:$radiusMeters,$lat,$lon);" +
                    "way[\"highway\"~\"^(path|footway|track|bridleway)$\"](around:$radiusMeters,$lat,$lon););" +
                    "out geom;"

            // More reliable public Overpass servers (added 2 extra)
            val servers = listOf(
                "https://overpass-api.de/api/",
                "https://overpass.kumi.systems/api/",
                "https://overpass.openstreetmap.fr/api/",
                "https://lz4.overpass-api.de/api/"
            )

            for (base in servers) {
                try {
                    val resp = ApiClients.overpassApi.queryWithBase(base + "interpreter", q)
                    val elements = resp.elements ?: continue
                    val trails = elements.mapNotNull element@{ el ->
                        val geom = el.geometry ?: return@element null
                        val pts = geom.mapNotNull point@{ g ->
                            val glat = g.lat ?: return@point null
                            val glon = g.lon ?: return@point null
                            GeoPoint2(glat, glon)
                        }
                        if (pts.size < 2) return@element null
                        val tags = el.tags ?: emptyMap()
                        Trail(
                            id = el.id ?: 0L,
                            name = tags["name"] ?: tags["name:fa"] ?: tags["ref"],
                            points = pts,
                            highway = tags["highway"],
                            isHikingRoute = tags["route"] == "hiking"
                        )
                    }
                    if (trails.isNotEmpty()) {
                        putToCache(key, trails, ttlMinutes = 8)
                        return@withContext trails
                    }
                } catch (_: Exception) {
                    continue
                }
            }
            emptyList()
        }

    suspend fun getElevation(lat: Double, lon: Double): Double? = withContext(Dispatchers.IO) {
        val key = "elev:${locationKey(lat, lon, 4)}"
        getFromCache<Double?>(key)?.let { return@withContext it }

        try {
            val response = ApiClients.elevationApi.getElevation(
                ApiClients.encodeLocations(listOf(lat to lon))
            )
            val elev = response.results.firstOrNull()?.elevation
            putToCache(key, elev, ttlMinutes = 30)
            elev
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getElevations(points: List<Pair<Double, Double>>): List<Double?> =
        withContext(Dispatchers.IO) {
            if (points.isEmpty()) return@withContext emptyList()

            val results = MutableList<Double?>(points.size) { null }
            val missingIndices = mutableListOf<Int>()
            val missingPoints = mutableListOf<Pair<Double, Double>>()

            points.forEachIndexed { index, p ->
                val key = "elev:${locationKey(p.first, p.second, 4)}"
                val cached = getFromCache<Double?>(key)
                if (cached != null) {
                    results[index] = cached
                } else {
                    missingIndices.add(index)
                    missingPoints.add(p)
                }
            }

            if (missingPoints.isNotEmpty()) {
                try {
                    val locs = ApiClients.encodeLocations(missingPoints)
                    val response = ApiClients.elevationApi.getElevation(locs)
                    val elevs = response.results.map { it.elevation }

                    missingIndices.forEachIndexed { i, originalIndex ->
                        val elev = elevs.getOrNull(i)
                        results[originalIndex] = elev
                        val mp = missingPoints[i]
                        putToCache("elev:${locationKey(mp.first, mp.second, 4)}", elev, ttlMinutes = 30)
                    }
                } catch (_: Exception) {
                    // leave as null
                }
            }
            results
        }
}