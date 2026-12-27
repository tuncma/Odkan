package com.odkan.android.agent.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable

private fun toLightColorScheme(c: OdkanColors) = lightColorScheme(
    primary = c.accentPrimary,
    onPrimary = c.onAccentPrimary,
    primaryContainer = c.surfaceSelected,
    onPrimaryContainer = c.accentPrimary,
    secondary = c.accentWarm,
    onSecondary = c.onAccentPrimary,
    background = c.bgCanvas,
    onBackground = c.textPrimary,
    surface = c.surfacePrimary,
    onSurface = c.textPrimary,
    surfaceVariant = c.surfaceSubtle,
    onSurfaceVariant = c.textSecondary,
    error = c.statusError,
    onError = c.onAccentPrimary,
    outline = c.outlineHairline
)

private fun toDarkColorScheme(c: OdkanColors) = darkColorScheme(
    primary = c.accentPrimary,
    onPrimary = c.onAccentPrimary,
    primaryContainer = c.surfaceSelected,
    onPrimaryContainer = c.textPrimary,
    secondary = c.accentWarm,
    onSecondary = c.onAccentPrimary,
    background = c.bgCanvas,
    onBackground = c.textPrimary,
    surface = c.surfacePrimary,
    onSurface = c.textPrimary,
    surfaceVariant = c.surfaceSubtle,
    onSurfaceVariant = c.textSecondary,
    error = c.statusError,
    onError = c.onAccentPrimary,
    outline = c.outlineHairline
)

@Composable
fun OdkanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    typography: OdkanTypography = OdkanTypography(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) OdkanDarkColors else OdkanLightColors
    val colorScheme = if (darkTheme) toDarkColorScheme(colors) else toLightColorScheme(colors)

    CompositionLocalProvider(
        LocalOdkanColors provides colors,
        LocalOdkanTypography provides typography
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}

object OdkanTheme {
    val colors: OdkanColors
        @Composable
        @ReadOnlyComposable
        get() = LocalOdkanColors.current

    val typography: OdkanTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalOdkanTypography.current
}
