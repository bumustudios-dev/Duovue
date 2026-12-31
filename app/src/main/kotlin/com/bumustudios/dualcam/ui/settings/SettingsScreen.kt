package com.bumustudios.dualcam.ui.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.bumustudios.dualcam.BuildConfig
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.data.AppLanguage
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.Routes
import com.bumustudios.dualcam.ui.about.LicensesDialog
import com.bumustudios.dualcam.ui.components.Segmented
import com.bumustudios.dualcam.ui.findActivity
import com.bumustudios.dualcam.ui.openUrl

private const val PRIVACY_POLICY_URL = "https://bumustudios.github.io/duovue/privacy/"
internal const val FEEDBACK_ADDRESS = "bumustudios@gmail.com"

/** The pages behind the settings rows. */
private enum class Page { HUB, CAPTURE, SOUND, LOOK, DAYS, PRIVACY }

/**
 * Settings: eight rows in three cards, each with its current value in plain words, each opening one short page. 2.0 was one
 * endless list. The Pro tools keep their places inside the pages, with the Pro mark and the free saves left.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onNavigate: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val language by prefs.language.collectAsState()
    val hd by prefs.hd.collectAsState()
    val mirrorSaved by prefs.mirrorSaved.collectAsState()
    val simulate by prefs.simulateDual.collectAsState()
    val reminderOn by prefs.reminderOn.collectAsState()
    val capture by prefs.capture.collectAsState()
    val freeUsed by prefs.freeProSavesUsed.collectAsState()
    val pro by com.bumustudios.dualcam.billing.Pro.get(context).state.collectAsState()
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Page.HUB) }
    var languageDialog by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = page != Page.HUB) { page = Page.HUB }
    val title = when (page) {
        Page.HUB -> R.string.set_title; Page.CAPTURE -> R.string.set_capture_row; Page.SOUND -> R.string.set_sound_row
        Page.LOOK -> R.string.set_look_row; Page.DAYS -> R.string.set_days_row; Page.PRIVACY -> R.string.set_privacy_row
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title), style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = { IconButton(onClick = { if (page == Page.HUB) onBack() else page = Page.HUB }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            when (page) {
                Page.HUB -> Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    // Duovue Pro: one card, what it costs in words, the free saves that are left
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)).background(com.bumustudios.dualcam.ui.theme.DuoSurface)
                            .border(1.dp, com.bumustudios.dualcam.ui.theme.DuoLime.copy(alpha = 0.35f), androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
                            .clickable(role = Role.Button) { onNavigate(Routes.PRO) }.padding(14.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        com.bumustudios.dualcam.ui.camera.BrandMark(38.dp, ground = com.bumustudios.dualcam.ui.theme.DuoSurface)
                        androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.pro_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                when { !BuildConfig.PLAY_BILLING -> stringResource(R.string.pro_all_included); pro.owned -> stringResource(R.string.pro_owned)
                                    else -> stringResource(R.string.set_pro_sub, com.bumustudios.dualcam.billing.ProGate.freeLeft(freeUsed)) },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HubCard {
                        HubRow(Icons.Rounded.PhotoCamera, R.string.set_capture_row, (if (hd) "1080p" else "720p") + " · " + stringResource(if (mirrorSaved) R.string.set_mirror_now_on else R.string.set_mirror_now_off)) { page = Page.CAPTURE }
                        HubRow(Icons.Rounded.GraphicEq, R.string.set_sound_row, if (capture.audio.stereo) stringResource(R.string.set_stereo) else stringResource(R.string.set_mic)) { page = Page.SOUND }
                        HubRow(Icons.Rounded.Style, R.string.set_look_row, null) { page = Page.LOOK }
                        HubRow(Icons.Rounded.CalendarMonth, R.string.set_days_row, stringResource(R.string.reminder_title) + ": " + stringResource(if (reminderOn) R.string.cd_on else R.string.cd_off), last = true) { page = Page.DAYS }
                    }
                    HubCard {
                        val live = com.bumustudios.dualcam.camera.DeviceCaps.liveDual
                        HubRow(Icons.Rounded.PhoneAndroid, R.string.support_title, when (live) { true -> stringResource(R.string.set_this_phone_live); false -> stringResource(R.string.chip_two_shots); null -> null }) { onNavigate(Routes.SUPPORT) }
                        HubRow(Icons.Rounded.Language, R.string.set_language, if (AppLanguage.of(language) == AppLanguage.SYSTEM) stringResource(R.string.set_language_system) else AppLanguage.of(language).nativeName) { languageDialog = true }
                        HubRow(Icons.Rounded.Policy, R.string.set_privacy_row, stringResource(R.string.set_privacy_sub), last = true) { page = Page.PRIVACY }
                    }
                    HubCard {
                        HubRow(Icons.Rounded.Info, R.string.set_about_app, stringResource(R.string.set_about_sub, BuildConfig.VERSION_NAME.removeSuffix("-debug")), last = true) { onNavigate(Routes.ABOUT) }
                    }
                }
                Page.CAPTURE -> {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(stringResource(R.string.set_video_quality), style = MaterialTheme.typography.titleSmall)
                        Segmented(listOf("720p", "1080p"), if (hd) 1 else 0) { prefs.setHd(it == 1) }
                        Text(stringResource(R.string.set_video_quality_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                    ListItem(
                        modifier = Modifier.clickable { prefs.setMirrorSaved(!mirrorSaved) },
                        headlineContent = { Text(stringResource(R.string.set_mirror)) },
                        supportingContent = { Text(stringResource(R.string.set_mirror_body)) },
                        trailingContent = { androidx.compose.material3.Switch(checked = mirrorSaved, onCheckedChange = { prefs.setMirrorSaved(it) }) },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                    VolumeKeyRow()
                    HorizontalDivider()
                    FilesSection { onNavigate(Routes.PRO) }
                    HorizontalDivider()
                    QualitySection { onNavigate(Routes.PRO) }
                    HorizontalDivider()
                    PrompterSection { onNavigate(Routes.PRO) }
                    if (BuildConfig.DEBUG) {
                        HorizontalDivider()
                        ListItem(
                            modifier = Modifier.clickable { prefs.setSimulateDual(!simulate) },
                            headlineContent = { Text("Simulate dual camera (debug)") },
                            supportingContent = { Text("Feeds the compositor from one camera twice. Debug builds only.") },
                            trailingContent = { androidx.compose.material3.Switch(checked = simulate, onCheckedChange = { prefs.setSimulateDual(it) }) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                }
                Page.SOUND -> SoundSection { onNavigate(Routes.PRO) }
                Page.LOOK -> LookSection { onNavigate(Routes.PRO) }
                Page.DAYS -> Column(Modifier.padding(horizontal = 16.dp)) { com.bumustudios.dualcam.ui.gallery.ReminderRow(prefs) }
                Page.PRIVACY -> Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.set_privacy_body), style = MaterialTheme.typography.bodyLarge)
                    HubCard { HubRow(Icons.Rounded.Policy, R.string.set_privacy_policy, null, last = true) { openUrl(context, PRIVACY_POLICY_URL) } }
                }
            }
        }
    }

    if (languageDialog) {
        AlertDialog(
            onDismissRequest = { languageDialog = false },
            title = { Text(stringResource(R.string.set_language)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (l in AppLanguage.entries) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.fillMaxWidth().selectable(selected = AppLanguage.of(language) == l, role = Role.RadioButton) { prefs.setLanguage(l.tag); languageDialog = false }.padding(vertical = 10.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = AppLanguage.of(language) == l, onClick = null)
                            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 12.dp))
                            Text(if (l == AppLanguage.SYSTEM) stringResource(R.string.set_language_system) else l.nativeName)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { languageDialog = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}

@Composable
private fun HubCard(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)).background(com.bumustudios.dualcam.ui.theme.DuoSurface)) { content() }
}

/** One row of the hub: a lime sign, the name, the current value in words, and the way in. */
@Composable
internal fun HubRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: Int, value: String?, last: Boolean = false, onClick: () -> Unit) {
    Column {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick, role = Role.Button).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = com.bumustudios.dualcam.ui.theme.DuoLime)
            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                if (value != null) Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = com.bumustudios.dualcam.ui.theme.DuoOutline)
        }
        if (!last) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 54.dp))
    }
}

@Composable
private fun Group(title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun Row(icon: androidx.compose.ui.graphics.vector.ImageVector, title: Int, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(stringResource(title)) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    )
}
