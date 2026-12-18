package com.bumustudios.dualcam.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.ui.FileNameText
import com.bumustudios.dualcam.ui.theme.BrandIndigo
import com.bumustudios.dualcam.ui.theme.BrandIndigoPressed
import com.bumustudios.dualcam.ui.theme.BrandViolet
import com.bumustudios.dualcam.ui.theme.BrandVioletPressed

/*
 * The design's spacing ladder, in one place so every screen keeps the same rhythm.
 * These are the figures from the mock, not Material defaults.
 */
val PagePadding = 24.dp
val CardGap = 14.dp
val SectionGap = 28.dp
val CardRadius = 20.dp
val TileRadius = 16.dp
val RowRadius = 12.dp

/** Dead space between the last tappable control and the banner. */
val AdKeepOut = 48.dp

/** The indigo-to-violet fill that carries the app's identity. */
val BrandGradient = Brush.linearGradient(listOf(BrandIndigo, BrandViolet))
private val BrandGradientPressed = Brush.linearGradient(listOf(BrandIndigoPressed, BrandVioletPressed))

/**
 * The small gradient square in the header. Purely decorative — the app name sits beside it
 * and carries the meaning — so it is hidden from the screen reader rather than repeating it.
 */
@Composable
fun BrandLogoTile(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 38.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size / 3.4f))
            .background(BrandGradient)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.PhotoCamera,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}

