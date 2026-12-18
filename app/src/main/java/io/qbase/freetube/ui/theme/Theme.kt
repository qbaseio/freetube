package io.qbase.freetube.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/** Light scheme: white surfaces, black text and selection, grey fills (DESIGN.md §8). */
private val LightColorScheme = lightColorScheme(
    primary = Ink,
    onPrimary = Paper,
    primaryContainer = PaperFill,
    onPrimaryContainer = Ink,
    secondary = Ink,
    onSecondary = Paper,
    secondaryContainer = PaperFillHigh,
    onSecondaryContainer = Ink,
    tertiary = InkSecondary,
    onTertiary = Paper,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = PaperFill,
    onSurfaceVariant = InkSecondary,
    surfaceTint = Paper,
    surfaceBright = Paper,
    surfaceDim = PaperFill,
    surfaceContainerLowest = Paper,
    surfaceContainerLow = Paper,
    surfaceContainer = Paper,
    surfaceContainerHigh = Paper,
    surfaceContainerHighest = PaperFill,
    inverseSurface = Ink,
    inverseOnSurface = Paper,
    inversePrimary = NightText,
    outline = InkSecondary,
    outlineVariant = PaperOutline,
    error = ErrorRed,
    onError = Paper,
)

/** Dark scheme: near-black surfaces, light text and selection, dark grey fills. */
private val DarkColorScheme = darkColorScheme(
    primary = NightText,
    onPrimary = Night,
    primaryContainer = NightFill,
    onPrimaryContainer = NightText,
    secondary = NightText,
    onSecondary = Night,
    secondaryContainer = NightFillHigh,
    onSecondaryContainer = NightText,
    tertiary = NightTextSecondary,
    onTertiary = Night,
    background = Night,
    onBackground = NightText,
    surface = Night,
    onSurface = NightText,
    surfaceVariant = NightFill,
    onSurfaceVariant = NightTextSecondary,
    surfaceTint = Night,
    surfaceBright = NightFill,
    surfaceDim = Night,
    surfaceContainerLowest = Night,
    surfaceContainerLow = Night,
    surfaceContainer = Night,
    surfaceContainerHigh = NightFill,
    surfaceContainerHighest = NightFill,
    inverseSurface = NightText,
    inverseOnSurface = Night,
    inversePrimary = Ink,
    outline = NightTextSecondary,
    outlineVariant = NightOutline,
    error = ErrorRedDark,
    onError = Night,
)

@Composable
fun FreeTubeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        content = content,
    )
}
