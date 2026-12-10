package com.makeout.app.core.designsystem

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * MakeOut theme.
 *
 * Defaults to the system setting so a member who runs Android in light mode gets
 * the light layout, with identical brand accents and the same logo geometry
 * (recoloured, never redrawn).
 */
@Composable
fun MakeOutTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reduceMotion = rememberReducedMotionPreference(context)
    val palette = if (darkTheme) MakeOutDarkPalette else MakeOutLightPalette
    val scheme = remember(palette) { palette.toColorScheme() }

    CompositionLocalProvider(
        LocalMakeOutPalette provides palette,
        LocalMotion provides reduceMotion,
        LocalIndication provides LocalIndication.current,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = MakeOutTypography,
            shapes = MakeOutShapes,
            content = content,
        )
    }
}

private fun MakeOutPalette.toColorScheme() = if (dark) {
    darkColorScheme(
        primary = MakeOutColors.Pink,
        onPrimary = MakeOutColors.White,
        primaryContainer = MakeOutColors.PinkDeep,
        onPrimaryContainer = MakeOutColors.White,
        secondary = MakeOutColors.Cyan,
        onSecondary = MakeOutColors.Black,
        tertiary = MakeOutColors.Orange,
        onTertiary = MakeOutColors.Black,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = card,
        onSurfaceVariant = textSecondary,
        surfaceContainer = card,
        surfaceContainerHigh = cardElevated,
        surfaceContainerHighest = cardElevated,
        surfaceContainerLow = surface,
        outline = outlineStrong,
        outlineVariant = outline,
        error = MakeOutColors.Danger,
        onError = MakeOutColors.White,
    )
} else {
    lightColorScheme(
        primary = MakeOutColors.Pink,
        onPrimary = MakeOutColors.White,
        primaryContainer = Color_FFE7F1,
        onPrimaryContainer = MakeOutColors.PinkDeep,
        secondary = Color_0E7C88,
        onSecondary = MakeOutColors.White,
        tertiary = MakeOutColors.Orange,
        onTertiary = MakeOutColors.White,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = cardElevated,
        onSurfaceVariant = textSecondary,
        surfaceContainer = surface,
        surfaceContainerHigh = cardElevated,
        surfaceContainerHighest = card,
        surfaceContainerLow = background,
        outline = outlineStrong,
        outlineVariant = outline,
        error = MakeOutColors.Danger,
        onError = MakeOutColors.White,
    )
}

private val Color_FFE7F1 = androidx.compose.ui.graphics.Color(0xFFFFE7F1)
private val Color_0E7C88 = androidx.compose.ui.graphics.Color(0xFF0E7C88)

/** Convenience accessor so screens read `MakeOutColors` without imports everywhere. */
val Color.Companion.MakeOut: MakeOutColors
    get() = MakeOutColors
