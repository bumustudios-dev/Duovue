package com.bumustudios.dualcam.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Crop169
import androidx.compose.material.icons.rounded.HorizontalSplit
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.LayoutMath
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.LayoutSpec
import com.bumustudios.dualcam.camera.PipShape

/**
 * Layout modes this build knows, in picker order. Matched by name so that modes added to [LayoutMode] on main (the
 * lead's full-screen SINGLE) appear here without a code change in Studio.
 */
fun layoutModes(): List<LayoutMode> = LayoutMode.entries.sortedBy { ORDER.indexOf(it.name).let { i -> if (i < 0) 99 else i } }
private val ORDER = listOf("PIP", "SPLIT_VERTICAL", "SPLIT_HORIZONTAL", "SINGLE")

private fun iconOf(m: LayoutMode): ImageVector = when (m.name) {
    "PIP" -> Icons.Rounded.PictureInPicture
    "SPLIT_VERTICAL" -> Icons.Rounded.HorizontalSplit
    "SPLIT_HORIZONTAL" -> Icons.Rounded.VerticalSplit
    else -> Icons.Rounded.Crop169
}

@Composable
private fun labelOf(m: LayoutMode): String = when (m.name) {
    "PIP" -> stringResource(R.string.cd_layout_pip)
    "SPLIT_VERTICAL" -> stringResource(R.string.cd_layout_top_bottom)
    "SPLIT_HORIZONTAL" -> stringResource(R.string.cd_layout_left_right)
    else -> stringResource(R.string.studio_layout_single)
}

/** Mode buttons, swap, and the inset's shape when the mode is picture in picture. */
@Composable
fun LayoutPicker(spec: LayoutSpec, onChange: ((LayoutSpec) -> LayoutSpec) -> Unit, modifier: Modifier = Modifier, swapLabel: String = stringResource(R.string.cd_swap)) {
    Row(modifier) {
        Row(Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 4.dp)) {
            for (m in layoutModes()) Choice(iconOf(m), labelOf(m), spec.mode == m) { onChange { it.copy(mode = m, pipOverride = null) } }
        }
        Box(Modifier.padding(start = 8.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 4.dp)) {
            Choice(Icons.Rounded.SwapVert, swapLabel, false) { onChange { it.copy(swapped = !it.swapped, pipOverride = null) } }
        }
        if (spec.mode == LayoutMode.PIP) {
            Row(Modifier.padding(start = 8.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 4.dp)) {
                Choice(Icons.Rounded.RoundedCorner, stringResource(R.string.cd_shape_rounded), spec.pipShape == PipShape.ROUNDED) { onChange { it.copy(pipShape = PipShape.ROUNDED) } }
                Choice(Icons.Rounded.Circle, stringResource(R.string.cd_shape_circle), spec.pipShape == PipShape.CIRCLE) { onChange { it.copy(pipShape = PipShape.CIRCLE) } }
            }
        }
    }
}

@Composable
private fun Choice(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = if (selected) Color(0x55FFFFFF) else Color.Transparent, contentColor = Color.White),
    ) { Icon(icon, label) }
}

/**
 * Over a preview of [size] pixels: drag the inset (it snaps to the nearest corner on release), pinch to resize it, tap
 * it to swap. The same gestures as the camera screen. [onChange] gets (change, final): final = false while dragging.
 */
@Composable
fun PipGestureLayer(spec: LayoutSpec, size: IntSize, onChange: (change: (LayoutSpec) -> LayoutSpec, final: Boolean) -> Unit) {
    if (spec.mode != LayoutMode.PIP || size.width == 0) return
    val specState = rememberUpdatedState(spec)
    Box(
        Modifier.fillMaxSize().pointerInput(size) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val s0 = specState.value
                val nx = down.position.x / size.width; val ny = down.position.y / size.height
                if (!LayoutMath.pipHit(s0, nx, ny, size.width, size.height)) return@awaitEachGesture
                val rect = LayoutMath.slots(s0, size.width, size.height).last().rect
                var tl = rect.l to rect.t
                var frac = s0.pipFraction
                var moved = false
                val t0 = System.currentTimeMillis()
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val pan = ev.calculatePan(); val zoom = ev.calculateZoom()
                    if (pan != Offset.Zero || zoom != 1f) {
                        moved = moved || pan.getDistance() > 6f || zoom != 1f
                        if (zoom != 1f) frac = LayoutMath.clampPipFraction(frac * zoom)
                        tl = (tl.first + pan.x / size.width) to (tl.second + pan.y / size.height)
                        val (w, h) = LayoutMath.pipSize(frac, specState.value.pipShape, size.width, size.height)
                        val x = tl.first.coerceIn(0f, 1f - w); val y = tl.second.coerceIn(0f, 1f - h)
                        val f = frac
                        onChange({ it.copy(pipFraction = f, pipOverride = x to y) }, false)
                        ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
                if (!moved && System.currentTimeMillis() - t0 < 400) {
                    onChange({ it.copy(swapped = !it.swapped, pipOverride = null) }, true)
                } else {
                    val cur = specState.value
                    val (w, h) = LayoutMath.pipSize(cur.pipFraction, cur.pipShape, size.width, size.height)
                    val o = cur.pipOverride
                    val corner = if (o != null) LayoutMath.snapCorner(o.first, o.second, w, h) else cur.pipCorner
                    onChange({ it.copy(pipCorner = corner, pipOverride = null) }, true)
                }
            }
        },
    )
}
