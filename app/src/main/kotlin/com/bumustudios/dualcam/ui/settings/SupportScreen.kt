package com.bumustudios.dualcam.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.ConcurrentSupport
import com.bumustudios.dualcam.camera.DualRecorder
import com.bumustudios.dualcam.camera.DualSupport
import com.bumustudios.dualcam.camera.UnsupportedReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the "Does my phone support it?" screen found, all read on the phone, offline. */
data class SupportReport(
    val support: DualSupport,
    val androidVersion: String,
    val model: String,
    val featureFlag: Boolean,
    val cameras: String,
    val pairs: Int,
    val encoderInstances: Int,
)

/** Runs the same probe as the camera screen, plus a few facts that explain its answer. Needs the camera permission for the full check. */
fun buildSupportReport(ctx: Context): SupportReport {
    val cm = ctx.getSystemService(CameraManager::class.java)
    val ids = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
    val facings = ids.mapNotNull { id ->
        when (runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) }.getOrNull()) {
            CameraCharacteristics.LENS_FACING_BACK -> "back"; CameraCharacteristics.LENS_FACING_FRONT -> "front"; CameraCharacteristics.LENS_FACING_EXTERNAL -> "external"; else -> null
        }
    }
    val pairs = if (Build.VERSION.SDK_INT >= 30) runCatching { cm.concurrentCameraIds.size }.getOrDefault(0) else 0
    return SupportReport(
        support = ConcurrentSupport.probe(ctx),
        androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        model = "${Build.MANUFACTURER} ${Build.MODEL}",
        featureFlag = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT),
        cameras = facings.groupingBy { it }.eachCount().entries.joinToString { "${it.value} ${it.key}" },
        pairs = pairs,
        encoderInstances = DualRecorder.encoderLimits().first,
    )
}

/** "Does my phone support it?": the dual-camera check in plain words, with the facts behind it. Nothing leaves the phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var report by remember { mutableStateOf<SupportReport?>(null) }
    LaunchedEffect(Unit) { report = withContext(Dispatchers.Default) { buildSupportReport(ctx) } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.support_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).testTag("support_screen")) {
            val r = report
            if (r == null) { Text(stringResource(R.string.support_checking)); return@Column }
            val live = r.support is DualSupport.Supported
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (live) Icons.Rounded.CheckCircle else Icons.Rounded.Info, null, tint = if (live) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(if (live) R.string.support_yes else R.string.support_no), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(explanation(r.support)), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Fact(R.string.support_phone, r.model)
            Fact(R.string.support_android, r.androidVersion)
            Fact(R.string.support_cameras, r.cameras.ifEmpty { "0" })
            Fact(R.string.support_pairs, r.pairs.toString())
            Fact(R.string.support_flag, stringResource(if (r.featureFlag) R.string.support_fact_yes else R.string.support_fact_no))
            Fact(R.string.support_fullhd, stringResource(if ((r.support as? DualSupport.Supported)?.fullHd == true) R.string.support_fact_yes else R.string.support_fact_no))
            Fact(R.string.support_encoders, r.encoderInstances.toString())
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.support_offline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun explanation(s: DualSupport): Int = when (s) {
    is DualSupport.Supported -> R.string.support_why_yes
    is DualSupport.Unsupported -> when (s.reason) {
        UnsupportedReason.OLD_ANDROID -> R.string.support_why_old
        UnsupportedReason.NO_CAMERAS -> R.string.support_why_cameras
        UnsupportedReason.NO_PAIR -> R.string.support_why_pair
        UnsupportedReason.SESSION_REJECTED -> R.string.support_why_session
        UnsupportedReason.WATCHDOG, UnsupportedReason.OPEN_FAILED -> R.string.support_why_open
    }
    DualSupport.Checking -> R.string.support_checking
}

@Composable
private fun Fact(label: Int, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
