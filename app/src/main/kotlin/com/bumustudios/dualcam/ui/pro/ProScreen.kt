package com.bumustudios.dualcam.ui.pro

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.BuildConfig
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.billing.Connection
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.billing.ProGate
import com.bumustudios.dualcam.billing.ProMessage
import com.bumustudios.dualcam.camera.DeviceCaps
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.camera.BrandMark
import com.bumustudios.dualcam.ui.camera.GlassIconButton
import com.bumustudios.dualcam.ui.findActivity
import com.bumustudios.dualcam.ui.theme.DuoBg
import com.bumustudios.dualcam.ui.theme.DuoLime
import com.bumustudios.dualcam.ui.theme.DuoMuted
import com.bumustudios.dualcam.ui.theme.DuoSurface

/** One Pro tool. [short]: the one line on its tile (the four main tools); the others are rows. [needsLiveDual]: only phones that run both cameras at once can use it. */
data class ProItem(val title: Int, val body: Int, val needsLiveDual: Boolean, val short: Int? = null, val icon: ImageVector? = null)

/** Everything Duovue Pro unlocks, in the order the Pro screen shows it. New Pro features add their row here. */
val ProCatalog: List<ProItem> = listOf(
    ProItem(R.string.pro_f_two_files, R.string.pro_f_two_files_body, needsLiveDual = true, short = R.string.pro_s_files, icon = Icons.Rounded.FilterNone),
    ProItem(R.string.pro_f_prompter, R.string.pro_f_prompter_body, needsLiveDual = false, short = R.string.pro_s_prompter, icon = Icons.AutoMirrored.Rounded.Notes),
    ProItem(R.string.pro_f_covers, R.string.pro_f_covers_body, needsLiveDual = false, short = R.string.pro_s_covers, icon = Icons.Rounded.BlurOn),
    ProItem(R.string.pro_f_studio, R.string.pro_f_studio_body, needsLiveDual = false, short = R.string.pro_s_studio, icon = Icons.Rounded.ContentCut),
    ProItem(R.string.pro_f_reaction, R.string.pro_f_reaction_body, needsLiveDual = false),
    ProItem(R.string.pro_f_timelapse, R.string.pro_f_timelapse_body, needsLiveDual = false),
    ProItem(R.string.pro_f_audio, R.string.pro_f_audio_body, needsLiveDual = false),
    ProItem(R.string.pro_f_quality, R.string.pro_f_quality_body, needsLiveDual = false),
    ProItem(R.string.pro_f_looks, R.string.pro_f_looks_body, needsLiveDual = false),
)

/**
 * The Pro screen, the only place that sells. Calm by rule (PRO-PLAN.md 3): no countdown, no discount, no "limited" wording. A
 * picture, one sentence, the real price from Play, four tiles with one line each, the other tools as rows, what stays free,
 * and Restore. The full text of a tool opens with a tap on it. Back returns to exactly where the user was.
 */
