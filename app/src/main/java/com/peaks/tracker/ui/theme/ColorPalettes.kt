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
        primary = Color(0xFF1F6B4A),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCDEADB),
        onPrimaryContainer = Color(0xFF0A2F20),
        secondary = Color(0xFF2B7C8A),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFCDEAF0),
        onSecondaryContainer = Color(0xFF06343C),
        tertiary = Color(0xFFC47B2B),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFE2C0),
        onTertiaryContainer = Color(0xFF3A2204),
        background = Color(0xFFF4F7F4),
        onBackground = Color(0xFF161D1A),
        surface = Color(0xFFFBFCFB),
        onSurface = Color(0xFF161D1A),
        surfaceVariant = Color(0xFFE3EDE6),
        onSurfaceVariant = Color(0xFF404944),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF0F5F1),
        surfaceContainer = Color(0xFFE8EFEA),
        surfaceContainerHigh = Color(0xFFE2EBE5),
        surfaceContainerHighest = Color(0xFFDCE6E0),
        error = EmergencyRed,
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF707A74),
        outlineVariant = Color(0xFFC0CAC3),
        inverseSurface = Color(0xFF2B322E),
        inverseOnSurface = Color(0xFFECF2ED),
        inversePrimary = Color(0xFF8FD5B0),
        scrim = Color(0xFF000000)
    )
    ColorPalette.OCEAN -> lightColorScheme(
        primary = Color(0xFF0B6E8A),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFC5EAF5),
        onPrimaryContainer = Color(0xFF012733),
        secondary = Color(0xFF1A7A72),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFC6F0EB),
        tertiary = Color(0xFF3D6BCC),
        background = Color(0xFFF3F8FB),
        onBackground = Color(0xFF102027),
        surface = Color(0xFFFAFCFD),
        onSurface = Color(0xFF102027),
        surfaceVariant = Color(0xFFDCEAF0),
        onSurfaceVariant = Color(0xFF3D4F56),
        surfaceContainer = Color(0xFFE6F1F6),
        surfaceContainerHigh = Color(0xFFDDEBF2),
        error = EmergencyRed,
        onError = Color.White,
        outline = Color(0xFF6B7C83)
    )
    ColorPalette.SUNSET -> lightColorScheme(
        primary = Color(0xFFC25A12),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE0C4),
        onPrimaryContainer = Color(0xFF3B1600),
        secondary = Color(0xFF8A3E6A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF8D5E6),
        tertiary = Color(0xFFC79212),
        background = Color(0xFFFFF7F2),
        onBackground = Color(0xFF2A160C),
        surface = Color(0xFFFFFBFA),
        onSurface = Color(0xFF2A160C),
        surfaceVariant = Color(0xFFF5E4D6),
        onSurfaceVariant = Color(0xFF5A4334),
        surfaceContainer = Color(0xFFF8EBE1),
        error = EmergencyRed,
        onError = Color.White,
        outline = Color(0xFF8A7161)
    )
    ColorPalette.ALPINE -> lightColorScheme(
        primary = Color(0xFF3E545E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD4E0E6),
        onPrimaryContainer = Color(0xFF152328),
        secondary = Color(0xFF6B5348),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE8D7CF),
        tertiary = Color(0xFF4A6A76),
        background = Color(0xFFF6F7F8),
        onBackground = Color(0xFF1C2124),
        surface = Color(0xFFFCFCFD),
        onSurface = Color(0xFF1C2124),
        surfaceVariant = Color(0xFFE4EAED),
        onSurfaceVariant = Color(0xFF4A565C),
        surfaceContainer = Color(0xFFECF0F2),
        error = EmergencyRed,
        onError = Color.White,
        outline = Color(0xFF6E7A80)
    )
    ColorPalette.PURPLE -> lightColorScheme(
        primary = Color(0xFF6B3FA0),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFEBD6F8),
        onPrimaryContainer = Color(0xFF2A0848),
        secondary = Color(0xFF7A4E9A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF3E4FA),
        tertiary = Color(0xFFA45BB8),
        background = Color(0xFFFCFAFF),
        onBackground = Color(0xFF1C1026),
        surface = Color(0xFFFFFCFF),
        onSurface = Color(0xFF1C1026),
        surfaceVariant = Color(0xFFF0E4F6),
        onSurfaceVariant = Color(0xFF51415C),
        surfaceContainer = Color(0xFFF5ECFA),
        error = EmergencyRed,
        onError = Color.White,
        outline = Color(0xFF7D6C88)
    )
    ColorPalette.CRIMSON -> lightColorScheme(
        primary = Color(0xFFB3262E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFD9DB),
        onPrimaryContainer = Color(0xFF410006),
        secondary = Color(0xFF9C2D5A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFD6E4),
        tertiary = Color(0xFFD07050),
        background = Color(0xFFFFF7F7),
        onBackground = Color(0xFF271112),
        surface = Color(0xFFFFFBFA),
        onSurface = Color(0xFF271112),
        surfaceVariant = Color(0xFFF6E0E1),
        onSurfaceVariant = Color(0xFF5C4042),
        surfaceContainer = Color(0xFFF8E8E9),
        error = Color(0xFFB71C1C),
        onError = Color.White,
        outline = Color(0xFF8A6B6D)
    )
}

