package com.bumustudios.dualcam.days

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.data.Days
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.data.ReminderMath
import com.bumustudios.dualcam.ui.MainActivity

/**
 * The daily reminder. It exists only after the person turned it on: until then no alarm is set, the start-up receiver is
 * switched off in the package manager, and the notification permission is never asked. Once on, it is one local notice a
 * day at the chosen time, and none on a day that already has a picture. No streak, no count, nothing sent anywhere.
 */
object Reminder {
    private const val CHANNEL = "reminder"
    private const val NOTICE_ID = 71

    /** Brings the alarm and the start-up receiver in line with the setting. Call after the setting changes and after a start-up. */
    fun apply(context: Context) {
        val app = context.applicationContext
        val prefs = Prefs.get(app)
        val on = prefs.reminderOn.value
        runCatching {
            app.packageManager.setComponentEnabledSetting(
                ComponentName(app, BootReceiver::class.java),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmIntent(app)
        alarms.cancel(pi)
        // an ordinary, inexact alarm: it needs no permission, and a few minutes either way do not matter
        if (on) alarms.set(AlarmManager.RTC, ReminderMath.nextAt(System.currentTimeMillis(), prefs.reminderMinutes.value), pi)
        else pi.cancel()   // nothing of the reminder is left behind once it is off
    }

    /** Is an alarm set? (For tests: there must be none until the person turns the reminder on.) */
    fun isScheduled(context: Context): Boolean =
        PendingIntent.getBroadcast(context.applicationContext, 0, Intent(context.applicationContext, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE) != null

    private fun alarmIntent(app: Context): PendingIntent =
        PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun mayNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** The alarm rang: one notice, if the day has no picture yet and none was shown today. Then the next day's alarm. */
    internal fun ring(context: Context) {
        val app = context.applicationContext
        val prefs = Prefs.get(app)
        val today = Days.dayKey(System.currentTimeMillis())
        val hasPicture = runCatching { MediaSaver.list(app).any { Days.dayKey(it.dateMillis) == today } }.getOrDefault(false)
        if (ReminderMath.shouldNotify(prefs.reminderOn.value, hasPicture, prefs.lastNoticeDay, today) && mayNotify(app)) {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, app.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notice = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_duovue)
                .setContentTitle(app.getString(R.string.reminder_notice))
                .setContentText(app.getString(R.string.reminder_notice_body))
                .setContentIntent(open).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            runCatching { nm.notify(NOTICE_ID, notice); prefs.lastNoticeDay = today }
        }
        apply(app)
    }
}

/** The reminder's alarm. Not exported: only this app's own alarm reaches it. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        Thread { try { Reminder.ring(context) } finally { pending.finish() } }.start()
    }
}

/** After a restart of the phone the alarm is gone; this sets it again. Switched off until the reminder is turned on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) Reminder.apply(context)
    }
}
