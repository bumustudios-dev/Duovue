package com.bumustudios.dualcam.ui.tools

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.bumustudios.dualcam.BuildConfig
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.ui.Routes

/**
 * The studio's other apps, one card each, so someone who came for one job finds the next one.
 *
 * The same list ships in every app of the family (owner, 2026-11-09): this app's own entry is
 * dropped at runtime, so the file can be copied across unchanged apart from the package. A card opens
 * the app when it is installed and its Play page otherwise. Duovue 2.0 adds no referrer or other
 * tracking parameter to the Play links: the Play app is opened with the bare package id.
 *
 * Ported from PaperLite and DocLeaf (2026-11-13). Unlike PaperLite this screen carries no banner: the
 * owner wants the cross-promotion free of ads, so the bottom bar sits alone above the gesture area.
 */
internal data class SiblingApp(
    val packageName: String,
    val name: String,
    val bodyRes: Int,
    val iconRes: Int,
)

internal val PdfFamily = listOf(
    SiblingApp("com.bumustudios.imgtopdf", "ImageToPdf", R.string.tools_imagetopdf_body, R.drawable.sibling_imagetopdf),
    SiblingApp("com.bumustudios.pdfpages", "PdfPages", R.string.tools_pdfpages_body, R.drawable.sibling_pdfpages),
    SiblingApp("com.bumustudios.paperlite", "PaperLite", R.string.tools_paperlite_body, R.drawable.sibling_paperlite),
    SiblingApp("com.bumustudios.docleaf", "DocLeaf", R.string.tools_docleaf_body, R.drawable.sibling_docleaf),
    SiblingApp("com.bumustudios.textleaf", "TextLeaf", R.string.tools_textleaf_body, R.drawable.sibling_textleaf),
)

/** The family without the app it runs in. */
internal fun siblingsOf(selfPackage: String): List<SiblingApp> = PdfFamily.filter { it.packageName != selfPackage }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(onNavigate: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val self = BuildConfig.APPLICATION_ID.removeSuffix(".debug")
    val apps = remember(self) { siblingsOf(self) }

    // Re-read installed state each time the tab comes back into view: the user may have just
    // installed one of them from Play.
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) { refresh++ }
    }
    val installed = remember(refresh) { apps.associate { it.packageName to isInstalled(context, it.packageName) } }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tools_title), style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = { androidx.compose.material3.IconButton(onClick = { onNavigate(Routes.ABOUT) }) { androidx.compose.material3.Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") {
                Text(
                    stringResource(R.string.tools_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(apps, key = { it.packageName }) { app ->
                SiblingCard(
                    app = app,
                    installed = installed[app.packageName] == true,
                    onClick = { open(context, app.packageName, installed[app.packageName] == true) },
                )
            }
        }
    }
}

@Composable
private fun SiblingCard(app: SiblingApp, installed: Boolean, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(app.iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)),
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(app.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(app.bodyRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            if (installed) {
                FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.tools_open))
                }
            } else {
                OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.tools_get))
                }
            }
        }
    }
}

private fun isInstalled(context: Context, pkg: String): Boolean =
    context.packageManager.getLaunchIntentForPackage(pkg) != null

private fun open(context: Context, pkg: String, installed: Boolean) {
    if (installed) {
        context.packageManager.getLaunchIntentForPackage(pkg)?.let {
            runCatching { context.startActivity(it) }
            return
        }
    }
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(market)
    } catch (e: ActivityNotFoundException) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
