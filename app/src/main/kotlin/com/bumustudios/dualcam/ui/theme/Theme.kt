package com.bumustudios.dualcam.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** The one colour scheme of the app. Every Material role is set, so no screen falls back to a stock purple. */
val DuoColors = darkColorScheme(
    primary = DuoLime, onPrimary = DuoInk,
    primaryContainer = Color(0xFF2A3A12), onPrimaryContainer = Color(0xFFE2FBA8),
    inversePrimary = Color(0xFF4D6B00),
    secondary = DuoLime, onSecondary = DuoInk,
    secondaryContainer = DuoSurfaceHigh, onSecondaryContainer = DuoText,
    tertiary = DuoAmber, onTertiary = Color(0xFF2B2100),
    tertiaryContainer = Color(0xFF3D3210), onTertiaryContainer = Color(0xFFFFE9B0),
    error = DuoRed, onError = Color(0xFF2B0603),
    errorContainer = Color(0xFF5A1A14), onErrorContainer = Color(0xFFFFDAD5),
    background = DuoBg, onBackground = DuoText,
    surface = DuoBg, onSurface = DuoText,
    surfaceVariant = DuoSurfaceHigh, onSurfaceVariant = DuoMuted,
    surfaceTint = Color.Transparent,
    inverseSurface = DuoText, inverseOnSurface = DuoBg,
    outline = DuoOutline, outlineVariant = DuoLine,
    scrim = Color.Black,
    surfaceBright = DuoSurfaceHigh, surfaceDim = DuoBg,
    surfaceContainerLowest = DuoBg, surfaceContainerLow = DuoSurface, surfaceContainer = DuoSurface,
    surfaceContainerHigh = DuoSurfaceHigh, surfaceContainerHighest = Color(0xFF282E38),
)

/** The app's theme: dark on every phone, whatever the system setting. Used by every activity. */
@Composable
fun DualCamTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.hostActivity()?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
    }
    val language = LocalConfiguration.current.locales[0].language
    val typography = remember(language) { typographyFor(language) }
    MaterialTheme(colorScheme = DuoColors, typography = typography, content = content)
}

/** The Activity behind a composition's context, or null in a preview or a detached view. */
private fun Context.hostActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
