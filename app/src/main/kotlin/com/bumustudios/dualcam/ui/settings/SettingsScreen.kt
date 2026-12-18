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
import com.bumustudios.dualcam.ui.components.AppBottomNav
import com.bumustudios.dualcam.ui.components.Segmented
import com.bumustudios.dualcam.ui.findActivity
import com.bumustudios.dualcam.ui.openUrl

private const val PRIVACY_POLICY_URL = "https://bumustudios.github.io/duovue/privacy/"
private const val FEEDBACK_ADDRESS = "bumustudios@gmail.com"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onNavigate: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val language by prefs.language.collectAsState()
    val hd by prefs.hd.collectAsState()
    val mirrorSaved by prefs.mirrorSaved.collectAsState()
    val simulate by prefs.simulateDual.collectAsState()
    var languageDialog by remember { mutableStateOf(false) }
    var licenses by remember { mutableStateOf(false) }
    val feedbackSubject = stringResource(R.string.set_feedback_subject)

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(stringResource(R.string.set_title)) }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)) },
        bottomBar = {
            Column(modifier = Modifier.navigationBarsPadding()) {
                AppBottomNav(currentRoute = Routes.SETTINGS, onNavigate = onNavigate)
            }
        },
    ) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState())) {
            ProEntryRow { onNavigate(Routes.PRO) }
            HorizontalDivider()
            Row(Icons.Rounded.PhoneAndroid, R.string.support_title) { onNavigate(Routes.SUPPORT) }
            HorizontalDivider()
            ListItem(
                modifier = Modifier.clickable { languageDialog = true },
                leadingContent = { Icon(Icons.Rounded.Language, null) },
                headlineContent = { Text(stringResource(R.string.set_language)) },
                supportingContent = { Text(if (AppLanguage.of(language) == AppLanguage.SYSTEM) stringResource(R.string.set_language_system) else AppLanguage.of(language).nativeName) },
                trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            )
            HorizontalDivider()

            Group(R.string.set_capture)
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
            SoundSection { onNavigate(Routes.PRO) }
            HorizontalDivider()
            PrompterSection { onNavigate(Routes.PRO) }
            HorizontalDivider()
            QualitySection { onNavigate(Routes.PRO) }
            HorizontalDivider()
            LookSection { onNavigate(Routes.PRO) }
            HorizontalDivider()
            if (BuildConfig.DEBUG) {
                ListItem(
                    modifier = Modifier.clickable { prefs.setSimulateDual(!simulate) },
                    headlineContent = { Text("Simulate dual camera (debug)") },
                    supportingContent = { Text("Feeds the compositor from one camera twice. Debug builds only.") },
                    trailingContent = { androidx.compose.material3.Switch(checked = simulate, onCheckedChange = { prefs.setSimulateDual(it) }) },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                )
            }
            HorizontalDivider()

            Group(R.string.set_about_group)
            Row(Icons.Rounded.Policy, R.string.set_privacy_policy) { openUrl(context, PRIVACY_POLICY_URL) }
            Row(Icons.Rounded.Description, R.string.about_licenses) { licenses = true }
            Row(Icons.Rounded.Email, R.string.set_feedback) {
                val i = Intent(Intent.ACTION_SENDTO, "mailto:$FEEDBACK_ADDRESS".toUri()).putExtra(Intent.EXTRA_SUBJECT, "$feedbackSubject ${BuildConfig.VERSION_NAME}")
                runCatching { context.startActivity(i) }
            }
            Row(Icons.Rounded.PhoneAndroid, R.string.set_report) { sendPhoneReport(context, FEEDBACK_ADDRESS) }
            Row(Icons.Rounded.Info, R.string.set_about_app) { onNavigate(Routes.ABOUT) }
            androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 24.dp))
        }
    }

    if (languageDialog) {
        AlertDialog(
            onDismissRequest = { languageDialog = false },
            title = { Text(stringResource(R.string.set_language)) },
            text = {
                Column {
                    for (l in AppLanguage.entries) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.fillMaxWidth().selectable(selected = AppLanguage.of(language) == l, role = Role.RadioButton) { prefs.setLanguage(l.tag); languageDialog = false }.padding(vertical = 4.dp),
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
    if (licenses) LicensesDialog(onDismiss = { licenses = false })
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
