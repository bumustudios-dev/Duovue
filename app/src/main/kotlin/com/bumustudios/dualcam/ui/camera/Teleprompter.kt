package com.bumustudios.dualcam.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.data.PrompterSettings
import kotlinx.coroutines.delay

/** Scroll speed of the teleprompter: speed 1 to 10 maps to 10 to 100 dp per second. */
internal fun prompterDpPerSecond(speed: Int): Float = speed.coerceIn(1, 10) * 10f

/**
 * The teleprompter: the script scrolls in a dark panel under the top bar, near the front lens. It is a Compose overlay above the
 * camera view and is never drawn by the GL compositor, so it can never end up in a photo or a video (TeleprompterNotInFileTest).
 * Tap to pause or resume; [paused] can also be toggled by volume keys and remotes while recording.
 */
@Composable
fun TeleprompterOverlay(settings: PrompterSettings, running: Boolean, paused: Boolean, onTogglePause: () -> Unit, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    var resetKey by remember { mutableStateOf(0) }
    LaunchedEffect(running) { if (!running) { scroll.scrollTo(0); resetKey++ } }
    LaunchedEffect(running, paused, settings.speed, resetKey) {
        if (!running || paused) return@LaunchedEffect
        val pxPerFrame = with(density) { prompterDpPerSecond(settings.speed).dp.toPx() } / 30f
        var carry = 0f
        while (true) {
            delay(33)
            carry += pxPerFrame
            val step = carry.toInt()
            if (step > 0) { carry -= step; scroll.scrollTo((scroll.value + step).coerceAtMost(scroll.maxValue)) }
        }
    }
    val text = settings.text.ifBlank { stringResource(R.string.prompter_empty) }
    val label = stringResource(R.string.prompter_title)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xCC000000))
            .clickable(onClick = onTogglePause)
            .semantics { contentDescription = label }
            .testTag("teleprompter")
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text,
            color = Color.White,
            fontSize = settings.textSizeSp.sp,
            lineHeight = (settings.textSizeSp * 1.3f).sp,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll, enabled = !running || paused)
                .graphicsLayer { if (settings.mirror) scaleX = -1f },
        )
    }
}
