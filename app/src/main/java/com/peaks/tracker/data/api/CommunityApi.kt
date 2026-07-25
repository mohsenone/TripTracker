package com.peaks.tracker.data.api

import com.peaks.tracker.BuildConfig
import com.peaks.tracker.data.model.CommunityAuthResponse
import com.peaks.tracker.data.model.CommunityComment
import com.peaks.tracker.data.model.CommunityCommentBody
import com.peaks.tracker.data.model.CommunityCommentList
import com.peaks.tracker.data.model.CommunityLikeResponse
import com.peaks.tracker.data.model.CommunityLoginBody
import com.peaks.tracker.data.model.CommunityPhoto
import com.peaks.tracker.data.model.CommunityRegisterBody
import com.peaks.tracker.data.model.CommunityReportBody
import com.peaks.tracker.data.model.CommunityReportResponse
import com.peaks.tracker.data.model.CommunityTrail
import com.peaks.tracker.data.model.CommunityTrailListResponse
import com.peaks.tracker.data.model.CommunityUser
import com.peaks.tracker.data.util.PrefsManager
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Retrofit interface for PeaksTracker community trails backend.
 * Base URL from [BuildConfig.PEAKS_API_BASE_URL] (must end with /).
 */
interface CommunityApi {
    @POST("auth/register")
    suspend fun register(@Body body: CommunityRegisterBody): CommunityAuthResponse

    @POST("auth/login")
    suspend fun login(@Body body: CommunityLoginBody): CommunityAuthResponse

    @GET("auth/me")
    suspend fun me(): CommunityUser

    @GET("trails")
    suspend fun listTrails(
        @Query("lat") lat: Double? = null,
        @Query("lon") lon: Double? = null,
        @Query("radius_m") radiusM: Double? = null,
        @Query("activity") activity: String? = null,
        @Query("difficulty") difficulty: String? = null,
        @Query("q") q: String? = null,
        @Query("include_geometry") includeGeometry: Boolean? = null,
        @Query("sort") sort: String? = null,
        @Query("limit") limit: Int = 40,
        @Query("offset") offset: Int = 0
    ): CommunityTrailListResponse

    @GET("trails/{id}")
    suspend fun getTrail(@Path("id") id: String): CommunityTrail

    @GET("trails/{id}/gpx")
    suspend fun downloadGpx(@Path("id") id: String): ResponseBody

    @Multipart
    @POST("trails")
    suspend fun publishTrail(
        @Part("title") title: okhttp3.RequestBody,
        @Part("description") description: okhttp3.RequestBody,
        @Part("activity") activity: okhttp3.RequestBody,
        @Part("difficulty") difficulty: okhttp3.RequestBody,
        @Part("visibility") visibility: okhttp3.RequestBody,
        @Part("peak_name") peakName: okhttp3.RequestBody?,
        @Part gpx: MultipartBody.Part
    ): CommunityTrail

    @POST("trails/{id}/like")
    suspend fun like(@Path("id") id: String): CommunityLikeResponse

    @GET("trails/{id}/comments")
    suspend fun comments(@Path("id") id: String): CommunityCommentList

    @POST("trails/{id}/comments")
    suspend fun addComment(
        @Path("id") id: String,
        @Body body: CommunityCommentBody
    ): CommunityComment

    @POST("trails/{id}/report")
    suspend fun report(
        @Path("id") id: String,
        @Body body: CommunityReportBody
    ): CommunityReportResponse

    @Multipart
    @POST("trails/{id}/photos")
    suspend fun uploadPhoto(
        @Path("id") id: String,
        @Part photo: MultipartBody.Part
    ): CommunityPhoto
}

object CommunityApiFactory {
    @Volatile
    private var cached: CommunityApi? = null

    @Volatile
    private var tokenProvider: (() -> String?)? = null

    fun setTokenProvider(provider: () -> String?) {
        tokenProvider = provider
        cached = null
    }

    fun api(): CommunityApi {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val original = chain.request()
                    val builder = original.newBuilder()
                        .header(
                            "User-Agent",
                            "PeaksTracker/${BuildConfig.VERSION_NAME} (Android; community)"
                        )
                        .header("Accept", "application/json")
                    val token = tokenProvider?.invoke()
                    if (!token.isNullOrBlank()) {
                        builder.header("Authorization", "Bearer $token")
                    }
                    chain.proceed(builder.build())
                })
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .apply {
                    if (BuildConfig.DEBUG) {
                        addInterceptor(
                            HttpLoggingInterceptor().apply {
                                level = HttpLoggingInterceptor.Level.BASIC
                            }
                        )
                    }
                }
                .build()

            val base = BuildConfig.PEAKS_API_BASE_URL.let {
                if (it.endsWith("/")) it else "$it/"
            }
            val api = Retrofit.Builder()
                .baseUrl(base)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(CommunityApi::class.java)
            cached = api
            return api
        }
    }

    fun textPart(value: String): okhttp3.RequestBody =
        value.toRequestBody("text/plain".toMediaTypeOrNull())

    fun gpxPart(filename: String, gpxUtf8: String): MultipartBody.Part {
        val body = gpxUtf8.toRequestBody("application/gpx+xml".toMediaTypeOrNull())
        return MultipartBody.Part.createFormData("gpx", filename, body)
    }

    fun photoPart(file: File, mime: String = "image/jpeg"): MultipartBody.Part {
        val body = file.asRequestBody(mime.toMediaTypeOrNull())
        return MultipartBody.Part.createFormData("photo", file.name, body)
    }

    /** Resolve relative media paths against the configured API base URL. */
    fun absoluteMediaUrl(pathOrUrl: String): String {
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) {
            return pathOrUrl
        }
        val base = BuildConfig.PEAKS_API_BASE_URL.trimEnd('/')
        val path = pathOrUrl.trimStart('/')
        return "$base/$path"
    }
}

/** Auth token storage helpers on [PrefsManager]. */
fun PrefsManager.communityToken(): String? =
    communityAuthToken?.takeIf { it.isNotBlank() }

fun PrefsManager.communityLoggedIn(): Boolean = !communityToken().isNullOrBlank()
