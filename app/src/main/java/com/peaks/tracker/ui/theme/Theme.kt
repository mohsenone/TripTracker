package com.peaks.tracker.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode(val key: String, val labelFa: String) {
    SYSTEM("system", "سیستم"),
    LIGHT("light", "روشن"),
    DARK("dark", "تاریک");

    companion object {
        fun fromKey(key: String): ThemeMode =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

private val LightColorScheme = lightColorScheme(
    primary = MountainGreen,
    onPrimary = SnowWhite,
    primaryContainer = Color(0xFFC8E6C9),
    onPrimaryContainer = MountainGreenDark,
    secondary = SkyBlue,
    onSecondary = SnowWhite,
    secondaryContainer = Color(0xFFBBDEFB),
    tertiary = SummitGold,
    onTertiary = Color(0xFF3E2723),
    tertiaryContainer = Color(0xFFFFECB3),
    background = SnowWhite,
    onBackground = Color(0xFF1A1C1A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1A1C1A),
    surfaceVariant = Color(0xFFE8F5E9),
    onSurfaceVariant = Color(0xFF424940),
    error = EmergencyRed,
    onError = SnowWhite,
    outline = Color(0xFF72796F)
)

private val DarkColorScheme = darkColorScheme(
    primary = MountainGreenLight,
    onPrimary = MountainGreenDark,
    primaryContainer = MountainGreenDark,
    onPrimaryContainer = Color(0xFFC8E6C9),
    secondary = Color(0xFF90CAF9),
    onSecondary = Color(0xFF0D47A1),
    secondaryContainer = DeepSky,
    onSecondaryContainer = Color(0xFFE3F2FD),
    tertiary = SummitGold,
    onTertiary = Color(0xFF3E2723),
    tertiaryContainer = Color(0xFF5D4037),
    background = NightBg,
    onBackground = NightOnSurface,
    surface = NightSurface,
    onSurface = NightOnSurface,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = Color(0xFFC5C7C3),
    error = Color(0xFFEF9A9A),
    onError = Color(0xFF690005),
    outline = Color(0xFF8C9389)
)

@Composable
fun PeaksTrackerTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = colorScheme.primary.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colorScheme.surface.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = PeaksTypography,
        content = content
    )
}
