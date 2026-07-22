package com.peaks.tracker.ui.ads

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Yektanet monetization banner.
 *
 * Publisher ID: e85d358c-5f53-448a-8acd-a530be93377d
 *
 * Loads the official Yektanet script inside a hardware-accelerated WebView with
 * full JS / DOM storage / mixed-content support. Shows a graceful placeholder
 * if the network or ad script fails (never crashes the host UI).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YektanetBanner(
    modifier: Modifier = Modifier,
    publisherId: String = "e85d358c-5f53-448a-8acd-a530be93377d"
) {
    var loadFailed by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center
    ) {
        if (loadFailed) {
            Text(
                text = "تبلیغات",
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(4.dp)
            )
        }

        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(AndroidColor.TRANSPARENT)
                    // Prefer GPU composition for smoother ad creatives
                    setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        loadsImagesAutomatically = true
                        blockNetworkImage = false
                        blockNetworkLoads = false
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        mediaPlaybackRequiresUserGesture = true
                        cacheMode = WebSettings.LOAD_DEFAULT
                        // Ads often mix https script with http assets on older networks
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            safeBrowsingEnabled = true
                        }
                        // Allow JS-created windows used by some ad SDKs
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        // Identify as a mobile browser so creative serves correctly
                        userAgentString = settings.userAgentString
                    }

                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            // Only fail the shell document, not subresource errors
                            if (request?.isForMainFrame == true) {
                                loadFailed = true
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onReceivedError(
                            view: WebView?,
                            errorCode: Int,
                            description: String?,
                            failingUrl: String?
                        ) {
                            loadFailed = true
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            // Keep navigation inside the banner WebView for ad landing pages
                            // (or open externally if needed later)
                            return false
                        }
                    }

                    val html = """
                        <!DOCTYPE html>
                        <html dir="rtl" lang="fa">
                        <head>
                            <meta charset="utf-8"/>
                            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0"/>
                            <style>
                                html, body {
                                    margin: 0; padding: 0;
                                    width: 100%; height: 100%;
                                    overflow: hidden;
                                    background: transparent;
                                }
                                #yektanet-pos {
                                    width: 100%;
                                    min-height: 50px;
                                    height: 100%;
                                    display: flex;
                                    align-items: center;
                                    justify-content: center;
                                    text-align: center;
                                }
                            </style>
                        </head>
                        <body>
                            <div id="yektanet-pos" data-yektanet-publisher="$publisherId"></div>
                            <script>
                                (function() {
                                  try {
                                    var s = document.createElement('script');
                                    s.type = 'text/javascript';
                                    s.async = true;
                                    s.src = 'https://cdn.yektanet.com/js/yektanet-sdk.js';
                                    s.onerror = function() {
                                      // Fallback to classic publisher default.js slot
                                      var f = document.createElement('script');
                                      f.type = 'text/javascript';
                                      f.async = true;
                                      f.src = 'https://www.yektanet.com/ads/$publisherId/default.js';
                                      document.head.appendChild(f);
                                    };
                                    document.head.appendChild(s);
                                    // Always also try the classic publisher script (widely used)
                                    var classic = document.createElement('script');
                                    classic.type = 'text/javascript';
                                    classic.async = true;
                                    classic.src = 'https://www.yektanet.com/ads/$publisherId/default.js';
                                    document.body.appendChild(classic);
                                  } catch (e) { /* no-op */ }
                                })();
                            </script>
                        </body>
                        </html>
                    """.trimIndent()

                    // Base URL must be https so relative / CORS-friendly loads work under HTTPS-only config
                    loadDataWithBaseURL(
                        "https://www.yektanet.com/",
                        html,
                        "text/html",
                        "UTF-8",
                        null
                    )
                }
            },
            update = { /* no-op: avoid reloading the ad on recomposition */ }
        )
    }
}
