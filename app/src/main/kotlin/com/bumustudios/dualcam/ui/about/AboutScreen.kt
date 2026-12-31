package com.bumustudios.dualcam.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.BuildConfig
import com.bumustudios.dualcam.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit, modifier: Modifier = Modifier, onMoreApps: (() -> Unit)? = null) {
    var licenses by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        Column(
            Modifier.padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            com.bumustudios.dualcam.ui.camera.BrandMark(72.dp)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME.removeSuffix("-debug")), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.about_body), style = MaterialTheme.typography.bodyMedium)
            Card(R.string.about_privacy_title, R.string.about_privacy, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface)
            Card(R.string.about_limits_title, R.string.about_limits, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface)
            OutlinedButton(onClick = { licenses = true }, shape = RoundedCornerShape(14.dp)) { Text(stringResource(R.string.about_licenses)) }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val subject = stringResource(R.string.set_feedback_subject)
            OutlinedButton(onClick = { com.bumustudios.dualcam.ui.openUrl(ctx, SOURCE_URL) }, shape = RoundedCornerShape(14.dp)) { Text(stringResource(R.string.about_source)) }
            OutlinedButton(onClick = {
                val i = android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + com.bumustudios.dualcam.ui.settings.FEEDBACK_ADDRESS)).putExtra(android.content.Intent.EXTRA_SUBJECT, subject + " " + BuildConfig.VERSION_NAME)
                runCatching { ctx.startActivity(i) }
            }, shape = RoundedCornerShape(14.dp)) { Text(stringResource(R.string.set_feedback)) }
            // the studio's other apps: one row here, not a tab of the camera; only where the app comes from a store
            if (onMoreApps != null && BuildConfig.PLAY_BILLING) OutlinedButton(onClick = onMoreApps, shape = RoundedCornerShape(14.dp)) { Text(stringResource(R.string.about_more_apps)) }
            Text(stringResource(R.string.about_studio), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
        }
    }
    if (licenses) LicensesDialog(onDismiss = { licenses = false })
}

@Composable
private fun Card(title: Int, body: Int, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(16.dp), color = container, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = content)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = content)
        }
    }
}

/** The public source of the app (GPL-3.0). */
const val SOURCE_URL = "https://github.com/bumustudios-dev/Duovue"
