package com.peaks.tracker.data.api

import com.google.gson.annotations.SerializedName
import com.peaks.tracker.BuildConfig
import com.peaks.tracker.data.map.MapIrConfig
import com.peaks.tracker.data.model.Peak
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url
import java.util.concurrent.TimeUnit
import kotlin.math.abs

// ───────────────────────── Nominatim (OSM search) ─────────────────────────
data class NominatimResult(
    @SerializedName("osm_type") val osmType: String?,
    @SerializedName("osm_id") val osmId: Long?,
    @SerializedName("lat") val lat: String?,
    @SerializedName("lon") val lon: String?,
    @SerializedName("display_name") val displayName: String?,
    @SerializedName("name") val name: String?,
    @SerializedName("type") val type: String?,
    @SerializedName("extratags") val extraTags: Map<String, String>?,
    @SerializedName("class") val klass: String?
) {
    fun toPeak(): Peak? {
        val latD = lat?.toDoubleOrNull() ?: return null
        val lonD = lon?.toDoubleOrNull() ?: return null
        if (latD == 0.0 && lonD == 0.0) return null
        val ele = extraTags?.get("ele")?.toDoubleOrNull()
        val wikidata = extraTags?.get("wikidata")
        val wikipedia = extraTags?.get("wikipedia")
        val osmIdLong = osmId ?: 0L
        val id = if (osmType == "way") -osmIdLong else osmIdLong
        val resolvedName = name
            ?: displayName?.substringBefore(",")
            ?: displayName
            ?: extraTags?.get("name:fa")
            ?: extraTags?.get("name")
        if (resolvedName.isNullOrBlank()) return null
        return Peak(
            id = id,
            name = resolvedName.trim(),
            lat = latD,
            lon = lonD,
            elevation = ele,
            type = type ?: klass,
            wikipedia = wikipedia,
            wikidata = wikidata
        )
    }
}

interface NominatimApi {
    @GET("search")
    suspend fun searchNearby(
        @Query("q") q: String,
        @Query("format") format: String = "json",
        @Query("limit") limit: Int,
        @Query("countrycodes") countrycodes: String,
        @Query("viewbox") viewbox: String,
        @Query("bounded") bounded: Int = 1,
        @Query("extratags") extratags: Int = 1,
        @Query("addressdetails") addressdetails: Int = 0
    ): List<NominatimResult>

    @GET("search")
    suspend fun searchByName(
        @Query("q") q: String,
        @Query("format") format: String = "json",
        @Query("limit") limit: Int,
        @Query("extratags") extratags: Int = 1,
        @Query("addressdetails") addressdetails: Int = 0,
        @Query("featuretype") featuretype: String? = null
    ): List<NominatimResult>

    /** Live multi-purpose search (peaks, places, mountains). */
    @GET("search")
    suspend fun liveSearch(
        @Query("q") q: String,
        @Query("format") format: String = "json",
        @Query("limit") limit: Int = 20,
        @Query("extratags") extratags: Int = 1,
        @Query("viewbox") viewbox: String? = null,
        @Query("bounded") bounded: Int = 0,
        @Query("dedupe") dedupe: Int = 1,
        @Query("countrycodes") countrycodes: String? = null,
        @Query("addressdetails") addressdetails: Int = 0,
        @Query("namedetails") namedetails: Int = 1
    ): List<NominatimResult>
}

// ───────────────────────── Map.ir search ─────────────────────────
data class MapIrSearchResponse(
    @SerializedName("odata.count") val count: Int? = null,
    val value: List<MapIrPlace>? = null
)

data class MapIrPlace(
    val title: String? = null,
    val address: String? = null,
    val type: String? = null,
    val fclass: String? = null,
    val province: String? = null,
    val city: String? = null,
    val county: String? = null,
    val geom: MapIrGeom? = null
) {
    fun toPeak(): Peak? {
        val coords = geom?.coordinates ?: return null
        if (coords.size < 2) return null
        val lonD = coords[0]
        val latD = coords[1]
        if (latD == 0.0 && lonD == 0.0) return null
        val resolved = title?.trim()?.takeIf { it.isNotEmpty() }
            ?: address?.substringBefore(",")?.trim()
            ?: return null
        // Stable synthetic id from title + rounded coords (Map.ir has no OSM id).
        val id = (31L * resolved.hashCode() +
            (latD * 1e5).toLong() * 17 +
            (lonD * 1e5).toLong()).let { if (it == 0L) abs(resolved.hashCode().toLong()) else it }
        return Peak(
            id = id,
            name = resolved,
            lat = latD,
            lon = lonD,
            elevation = null,
            type = fclass ?: type,
            wikipedia = null,
            wikidata = null
        )
    }
}

data class MapIrGeom(
    val type: String? = null,
    /** GeoJSON order: [lon, lat] */
    val coordinates: List<Double>? = null
)

