package com.peaks.tracker.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * User-selectable color palettes (independent of light/dark mode).
 */
enum class ColorPalette(val key: String) {
    FOREST("forest"),
    OCEAN("ocean"),
    SUNSET("sunset"),
    ALPINE("alpine"),
    PURPLE("purple"),
    CRIMSON("crimson");

    companion object {
        fun fromKey(key: String?): ColorPalette =
            entries.firstOrNull { it.key == key } ?: FOREST
    }
}

fun colorSchemeFor(palette: ColorPalette, dark: Boolean): ColorScheme {
    return if (dark) palette.dark() else palette.light()
}

private fun ColorPalette.light(): ColorScheme = when (this) {
    ColorPalette.FOREST -> lightColorScheme(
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
    ColorPalette.OCEAN -> lightColorScheme(
        primary = Color(0xFF0277BD),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFB3E5FC),
        onPrimaryContainer = Color(0xFF01579B),
        secondary = Color(0xFF00838F),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFB2EBF2),
        tertiary = Color(0xFF00ACC1),
        background = Color(0xFFF5FBFF),
        onBackground = Color(0xFF0D1B24),
        surface = Color.White,
        onSurface = Color(0xFF0D1B24),
        surfaceVariant = Color(0xFFE1F5FE),
        onSurfaceVariant = Color(0xFF37474F),
        error = EmergencyRed,
        onError = Color.White
    )
    ColorPalette.SUNSET -> lightColorScheme(
        primary = Color(0xFFE65100),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE0B2),
        onPrimaryContainer = Color(0xFFBF360C),
        secondary = Color(0xFF6A1B9A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE1BEE7),
        tertiary = Color(0xFFF9A825),
        background = Color(0xFFFFF8F5),
        onBackground = Color(0xFF2D1600),
        surface = Color.White,
        onSurface = Color(0xFF2D1600),
        surfaceVariant = Color(0xFFFFF3E0),
        onSurfaceVariant = Color(0xFF5D4037),
        error = EmergencyRed,
        onError = Color.White
    )
    ColorPalette.ALPINE -> lightColorScheme(
        primary = Color(0xFF455A64),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFCFD8DC),
        onPrimaryContainer = Color(0xFF263238),
        secondary = Color(0xFF5D4037),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFD7CCC8),
        tertiary = Color(0xFF546E7A),
        background = Color(0xFFFAFAFA),
        onBackground = Color(0xFF212121),
        surface = Color.White,
        onSurface = Color(0xFF212121),
        surfaceVariant = Color(0xFFECEFF1),
        onSurfaceVariant = Color(0xFF546E7A),
        error = EmergencyRed,
        onError = Color.White
    )
    ColorPalette.PURPLE -> lightColorScheme(
        primary = Color(0xFF6A1B9A),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFE1BEE7),
        onPrimaryContainer = Color(0xFF4A148C),
        secondary = Color(0xFF7B1FA2),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF3E5F5),
        tertiary = Color(0xFFAB47BC),
        background = Color(0xFFFCF7FF),
        onBackground = Color(0xFF1A0A24),
        surface = Color.White,
        onSurface = Color(0xFF1A0A24),
        surfaceVariant = Color(0xFFF3E5F5),
        onSurfaceVariant = Color(0xFF4A148C),
        error = EmergencyRed,
        onError = Color.White
    )
    ColorPalette.CRIMSON -> lightColorScheme(
        primary = Color(0xFFC62828),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFCDD2),
        onPrimaryContainer = Color(0xFFB71C1C),
        secondary = Color(0xFFAD1457),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF8BBD0),
        tertiary = Color(0xFFFF8A65),
        background = Color(0xFFFFF5F5),
        onBackground = Color(0xFF2A0A0A),
        surface = Color.White,
        onSurface = Color(0xFF2A0A0A),
        surfaceVariant = Color(0xFFFFEBEE),
        onSurfaceVariant = Color(0xFF5D4037),
        error = Color(0xFFB71C1C),
        onError = Color.White
    )
}

