package com.prasoon.hourlybeep

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

class BeepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!Prefs.enabled(context)) return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val nightSilence = Prefs.nightSilence(context) && (hour >= 23 || hour < 6)
        if (!nightSilence) {
            Beeper.play(context)
        }
        // Always chain the next hour, even during night silence
        Scheduler.scheduleNext(context)
    }
}

class CustomAlarmReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_SNOOZE = "is_snooze"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getLongExtra(EXTRA_ALARM_ID, -1L) ?: -1L
        val snoozed = intent?.getBooleanExtra(EXTRA_SNOOZE, false) ?: false
        val alarm = Alarms.find(context, id) ?: return
        // A snooze the user asked for rings even if the daily alarm was
        // switched off meanwhile (disabling also cancels the snooze).
        if (!alarm.enabled && !snoozed) return

        // Keep the process alive while the sound starts (goAsync), but
        // release the broadcast within ~9 s; the 13 s sound keeps playing
        // via Beeper's static track/player + wake lock, and ends on
        // Stop / Snooze / opening the app / automatically at 13 s.
        val pending = goAsync()
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        fun finishOnce() { if (finished.compareAndSet(false, true)) pending.finish() }
        android.os.Handler(android.os.Looper.getMainLooper())
            .postDelayed({ finishOnce() }, 9_000)
        Beeper.playAlarm(context, alarm) { finishOnce() }
        AlarmNotifier.notify(context, alarm, snoozed)

        // Daily alarm: schedule tomorrow's occurrence. A snooze is an
        // extra one-off and does not touch the daily schedule.
        if (!snoozed) Scheduler.scheduleCustom(context, alarm)
    }
}

/** Handles the Stop and Snooze 5 min buttons on the alarm notification. */
class AlarmActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_STOP = "com.prasoon.hourlybeep.ALARM_STOP"
        const val ACTION_SNOOZE = "com.prasoon.hourlybeep.ALARM_SNOOZE"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getLongExtra(EXTRA_ALARM_ID, -1L) ?: -1L
        val notifId = intent?.getIntExtra(EXTRA_NOTIFICATION_ID, -1) ?: -1
        Beeper.stopAlarmSound()
        if (notifId >= 0) AlarmNotifier.dismiss(context, notifId)
        if (intent?.action == ACTION_SNOOZE) {
            val alarm = Alarms.find(context, id) ?: return
            val trigger = Scheduler.scheduleSnooze(context, alarm)
            AlarmNotifier.notifySnoozed(context, alarm, trigger)
        }
    }
}

object AlarmNotifier {
    // v2 channel: high importance + vibration so the notification pops
    // out (heads-up) with Stop / Snooze buttons. The old channel's
    // settings could not be changed after creation, so it is replaced.
    private const val CHANNEL_ID = "custom_alarms_v2"
    private const val OLD_CHANNEL_ID = "custom_alarms"
    private const val SNOOZE_CHANNEL_ID = "alarm_snooze"