@Composable
fun ProScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val billing = remember { Pro.get(ctx) }
    val state by billing.state.collectAsState()
    val freeUsed by Prefs.get(ctx).freeProSavesUsed.collectAsState()
    val liveDual = DeviceCaps.liveDual
    val snackbar = remember { SnackbarHostState() }
    var open by remember { mutableStateOf<ProItem?>(null) }
    LaunchedEffect(Unit) { Pro.shownThisSession = true; billing.refresh() }
    val messages = mapOf(
        ProMessage.PURCHASED to stringResource(R.string.pro_msg_purchased),
        ProMessage.PENDING to stringResource(R.string.pro_msg_pending),
        ProMessage.CANCELLED to stringResource(R.string.pro_msg_cancelled),
        ProMessage.RESTORED to stringResource(R.string.pro_msg_restored),
        ProMessage.NOTHING_TO_RESTORE to stringResource(R.string.pro_msg_nothing),
        ProMessage.UNAVAILABLE to stringResource(R.string.pro_msg_unavailable),
        ProMessage.ERROR to stringResource(R.string.pro_msg_error),
    )
    LaunchedEffect(state.message) {
        val m = state.message ?: return@LaunchedEffect
        billing.consumeMessage()
        snackbar.showSnackbar(messages.getValue(m))
    }

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(DuoBg)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding().testTag("pro_screen"), horizontalAlignment = Alignment.CenterHorizontally) {
            // the same sample picture as on the first screen; decoration here, so a screen reader starts with the title
            // turned round in a right-to-left language, so the back button does not sit on the person
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            Box(Modifier.fillMaxWidth().height(290.dp)) {
                Image(painterResource(R.drawable.first_run), null, contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.48f), modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (rtl) -1f else 1f })
                Box(Modifier.fillMaxWidth().height(96.dp).background(Brush.verticalGradient(listOf(Color(0x80000000), Color.Transparent))))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(Color.Transparent, DuoBg))))
            }
            Column(Modifier.widthIn(max = 560.dp).padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandMark(34.dp, ground = DuoBg)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.pro_title), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
                }
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.pro_lead), style = MaterialTheme.typography.bodyLarge, color = DuoMuted)
                Spacer(Modifier.height(16.dp))
                when {
                    !BuildConfig.PLAY_BILLING -> StatusLine(stringResource(R.string.pro_all_included))
                    state.owned -> StatusLine(stringResource(R.string.pro_owned))
                    state.pending -> StatusLine(stringResource(R.string.pro_pending))
                }
                if (BuildConfig.PLAY_BILLING && !state.owned) {
                    val price = state.price
                    Button(
                        onClick = { ctx.findActivity()?.let(billing::buy) },
                        enabled = price != null && !state.pending,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("pro_buy"),
                    ) {
                        Text(if (price != null) stringResource(R.string.pro_buy, price) else stringResource(if (state.connection == Connection.UNAVAILABLE) R.string.pro_price_unavailable else R.string.pro_price_loading), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    }
                    Text(stringResource(R.string.pro_first_free, ProGate.FREE_PRO_SAVES, ProGate.freeLeft(freeUsed)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 10.dp).fillMaxWidth(), textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(18.dp))
                // the four main tools: an icon, a name, one line, and whether it works on this phone (a quiet fact, not a warning)
                for (pair in ProCatalog.filter { it.short != null }.chunked(2)) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (item in pair) {
                            val works = !item.needsLiveDual || liveDual != false
                            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(22.dp)).background(DuoSurface).clickable(role = Role.Button) { open = item }.padding(14.dp).semantics(mergeDescendants = true) {}) {
                                Icon(item.icon!!, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(stringResource(item.title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(2.dp))
                                Text(stringResource(item.short!!), style = MaterialTheme.typography.bodySmall, color = DuoMuted)
                                Spacer(Modifier.weight(1f).heightIn(min = 8.dp))
                                Text(stringResource(if (works) R.string.pro_works_here else R.string.pro_needs_live), style = MaterialTheme.typography.labelSmall, color = if (works) DuoLime else DuoMuted, modifier = Modifier.padding(top = 8.dp))
                            }
                        }
                    }
                }
                Text(stringResource(R.string.pro_also), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp).semantics { heading() })
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(DuoSurface)) {
                    for (item in ProCatalog.filter { it.short == null }) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = item }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(item.title), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DuoMuted)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.pro_free_stays), style = MaterialTheme.typography.bodyMedium, color = DuoMuted)
                if (BuildConfig.PLAY_BILLING) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { billing.refresh(userAsked = true) }, enabled = !state.restoring, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pro_restore")) {
                        Text(stringResource(R.string.pro_restore))
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.pro_payment_note), style = MaterialTheme.typography.bodySmall, color = DuoMuted)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
        // once the picture has moved away, a plain bar keeps the page from running under the clock and the back button
        Box(Modifier.fillMaxWidth().graphicsLayer { alpha = (scroll.value / 160.dp.toPx()).coerceIn(0f, 1f) }.background(DuoBg).statusBarsPadding().height(56.dp))
        GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), Modifier.statusBarsPadding().padding(start = 8.dp, top = 4.dp).semantics { traversalIndex = -1f }, onClick = onBack)
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
    open?.let { item ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(stringResource(item.title)) },
            text = { Text(stringResource(item.body)) },
            confirmButton = { TextButton(onClick = { open = null }) { Text(stringResource(R.string.close)) } },
        )
    }
}

@Composable
private fun StatusLine(text: String) {
    Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start) {
        Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}
