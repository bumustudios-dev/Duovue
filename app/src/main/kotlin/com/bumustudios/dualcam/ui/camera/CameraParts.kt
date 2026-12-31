package com.bumustudios.dualcam.ui.camera

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumustudios.dualcam.camera.LayoutMode
import com.bumustudios.dualcam.camera.PipShape
import com.bumustudios.dualcam.ui.theme.DuoGlass
import com.bumustudios.dualcam.ui.theme.DuoGlassLine
import com.bumustudios.dualcam.ui.theme.DuoInk
import com.bumustudios.dualcam.ui.theme.DuoLime
import com.bumustudios.dualcam.ui.theme.DuoMuted
import com.bumustudios.dualcam.ui.theme.DuoRed
import com.bumustudios.dualcam.ui.theme.DuoSurfaceHigh
import com.bumustudios.dualcam.ui.theme.usesOutfit

/*
 * The small parts of the camera screen. Everything that sits on the picture is white on dark glass or on the picture's
 * gradient, has a word next to its icon where it is a control, and is at least 48 dp to touch.
 */

/** A soft shadow under white text that sits directly on the picture. */
internal val OnPicture = Shadow(color = Color(0x99000000), offset = Offset(0f, 1f), blurRadius = 4f)

/** The brand mark: the big lime lens and the small white one, as in the app icon. Decoration only. */
@Composable
fun BrandMark(size: Dp, modifier: Modifier = Modifier, ground: Color = MaterialTheme.colorScheme.background) {
    Canvas(modifier.size(size).clearAndSetSemantics { }) {
        val s = this.size.minDimension
        // the big lens: a lime ring that fills most of the square, as in the app icon
        val bigStroke = s * 0.15f
        drawCircle(DuoLime, radius = s * 0.36f - bigStroke / 2, center = Offset(s * 0.38f, s * 0.38f), style = Stroke(bigStroke))
        // the small lens overlaps it at the lower right, on a patch of the ground colour
        val c = Offset(s * 0.72f, s * 0.72f)
        drawCircle(ground, radius = s * 0.27f, center = c)
        drawCircle(Color.White, radius = s * 0.21f - s * 0.055f, center = c, style = Stroke(s * 0.11f))
    }
}

/** Dark glass with a hairline, the ground for text and icons on the picture. */
internal fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape) = this.clip(shape).background(DuoGlass).border(1.dp, DuoGlassLine, shape)

/** A pill of text on the picture, with an optional dot in front (the capability chip, the recording time). */
@Composable
internal fun GlassPill(text: String, modifier: Modifier = Modifier, dot: Color? = null, icon: ImageVector? = null, bold: Boolean = false) {
    Row(modifier.heightIn(min = 32.dp).glass(RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) { Box(Modifier.size(8.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(7.dp)) }
        if (icon != null) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = Color.White, style = if (bold) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A round glass button on the picture: 44 dp to look at, 48 dp to touch. */
@Composable
internal fun GlassIconButton(icon: ImageVector, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick, role = Role.Button).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(44.dp).glass(CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
    }
}

/**
 * One tool under the picture: an icon with its word below. [on] paints it lime; [state] is what a screen reader says after
 * the name ("On", "3 s"). [pro] puts the small Pro mark on the icon.
 */
@Composable
internal fun ToolButton(icon: ImageVector, label: String, description: String, modifier: Modifier = Modifier, on: Boolean = false, state: String? = null, pro: Boolean = false, onClick: () -> Unit) {
    val tint = if (on) DuoLime else Color.White
    Column(
        modifier.defaultMinSize(minWidth = 52.dp, minHeight = 56.dp).clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick, role = Role.Button)
            .semantics(mergeDescendants = true) { contentDescription = description; if (state != null) stateDescription = state }
            .padding(horizontal = 2.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(Modifier.width(44.dp).height(34.dp).clip(RoundedCornerShape(17.dp)).background(if (on) DuoLime.copy(alpha = 0.16f) else Color.Transparent), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            if (pro) Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(DuoLime))
        }
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall.copy(shadow = OnPicture), maxLines = linesFor(label), autoSize = shrink(MaterialTheme.typography.labelSmall), textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 64.dp).clearAndSetSemantics { })
    }
}

