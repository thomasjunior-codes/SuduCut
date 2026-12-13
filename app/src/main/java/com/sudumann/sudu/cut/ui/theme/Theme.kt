package com.sudumann.sudu.cut.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * The app is dark-only: no dynamic colour and no light scheme, so the editor canvas and
 * preview always sit on a neutral #121212 backdrop.
 */
private val SuduDarkColorScheme = darkColorScheme(
    primary = Coral,
    // Near-black text on coral gives ~5.6:1 contrast; white on #FF4081 is only ~3.3:1.
    onPrimary = Background,
    primaryContainer = CoralContainer,
    onPrimaryContainer = OnCoralContainer,
    secondary = CoralLight,
    onSecondary = Background,
    secondaryContainer = SurfaceHighest,
    onSecondaryContainer = OnBackground,
    tertiary = AccentTeal,
    onTertiary = Background,
    background = Background,
    onBackground = OnBackground,
    surface = SurfaceCard,
    onSurface = OnBackground,
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = OnSurfaceVariant,
    surfaceTint = Coral,
    surfaceDim = Background,
    surfaceBright = SurfaceHighest,
    surfaceContainerLowest = Color(0xFF0E0E0E),
    surfaceContainerLow = SurfaceLow,
    surfaceContainer = SurfaceCard,
    surfaceContainerHigh = SurfaceHigh,
    surfaceContainerHighest = SurfaceHighest,
    outline = Outline,
    outlineVariant = OutlineVariant,
    error = ErrorRed,
    onError = Background,
)

private val SuduShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SuduCutTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SuduDarkColorScheme,
        typography = SuduTypography,
        shapes = SuduShapes,
        content = content,
    )
}
