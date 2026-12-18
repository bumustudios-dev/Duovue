package com.bumustudios.dualcam.ui.pro

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.BuildConfig
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.billing.Connection
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.billing.ProGate
import com.bumustudios.dualcam.billing.ProMessage
import com.bumustudios.dualcam.camera.DeviceCaps
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.findActivity

/** One Pro feature as the Pro screen lists it. [needsLiveDual]: only phones that run both cameras at once can use it. */
data class ProItem(val title: Int, val body: Int, val needsLiveDual: Boolean)

/** Everything Duovue Pro unlocks, in the order the Pro screen shows it. New Pro features add their row here. */
val ProCatalog: List<ProItem> = listOf(
    ProItem(R.string.pro_f_two_files, R.string.pro_f_two_files_body, needsLiveDual = true),
    ProItem(R.string.pro_f_audio, R.string.pro_f_audio_body, needsLiveDual = false),
    ProItem(R.string.pro_f_prompter, R.string.pro_f_prompter_body, needsLiveDual = false),
    ProItem(R.string.pro_f_timelapse, R.string.pro_f_timelapse_body, needsLiveDual = false),
    ProItem(R.string.pro_f_covers, R.string.pro_f_covers_body, needsLiveDual = false),
    ProItem(R.string.pro_f_quality, R.string.pro_f_quality_body, needsLiveDual = false),
    ProItem(R.string.pro_f_looks, R.string.pro_f_looks_body, needsLiveDual = false),
    ProItem(R.string.pro_f_studio, R.string.pro_f_studio_body, needsLiveDual = false),
    ProItem(R.string.pro_f_reaction, R.string.pro_f_reaction_body, needsLiveDual = false),
)

/**
 * The Pro screen, the only place that sells. Calm by rule (PRO-PLAN.md 3): no countdown, no discount, no "limited" wording. It
 * lists every Pro feature with whether it works on this phone, the real price from Play, "One-time purchase. No subscription.",
 * and Restore. Opened from the Settings row or a "Pro" tag; Back returns to exactly where the user was.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val billing = remember { Pro.get(ctx) }
    val state by billing.state.collectAsState()
    val freeUsed by Prefs.get(ctx).freeProSavesUsed.collectAsState()
    val liveDual = DeviceCaps.liveDual
    val snackbar = remember { SnackbarHostState() }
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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pro_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).testTag("pro_screen")) {
            Text(stringResource(R.string.pro_intro), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(16.dp))
            when {
                !BuildConfig.PLAY_BILLING -> StatusLine(stringResource(R.string.pro_all_included))
                state.owned -> StatusLine(stringResource(R.string.pro_owned))
                state.pending -> StatusLine(stringResource(R.string.pro_pending))
            }
            if (liveDual == false) {
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.pro_phone_not_live), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
            for (item in ProCatalog) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(stringResource(item.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Text(stringResource(item.body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val works = !item.needsLiveDual || liveDual != false
                Text(
                    stringResource(if (works) R.string.pro_works_here else R.string.pro_needs_live),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (works) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(stringResource(R.string.pro_free_stays), style = MaterialTheme.typography.bodyMedium)
            if (BuildConfig.PLAY_BILLING && !state.owned) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.pro_free_saves, ProGate.freeLeft(freeUsed), ProGate.FREE_PRO_SAVES), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(20.dp))
                val price = state.price
                Button(
                    onClick = { ctx.findActivity()?.let(billing::buy) },
                    enabled = price != null && !state.pending,
                    modifier = Modifier.fillMaxWidth().testTag("pro_buy"),
                ) {
                    Text(if (price != null) stringResource(R.string.pro_buy, price) else stringResource(if (state.connection == Connection.UNAVAILABLE) R.string.pro_price_unavailable else R.string.pro_price_loading))
                }
                Text(stringResource(R.string.pro_one_time), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp).align(Alignment.CenterHorizontally))
            }
            if (BuildConfig.PLAY_BILLING) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { billing.refresh(userAsked = true) }, enabled = !state.restoring, modifier = Modifier.fillMaxWidth().testTag("pro_restore")) {
                    Text(stringResource(R.string.pro_restore))
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.pro_payment_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(24.dp))
        }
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
