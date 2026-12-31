package com.bumustudios.dualcam.ui.camera

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.ui.theme.DuoBg
import com.bumustudios.dualcam.ui.theme.DuoInk
import com.bumustudios.dualcam.ui.theme.DuoLime
import com.bumustudios.dualcam.ui.theme.DuoMuted

/**
 * The first open, before the camera permission: what the app makes (a sample picture), one promise, one button. The
 * system's camera dialog follows the person's own tap. Nothing here says what a phone cannot do; that question is answered
 * by the camera itself a second later.
 */
@Composable
internal fun FirstRun(denied: Boolean, onStart: () -> Unit) {
    val ctx = LocalContext.current
    // The picture takes a little under half of the screen and the button sits at the lower end; with a large font the page scrolls.
    BoxWithConstraints(Modifier.fillMaxSize().background(DuoBg)) {
    val full = maxHeight
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
      Column(Modifier.heightIn(min = full)) {
        Box(Modifier.fillMaxWidth().height((full * 0.47f).coerceIn(240.dp, 520.dp)).clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))) {
            Image(painterResource(R.drawable.first_run), stringResource(R.string.first_picture), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(Color(0x80000000), Color.Transparent))))
            // at the picture's left in every language: the sample's small window is at its right
            Row(Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).statusBarsPadding().absolutePadding(left = 18.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                BrandMark(30.dp, ground = Color(0xFF3A4651))
                Spacer(Modifier.width(9.dp))
                Text(stringResource(R.string.app_name), color = Color.White, style = MaterialTheme.typography.titleLarge.copy(shadow = OnPicture))
            }
        }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 24.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.first_title), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.first_body), style = MaterialTheme.typography.bodyLarge, color = DuoMuted)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VerifiedUser, null, tint = DuoLime, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.first_promise), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
            }
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(DuoLime).clickable(onClick = onStart, role = Role.Button).padding(horizontal = 20.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.first_button), color = DuoInk, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
            Text(stringResource(if (denied) R.string.first_denied else R.string.first_note), style = MaterialTheme.typography.bodySmall, color = DuoMuted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            if (denied) {
                TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.perm_settings)) }
            }
        }
      }
    }
    }
}