    fun notificationId(alarmId: Long): Int = 4000 + (alarmId % 100000).toInt()
    private fun snoozeNotificationId(alarmId: Long): Int =
        5000 + (alarmId % 100000).toInt()

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try { nm.deleteNotificationChannel(OLD_CHANNEL_ID) } catch (e: Exception) {}
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID, "Custom alarms",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Your custom alarms with labels"
                        setSound(null, null) // sound is played by the app itself
                        enableVibration(true)
                        vibrationPattern = longArrayOf(0, 200, 100, 200)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    }
                )
            }
            if (nm.getNotificationChannel(SNOOZE_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        SNOOZE_CHANNEL_ID, "Snoozed alarms",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Quiet confirmation after snoozing an alarm"
                        setSound(null, null)
                        enableVibration(false)
                    }
                )
            }
        }
    }

    private fun builder(ctx: Context, channelId: String): Notification.Builder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(ctx, channelId)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(ctx)
        }

    private fun openAppIntent(ctx: Context, alarmId: Long): PendingIntent =
        PendingIntent.getActivity(
            ctx, 3000 + (alarmId % 100000).toInt(),
            Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Big-button alarm screen. Used as fullScreenIntent + contentIntent:
     *  notification action buttons are system-sized and cannot be made
     *  larger, so the alarm opens this screen instead. */
    private fun alarmScreenIntent(
        ctx: Context, alarm: CustomAlarm
    ): PendingIntent =
        PendingIntent.getActivity(
            ctx, 6000 + (alarm.id % 100000).toInt(),
            Intent(ctx, AlarmActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmActivity.EXTRA_ALARM_ID, alarm.id)
                putExtra(
                    AlarmActivity.EXTRA_LABEL,
                    alarm.label.ifBlank { "Alarm" }
                )
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun actionIntent(
        ctx: Context, action: String, alarmId: Long, requestCode: Int
    ): PendingIntent {
        val intent = Intent(ctx, AlarmActionReceiver::class.java).apply {
            this.action = action
            putExtra(AlarmActionReceiver.EXTRA_ALARM_ID, alarmId)
            putExtra(
                AlarmActionReceiver.EXTRA_NOTIFICATION_ID, notificationId(alarmId)
            )
        }
        return PendingIntent.getBroadcast(
            ctx, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Alarm notification: fullScreenIntent opens the big-button
     * AlarmActivity (over lock screen); if full-screen is not granted
     * (Android 14+ setting), the heads-up notification with Stop /
     * Snooze 5 min actions still shows, and tapping it opens the
     * alarm screen. Auto-dismisses shortly after the 13 s sound ends.
     */
    fun notify(ctx: Context, alarm: CustomAlarm, snoozed: Boolean = false) {
        ensureChannel(ctx)
        val label = alarm.label.ifBlank { "Alarm" }
        val whenText = if (snoozed) {
            "Snoozed alarm"
        } else {
            "Alarm \u2022 " + TimeFmt.format(ctx, alarm.hour, alarm.minute)
        }
        val notification = builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(label)
            .setContentText("$whenText \u2022 Stop or snooze")
            .setContentIntent(alarmScreenIntent(ctx, alarm))
            .setFullScreenIntent(alarmScreenIntent(ctx, alarm), true)
            .setAutoCancel(true)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setPriority(Notification.PRIORITY_HIGH)
            .setVibrate(longArrayOf(0, 200, 100, 200))
            .setTimeoutAfter(Beeper.ALARM_SOUND_MS + 1_500)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel, "Stop",
                actionIntent(
                    ctx, AlarmActionReceiver.ACTION_STOP, alarm.id,
                    7000 + (alarm.id % 100000).toInt()
                )
            )
            .addAction(
                android.R.drawable.ic_lock_idle_alarm, "Snooze 5 min",
                actionIntent(
                    ctx, AlarmActionReceiver.ACTION_SNOOZE, alarm.id,
                    8000 + (alarm.id % 100000).toInt()
                )
            )
            .build()
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(notificationId(alarm.id), notification)
        } catch (e: Exception) {
            // No notification permission: sound/vibration already happened
        }
    }

    /** Quiet confirmation: "Snoozed until HH:MM". */
    fun notifySnoozed(ctx: Context, alarm: CustomAlarm, triggerMillis: Long) {
        ensureChannel(ctx)
        val cal = Calendar.getInstance().apply { timeInMillis = triggerMillis }
        val time = TimeFmt.format(
            ctx, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)
        )
        val notification = builder(ctx, SNOOZE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Snoozed until $time")
            .setContentText(alarm.label.ifBlank { "Alarm" })
            .setContentIntent(openAppIntent(ctx, alarm.id))
            .setAutoCancel(true)
            .setTimeoutAfter(Scheduler.SNOOZE_MS)
            .build()
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(snoozeNotificationId(alarm.id), notification)
        } catch (e: Exception) {
            // Confirmation is optional; the snooze itself is scheduled
        }
    }

    fun dismiss(ctx: Context, notificationId: Int) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try { nm.cancel(notificationId) } catch (e: Exception) {}
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            if (Prefs.enabled(context)) Scheduler.scheduleNext(context)
            Scheduler.scheduleAllCustom(context)
        }
    }
}
