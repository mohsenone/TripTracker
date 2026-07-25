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
        // Never cache null — `value as Any` NPE on null elevation results.
        if (value == null) return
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
     * Live search with permanent disk cache (v2.4).
     * Results for a query are saved and returned offline on next search without network.
     */
    suspend fun liveSearch(
        query: String,
        lat: Double,
        lon: Double,
        preferNearby: Boolean = true
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()

        val diskKey = "live_search_disk:${q.lowercase(Locale.ROOT).take(48)}"
        val memKey = liveSearchKey(q, lat, lon)

        getFromCache<List<SearchResult>>(memKey)?.let { return@withContext it }

        // Disk is offline / network-failure fallback only — never short-circuit a successful
        // online refresh. Distances are always re-ranked for the caller's lat/lon.
        val diskHit = loadSearchResultsDisk(diskKey)

        try {
            val results = mutableListOf<Peak>()

            // 1) Map.ir search (Persian / Iran — primary) when API key is configured
            if (com.peaks.tracker.data.map.MapIrConfig.isConfigured) {
                try {
                    val mapIr = ApiClients.mapIrApi.search(text = q)
                    results += mapIr.value.orEmpty().mapNotNull { it.toPeak() }
                } catch (_: Exception) {
                }
                if (results.size < 5) {
                    try {
                        val ac = ApiClients.mapIrApi.autocomplete(text = q)
                        results += ac.value.orEmpty().mapNotNull { it.toPeak() }
                    } catch (_: Exception) {
                    }
                }
            }

            // 2) Free-text Nominatim (Iran bias) — fill / international fallback
            try {
                results += ApiClients.nominatimApi.liveSearch(
                    q = q,
                    limit = 25,
                    viewbox = if (preferNearby) viewboxAround(lat, lon, 400.0) else null,
                    bounded = 0,
                    countrycodes = "ir",
                    namedetails = 1
                ).mapNotNull { it.toPeak() }
            } catch (_: Exception) {
            }

            // 3) Worldwide free-text if still thin
            if (results.size < 3) {
                try {
                    results += ApiClients.nominatimApi.liveSearch(
                        q = q,
                        limit = 20,
                        bounded = 0,
                        countrycodes = null,
                        namedetails = 1
                    ).mapNotNull { it.toPeak() }
                } catch (_: Exception) {
                }
            }

            // 4) One peak-biased Nominatim query only when still thin
            if (results.size < 4) {
                val suffix = if (q.any { it in '\u0600'..'\u06FF' }) "قله" else "peak"
                try {
                    results += ApiClients.nominatimApi.searchByName(
                        q = "$q $suffix",
                        limit = 12
                    ).mapNotNull { it.toPeak() }
                } catch (_: Exception) {
                }
            }

            // 5) Overpass natural=peak name match (works well for Persian peak names)
            if (results.size < 3) {
                results += searchPeaksViaOverpass(q)
            }

            val merged = results
                .distinctBy { "${it.id}|${it.name?.lowercase(Locale.ROOT)}|${"%.4f".format(it.lat)}|${"%.4f".format(it.lon)}" }

            val searchResults = merged.map { peak ->
                SearchResult(
                    peak = peak,
                    distanceMeters = GeoUtils.haversineMeters(lat, lon, peak.lat, peak.lon)
                )
            }.sortedWith(
                compareBy<SearchResult> { it.distanceMeters ?: Double.MAX_VALUE }
                    .thenBy { it.peak.name ?: "" }
            )

            if (searchResults.isNotEmpty()) {
                putToCache(memKey, searchResults, ttlMinutes = 60)
                saveSearchResultsDisk(diskKey, searchResults)
                return@withContext searchResults
            }
            // Network returned nothing useful — fall back to re-ranked disk if any.
            diskHit?.let { return@withContext reRankSearchResults(it, lat, lon) }
            emptyList()
        } catch (_: Exception) {
            diskHit?.let { return@withContext reRankSearchResults(it, lat, lon) }
                ?: loadSearchResultsDisk(diskKey)?.let { reRankSearchResults(it, lat, lon) }
                ?: emptyList()
        }
    }

    private fun reRankSearchResults(
        results: List<SearchResult>,
        lat: Double,
        lon: Double
    ): List<SearchResult> {
        return results.map { sr ->
            sr.copy(
                distanceMeters = GeoUtils.haversineMeters(lat, lon, sr.peak.lat, sr.peak.lon)
            )
        }.sortedWith(
            compareBy<SearchResult> { it.distanceMeters ?: Double.MAX_VALUE }
                .thenBy { it.peak.name ?: "" }
        )
    }

    private fun saveSearchResultsDisk(key: String, results: List<SearchResult>) {
        try {
            prefs.edit()
                .putString(key, gson.toJson(results))
                .putLong("${key}_ts", System.currentTimeMillis())
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun loadSearchResultsDisk(key: String): List<SearchResult>? {
        return try {
            val json = prefs.getString(key, null) ?: return null
            val type = object : TypeToken<List<SearchResult>>() {}.type
            gson.fromJson<List<SearchResult>>(json, type)
        } catch (_: Exception) {
            null
        }
    }

    /** Overpass fallback for peak name search (Persian-friendly). */
    private suspend fun searchPeaksViaOverpass(query: String): List<Peak> {
        val escaped = query.replace("\"", "").replace("\\", "").take(40)
        if (escaped.length < 2) return emptyList()
        // Iran bbox (south,west,north,east)
        val q = "[out:json][timeout:25];" +
            "(node[\"natural\"=\"peak\"][\"name\"~\"$escaped\",i](25.0,44.0,40.0,64.0);" +
            "node[\"natural\"=\"peak\"][\"name:fa\"~\"$escaped\",i](25.0,44.0,40.0,64.0);" +
            "node[\"natural\"=\"volcano\"][\"name\"~\"$escaped\",i](25.0,44.0,40.0,64.0););" +
            "out body 30;"

        val servers = listOf(
            "https://overpass-api.de/api/",
            "https://overpass.kumi.systems/api/",
            "https://lz4.overpass-api.de/api/"
        )
        for (base in servers) {
            try {
                val resp = ApiClients.overpassApi.queryWithBase(base + "interpreter", q)
                val peaks = resp.elements.orEmpty().mapNotNull { el ->
                    val tags = el.tags ?: return@mapNotNull null
                    val latD = el.lat ?: el.geometry?.firstOrNull()?.lat ?: return@mapNotNull null
                    val lonD = el.lon ?: el.geometry?.firstOrNull()?.lon ?: return@mapNotNull null
                    val name = tags["name:fa"] ?: tags["name"] ?: return@mapNotNull null
                    Peak(
                        id = el.id ?: name.hashCode().toLong(),
                        name = name,
                        lat = latD,
                        lon = lonD,
                        elevation = tags["ele"]?.toDoubleOrNull(),
                        type = "peak",
                        wikipedia = tags["wikipedia"],
                        wikidata = tags["wikidata"]
                    )
                }
                if (peaks.isNotEmpty()) return peaks
            } catch (_: Exception) {
                continue
            }
        }
        return emptyList()
    }

    suspend fun getRoute(
        profile: String,
        startLat: Double, startLon: Double,
        endLat: Double, endLon: Double
    ): List<GeoPoint2>? = withContext(Dispatchers.IO) {
        val key = routeKey(profile, startLat, startLon, endLat, endLon)
        getFromCache<List<GeoPoint2>>(key)?.let { return@withContext it }

        val coords = "$startLon,$startLat;$endLon,$endLat"

        // 1) Map.ir routing (Iran road network)
        try {
            val mapProfile = ApiClients.mapIrProfile(profile)
            val resp = ApiClients.mapIrApi.getRoute(mapProfile, coords)
            if (resp.code.equals("Ok", ignoreCase = true) && resp.routes?.isNotEmpty() == true) {
                val geom = resp.routes[0].geometry?.coordinates
                if (geom != null) {
                    val route = geom.mapNotNull { pair ->
                        if (pair.size >= 2) GeoPoint2(pair[1], pair[0]) else null
                    }
                    if (route.isNotEmpty()) {
                        putToCache(key, route, ttlMinutes = 10)
                        return@withContext route
                    }
                }
            }
        } catch (_: Exception) {
        }

        // 2) Public OSRM fallback
        try {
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

    /**
     * Load hiking trails near a peak.
     * v2.4: permanently save trails to disk after first successful fetch;
     * next open shows them immediately without network.
     */
    suspend fun getTrails(lat: Double, lon: Double, radiusMeters: Double = 8000.0): List<Trail> =
        withContext(Dispatchers.IO) {
            val key = "trails:${locationKey(lat, lon)}:${radiusMeters.toInt()}"
            val diskKey = "trails_disk:${locationKey(lat, lon, 3)}"

            getFromCache<List<Trail>>(key)?.let { return@withContext it }

            // Permanent disk — no network check required
            loadTrailsDisk(diskKey)?.let { disk ->
                putToCache(key, disk, ttlMinutes = 120)
                return@withContext disk
            }

            val q = "[out:json][timeout:30];" +
                    "(relation[\"route\"=\"hiking\"](around:$radiusMeters,$lat,$lon);" +
                    "way[\"route\"=\"hiking\"](around:$radiusMeters,$lat,$lon);" +
                    "way[\"highway\"~\"^(path|footway|track|bridleway)$\"](around:$radiusMeters,$lat,$lon););" +
                    "out geom;"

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
                        putToCache(key, trails, ttlMinutes = 120)
                        saveTrailsDisk(diskKey, trails)
                        return@withContext trails
                    }
                } catch (_: Exception) {
                    continue
                }
            }
            emptyList()
        }

    private fun saveTrailsDisk(key: String, trails: List<Trail>) {
        try {
            prefs.edit().putString(key, gson.toJson(trails)).apply()
        } catch (_: Exception) {
        }
    }

    private fun loadTrailsDisk(key: String): List<Trail>? {
        return try {
            val json = prefs.getString(key, null) ?: return null
            val type = object : TypeToken<List<Trail>>() {}.type
            gson.fromJson<List<Trail>>(json, type)
        } catch (_: Exception) {
            null
        }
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