/** The small lime "PRO" mark. */
@Composable
internal fun ProMark(modifier: Modifier = Modifier) {
    Text("PRO", color = DuoInk, fontSize = 10.5.sp, style = TextStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(DuoLime).padding(horizontal = 6.dp, vertical = 1.dp).clearAndSetSemantics { })
}

/** A mode word under the picture (Photo, Video, React). Capitals and wide spacing only where the language is set in Outfit. */
@Composable
internal fun ModeWord(label: String, description: String, selected: Boolean, onClick: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val outfit = usesOutfit(locale.language)
    Column(
        Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 48.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick, role = Role.Tab)
            .semantics(mergeDescendants = true) { contentDescription = description; this.selected = selected }.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(
            if (outfit) label.uppercase(locale) else label,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.74f),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, letterSpacing = if (outfit) 1.2.sp else 0.sp, shadow = OnPicture),
            modifier = Modifier.clearAndSetSemantics { },
        )
        Spacer(Modifier.height(4.dp))
        Box(Modifier.width(18.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) DuoLime else Color.Transparent))
    }
}

/** What the shutter does next. */
internal enum class ShutterLook { PHOTO, VIDEO, STOP, COUNTDOWN }

/**
 * The shutter. A white ring with a white (photo) or red (video) centre, a red square while recording, and a lime arc that
 * runs down during the two-shot countdown ([countdownMs] is its whole length).
 */
@Composable
internal fun ShutterButton(look: ShutterLook, description: String, enabled: Boolean, countdownMs: Int = 0, countdownKey: Any? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val squeeze by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.55f, stiffness = 500f), label = "shutter")
    val arc = remember { Animatable(0f) }
    LaunchedEffect(look, countdownKey) {
        if (look == ShutterLook.COUNTDOWN && countdownMs > 0) { arc.snapTo(1f); arc.animateTo(0f, tween(countdownMs, easing = LinearEasing)) } else arc.snapTo(0f)
    }
    Box(
        Modifier.size(78.dp).clip(CircleShape).clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick, role = Role.Button)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(78.dp)) {
            val w = 4.dp.toPx()
            drawCircle(if (look == ShutterLook.COUNTDOWN) Color.White.copy(alpha = 0.25f) else Color.White, radius = size.minDimension / 2 - w / 2, style = Stroke(w))
            if (look == ShutterLook.COUNTDOWN) drawArc(DuoLime, -90f, 360f * arc.value, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
        }
        val inner = when (look) { ShutterLook.STOP -> 28.dp; else -> 60.dp }
        Box(
            Modifier.scale(squeeze).size(inner).clip(if (look == ShutterLook.STOP) RoundedCornerShape(8.dp) else CircleShape)
                .background(when (look) { ShutterLook.VIDEO, ShutterLook.STOP -> DuoRed; else -> Color.White }.copy(alpha = if (enabled) 1f else 0.45f)),
        )
    }
}

/** A round button beside the shutter (swap, start again). */
@Composable
internal fun SideButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(52.dp).clip(CircleShape).background(DuoSurfaceHigh).clickable(onClick = onClick, role = Role.Button).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

/** The five layouts a person can choose, in the order of the tray. */
internal enum class LayoutChoice(val mode: LayoutMode, val shape: PipShape?) {
    WINDOW(LayoutMode.PIP, PipShape.ROUNDED), CIRCLE(LayoutMode.PIP, PipShape.CIRCLE), STACKED(LayoutMode.SPLIT_VERTICAL, null),
    SIDE(LayoutMode.SPLIT_HORIZONTAL, null), ONE(LayoutMode.SINGLE, null);

