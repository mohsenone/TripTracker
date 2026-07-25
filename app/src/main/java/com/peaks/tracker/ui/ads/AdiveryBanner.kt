package com.peaks.tracker.ui.ads
import com.peaks.tracker.ui.i18n.AppStrings
import com.peaks.tracker.R
import androidx.compose.ui.res.stringResource

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.adivery.sdk.Adivery
import com.adivery.sdk.AdiveryBannerCallback
import com.adivery.sdk.BannerSize

/**
 * Persistent Adivery banner strip.
 *
 * Uses [Adivery.requestBannerAd] (programmatic API — more reliable in Compose than
 * embedding [com.adivery.sdk.AdiveryBannerAdView] alone). Reserves a fixed slot so
 * the map does not jump; shows “تبلیغات” until a creative is ready.
 */
@Composable
fun AdiveryBanner(
    modifier: Modifier = Modifier,
    placementId: String = AdConfig.bannerPlacementId,
    bannerSize: BannerSize = BannerSize.SMART_BANNER
) {
    if (placementId.isBlank()) return

    val context = LocalContext.current
    val appContext = context.applicationContext
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var status by remember(placementId) { mutableStateOf(BannerStatus.Loading) }

    // Activity context for correct density/theme; host is recreated only if activity changes.
    val host = remember {
        FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            clipChildren = true
            clipToPadding = true
        }
    }

    DisposableEffect(placementId, bannerSize) {
        status = BannerStatus.Loading
        host.removeAllViews()

        val callback = object : AdiveryBannerCallback() {
            override fun onAdLoaded(adView: View) {
                mainHandler.post {
                    try {
                        (adView.parent as? ViewGroup)?.removeView(adView)
                        host.removeAllViews()
                        host.addView(
                            adView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.CENTER
                            )
                        )
                        status = BannerStatus.Loaded
                        Log.i(TAG, "banner loaded placement=$placementId")
                    } catch (t: Throwable) {
                        status = BannerStatus.Error
                        Log.e(TAG, "attach failed", t)
                    }
                }
            }

            override fun onAdLoadFailed(reason: String) {
                mainHandler.post {
                    status = BannerStatus.Error
                    Log.w(TAG, "banner load failed: $reason")
                    // Auto-retry for fill / network gaps
                    mainHandler.postDelayed({
                        if (status == BannerStatus.Error) {
                            status = BannerStatus.Loading
                            requestBanner(appContext, placementId, bannerSize, this)
                        }
                    }, 8_000L)
                }
            }

            override fun onAdShowFailed(reason: String) {
                mainHandler.post {
                    Log.w(TAG, "banner show failed: $reason")
                }
            }

            override fun onAdClicked() {
                Log.d(TAG, "banner clicked")
            }
        }

        // Prefer activity context when available (some partners need it)
        requestBanner(context, placementId, bannerSize, callback)

        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            host.removeAllViews()
        }
    }

    val height = bannerHeightDp(bannerSize)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
        contentAlignment = Alignment.Center
    ) {
        if (status != BannerStatus.Loaded) {
            Text(
                text = if (status == BannerStatus.Error) AppStrings.get(R.string.t_8bb902a25bc2) else AppStrings.get(R.string.t_138665ffc202),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(4.dp)
            )
        }

        AndroidView(
            factory = { host },
            modifier = Modifier
                .fillMaxWidth()
                .height(height),
            update = { /* host is stable; ad attaches via callback */ }
        )
    }
}

private fun requestBanner(
    context: android.content.Context,
    placementId: String,
    bannerSize: BannerSize,
    callback: AdiveryBannerCallback
) {
    try {
        // last arg = true → auto-refresh when inventory allows
        Adivery.requestBannerAd(context, placementId, bannerSize, callback, true)
    } catch (t: Throwable) {
        Log.e(TAG, "requestBannerAd threw", t)
        callback.onAdLoadFailed(t.message ?: "exception")
    }
}

private enum class BannerStatus { Loading, Loaded, Error }

private fun bannerHeightDp(size: BannerSize) = when {
    size === BannerSize.LARGE_BANNER -> 100.dp
    size === BannerSize.MEDIUM_RECTANGLE -> 250.dp
    // SMART_BANNER / BANNER — standard phone strip
    else -> 56.dp
}

private const val TAG = "AdiveryBanner"
