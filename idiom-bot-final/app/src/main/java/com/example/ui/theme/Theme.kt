package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class IdiomColors(
    val highlightContainer: Color,
    val mutedText: Color,
    val cardBorder: Color,
    val recordingError: Color,
)

private val LightIdiomColors = IdiomColors(
    highlightContainer = LightHighlight,
    mutedText = LightMuted,
    cardBorder = LightBorder,
    recordingError = LightError,
)

private val DarkIdiomColors = IdiomColors(
    highlightContainer = DarkHighlight,
    mutedText = DarkMuted,
    cardBorder = DarkBorder,
    recordingError = DarkError,
)

val LocalIdiomColors = staticCompositionLocalOf { LightIdiomColors }

private val DarkColorScheme = darkColorScheme(
    primary = DarkAccent,
    onPrimary = DarkOnAccent,
    background = DarkBackground,
    onBackground = DarkText,
    surface = DarkCard,
    onSurface = DarkText,
    surfaceVariant = DarkHighlight,
    onSurfaceVariant = DarkMuted,
    outline = DarkBorder,
    outlineVariant = DarkBorder,
    error = DarkError,
    onError = DarkOnAccent,
)

private val LightColorScheme = lightColorScheme(
    primary = LightAccent,
    onPrimary = LightOnAccent,
    background = LightBackground,
    onBackground = LightText,
    surface = LightCard,
    onSurface = LightText,
    surfaceVariant = LightHighlight,
    onSurfaceVariant = LightMuted,
    outline = LightBorder,
    outlineVariant = LightBorder,
    error = LightError,
    onError = LightOnAccent,
)

@Composable
fun IdiomBotTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val idiomColors = if (darkTheme) DarkIdiomColors else LightIdiomColors

    CompositionLocalProvider(LocalIdiomColors provides idiomColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