private fun ColorPalette.dark(): ColorScheme = when (this) {
    ColorPalette.FOREST -> darkColorScheme(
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
    ColorPalette.OCEAN -> darkColorScheme(
        primary = Color(0xFF4FC3F7),
        onPrimary = Color(0xFF01579B),
        primaryContainer = Color(0xFF0277BD),
        onPrimaryContainer = Color(0xFFE1F5FE),
        secondary = Color(0xFF4DD0E1),
        onSecondary = Color(0xFF006064),
        background = Color(0xFF0A1620),
        onBackground = Color(0xFFE3F2FD),
        surface = Color(0xFF102027),
        onSurface = Color(0xFFE3F2FD),
        surfaceVariant = Color(0xFF1A2C36),
        onSurfaceVariant = Color(0xFFB0BEC5),
        error = Color(0xFFEF9A9A),
        onError = Color(0xFF690005)
    )
    ColorPalette.SUNSET -> darkColorScheme(
        primary = Color(0xFFFFB74D),
        onPrimary = Color(0xFF3E2723),
        primaryContainer = Color(0xFFE65100),
        onPrimaryContainer = Color(0xFFFFE0B2),
        secondary = Color(0xFFCE93D8),
        onSecondary = Color(0xFF4A148C),
        background = Color(0xFF1A0F0A),
        onBackground = Color(0xFFFFF3E0),
        surface = Color(0xFF241610),
        onSurface = Color(0xFFFFF3E0),
        surfaceVariant = Color(0xFF3E2723),
        onSurfaceVariant = Color(0xFFD7CCC8),
        error = Color(0xFFEF9A9A),
        onError = Color(0xFF690005)
    )
    ColorPalette.ALPINE -> darkColorScheme(
        primary = Color(0xFF90A4AE),
        onPrimary = Color(0xFF263238),
        primaryContainer = Color(0xFF455A64),
        onPrimaryContainer = Color(0xFFCFD8DC),
        secondary = Color(0xFFBCAAA4),
        onSecondary = Color(0xFF3E2723),
        background = Color(0xFF121416),
        onBackground = Color(0xFFECEFF1),
        surface = Color(0xFF1C1F22),
        onSurface = Color(0xFFECEFF1),
        surfaceVariant = Color(0xFF2C3136),
        onSurfaceVariant = Color(0xFFB0BEC5),
        error = Color(0xFFEF9A9A),
        onError = Color(0xFF690005)
    )
    ColorPalette.PURPLE -> darkColorScheme(
        primary = Color(0xFFCE93D8),
        onPrimary = Color(0xFF4A148C),
        primaryContainer = Color(0xFF6A1B9A),
        onPrimaryContainer = Color(0xFFF3E5F5),
        secondary = Color(0xFFBA68C8),
        onSecondary = Color(0xFF4A148C),
        background = Color(0xFF140A1A),
        onBackground = Color(0xFFF3E5F5),
        surface = Color(0xFF1E1028),
        onSurface = Color(0xFFF3E5F5),
        surfaceVariant = Color(0xFF2D1B3D),
        onSurfaceVariant = Color(0xFFE1BEE7),
        error = Color(0xFFEF9A9A),
        onError = Color(0xFF690005)
    )
    ColorPalette.CRIMSON -> darkColorScheme(
        primary = Color(0xFFEF9A9A),
        onPrimary = Color(0xFF690005),
        primaryContainer = Color(0xFFC62828),
        onPrimaryContainer = Color(0xFFFFCDD2),
        secondary = Color(0xFFF48FB1),
        onSecondary = Color(0xFF880E4F),
        background = Color(0xFF1A0A0C),
        onBackground = Color(0xFFFFEBEE),
        surface = Color(0xFF241014),
        onSurface = Color(0xFFFFEBEE),
        surfaceVariant = Color(0xFF3E1F24),
        onSurfaceVariant = Color(0xFFFFCDD2),
        error = Color(0xFFFF8A80),
        onError = Color(0xFF690005)
    )
}

fun ColorPalette.displayNameEn(): String = when (this) {
    ColorPalette.FOREST -> "Forest"
    ColorPalette.OCEAN -> "Ocean"
    ColorPalette.SUNSET -> "Sunset"
    ColorPalette.ALPINE -> "Alpine"
    ColorPalette.PURPLE -> "Purple"
    ColorPalette.CRIMSON -> "Crimson"
}
