package com.bumustudios.dualcam.ui.settings

import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.CameraFacts
import com.bumustudios.dualcam.camera.ConcurrentSupport
import com.bumustudios.dualcam.camera.DeviceCaps
import com.bumustudios.dualcam.camera.DualRecorder
import com.bumustudios.dualcam.camera.DualSupport
import com.bumustudios.dualcam.camera.TrialPolicy
import com.bumustudios.dualcam.camera.TrialRecord
import com.bumustudios.dualcam.camera.TrialState
import com.bumustudios.dualcam.camera.UnsupportedReason
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.theme.DuoInk
import com.bumustudios.dualcam.ui.theme.DuoLime
import com.bumustudios.dualcam.ui.theme.DuoMuted
import com.bumustudios.dualcam.ui.theme.DuoOutline
import com.bumustudios.dualcam.ui.theme.DuoSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the "This phone" screen found, all read on the phone, offline. */
data class SupportReport(
    /** The probe's answer lifted by a passed trial: what the camera screen works with. */
    val support: DualSupport,
    val facts: CameraFacts,
    val trial: TrialRecord,
    val androidVersion: String,
    val model: String,
    val encoderInstances: Int,
)

/** Runs the same probe as the camera screen, plus the facts that explain its answer. Needs the camera permission for the full check. */
fun buildSupportReport(ctx: Context): SupportReport {
    val trial = TrialPolicy.atStart(Prefs.get(ctx).trial, Build.FINGERPRINT)
    return SupportReport(
        support = TrialPolicy.effective(ConcurrentSupport.probe(ctx), trial),
        facts = ConcurrentSupport.facts(ctx),
        trial = trial,
        androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        model = "${Build.MANUFACTURER} ${Build.MODEL}",
        encoderInstances = DualRecorder.encoderLimits().first,
    )
}

/**
 * "This phone": what the phone itself says about its two cameras, in plain words, and what Duovue does with it. Only what
 * was read or tried on this phone is stated. A phone that does not list the cameras as a pair gets an honest test instead
 * of a verdict: "Try both cameras now" (Android 11 and newer). Nothing leaves the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportScreen(onBack: () -> Unit, onTry: () -> Unit = onBack) {
    val ctx = LocalContext.current
    var report by remember { mutableStateOf<SupportReport?>(null) }
    LaunchedEffect(Unit) { report = withContext(Dispatchers.Default) { buildSupportReport(ctx) } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.support_title), style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).testTag("support_screen")) {
            val r = report
            if (r == null) { Text(stringResource(R.string.support_checking), color = DuoMuted); return@Column }
            val s = r.support
            val live = s is DualSupport.Supported
            val canTry = s is DualSupport.Unsupported && s.canTry && Build.VERSION.SDK_INT >= 30
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(DuoSurface).padding(horizontal = 16.dp, vertical = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (live) DuoLime else Color.White))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (live) R.string.chip_live_plain else R.string.chip_two_shots), style = MaterialTheme.typography.labelMedium, color = DuoMuted)
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(if (live) R.string.phone_live_title else R.string.phone_two_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(8.dp))
                Text(stringResource(explanation(s)), style = MaterialTheme.typography.bodyMedium, color = DuoMuted)
                // a capable phone whose cameras did not start in this visit: said as what it is, an interruption
                if (live && DeviceCaps.lastError?.startsWith("live dual start") == true) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.phone_paused), style = MaterialTheme.typography.bodyMedium, color = DuoMuted)
                }
                if (canTry) {
                    val note = when (r.trial.state) { TrialState.FAILED -> R.string.phone_try_failed; TrialState.CRASHED -> R.string.phone_try_crashed; else -> null }
                    if (note != null) { Spacer(Modifier.height(8.dp)); Text(stringResource(note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) }
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(DuoLime)
                            .clickable(role = Role.Button) { Prefs.get(ctx).trialRequested = true; onTry() }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("try_both"),
                        contentAlignment = Alignment.Center,
                    ) { Text(stringResource(R.string.phone_try), color = DuoInk, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.phone_try_note), style = MaterialTheme.typography.bodySmall, color = DuoMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(8.dp))
            Fact(R.string.support_phone, r.model)
            Fact(R.string.support_android, r.androidVersion)
            Fact(R.string.support_cameras, "${r.facts.frontCount} ${stringResource(R.string.phone_front)}, ${r.facts.backCount} ${stringResource(R.string.phone_back)}")
            Fact(R.string.phone_pair, stringResource(if (r.facts.listedPair != null) R.string.support_fact_yes else R.string.support_fact_no), good = r.facts.listedPair != null)
            if (r.facts.listedPair == null && Build.VERSION.SDK_INT >= 30 && r.facts.backId != null && r.facts.frontId != null) {
                Fact(R.string.phone_tried, stringResource(when (r.trial.state) { TrialState.OK -> R.string.phone_worked; TrialState.FAILED -> R.string.phone_not_worked; else -> R.string.phone_not_yet }), good = r.trial.state == TrialState.OK)
            }
            (s as? DualSupport.Supported)?.stream?.let { Fact(R.string.phone_stream, "${it.width} × ${it.height}") }
            Fact(R.string.support_encoders, r.encoderInstances.toString())
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.support_offline), style = MaterialTheme.typography.bodySmall, color = DuoMuted)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).border(1.5.dp, DuoOutline, RoundedCornerShape(24.dp))
                    .clickable(role = Role.Button) { sendPhoneReport(ctx, FEEDBACK_ADDRESS) }.padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.phone_report), color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** The sentence under the title. Each one states only what the probe or the person's own trial found. */
private fun explanation(s: DualSupport): Int = when (s) {
    is DualSupport.Supported -> if (s.direct) R.string.phone_tried_body else R.string.phone_live_body
    is DualSupport.Unsupported -> when {
        !s.hasBack || !s.hasFront || s.reason == UnsupportedReason.NO_CAMERAS -> R.string.phone_one_body
        s.reason == UnsupportedReason.OLD_ANDROID -> R.string.phone_old_body
        else -> R.string.phone_two_body
    }
    DualSupport.Checking -> R.string.support_checking
}

@Composable
private fun Fact(label: Int, value: String, good: Boolean? = null) {
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 11.dp).semantics(mergeDescendants = true) {}) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, color = DuoMuted, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(16.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = if (good == true) DuoLime else MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.End)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
