package com.bumustudios.dualcam.ui.settings

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.bumustudios.dualcam.BuildConfig
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.billing.ProGate
import com.bumustudios.dualcam.camera.AudioDsp
import com.bumustudios.dualcam.camera.DeviceCaps
import com.bumustudios.dualcam.camera.FileMode
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.camera.ProTag

private val Clear = Color.Transparent

/** The one permanent entry to the Pro screen: "Duovue Pro", with the state in one line. */
@Composable
fun ProEntryRow(onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val state by Pro.get(ctx).state.collectAsState()
    val used by Prefs.get(ctx).freeProSavesUsed.collectAsState()
    val line = when {
        !BuildConfig.PLAY_BILLING -> stringResource(R.string.pro_all_included)
        state.owned -> stringResource(R.string.pro_owned)
        state.pending -> stringResource(R.string.pro_pending)
        else -> stringResource(R.string.set_pro_body, ProGate.freeLeft(used))
    }
    ListItem(
        modifier = Modifier.clickable(onClick = onOpen),
        leadingContent = { Icon(Icons.Rounded.WorkspacePremium, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(stringResource(R.string.pro_title)) },
        supportingContent = { Text(line) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = Clear),
    )
}

@Composable
private fun SectionTitle(title: Int, pro: Boolean, onPro: () -> Unit) {
    Row(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (pro) { Spacer(Modifier.width(8.dp)); ProTag(onPro) }
    }
}

@Composable
private fun SwitchRow(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable(role = Role.Switch) { onChange(!checked) },
        headlineContent = { Text(title) },
        supportingContent = body?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Clear),
    )
}

/** Two-file recording (Pro): which files a video writes. */
@Composable
fun FilesSection(onPro: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val c by prefs.capture.collectAsState()
    val isPro by Pro.get(ctx).state.collectAsState()
    SectionTitle(R.string.set_files, pro = !isPro.owned, onPro = onPro)
    Text(stringResource(R.string.set_files_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
    val options = listOf(
        FileMode.COMPOSITE to R.string.files_composite,
        FileMode.COMPOSITE_AND_CAMERAS to R.string.files_composite_and_cameras,
        FileMode.CAMERAS_ONLY to R.string.files_cameras_only,
    )
    for ((mode, label) in options) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = c.fileMode == mode, role = Role.RadioButton) { prefs.updateCapture { it.copy(fileMode = mode) } }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = c.fileMode == mode, onClick = null)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(label))
        }
    }
}

/** Sound: the free meter is on the camera screen; the input picker, stereo, 48 kHz, gain and noise suppression are Pro. */
@Composable
fun SoundSection(onPro: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val c by prefs.capture.collectAsState()
    val isPro by Pro.get(ctx).state.collectAsState()
    var picker by remember { mutableStateOf(false) }
    val inputs = remember(picker) { audioInputs(ctx) }
    SectionTitle(R.string.set_sound, pro = !isPro.owned, onPro = onPro)
    val current = inputs.firstOrNull { it.id == c.audio.deviceId }
    ListItem(
        modifier = Modifier.clickable { picker = true },
        headlineContent = { Text(stringResource(R.string.set_mic)) },
        supportingContent = { Text(current?.let { inputLabel(ctx, it) } ?: stringResource(R.string.mic_auto)) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = Clear),
    )
    SwitchRow(stringResource(R.string.set_stereo), stringResource(R.string.set_stereo_body), c.audio.stereo) { v -> prefs.updateCapture { it.copy(audio = it.audio.copy(stereo = v)) } }
    SwitchRow(stringResource(R.string.set_48k), null, c.audio.sampleRate == 48_000) { v -> prefs.updateCapture { it.copy(audio = it.audio.copy(sampleRate = if (v) 48_000 else 44_100)) } }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        val gainText = stringResource(R.string.set_gain_value, c.audio.gainDb)
        Text(stringResource(R.string.set_gain) + ": " + gainText, style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = c.audio.gainDb.toFloat(),
            onValueChange = { v -> prefs.updateCapture { it.copy(audio = it.audio.copy(gainDb = v.toInt())) } },
            valueRange = AudioDsp.MIN_GAIN_DB.toFloat()..AudioDsp.MAX_GAIN_DB.toFloat(),
            steps = AudioDsp.MAX_GAIN_DB - AudioDsp.MIN_GAIN_DB - 1,
            modifier = Modifier.semantics { stateDescription = gainText },
        )
    }
    if (NoiseSuppressor.isAvailable()) {
        SwitchRow(stringResource(R.string.set_noise), stringResource(R.string.set_noise_body), c.audio.noiseSuppression) { v -> prefs.updateCapture { it.copy(audio = it.audio.copy(noiseSuppression = v)) } }
    }
    if (picker) {
        AlertDialog(
            onDismissRequest = { picker = false },
            title = { Text(stringResource(R.string.set_mic)) },
            text = {
                Column {
                    InputOption(stringResource(R.string.mic_auto), c.audio.deviceId == null) { prefs.updateCapture { it.copy(audio = it.audio.copy(deviceId = null)) }; picker = false }
                    for (d in inputs) InputOption(inputLabel(ctx, d), c.audio.deviceId == d.id) { prefs.updateCapture { it.copy(audio = it.audio.copy(deviceId = d.id)) }; picker = false }
                    Text(stringResource(R.string.mic_bt_note), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { picker = false }) { Text(stringResource(R.string.close)) } },
        )
    }
}