private fun ColorPalette.dark(): ColorScheme = when (this) {
    ColorPalette.FOREST -> darkColorScheme(
        primary = Color(0xFF8FD5B0),
        onPrimary = Color(0xFF003822),
        primaryContainer = Color(0xFF145338),
        onPrimaryContainer = Color(0xFFCDEADB),
        secondary = Color(0xFF8ED4DE),
        onSecondary = Color(0xFF00363C),
        secondaryContainer = Color(0xFF1A4E56),
        onSecondaryContainer = Color(0xFFCDEAF0),
        tertiary = Color(0xFFE8B878),
        onTertiary = Color(0xFF3A2204),
        tertiaryContainer = Color(0xFF5C3A12),
        background = Color(0xFF0B1210),
        onBackground = Color(0xFFE6EDE8),
        surface = Color(0xFF131C18),
        onSurface = Color(0xFFE6EDE8),
        surfaceVariant = Color(0xFF1C2722),
        onSurfaceVariant = Color(0xFFBFC9C2),
        surfaceContainerLowest = Color(0xFF080D0B),
        surfaceContainerLow = Color(0xFF111915),
        surfaceContainer = Color(0xFF17201C),
        surfaceContainerHigh = Color(0xFF1E2924),
        surfaceContainerHighest = Color(0xFF25322C),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        outline = Color(0xFF8A948D),
        outlineVariant = Color(0xFF404944),
        inverseSurface = Color(0xFFE6EDE8),
        inverseOnSurface = Color(0xFF2B322E),
        inversePrimary = Color(0xFF1F6B4A),
        scrim = Color(0xFF000000)
    )
    ColorPalette.OCEAN -> darkColorScheme(
        primary = Color(0xFF7ED4EA),
        onPrimary = Color(0xFF003644),
        primaryContainer = Color(0xFF07566C),
        onPrimaryContainer = Color(0xFFC5EAF5),
        secondary = Color(0xFF8BDBD3),
        onSecondary = Color(0xFF003733),
        background = Color(0xFF0A1418),
        onBackground = Color(0xFFDCEAF0),
        surface = Color(0xFF111C22),
        onSurface = Color(0xFFDCEAF0),
        surfaceVariant = Color(0xFF1A2A32),
        onSurfaceVariant = Color(0xFFB0C4CC),
        surfaceContainer = Color(0xFF162229),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        outline = Color(0xFF7A9098)
    )
    ColorPalette.SUNSET -> darkColorScheme(
        primary = Color(0xFFFFB77A),
        onPrimary = Color(0xFF4A2300),
        primaryContainer = Color(0xFF8A3E08),
        onPrimaryContainer = Color(0xFFFFE0C4),
        secondary = Color(0xFFE8B4D0),
        onSecondary = Color(0xFF4A1634),
        background = Color(0xFF17100C),
        onBackground = Color(0xFFF6E4D6),
        surface = Color(0xFF201611),
        onSurface = Color(0xFFF6E4D6),
        surfaceVariant = Color(0xFF33241C),
        onSurfaceVariant = Color(0xFFD7C3B6),
        surfaceContainer = Color(0xFF271C16),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005)
    )
    ColorPalette.ALPINE -> darkColorScheme(
        primary = Color(0xFFB0C5CE),
        onPrimary = Color(0xFF1C2E35),
        primaryContainer = Color(0xFF3E545E),
        onPrimaryContainer = Color(0xFFD4E0E6),
        secondary = Color(0xFFD0B8AE),
        onSecondary = Color(0xFF3A2A24),
        background = Color(0xFF111416),
        onBackground = Color(0xFFE4EAED),
        surface = Color(0xFF181C1F),
        onSurface = Color(0xFFE4EAED),
        surfaceVariant = Color(0xFF252B2F),
        onSurfaceVariant = Color(0xFFB8C4CA),
        surfaceContainer = Color(0xFF1D2225),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005)
    )
    ColorPalette.PURPLE -> darkColorScheme(
        primary = Color(0xFFD7B4F0),
        onPrimary = Color(0xFF3B1760),
        primaryContainer = Color(0xFF532C80),
        onPrimaryContainer = Color(0xFFEBD6F8),
        secondary = Color(0xFFD0A8E4),
        onSecondary = Color(0xFF3D1858),
        background = Color(0xFF140C1A),
        onBackground = Color(0xFFF0E4F6),
        surface = Color(0xFF1C1324),
        onSurface = Color(0xFFF0E4F6),
        surfaceVariant = Color(0xFF2C2038),
        onSurfaceVariant = Color(0xFFD4C0E2),
        surfaceContainer = Color(0xFF22182B),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005)
    )
    ColorPalette.CRIMSON -> darkColorScheme(
        primary = Color(0xFFFFB3B4),
        onPrimary = Color(0xFF68000E),
        primaryContainer = Color(0xFF8F1C26),
        onPrimaryContainer = Color(0xFFFFD9DB),
        secondary = Color(0xFFFFB0CC),
        onSecondary = Color(0xFF5C0F33),
        background = Color(0xFF180A0C),
        onBackground = Color(0xFFFFE8E9),
        surface = Color(0xFF211012),
        onSurface = Color(0xFFFFE8E9),
        surfaceVariant = Color(0xFF3A1C20),
        onSurfaceVariant = Color(0xFFE8C4C7),
        surfaceContainer = Color(0xFF281416),
        error = Color(0xFFFFB4AB),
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
