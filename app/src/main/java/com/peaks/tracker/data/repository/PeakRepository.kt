package com.peaks.tracker.data.repository

import android.content.Context
import com.peaks.tracker.data.api.ApiClients
import com.peaks.tracker.data.model.GeoPoint2
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.data.model.PlaceCategory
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

    suspend fun getPeaksNearby(lat: Double, lon: Double): List<Peak> =
        getPlacesNearby(lat, lon, PlaceCategory.PEAK)

    /**
     * Nearby POIs by category. Fast path: one Nominatim query first, Overpass only if empty.
     * Hard caps keep the map marker layer light.
     */
    suspend fun getPlacesNearby(
        lat: Double,
        lon: Double,
        category: PlaceCategory = PlaceCategory.ALL,
        radiusMeters: Double = 15_000.0
    ): List<Peak> = withContext(Dispatchers.IO) {
        val key = "places_nearby_v3:${category.key}:${locationKey(lat, lon)}:${radiusMeters.toInt()}"
        getFromCache<List<Peak>>(key)?.let { return@withContext it }

        val cap = 36
        // 1) Nominatim is usually faster than Overpass from Iran
        val queries = nominatimQueriesFor(category).take(2)
        val results = mutableListOf<Peak>()
        for (q in queries) {
            try {
                results += ApiClients.nominatimApi.searchNearby(
                    q = q,
                    limit = 24,
                    countrycodes = "ir",
                    viewbox = viewboxAround(lat, lon, spanKm = 40.0)
                ).mapNotNull { it.toPeak() }
            } catch (_: Exception) {
            }
            if (results.size >= 18) break
        }

        var merged = results
            .distinctBy { "${it.id}|${"%.4f".format(it.lat)}|${"%.4f".format(it.lon)}" }
            .let { list ->
                if (category == PlaceCategory.ALL) list
                else list.filter { matchesCategory(it, category) }.ifEmpty { list }
            }
            .sortedBy { GeoUtils.haversineMeters(lat, lon, it.lat, it.lon) }
            .take(cap)

        // 2) Overpass only when Nominatim returned almost nothing
        if (merged.size < 6) {
            val fromOverpass = fetchPlacesOverpass(
                lat, lon,
                radiusMeters = radiusMeters.coerceAtMost(12_000.0),
                category = if (category == PlaceCategory.ALL) PlaceCategory.PEAK else category
            )
            if (fromOverpass.isNotEmpty()) {
                merged = (merged + fromOverpass)
                    .distinctBy { "${it.id}|${"%.4f".format(it.lat)}|${"%.4f".format(it.lon)}" }
                    .sortedBy { GeoUtils.haversineMeters(lat, lon, it.lat, it.lon) }
                    .take(cap)
            }
        }

        putToCache(key, merged, ttlMinutes = 8)
        merged
    }

    private fun nominatimQueriesFor(category: PlaceCategory): List<String> = when (category) {
        PlaceCategory.ALL -> listOf("peak", "waterfall")
        PlaceCategory.PEAK -> listOf("peak", "قله")
        PlaceCategory.WATERFALL -> listOf("waterfall", "آبشار")
        PlaceCategory.LAKE -> listOf("lake", "دریاچه")
        PlaceCategory.RECREATION -> listOf("viewpoint", "picnic site")
        PlaceCategory.HISTORIC -> listOf("ruins", "castle")
    }

    private fun matchesCategory(peak: Peak, category: PlaceCategory): Boolean {
        if (category == PlaceCategory.ALL) return true
        return peak.category == category ||
            peak.type?.equals(category.key, ignoreCase = true) == true
    }

    private suspend fun fetchPlacesOverpass(
        lat: Double,
        lon: Double,
        radiusMeters: Double,
        category: PlaceCategory
    ): List<Peak> {
        val filters = overpassFilters(category)
        if (filters.isEmpty()) return emptyList()
        val body = filters.joinToString("") { "node$it(around:$radiusMeters,$lat,$lon);" }
        // Short timeout + small out limit — map must stay responsive
        val q = "[out:json][timeout:12];($body);out body 40;"
        val servers = listOf(
            "https://overpass-api.de/api/",
            "https://lz4.overpass-api.de/api/"
        )
        for (base in servers) {
            try {
                val resp = ApiClients.overpassApi.queryWithBase(base + "interpreter", q)
                val peaks = resp.elements.orEmpty().mapNotNull { el ->
                    overpassElementToPeak(el)
                }.sortedBy { GeoUtils.haversineMeters(lat, lon, it.lat, it.lon) }
                if (peaks.isNotEmpty()) return peaks.take(40)
            } catch (_: Exception) {
                continue
            }
        }
        return emptyList()
    }

    private fun overpassFilters(category: PlaceCategory): List<String> = when (category) {
        // ALL on map uses only peaks for speed; other types via search filter
        PlaceCategory.ALL -> listOf(
            "[\"natural\"=\"peak\"]",
            "[\"natural\"=\"volcano\"]"
        )
        PlaceCategory.PEAK -> listOf(
            "[\"natural\"=\"peak\"]",
            "[\"natural\"=\"volcano\"]"
        )
        PlaceCategory.WATERFALL -> listOf(
            "[\"waterway\"=\"waterfall\"]"
        )
        PlaceCategory.LAKE -> listOf(
            "[\"natural\"=\"water\"][\"water\"=\"lake\"]"
        )
        PlaceCategory.RECREATION -> listOf(
            "[\"tourism\"~\"^(viewpoint|picnic_site)$\"]"
        )
        PlaceCategory.HISTORIC -> listOf(
            "[\"historic\"~\"^(ruins|castle|monument)$\"]"
        )
    }

    private fun overpassElementToPeak(el: com.peaks.tracker.data.api.OverpassElement): Peak? {
        val tags = el.tags ?: return null
        val latD = el.lat ?: el.geometry?.firstOrNull()?.lat ?: return null
        val lonD = el.lon ?: el.geometry?.firstOrNull()?.lon ?: return null
        val name = tags["name:fa"] ?: tags["name"] ?: return null
        val type = when {
            tags["natural"] == "peak" || tags["natural"] == "volcano" -> tags["natural"]
            tags["waterway"] == "waterfall" || tags["natural"] == "waterfall" -> "waterfall"
            tags["natural"] == "water" || tags["water"] != null -> "lake"
            tags["historic"] != null -> tags["historic"] ?: "historic"
            tags["tourism"] != null -> tags["tourism"]
            tags["leisure"] != null -> tags["leisure"]
            else -> tags["natural"] ?: tags["tourism"] ?: "place"
        }
        return Peak(
            id = el.id ?: name.hashCode().toLong(),
            name = name,
            lat = latD,
            lon = lonD,
            elevation = tags["ele"]?.toDoubleOrNull(),
            type = type,
            wikipedia = tags["wikipedia"],
            wikidata = tags["wikidata"]
        )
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
     * Supports multi-category POIs (peaks, waterfalls, lakes, recreation, historic).
     * Results for a query are saved and returned offline on next search without network.
     */
    suspend fun liveSearch(
        query: String,
        lat: Double,
        lon: Double,
        preferNearby: Boolean = true,
        category: PlaceCategory = PlaceCategory.ALL
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()

        val diskKey = "live_search_disk_v2:${category.key}:${q.lowercase(Locale.ROOT).take(48)}"
        val memKey = "${liveSearchKey(q, lat, lon)}:${category.key}"

        getFromCache<List<SearchResult>>(memKey)?.let { return@withContext it }

        // Disk is offline / network-failure fallback only — never short-circuit a successful
        // online refresh. Distances are always re-ranked for the caller's lat/lon.
        val diskHit = loadSearchResultsDisk(diskKey)

        try {
            val results = mutableListOf<Peak>()

            // Fast path: ONE Nominatim call (Iran + viewbox). Avoid multi-waterfall queries.
            val searchQ = when (category) {
                PlaceCategory.ALL, PlaceCategory.PEAK -> q
                PlaceCategory.WATERFALL -> "$q waterfall"
                PlaceCategory.LAKE -> "$q lake"
                PlaceCategory.RECREATION -> "$q viewpoint"
                PlaceCategory.HISTORIC -> "$q historic"
            }
            try {
                results += ApiClients.nominatimApi.liveSearch(
                    q = searchQ,
                    limit = 15,
                    viewbox = if (preferNearby) viewboxAround(lat, lon, 250.0) else null,
                    bounded = 0,
                    countrycodes = "ir",
                    namedetails = 0
                ).mapNotNull { it.toPeak() }
            } catch (_: Exception) {
            }

            // Only if empty: one worldwide fallback (no Overpass on the hot typing path)
            if (results.isEmpty()) {
                try {
                    results += ApiClients.nominatimApi.liveSearch(
                        q = searchQ,
                        limit = 12,
                        bounded = 0,
                        countrycodes = null,
                        namedetails = 0
                    ).mapNotNull { it.toPeak() }
                } catch (_: Exception) {
                }
            }

            // Overpass name search only as last resort when still empty
            if (results.isEmpty()) {
                results += searchPlacesViaOverpass(q, category)
            }

            val merged = results
                .distinctBy {
                    "${it.id}|${it.name?.lowercase(Locale.ROOT)}|${"%.4f".format(it.lat)}|${"%.4f".format(it.lon)}"
                }
                .let { list ->
                    if (category == PlaceCategory.ALL) list
                    else list.filter { matchesCategory(it, category) }.ifEmpty { list }
                }
                .take(20)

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
                // Disk write off the critical path is fine; keep for offline
                saveSearchResultsDisk(diskKey, searchResults)
                return@withContext searchResults
            }
            diskHit?.let { return@withContext reRankSearchResults(it, lat, lon) }
            emptyList()
        } catch (_: Exception) {
            diskHit?.let { return@withContext reRankSearchResults(it, lat, lon) }
                ?: loadSearchResultsDisk(diskKey)?.let { reRankSearchResults(it, lat, lon) }
                ?: emptyList()
        }
    }

    private fun searchSuffixes(category: PlaceCategory): List<String> = when (category) {
        PlaceCategory.ALL -> listOf("قله", "peak", "آبشار", "دریاچه")
        PlaceCategory.PEAK -> listOf("قله", "peak", "کوه")
        PlaceCategory.WATERFALL -> listOf("آبشار", "waterfall")
        PlaceCategory.LAKE -> listOf("دریاچه", "lake")
        PlaceCategory.RECREATION -> listOf("تفرجگاه", "viewpoint", "picnic")
        PlaceCategory.HISTORIC -> listOf("تاریخی", "ruins", "castle")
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

    /** Overpass name search for peaks and other place categories (Persian-friendly). */
    private suspend fun searchPlacesViaOverpass(
        query: String,
        category: PlaceCategory
    ): List<Peak> {
        val escaped = query.replace("\"", "").replace("\\", "").take(40)
        if (escaped.length < 2) return emptyList()
        val filters = overpassFilters(category)
        // Iran bbox (south,west,north,east) + name / name:fa match
        val parts = filters.flatMap { f ->
            listOf(
                "node$f[\"name\"~\"$escaped\",i](25.0,44.0,40.0,64.0);",
                "node$f[\"name:fa\"~\"$escaped\",i](25.0,44.0,40.0,64.0);"
            )
        }
        val q = "[out:json][timeout:10];(${parts.take(4).joinToString("")});out body 20;"

        val servers = listOf(
            "https://overpass-api.de/api/",
            "https://lz4.overpass-api.de/api/"
        )
        for (base in servers) {
            try {
                val resp = ApiClients.overpassApi.queryWithBase(base + "interpreter", q)
                val peaks = resp.elements.orEmpty().mapNotNull { overpassElementToPeak(it) }
                if (peaks.isNotEmpty()) return peaks.take(20)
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

        // Public OSRM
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
     * Overpass پاکوب / hiking-path layer removed (performance + user request).
     * Always empty — community trails and OSRM routes remain elsewhere.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun getTrails(lat: Double, lon: Double, radiusMeters: Double = 4_000.0): List<Trail> =
        emptyList()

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

            for ((i, p) in points.withIndex()) {
                val key = "elev:${locationKey(p.first, p.second, 4)}"
                getFromCache<Double?>(key)?.let { results[i] = it }
                    ?: run {
                        missingIndices.add(i)
                        missingPoints.add(p)
                    }
            }

            if (missingPoints.isNotEmpty()) {
                try {
                    val response = ApiClients.elevationApi.getElevation(
                        ApiClients.encodeLocations(missingPoints)
                    )
                    for ((j, elev) in response.results.withIndex()) {
                        val idx = missingIndices[j]
                        results[idx] = elev.elevation
                        val key = "elev:${locationKey(missingPoints[j].first, missingPoints[j].second, 4)}"
                        putToCache(key, elev.elevation, ttlMinutes = 30)
                    }
                } catch (_: Exception) {
                    // leave missing as null
                }
            }

            results
        }
}