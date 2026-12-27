package com.prasoon.hourlybeep

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

/** Schedules the next on-the-hour exact alarm; receiver reschedules each hour. */
object Scheduler {

    private const val REQUEST_CODE = 1001

    fun nextHourMillis(from: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = from
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.HOUR_OF_DAY, 1)
        return cal.timeInMillis
    }

    fun canScheduleExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    /** Returns true if an alarm was scheduled. */
    fun scheduleNext(ctx: Context): Boolean {
        if (!Prefs.enabled(ctx)) return false
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(ctx)
        val trigger = nextHourMillis()
        return try {
            // setAlarmClock is Android's most exact alarm: it fires on the
            // second, wakes the device, is exempt from Doze/app-standby
            // batching, and does not need the exact-alarm permission.
            // (setExactAndAllowWhileIdle was still delayed 30-50s on realme.)
            val showIntent = PendingIntent.getActivity(
                ctx, REQUEST_CODE + 1,
                Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger, showIntent), pi)
            true
        } catch (e: Exception) {
            try {
                if (canScheduleExact(ctx)) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                }
                true
            } catch (e2: Exception) {
                false
            }
        }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(ctx))
    }

    // ---------- Custom daily alarms ----------

    fun scheduleCustom(ctx: Context, alarm: CustomAlarm): Boolean {
        if (!alarm.enabled) {
            cancelCustom(ctx, alarm.id)
            return false
        }
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val trigger = Alarms.nextTriggerMillis(alarm.hour, alarm.minute)
        return try {
            val showIntent = PendingIntent.getActivity(
                ctx, REQUEST_CODE + 1,
                Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(
                AlarmManager.AlarmClockInfo(trigger, showIntent),
                customPendingIntent(ctx, alarm.id)
            )
            true
        } catch (e: Exception) {
            try {
                if (canScheduleExact(ctx)) {
                    am.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP, trigger, customPendingIntent(ctx, alarm.id)
                    )
                } else {
                    am.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP, trigger, customPendingIntent(ctx, alarm.id)
                    )
                }
                true
            } catch (e2: Exception) {
                false
            }
        }
    }

    fun cancelCustom(ctx: Context, alarmId: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(customPendingIntent(ctx, alarmId))
        cancelSnooze(ctx, alarmId) // disabling/deleting also drops a snooze
    }

    // ---------- Snooze (one-off, 5 minutes) ----------

    const val SNOOZE_MS = 5 * 60 * 1000L

    /**
     * Schedules a one-off ring 5 minutes from now with the same label and
     * sound. Extra to the daily alarm, which keeps its own schedule.
     * Returns the trigger time in millis.
     */
    fun scheduleSnooze(ctx: Context, alarm: CustomAlarm): Long {
        val trigger = System.currentTimeMillis() + SNOOZE_MS
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = snoozePendingIntent(ctx, alarm.id)
        try {
            val showIntent = PendingIntent.getActivity(
                ctx, REQUEST_CODE + 1,
                Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(trigger, showIntent), pi)
        } catch (e: Exception) {
            try {
                if (canScheduleExact(ctx)) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                }
            } catch (e2: Exception) {
                // Snooze could not be set; daily alarm is unaffected
            }
        }
        return trigger
    }

    fun cancelSnooze(ctx: Context, alarmId: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(snoozePendingIntent(ctx, alarmId))
    }

    private fun snoozePendingIntent(ctx: Context, alarmId: Long): PendingIntent {
        val intent = Intent(ctx, CustomAlarmReceiver::class.java).apply {
            action = "com.prasoon.hourlybeep.CUSTOM_ALARM_SNOOZE.$alarmId"
            putExtra(CustomAlarmReceiver.EXTRA_ALARM_ID, alarmId)
            putExtra(CustomAlarmReceiver.EXTRA_SNOOZE, true)
        }
        return PendingIntent.getBroadcast(
            ctx, 9000 + (alarmId % 100000).toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun scheduleAllCustom(ctx: Context) {
        for (alarm in Alarms.load(ctx)) {
            if (alarm.enabled) scheduleCustom(ctx, alarm) else cancelCustom(ctx, alarm.id)
        }
    }

    private fun customPendingIntent(ctx: Context, alarmId: Long): PendingIntent {
        val intent = Intent(ctx, CustomAlarmReceiver::class.java).apply {
            action = "com.prasoon.hourlybeep.CUSTOM_ALARM.$alarmId"
            putExtra(CustomAlarmReceiver.EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(
            ctx, 2000 + (alarmId % 100000).toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun pendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, BeepReceiver::class.java).apply {
            action = "com.prasoon.hourlybeep.HOURLY_BEEP"
        }
        return PendingIntent.getBroadcast(
            ctx, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
