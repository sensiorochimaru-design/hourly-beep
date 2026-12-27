package com.prasoon.hourlybeep

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

/**
 * Full-screen alarm screen with BIG Stop / Snooze buttons.
 * Notification action buttons are system-sized and cannot be enlarged,
 * so the alarm opens this screen instead (fullScreenIntent; tapping the
 * notification opens it too). Opening this screen does NOT stop the
 * sound — only Stop / Snooze / the 13 s auto-stop ends it.
 */
class AlarmActivity : Activity() {

    private var alarmId: Long = -1L
    private var handled = false
    private val handler = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { if (!handled) finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Show over the lock screen and turn the screen on
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        Beeper.alarmScreenShowing = true
        alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
        val alarm = Alarms.find(this, alarmId)
        val label = intent.getStringExtra(EXTRA_LABEL)
            ?: alarm?.label?.ifBlank { null } ?: "Alarm"
        val cal = Calendar.getInstance()
        val timeText = TimeFmt.format(
            this, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)
        )

        setContentView(buildUi(label, timeText))

        // Auto-close when the 13 s sound ends (plus a small grace)
        val remaining = Beeper.ringingUntilMs - System.currentTimeMillis()
        handler.postDelayed(autoClose, if (remaining > 0) remaining + 600 else 13_600)
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoClose)
        Beeper.alarmScreenShowing = false
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun buildUi(label: String, timeText: String): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#222222"))
            setPadding(dp(24), dp(48), dp(24), dp(32))
        }
        root.addView(TextView(this).apply {
            text = "⏰  A L A R M"
            setTextColor(Color.parseColor("#4DA3FF"))
            textSize = 16f
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        })
        // LCD panel with label + time
        val lcd = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = roundedBg(Color.parseColor("#B8C4A8"), 12)
            setPadding(dp(12), dp(28), dp(12), dp(24))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        }
        lcd.addView(TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#1A1F14"))
            textSize = 34f
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        })
        lcd.addView(TextView(this).apply {
            text = timeText
            setTextColor(Color.parseColor("#1A1F14"))
            textSize = 44f
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, dp(8), 0, 0)
        })
        root.addView(lcd)

        // Huge STOP button — full width, tall, first tap works
        root.addView(Button(this).apply {
            text = "■  STOP"
            textSize = 30f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            background = roundedBg(Color.parseColor("#D64541"), 18)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(110)
            ).apply { topMargin = dp(36) }
            setOnClickListener { onStop(this) }
        })
        // Huge SNOOZE button
        root.addView(Button(this).apply {
            text = "💤  SNOOZE 5 MIN"
            textSize = 26f
            setTextColor(Color.parseColor("#111111"))
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            background = roundedBg(Color.parseColor("#F5C518"), 18)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(110)
            ).apply { topMargin = dp(20) }
            setOnClickListener { onSnooze(this) }
        })
        return root
    }

    private fun onStop(btn: Button) {
        if (handled) return
        handled = true
        btn.text = "STOPPED ✓" // instant visual feedback
        Beeper.stopAlarmSound() // instant, non-blocking
        AlarmNotifier.dismiss(this, AlarmNotifier.notificationId(alarmId))
        finish()
    }

    private fun onSnooze(btn: Button) {
        if (handled) return
        handled = true
        btn.text = "SNOOZED ✓"
        Beeper.stopAlarmSound()
        AlarmNotifier.dismiss(this, AlarmNotifier.notificationId(alarmId))
        val alarm = Alarms.find(this, alarmId)
        if (alarm != null) {
            val trigger = Scheduler.scheduleSnooze(this, alarm)
            AlarmNotifier.notifySnoozed(this, alarm, trigger)
            val cal = Calendar.getInstance().apply { timeInMillis = trigger }
            Toast.makeText(
                this,
                "Snoozed until " + TimeFmt.format(
                    this, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)
                ),
                Toast.LENGTH_LONG
            ).show()
        }
        finish()
    }

    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_LABEL = "alarm_label"
    }
}
