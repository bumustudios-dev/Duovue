package com.bumustudios.dualcam.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.compose.rememberNavController
import com.bumustudios.dualcam.billing.Pro
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.data.ReviewPrompter
import com.bumustudios.dualcam.ui.about.AboutScreen
import com.bumustudios.dualcam.ui.camera.CameraScreen
import com.bumustudios.dualcam.ui.gallery.GalleryScreen
import com.bumustudios.dualcam.ui.pro.ProScreen
import com.bumustudios.dualcam.ui.settings.SettingsScreen
import com.bumustudios.dualcam.ui.settings.SupportScreen
import com.bumustudios.dualcam.ui.theme.DualCamTheme
import com.bumustudios.dualcam.ui.tools.ToolsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Hardware keys for the camera screen: volume keys and Bluetooth remotes (which send volume or camera keys). */
object HardwareKeys {
    /** Set by the camera screen while it is shown; returns true when it used the key. */
    @Volatile var handler: ((keyCode: Int) -> Boolean)? = null

    fun isShutterKey(keyCode: Int) = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
        keyCode == KeyEvent.KEYCODE_CAMERA || keyCode == KeyEvent.KEYCODE_HEADSETHOOK
}

class MainActivity : ComponentActivity() {

    private var createdWithLanguageTag: String? = null
    private var recreateRequested = false

    override fun attachBaseContext(newBase: Context) {
        val tag = Prefs.get(newBase).language.value
        createdWithLanguageTag = tag
        super.attachBaseContext(LocaleCompat.wrap(newBase, tag))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)
        // Debug builds only: `am start --ez simulate_dual true` switches the one-camera-twice simulation (used by the emulator tests).
        if (com.bumustudios.dualcam.BuildConfig.DEBUG && intent?.hasExtra("simulate_dual") == true) {
            Prefs.get(this).setSimulateDual(intent.getBooleanExtra("simulate_dual", false))
            Prefs.get(this).simulateFront = intent.getBooleanExtra("sim_front", false)
        }
        if (com.bumustudios.dualcam.BuildConfig.DEBUG && intent?.hasExtra("debug_pro") == true) {
            Pro.get(this).debugSetOwned(intent.getBooleanExtra("debug_pro", false))
        }
        Pro.get(this)   // connects to Play in the background; the cached entitlement is ready at once
        observeLanguage()

        setContent {
            DualCamTheme {
                val navController = rememberNavController()
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppNavHost(
                        navController = navController,
                        startDestination = Routes.CAMERA,
                        camera = { nav ->
                            CameraScreen(
                                onGallery = { nav(Routes.GALLERY) },
                                onSettings = { nav(Routes.SETTINGS) },
                                onPro = { nav(Routes.PRO) },
                                onSupport = { nav(Routes.SUPPORT) },
                                onSaved = { afterSave() },
                            )
                        },
                        gallery = { nav -> GalleryScreen(onNavigate = nav) },
                        tools = { nav -> ToolsScreen(nav) },
                        settings = { back, nav -> SettingsScreen(onBack = back, onNavigate = nav) },
                        about = { back -> AboutScreen(back, onMoreApps = { navController.navigate(Routes.TOOLS) { launchSingleTop = true } }) },
                        pro = { back -> ProScreen(onBack = back) },
                        // "Try both cameras" goes straight back to the camera, where the trial runs
                        support = { back -> SupportScreen(onBack = back, onTry = { navController.popBackStack(Routes.CAMERA, false) }) },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Pro.get(this).refresh()   // a pending purchase may have completed, or a refund arrived, while we were away
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (HardwareKeys.isShutterKey(keyCode)) {
            val h = HardwareKeys.handler
            if (h != null) { if (event.repeatCount == 0) h(keyCode); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (HardwareKeys.isShutterKey(keyCode) && HardwareKeys.handler != null) return true
        return super.onKeyUp(keyCode, event)
    }

    /**
     * Play In-App Review after the 3rd successful save, a moment after the save was confirmed (ReviewPolicy decides). Never while
     * recording, and never in a session in which the Pro screen was opened.
     */
    private fun afterSave() {
        lifecycleScope.launch {
            delay(2500)
            if (!isFinishing && !Pro.shownThisSession) ReviewPrompter.maybeAsk(this@MainActivity, hadWarnings = false)
        }
    }

    /** The locale is applied in attachBaseContext, once per activity instance, so a change recreates the activity. */
    private fun observeLanguage() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                Prefs.get(this@MainActivity).language.collect { tag ->
                    if (tag == createdWithLanguageTag || recreateRequested) return@collect
                    recreateRequested = true
                    LocaleCompat.applySystemLocale(this@MainActivity, tag)
                    recreate()
                }
            }
        }
    }
}
