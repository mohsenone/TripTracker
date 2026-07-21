package com.peaks.tracker.ui.ads

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * بنر تبلیغات Yektanet (درآمدزایی).
 * کد ناشر: e85d358c-5f53-448a-8acd-a530be93377d
 *
 * یک WebView کوچک ته صفحه که اسکریپت رسمی Yektanet را لود می‌کند.
 * فقط bannerهای استاندارد را نمایش می‌دهد (بدون پاپ‌آپ مزاحم).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YektanetBanner(
    modifier: Modifier = Modifier,
    publisherId: String = "e85d358c-5f53-448a-8acd-a530be93377d"
) {
    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(90.dp),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                webViewClient = WebViewClient()
                // اسکریپت رسمی Yektanet با کد ناشر
                val html = """
                    <!DOCTYPE html>
                    <html dir="rtl" lang="fa">
                    <head>
                        <meta charset="utf-8">
                        <meta name="viewport" content="width=device-width, initial-scale=1.0">
                        <style>
                            body { margin: 0; padding: 0; background: transparent; overflow: hidden; }
                            #yektanet-ad { width: 100%; min-height: 90px; text-align: center; }
                        </style>
                    </head>
                    <body>
                        <div id="yektanet-ad"></div>
                        <script type="text/javascript" src="https://www.yektanet.com/ads/${publisherId}/default.js" async></script>
                    </body>
                    </html>
                """.trimIndent()
                loadDataWithBaseURL(
                    "https://www.yektanet.com",
                    html,
                    "text/html",
                    "UTF-8",
                    null
                )
            }
        }
    )
}
