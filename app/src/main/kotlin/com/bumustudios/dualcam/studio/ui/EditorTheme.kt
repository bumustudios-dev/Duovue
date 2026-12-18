package com.bumustudios.dualcam.studio.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.ui.theme.AppTypography
import com.bumustudios.dualcam.ui.theme.DarkOnPrimary
import com.bumustudios.dualcam.ui.theme.DarkOnPrimaryContainer
import com.bumustudios.dualcam.ui.theme.DarkPrimary
import com.bumustudios.dualcam.ui.theme.DarkPrimaryContainer

/** Studio and Reaction are dark in both system themes, like the camera: the picture is what matters. */
@Composable
fun EditorTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            view.context.hostActivity()?.window?.let { w ->
                WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
            }
        }
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = DarkPrimary, onPrimary = DarkOnPrimary,
            primaryContainer = DarkPrimaryContainer, onPrimaryContainer = DarkOnPrimaryContainer,
            background = EditorBg, onBackground = Color.White,
            surface = EditorBg, onSurface = Color.White,
            surfaceVariant = EditorPanel, onSurfaceVariant = Color(0xFFC4C7D4),
            surfaceContainer = EditorPanel, surfaceContainerHigh = Color(0xFF22252E), surfaceContainerHighest = Color(0xFF2A2D37),
            outline = Color(0xFF5C6070), outlineVariant = Color(0xFF3A3D48),
        ),
        typography = AppTypography,
        content = content,
    )
}

val EditorBg = Color(0xFF0B0C10)
val EditorPanel = Color(0xFF17191F)

/** The small "Pro" mark on a locked control. */
@Composable
fun ProTag(modifier: Modifier = Modifier) {
    Box(modifier.background(Color(0xFFFFC94D), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
        Text(stringResource(R.string.studio_pro_tag), color = Color(0xFF2B2100), fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

private fun Context.hostActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}