    companion object {
        fun of(mode: LayoutMode, shape: PipShape): LayoutChoice = when (mode) {
            LayoutMode.PIP -> if (shape == PipShape.CIRCLE) CIRCLE else WINDOW
            LayoutMode.SPLIT_VERTICAL -> STACKED
            LayoutMode.SPLIT_HORIZONTAL -> SIDE
            LayoutMode.SINGLE -> ONE
        }
    }
}

/** A small drawing of a layout: the big window in grey, the second one in white (lime when chosen). */
@Composable
internal fun LayoutDiagram(choice: LayoutChoice, selected: Boolean, width: Dp, height: Dp) {
    val second = if (selected) DuoLime else Color.White
    val shape = RoundedCornerShape(if (width > 30.dp) 9.dp else 6.dp)
    Box(Modifier.size(width, height).then(if (selected) Modifier.border(2.dp, DuoLime, shape) else Modifier).clip(shape).background(Color(0xFF46505E))) {
        when (choice) {
            // absolute sides: the picture is not mirrored in a right-to-left language, so its drawing is not either
            LayoutChoice.WINDOW -> Box(Modifier.align(AbsoluteAlignment.TopRight).absolutePadding(top = height * 0.09f, right = width * 0.12f).size(width * 0.40f, height * 0.34f).clip(RoundedCornerShape(22)).background(second))
            LayoutChoice.CIRCLE -> Box(Modifier.align(AbsoluteAlignment.TopRight).absolutePadding(top = height * 0.09f, right = width * 0.12f).size(width * 0.42f).clip(CircleShape).background(second))
            LayoutChoice.STACKED -> Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height / 2).background(second))
            LayoutChoice.SIDE -> Box(Modifier.align(AbsoluteAlignment.CenterRight).width(width / 2).height(height).background(second))
            LayoutChoice.ONE -> {}
        }
    }
}

/** A layout in a tray: its drawing with its name under it. */
@Composable
internal fun LayoutOption(choice: LayoutChoice, name: String, selected: Boolean, onDark: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.defaultMinSize(minWidth = 56.dp, minHeight = 56.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick, role = Role.RadioButton)
            .semantics(mergeDescendants = true) { contentDescription = name; this.selected = selected }.padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        LayoutDiagram(choice, selected, 40.dp, 54.dp)
        Text(name, color = if (selected) DuoLime else if (onDark) DuoMuted else Color.White, style = MaterialTheme.typography.labelSmall, maxLines = linesFor(name), autoSize = shrink(MaterialTheme.typography.labelSmall), textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 68.dp).clearAndSetSemantics { })
    }
}

/** The sound level while recording: ten bars, lime up to the level. */
@Composable
internal fun LevelBars(level: Float, description: String) {
    Row(Modifier.semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        val heights = intArrayOf(6, 10, 14, 9, 12, 16, 8, 11, 7, 6)
        val lit = (level.coerceIn(0f, 1f) * heights.size + 0.5f).toInt()
        for ((i, h) in heights.withIndex()) {
            Box(Modifier.width(3.dp).height(h.dp).clip(RoundedCornerShape(2.dp)).background(if (i < lit) (if (level > 0.89f) com.bumustudios.dualcam.ui.theme.DuoAmber else DuoLime) else Color.White.copy(alpha = 0.3f)))
        }
    }
}

/** The Pro mark as a button that opens the Pro screen (Settings uses it next to a Pro group). */
@Composable
internal fun ProTag(onClick: () -> Unit) {
    val d = androidx.compose.ui.res.stringResource(com.bumustudios.dualcam.R.string.cd_pro_tag)
    Box(Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 32.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick, role = Role.Button).semantics { contentDescription = d }, contentAlignment = Alignment.Center) { ProMark() }
}

/** A label of one word stays on one line: a long word gets smaller letters instead of a break in its middle (Indonesian "Berikutny-a"). */
internal fun linesFor(label: String) = if (label.trim().any { it == ' ' }) 2 else 1
internal fun shrink(style: androidx.compose.ui.text.TextStyle) = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = style.fontSize * 0.7f, maxFontSize = style.fontSize, stepSize = 0.5.sp)
