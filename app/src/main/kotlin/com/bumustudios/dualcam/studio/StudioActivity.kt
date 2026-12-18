package com.bumustudios.dualcam.studio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.ui.LocaleCompat
import com.bumustudios.dualcam.studio.ui.EditorTheme
import com.bumustudios.dualcam.studio.ui.StudioScreen

/**
 * Studio: re-lay out and trim a recording after shooting. Its own activity, so the camera screen's navigation is left
 * alone; opened from the gallery viewer with the video's uri as data and its display name as [EXTRA_NAME].
 */
class StudioActivity : ComponentActivity() {
    private val vm: StudioViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleCompat.wrap(newBase, Prefs.get(newBase).language.value))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        if (uri == null) { finish(); return }
        vm.open(uri, intent.getStringExtra(EXTRA_NAME), intent.getStringExtra(EXTRA_PAIR)?.let(Uri::parse))
        setContent {
            EditorTheme {
                StudioScreen(vm, onClose = { finish() }, onPair = { second ->
                    startActivity(pair(this, uri, second)); finish()
                })
            }
        }
    }

    override fun onStop() {
        super.onStop()
        vm.player?.pause()
    }

    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_PAIR = "pair_front"

        /** Two separate takes as one project: [first] in the big (back) place, [second] in the inset (front). */
        fun pair(context: Context, first: Uri, second: Uri): Intent =
            Intent(context, StudioActivity::class.java).setData(first).putExtra(EXTRA_PAIR, second.toString())
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        fun intent(context: Context, uri: Uri, name: String?): Intent =
            Intent(context, StudioActivity::class.java).setData(uri).putExtra(EXTRA_NAME, name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