@Composable
private fun InputOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label)
    }
}

private fun audioInputs(ctx: Context): List<AudioDeviceInfo> = runCatching {
    ctx.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS).filter {
        it.type in setOf(
            AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        )
    }.distinctBy { it.type to it.productName.toString() }
}.getOrDefault(emptyList())

private fun inputLabel(ctx: Context, d: AudioDeviceInfo): String = when (d.type) {
    AudioDeviceInfo.TYPE_BUILTIN_MIC -> ctx.getString(R.string.mic_builtin)
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> ctx.getString(R.string.mic_wired)
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> ctx.getString(R.string.mic_usb) + " (" + d.productName + ")"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> ctx.getString(R.string.mic_bluetooth) + " (" + d.productName + ")"
    else -> d.productName.toString()
}

/** Teleprompter (Pro): the script and how it scrolls. */
@Composable
fun PrompterSection(onPro: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val c by prefs.capture.collectAsState()
    val isPro by Pro.get(ctx).state.collectAsState()
    var edit by remember { mutableStateOf(false) }
    val p = c.prompter
    SectionTitle(R.string.prompter_title, pro = !isPro.owned, onPro = onPro)
    SwitchRow(stringResource(R.string.prompter_show), stringResource(R.string.prompter_show_body), p.enabled) { v -> prefs.updateCapture { it.copy(prompter = it.prompter.copy(enabled = v)) } }
    ListItem(
        modifier = Modifier.clickable { edit = true },
        headlineContent = { Text(stringResource(R.string.prompter_script)) },
        supportingContent = { Text(p.text.ifBlank { stringResource(R.string.prompter_script_empty) }, maxLines = 2) },
        trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
        colors = ListItemDefaults.colors(containerColor = Clear),
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        val speedText = "${p.speed}"
        Text(stringResource(R.string.prompter_speed) + ": " + speedText)
        Slider(p.speed.toFloat(), { v -> prefs.updateCapture { it.copy(prompter = it.prompter.copy(speed = v.toInt())) } }, valueRange = 1f..10f, steps = 8, modifier = Modifier.semantics { stateDescription = speedText })
        val sizeText = "${p.textSizeSp}"
        Text(stringResource(R.string.prompter_size) + ": " + sizeText)
        Slider(p.textSizeSp.toFloat(), { v -> prefs.updateCapture { it.copy(prompter = it.prompter.copy(textSizeSp = v.toInt())) } }, valueRange = 16f..48f, steps = 7, modifier = Modifier.semantics { stateDescription = sizeText })
    }
    SwitchRow(stringResource(R.string.prompter_autostart), null, p.startWithRecording) { v -> prefs.updateCapture { it.copy(prompter = it.prompter.copy(startWithRecording = v)) } }
    SwitchRow(stringResource(R.string.prompter_mirror), stringResource(R.string.prompter_mirror_body), p.mirror) { v -> prefs.updateCapture { it.copy(prompter = it.prompter.copy(mirror = v)) } }
    if (edit) {
        var text by remember { mutableStateOf(p.text) }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text(stringResource(R.string.prompter_script)) },
            text = { OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp), placeholder = { Text(stringResource(R.string.prompter_script_hint)) }) },
            confirmButton = { TextButton(onClick = { prefs.updateCapture { it.copy(prompter = it.prompter.copy(text = text)) }; edit = false }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { edit = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * "Send a phone report": opens the user's own email app with the phone model, Android version, the dual-camera check and the
 * last error. Nothing is sent unless the user sends that email; Duovue itself has no network access.
 */
fun sendPhoneReport(ctx: Context, address: String) {
    val body = buildString {
        appendLine("Duovue ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.FLAVOR})")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Live dual camera: ${DeviceCaps.liveDual ?: "not checked"}${DeviceCaps.reason?.let { " ($it)" } ?: ""}")
        DeviceCaps.lastError?.let { appendLine("Last error: $it") }
        appendLine()
    }
    val i = Intent(Intent.ACTION_SENDTO, "mailto:$address".toUri())
        .putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.set_report_subject))
        .putExtra(Intent.EXTRA_TEXT, body)
    runCatching { ctx.startActivity(i) }
}

@Composable
fun VolumeKeyRow() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val c by prefs.capture.collectAsState()
    SwitchRow(stringResource(R.string.set_volume_shutter), stringResource(R.string.set_volume_shutter_body), c.volumeKeyShutter) { v -> prefs.updateCapture { it.copy(volumeKeyShutter = v) } }
}

