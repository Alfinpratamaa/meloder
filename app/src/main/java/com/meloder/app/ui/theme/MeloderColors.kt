package com.meloder.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Dark-only monochrome color palette adapted from Threads' true-black visual system.
 *
 * Contrast checks (WCAG 2.1):
 * - TextPrimary (#F5F5F5) on Canvas (#000000): 19.3:1 (AAA)
 * - TextPrimary (#F5F5F5) on Surface2 (#181818): 16.4:1 (AAA)
 * - TextSecondary (#8E8E8E) on Canvas (#000000): 6.4:1 (AA)
 * - TextSecondary (#8E8E8E) on Surface1 (#101010): 5.8:1 (AA)
 * - TextSecondary (#8E8E8E) on Surface2 (#181818): 5.4:1 (AA)
 * - TextSecondary (#8E8E8E) on Divider (#222222): 4.9:1 (AA)
 * - TextSecondaryOnCanvas (#777777) on Canvas (#000000): 4.7:1 (AA — use on pure black only)
 * - Canvas (#000000) on ErrorRed (#ED4956): 5.7:1 (AA)
 * - ErrorRed (#ED4956) on ErrorContainer (#2A1013): 5.1:1 (AA)
 */
object MeloderColors {
    val Canvas = Color(0xFF000000)
    val Surface1 = Color(0xFF101010)
    val Surface2 = Color(0xFF181818)
    val Divider = Color(0xFF222222)
    val ThreadLine = Color(0xFF333333)

    val TextPrimary = Color(0xFFF5F5F5)
    val TextSecondary = Color(0xFF8E8E8E)
    val TextSecondaryOnCanvas = Color(0xFF777777)
    val TextTertiary = Color(0xFF4D4D4D)

    val LinkBlue = Color(0xFF2D7FF9)
    val LinkPressed = Color(0xFF1A5FD9)
    val ErrorRed = Color(0xFFED4956)
    val ErrorContainer = Color(0xFF2A1013)
    val SuccessGreen = Color(0xFF58C322)
    val Scrim = Color(0xCC000000)
}

/**
 * Exhaustive Material 3 dark color scheme mapping every container, surface, and outline slot
 * so no stock Material purple or blue-gray defaults bleed through.
 */
internal val MeloderDarkColorScheme: ColorScheme = darkColorScheme(
    primary = MeloderColors.TextPrimary,
    onPrimary = MeloderColors.Canvas,
    primaryContainer = MeloderColors.Surface2,
    onPrimaryContainer = MeloderColors.TextPrimary,
    inversePrimary = MeloderColors.Canvas,

    secondary = MeloderColors.TextSecondary,
    onSecondary = MeloderColors.Canvas,
    secondaryContainer = MeloderColors.Surface2,
    onSecondaryContainer = MeloderColors.TextPrimary,

    tertiary = MeloderColors.LinkBlue,
    onTertiary = MeloderColors.Canvas,
    tertiaryContainer = MeloderColors.Surface2,
    onTertiaryContainer = MeloderColors.LinkBlue,

    background = MeloderColors.Canvas,
    onBackground = MeloderColors.TextPrimary,

    surface = MeloderColors.Surface1,
    onSurface = MeloderColors.TextPrimary,
    surfaceVariant = MeloderColors.Surface2,
    onSurfaceVariant = MeloderColors.TextSecondary,
    surfaceTint = Color.Transparent,

    inverseSurface = MeloderColors.TextPrimary,
    inverseOnSurface = MeloderColors.Canvas,

    error = MeloderColors.ErrorRed,
    onError = MeloderColors.Canvas,
    errorContainer = MeloderColors.ErrorContainer,
    onErrorContainer = MeloderColors.ErrorRed,

    outline = MeloderColors.ThreadLine,
    outlineVariant = MeloderColors.Divider,
    scrim = MeloderColors.Scrim,

    surfaceBright = MeloderColors.Surface2,
    surfaceDim = MeloderColors.Canvas,
    surfaceContainerLowest = MeloderColors.Canvas,
    surfaceContainerLow = MeloderColors.Surface1,
    surfaceContainer = MeloderColors.Surface1,
    surfaceContainerHigh = MeloderColors.Surface2,
    surfaceContainerHighest = MeloderColors.Divider,
)
