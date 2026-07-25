package com.peaks.tracker.data.model

/**
 * DTOs for PeaksTracker Community API (Wikiloc-style trail catalog).
 * Field names match server JSON (snake_case via Gson default is off — server uses snake_case).
 */
data class CommunityUser(
    val id: String = "",
    val username: String = "",
    val display_name: String = "",
    val created_at: Long = 0L
)

data class CommunityAuthResponse(
    val token: String = "",
    val user: CommunityUser = CommunityUser()
)

data class CommunityTrailListResponse(
    val count: Int = 0,
    val sort: String? = null,
    val items: List<CommunityTrail> = emptyList()
)

data class CommunityTrail(
    val id: String = "",
    val author_id: String = "",
    val author: CommunityUser? = null,
    val title: String = "",
    val description: String = "",
    val activity: String = "hiking",
    val difficulty: String = "moderate",
    val distance_m: Double = 0.0,
    val elev_gain_m: Double = 0.0,
    val elev_loss_m: Double = 0.0,
    val duration_ms: Long? = null,
    val start_lat: Double? = null,
    val start_lon: Double? = null,
    val end_lat: Double? = null,
    val end_lon: Double? = null,
    val peak_name: String? = null,
    val visibility: String = "public",
    val likes_count: Int = 0,
    val comments_count: Int = 0,
    val created_at: Long = 0L,
    val updated_at: Long = 0L,
    val point_count: Int = 0,
    val distance_from_me_m: Double? = null,
    /** Present on detail responses only. */
    val geometry: List<CommunityPoint>? = null,
    val liked_by_me: Boolean = false,
    val photos: List<CommunityPhoto>? = null
)

data class CommunityPoint(
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val ele: Double? = null
)

data class CommunityPhoto(
    val id: String = "",
    val url: String = "",
    val created_at: Long = 0L
)

data class CommunityLikeResponse(
    val liked: Boolean = false,
    val likes_count: Int = 0
)

data class CommunityComment(
    val id: String = "",
    val body: String = "",
    val created_at: Long = 0L,
    val author: CommunityUser? = null
)

data class CommunityCommentList(
    val items: List<CommunityComment> = emptyList()
)

data class CommunityCommentBody(
    val body: String
)

data class CommunityRegisterBody(
    val username: String,
    val password: String,
    val display_name: String? = null
)

data class CommunityLoginBody(
    val username: String,
    val password: String
)

data class CommunityReportBody(
    val reason: String,
    val details: String = ""
)

data class CommunityReportResponse(
    val ok: Boolean = false,
    val report_id: String = "",
    val open_reports: Int = 0
)