@Suppress("unused")
private fun Modifier.describe(text: String) = semantics { contentDescription = text }

/** Quality controls (Pro): codec, bitrate, frame rate. HEVC only with a hardware encoder; 60 fps only on phones that pass the check. */
@Composable
fun QualitySection(onPro: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val c by prefs.capture.collectAsState()
    val isPro by Pro.get(ctx).state.collectAsState()
    val hevc = remember { com.bumustudios.dualcam.camera.DualRecorder.hevcSupports(1080, 1920) }
    SectionTitle(R.string.set_quality, pro = !isPro.owned, onPro = onPro)
    val q = c.quality
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(stringResource(R.string.set_codec), style = MaterialTheme.typography.titleSmall)
        val codecs = buildList { add(com.bumustudios.dualcam.camera.VideoCodec.H264); if (hevc) add(com.bumustudios.dualcam.camera.VideoCodec.HEVC) }
        com.bumustudios.dualcam.ui.components.Segmented(codecs.map { if (it == com.bumustudios.dualcam.camera.VideoCodec.H264) "H.264" else "HEVC" }, codecs.indexOf(q.codec).coerceAtLeast(0)) { i ->
            prefs.updateCapture { it.copy(quality = it.quality.copy(codec = codecs[i])) }
        }
        if (!hevc) Text(stringResource(R.string.set_hevc_missing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.padding(top = 8.dp))
        Text(stringResource(R.string.set_bitrate), style = MaterialTheme.typography.titleSmall)
        val levels = com.bumustudios.dualcam.camera.BitrateLevel.entries
        com.bumustudios.dualcam.ui.components.Segmented(listOf(stringResource(R.string.bitrate_standard), stringResource(R.string.bitrate_high), stringResource(R.string.bitrate_max)), levels.indexOf(q.bitrate)) { i ->
            prefs.updateCapture { it.copy(quality = it.quality.copy(bitrate = levels[i])) }
        }
        Spacer(Modifier.padding(top = 8.dp))
        Text(stringResource(R.string.set_fps), style = MaterialTheme.typography.titleSmall)
        val rates = buildList { add(24); add(25); add(30); if (com.bumustudios.dualcam.camera.DeviceCaps.fps60 && !prefs.fps60Failed) add(60) }
        com.bumustudios.dualcam.ui.components.Segmented(rates.map { "$it" }, rates.indexOf(q.fps).coerceAtLeast(rates.indexOf(30))) { i ->
            prefs.updateCapture { it.copy(quality = it.quality.copy(fps = rates[i])) }
        }
        Text(stringResource(R.string.set_quality_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Look (Pro): frame style of the inset and animated layout changes. */
@Composable
fun LookSection(onPro: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val c by prefs.capture.collectAsState()
    val isPro by Pro.get(ctx).state.collectAsState()
    SectionTitle(R.string.set_look, pro = !isPro.owned, onPro = onPro)
    val names = listOf(R.string.style_thin, R.string.style_none, R.string.style_thick, R.string.style_black, R.string.style_lime, R.string.style_shadow)
    for ((i, n) in names.withIndex()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = c.styleIndex == i, role = Role.RadioButton) { prefs.updateCapture { it.copy(styleIndex = i) } }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = c.styleIndex == i, onClick = null)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(n))
        }
    }
    SwitchRow(stringResource(R.string.set_animate), stringResource(R.string.set_animate_body), c.animateLayout) { v -> prefs.updateCapture { it.copy(animateLayout = v) } }
}
