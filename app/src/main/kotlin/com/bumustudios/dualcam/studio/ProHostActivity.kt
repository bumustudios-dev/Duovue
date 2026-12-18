package com.bumustudios.dualcam.studio

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.LocaleCompat
import com.bumustudios.dualcam.ui.pro.ProScreen
import com.bumustudios.dualcam.ui.theme.DualCamTheme

/**
 * The Duovue Pro screen over Studio or Reaction: one tap on a Pro control opens it once, and back returns to the exact
 * edit or take that was on screen (no-nag rules, PRO-PLAN section 3). The same [ProScreen] as the app's Pro route.
 */
class ProHostActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleCompat.wrap(newBase, Prefs.get(newBase).language.value))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)
        setContent { DualCamTheme { ProScreen(onBack = { finish() }) } }
    }

    companion object {
        fun intent(context: Context) = Intent(context, ProHostActivity::class.java)
    }
}
