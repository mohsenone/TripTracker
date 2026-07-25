package com.peaks.tracker.ui.ads

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.adivery.sdk.BannerSize

/**
 * Legacy entry point — PeaksTracker monetization is now Adivery (native SDK),
 * not Yektanet WebView. Kept as a thin alias so any old call sites still compile.
 *
 * @see AdiveryBanner
 * @see AdConfig
 */
@Deprecated(
    message = "Use AdiveryBanner; Yektanet WebView path was incorrect for this App ID",
    replaceWith = ReplaceWith("AdiveryBanner(modifier)", "com.peaks.tracker.ui.ads.AdiveryBanner")
)
@Composable
fun YektanetBanner(
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") publisherId: String = AdConfig.PROD_APP_ID
) {
    AdiveryBanner(modifier = modifier, bannerSize = BannerSize.BANNER)
}
