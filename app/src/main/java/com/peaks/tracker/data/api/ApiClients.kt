package com.peaks.tracker.data.api

import com.google.gson.annotations.SerializedName
import com.peaks.tracker.BuildConfig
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
        // Prefer a concrete feature type; keep class when type is generic.
        val resolvedType = when {
            !type.isNullOrBlank() && type != "yes" -> type
            !klass.isNullOrBlank() -> klass
            else -> type
        }
        return Peak(
            id = id,
            name = resolvedName.trim(),
            lat = latD,
            lon = lonD,
            elevation = ele,
            type = resolvedType,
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
                val reqBuilder = original.newBuilder()
                    .header(
                        "User-Agent",
                        "PeaksTracker/${BuildConfig.VERSION_NAME} (Android; outdoor hiking)"
                    )
                    .header("Accept", "application/json")
                    .header("Accept-Language", "fa,en;q=0.8")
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

    val openMeteoApi: OpenMeteoApi by lazy {
        retrofit("https://api.open-meteo.com/").create(OpenMeteoApi::class.java)
    }

    fun encodeLocations(points: List<Pair<Double, Double>>): String =
        points.joinToString("|") { "${it.first},${it.second}" }
}

data class OpenMeteoResponse(
    val current: OpenMeteoCurrent?
)

data class OpenMeteoCurrent(
    @SerializedName("temperature_2m") val temperature2m: Double?,
    @SerializedName("apparent_temperature") val apparentTemperature: Double?,
    @SerializedName("relative_humidity_2m") val humidity: Int?,
    @SerializedName("weather_code") val weatherCode: Int?,
    @SerializedName("wind_speed_10m") val windSpeed10m: Double?,
    @SerializedName("wind_direction_10m") val windDirection10m: Int?,
    @SerializedName("wind_gusts_10m") val windGusts10m: Double?,
    @SerializedName("precipitation") val precipitation: Double?,
    @SerializedName("cloud_cover") val cloudCover: Int?,
    @SerializedName("surface_pressure") val surfacePressure: Double?,
    @SerializedName("is_day") val isDay: Int?
)

interface OpenMeteoApi {
    @GET("v1/forecast")
    suspend fun current(
        @Query("latitude") lat: Double,
        @Query("longitude") lon: Double,
        @Query("current") current: String =
            "temperature_2m,relative_humidity_2m,apparent_temperature,weather_code," +
                "wind_speed_10m,wind_direction_10m,wind_gusts_10m,precipitation," +
                "cloud_cover,surface_pressure,is_day",
        @Query("wind_speed_unit") windUnit: String = "kmh",
        @Query("timezone") tz: String = "auto"
    ): OpenMeteoResponse
}