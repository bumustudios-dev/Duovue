package com.bumustudios.dualcam.days

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.camera.Thumbs
import com.bumustudios.dualcam.data.Days
import com.bumustudios.dualcam.ui.MainActivity
import java.text.DateFormat
import java.util.Date

/**
 * The home screen widget. It shows a picture the person took with Duovue: the one of this day a year ago, else of this
 * day a month ago, else the latest; and one button, "Today", that opens the camera. It reads only the app's own files
 * in the phone's gallery, on the phone. A day without a picture is never pointed out.
 */
class DayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Thread {
            try { render(context.applicationContext, manager, ids) } finally { pending.finish() }
        }.start()
    }

    companion object {
        /** Draws every placed widget again (after a save or a delete). Does nothing when none is placed. */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(app, DayWidget::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty()) return
            Thread { runCatching { render(app, manager, ids) } }.start()
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val photos = MediaSaver.list(context).filter { !it.isVideo }
            val byDay = Days.newestPerDay(photos.map { it.dateMillis })
            val (kind, index) = Days.memory(byDay, Days.dayKey(System.currentTimeMillis()))
            val item = index?.let { photos[it] }
            val views = RemoteViews(context.packageName, R.layout.widget_day)
            views.setTextViewText(R.id.widget_title, context.getString(when (kind) {
                Days.Memory.YEAR_AGO -> R.string.widget_year
                Days.Memory.MONTH_AGO -> R.string.widget_month
                Days.Memory.LATEST -> R.string.widget_latest
                Days.Memory.NONE -> R.string.widget_none
            }))
            views.setTextViewText(R.id.widget_date, item?.let { DateFormat.getDateInstance(DateFormat.LONG).format(Date(it.dateMillis)) } ?: "")
            val bmp = item?.let { Thumbs.load(context, it.uri, false, 360) }
            if (bmp != null) views.setImageViewBitmap(R.id.widget_picture, bmp) else views.setImageViewResource(R.id.widget_picture, R.drawable.first_run)
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            views.setOnClickPendingIntent(R.id.widget_today, open)
            views.setOnClickPendingIntent(R.id.widget_picture, open)
            for (id in ids) manager.updateAppWidget(id, views)
        }
    }
}
