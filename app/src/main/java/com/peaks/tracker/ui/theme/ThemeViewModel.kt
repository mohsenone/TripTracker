package com.peaks.tracker.ui.theme

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.peaks.tracker.PeaksApplication
import com.peaks.tracker.data.util.AppLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ThemeViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = PeaksApplication.from(application).container.prefs

    private val _themeMode = MutableStateFlow(prefs.themeMode)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _colorPalette = MutableStateFlow(prefs.colorPalette)
    val colorPalette: StateFlow<ColorPalette> = _colorPalette.asStateFlow()

    private val _language = MutableStateFlow(prefs.appLanguage)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _widgetMyLocation = MutableStateFlow(prefs.widgetMyLocation)
    val widgetMyLocation: StateFlow<Boolean> = _widgetMyLocation.asStateFlow()

    private val _widgetCompass = MutableStateFlow(prefs.widgetCompass)
    val widgetCompass: StateFlow<Boolean> = _widgetCompass.asStateFlow()

    private val _widgetAltitude = MutableStateFlow(prefs.widgetAltitude)
    val widgetAltitude: StateFlow<Boolean> = _widgetAltitude.asStateFlow()

    private val _widgetSpeed = MutableStateFlow(prefs.widgetSpeed)
    val widgetSpeed: StateFlow<Boolean> = _widgetSpeed.asStateFlow()

    private val _widgetCorner = MutableStateFlow(prefs.widgetCorner)
    val widgetCorner: StateFlow<String> = _widgetCorner.asStateFlow()

    private val _onboardingDone = MutableStateFlow(prefs.onboardingCompleted)
    val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.themeMode = mode
        _themeMode.value = mode
    }

    fun setColorPalette(palette: ColorPalette) {
        prefs.colorPalette = palette
        _colorPalette.value = palette
    }

    fun setLanguage(lang: AppLanguage) {
        prefs.appLanguage = lang
        _language.value = lang
    }

    fun setWidgetMyLocation(v: Boolean) {
        prefs.widgetMyLocation = v
        _widgetMyLocation.value = v
    }

    fun setWidgetCompass(v: Boolean) {
        prefs.widgetCompass = v
        _widgetCompass.value = v
    }

    fun setWidgetAltitude(v: Boolean) {
        prefs.widgetAltitude = v
        _widgetAltitude.value = v
    }

    fun setWidgetSpeed(v: Boolean) {
        prefs.widgetSpeed = v
        _widgetSpeed.value = v
    }

    fun setWidgetCorner(cornerKey: String) {
        prefs.widgetCorner = cornerKey
        _widgetCorner.value = cornerKey
    }

    fun completeOnboarding() {
        prefs.onboardingCompleted = true
        _onboardingDone.value = true
    }

    fun restartOnboarding() {
        prefs.onboardingCompleted = false
        _onboardingDone.value = false
    }

    fun cycleTheme() {
        val next = when (_themeMode.value) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        setThemeMode(next)
    }
}
