package com.bumustudios.dualcam

import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bumustudios.dualcam.camera.MediaSaver
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * Not a test: fills this month with pictures for screenshots of Days and for a sample film. It copies the newest pictures
 * of the app onto earlier days of the month. Runs only when asked: `-e seed 1`.
 */
@RunWith(AndroidJUnit4::class)
class SampleDays {
    @Test fun fillThisMonth() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seed") == "1")
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val newest = MediaSaver.list(ctx).filter { !it.isVideo }.take(4)
        assumeTrue(newest.isNotEmpty())
        val cal = Calendar.getInstance()
        val today = cal.get(Calendar.DAY_OF_MONTH)
        var n = 0
        for (back in listOf(1, 2, 4, 5, 7, 9, 10, 13, 16, 20)) {
            if (today - back < 1) break
            val src = newest[n++ % newest.size]
            val bmp = ctx.contentResolver.openInputStream(src.uri)!!.use { BitmapFactory.decodeStream(it) }
            MediaSaver.savePhoto(ctx, bmp, now = System.currentTimeMillis() - back * 86_400_000L - n * 3_600_000L)
            bmp.recycle()
        }
    }
}
