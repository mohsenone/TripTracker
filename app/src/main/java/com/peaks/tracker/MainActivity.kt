package com.peaks.tracker

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peaks.tracker.data.util.LocaleHelper
import com.peaks.tracker.ui.i18n.AppStrings
import com.peaks.tracker.ui.ads.AdConfig
import com.peaks.tracker.ui.ads.AdiveryBanner
import com.peaks.tracker.ui.navigation.PeaksNavHost
import com.peaks.tracker.ui.onboarding.OnboardingScreen
import com.peaks.tracker.ui.theme.PeaksTrackerTheme
import com.peaks.tracker.ui.theme.ThemeViewModel

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapWithPrefs(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Refresh string resolver after locale attachBaseContext
        AppStrings.init(this)
        try {
            enableEdgeToEdge()
        } catch (_: Throwable) {
        }
        setContent {
            val themeViewModel: ThemeViewModel = viewModel()
            val themeMode by themeViewModel.themeMode.collectAsStateWithLifecycle()
            val colorPalette by themeViewModel.colorPalette.collectAsStateWithLifecycle()
            val language by themeViewModel.language.collectAsStateWithLifecycle()
            val onboardingDone by themeViewModel.onboardingDone.collectAsStateWithLifecycle()
            val widgetMyLocation by themeViewModel.widgetMyLocation.collectAsStateWithLifecycle()
            val widgetCompass by themeViewModel.widgetCompass.collectAsStateWithLifecycle()
            val widgetAltitude by themeViewModel.widgetAltitude.collectAsStateWithLifecycle()
            val widgetSpeed by themeViewModel.widgetSpeed.collectAsStateWithLifecycle()
            val widgetCorner by themeViewModel.widgetCorner.collectAsStateWithLifecycle()

            PeaksTrackerTheme(themeMode = themeMode, colorPalette = colorPalette) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Transparent
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            PeaksNavHost(
                                themeMode = themeMode,
                                onThemeChange = themeViewModel::setThemeMode,
                                onCycleTheme = themeViewModel::cycleTheme,
                                colorPalette = colorPalette,
                                onColorPaletteChange = themeViewModel::setColorPalette,
                                language = language,
                                onLanguageChange = { lang ->
                                    themeViewModel.setLanguage(lang)
                                    // Re-bind AppStrings to the new locale BEFORE recreate
                                    // (applicationContext alone would keep the old language).
                                    AppStrings.setLanguage(this@MainActivity, lang)
                                    recreate()
                                },
                                widgetMyLocation = widgetMyLocation,
                                widgetCompass = widgetCompass,
                                widgetAltitude = widgetAltitude,
                                widgetSpeed = widgetSpeed,
                                widgetCorner = widgetCorner,
                                onWidgetMyLocation = themeViewModel::setWidgetMyLocation,
                                onWidgetCompass = themeViewModel::setWidgetCompass,
                                onWidgetAltitude = themeViewModel::setWidgetAltitude,
                                onWidgetSpeed = themeViewModel::setWidgetSpeed,
                                onWidgetCorner = themeViewModel::setWidgetCorner,
                                onRestartTour = themeViewModel::restartOnboarding,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                            if (AdConfig.isBannerConfigured) {
                                AdiveryBanner(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surface)
                                        .windowInsetsPadding(WindowInsets.navigationBars)
                                )
                            }
                        }
                        if (!onboardingDone) {
                            OnboardingScreen(
                                onFinished = { themeViewModel.completeOnboarding() }
                            )
                        }
                    }
                }
            }
        }
    }
}
