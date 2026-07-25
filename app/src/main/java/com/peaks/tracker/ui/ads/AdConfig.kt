package com.peaks.tracker.ui.ads

import com.peaks.tracker.BuildConfig

/**
 * Adivery identifiers for PeaksTracker.
 *
 * Demo placements are used only on **debug** builds so release never ships test inventory.
 * For production revenue: set PROD_* placement IDs and ship a release build.
 */
object AdConfig {

    /** Publisher App ID from Adivery dashboard. */
    const val PROD_APP_ID = "e85d358c-5f53-448a-8acd-a530be93377d"

    // Official Adivery Android sample (github.com/adivery/adivery-android-sample)
    const val DEMO_APP_ID = "7e27fb38-5aff-473a-998f-437b89426f66"
    const val DEMO_BANNER_PLACEMENT_ID = "5f2c4c86-a6ec-4735-9a44-f881fe40789f"
    const val DEMO_INTERSTITIAL_PLACEMENT_ID = "de5db046-765d-478f-bb2e-30dc2eaf3f51"
    const val DEMO_REWARDED_PLACEMENT_ID = "2efedcaa-fcc0-4610-a025-109ff17594af"
    const val DEMO_APP_OPEN_PLACEMENT_ID = "9e9dd375-a1fe-4c2b-8432-b5bf8a5095f6"

    // Paste from Adivery panel when ready for real revenue (release builds only).
    const val PROD_BANNER_PLACEMENT_ID = ""
    const val PROD_INTERSTITIAL_PLACEMENT_ID = ""
    const val PROD_REWARDED_PLACEMENT_ID = ""
    const val PROD_APP_OPEN_PLACEMENT_ID = ""

    /**
     * Demo inventory only on debug. Release never uses demo App/placement IDs.
     */
    val useDemoPlacements: Boolean
        get() = BuildConfig.DEBUG

    val appId: String
        get() = if (useDemoPlacements) DEMO_APP_ID else PROD_APP_ID

    val bannerPlacementId: String
        get() = if (useDemoPlacements) {
            DEMO_BANNER_PLACEMENT_ID
        } else {
            PROD_BANNER_PLACEMENT_ID
        }

    /** Banner is shown only when a non-blank placement is available. */
    val isBannerConfigured: Boolean
        get() = bannerPlacementId.isNotBlank()
}
