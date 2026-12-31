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

/** Studio and Reaction use the app's one theme (3.0: the whole app is dark). */
@Composable
fun EditorTheme(content: @Composable () -> Unit) = com.bumustudios.dualcam.ui.theme.DualCamTheme(content)

val EditorBg = com.bumustudios.dualcam.ui.theme.DuoBg
val EditorPanel = com.bumustudios.dualcam.ui.theme.DuoSurface

/** The small "Pro" mark on a locked control. */
@Composable
fun ProTag(modifier: Modifier = Modifier, onLime: Boolean = false) {
    val lime = com.bumustudios.dualcam.ui.theme.DuoLime; val ink = com.bumustudios.dualcam.ui.theme.DuoInk
    Box(modifier.background(if (onLime) ink else lime, RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
        Text(stringResource(R.string.studio_pro_tag), color = if (onLime) lime else ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

private fun Context.hostActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}