interface MapIrApi {
    @GET("search/v2")
    suspend fun search(
        @Query("text") text: String,
        @Query("\$select") select: String? = null
    ): MapIrSearchResponse

    @GET("search/v2/autocomplete")
    suspend fun autocomplete(
        @Query("text") text: String
    ): MapIrSearchResponse

    @GET("reverse")
    suspend fun reverse(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double
    ): Map<String, Any?>

    /**
     * OSRM-compatible routing on Map.ir.
     * Profiles commonly: driving, bike, foot (server may map aliases).
     */
    @GET("routes/route/v1/{profile}/{coords}")
    suspend fun getRoute(
        @Path("profile") profile: String,
        @Path(value = "coords", encoded = true) coords: String,
        @Query("overview") overview: String = "full",
        @Query("geometries") geometries: String = "geojson",
        @Query("steps") steps: Boolean = false,
        @Query("alternatives") alternatives: Boolean = false
    ): OsrmResponse
}

// ───────────────────────── OSRM (walking/driving route) ─────────────────────────
data class OsrmResponse(
    val code: String?,
    val routes: List<OsrmRoute>?
)

data class OsrmRoute(
    val distance: Double?,
    val duration: Double?,
    val geometry: OsrmGeometry?
)

data class OsrmGeometry(
    val coordinates: List<List<Double>>? // [lon, lat]
)

interface OsrmApi {
    @GET("route/v1/{profile}/{coords}")
    suspend fun getRoute(
        @Path("profile") profile: String,
        @Path("coords") coords: String,
        @Query("overview") overview: String = "full",
        @Query("geometries") geometries: String = "geojson"
    ): OsrmResponse
}

// ───────────────────────── Elevation API ─────────────────────────
data class ElevationResponse(
    val results: List<ElevationResult>
)

data class ElevationResult(
    val latitude: Double,
    val longitude: Double,
    val elevation: Double?
)

interface ElevationApi {
    @GET("api/v1/lookup")
    suspend fun getElevation(
        @Query("locations") locations: String
    ): ElevationResponse
}

// ───────────────────────── Overpass (hiking trails) ─────────────────────────
data class OverpassElement(
    val type: String?,
    val id: Long?,
    val lat: Double? = null,
    val lon: Double? = null,
    val tags: Map<String, String>?,
    val geometry: List<OverpassGeometry>?
)

data class OverpassGeometry(
    val lat: Double?,
    val lon: Double?
)

data class OverpassResponse(
    val elements: List<OverpassElement>?
)

interface OverpassApi {
    @GET
    suspend fun queryWithBase(
        @Url base: String,
        @Query("data") data: String
    ): OverpassResponse

    @GET("interpreter")
    suspend fun query(@Query("data") data: String): OverpassResponse
}

object ApiClients {
    private val okHttpClient: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                val host = original.url.host
                val reqBuilder = original.newBuilder()
                    .header(
                        "User-Agent",
                        "PeaksTracker/${BuildConfig.VERSION_NAME} (Android; outdoor hiking)"
                    )
                    .header("Accept", "application/json")
                    .header("Accept-Language", "fa,en;q=0.8")
                // Map.ir requires x-api-key for search / reverse / route (skip if unconfigured).
                if (host.endsWith("map.ir") && MapIrConfig.isConfigured) {
                    reqBuilder.header(MapIrConfig.HEADER_API_KEY, MapIrConfig.API_KEY)
                }
                chain.proceed(reqBuilder.build())
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)

        // Verbose HTTP logs only in debug builds (security + performance).
        if (BuildConfig.DEBUG) {
            builder.addInterceptor(
                HttpLoggingInterceptor().apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                }
            )
        }
        builder.build()
    }

    private val gsonFactory = GsonConverterFactory.create()

    private fun retrofit(baseUrl: String): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(gsonFactory)
            .build()

    val mapIrApi: MapIrApi by lazy {
        retrofit(MapIrConfig.BASE_URL).create(MapIrApi::class.java)
    }

    val nominatimApi: NominatimApi by lazy {
        retrofit("https://nominatim.openstreetmap.org/").create(NominatimApi::class.java)
    }

    val osrmApi: OsrmApi by lazy {
        retrofit("https://router.project-osrm.org/").create(OsrmApi::class.java)
    }

    val overpassApi: OverpassApi by lazy {
        retrofit("https://lz4.overpass-api.de/api/").create(OverpassApi::class.java)
    }

    val elevationApi: ElevationApi by lazy {
        retrofit("https://api.open-elevation.com/").create(ElevationApi::class.java)
    }

    fun encodeLocations(points: List<Pair<Double, Double>>): String =
        points.joinToString("|") { "${it.first},${it.second}" }

    /** Map.ir profile names (OSRM-compatible). foot → walking when needed. */
    fun mapIrProfile(profile: String): String = when (profile) {
        "foot", "walking", "walk" -> "foot"
        "bike", "cycling" -> "bike"
        else -> "driving"
    }
}
