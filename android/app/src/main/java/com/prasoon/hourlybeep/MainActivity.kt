package com.prasoon.hourlybeep

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var dateView: TextView
    private lateinit var timeView: TextView
    private lateinit var sigView: TextView
    private lateinit var nextView: TextView
    private lateinit var toggleBtn: Button
    private lateinit var permBtn: Button
    private lateinit var btn12h: Button
    private lateinit var btn24h: Button
    private lateinit var alarmsContainer: LinearLayout

    // Draft state for the add/edit alarm flow (time -> label -> sound)
    private var draftExisting: CustomAlarm? = null
    private var draftHour = 0
    private var draftMinute = 0
    private var draftLabel = "Alarm"
    private var draftSoundId: String = AlarmSounds.ORIGINAL
    private var draftSoundUri: String? = null
    private var draftSoundName: String? = null
    private var soundRows: MutableMap<String, Button> = mutableMapOf()
    private var fileRowBtn: Button? = null
    private var justPickedFile = false

    companion object { private const val REQ_PICK_AUDIO = 6001 }

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updateClock()
            handler.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Beeper.stopAlarmSound() // opening the app stops a ringing alarm
        setContentView(buildUi())
        refreshControls()
        refreshAlarms()
        AlarmNotifier.ensureChannel(this)
        // If enabled but alarm chain was lost (e.g. force-stop), restart it
        if (Prefs.enabled(this)) Scheduler.scheduleNext(this)
        Scheduler.scheduleAllCustom(this)
    }

    override fun onResume() {
        super.onResume()
        // Stop a ringing alarm when the user opens the app themselves,
        // but not the file preview just started, and never while the
        // big-button AlarmActivity is showing (it owns Stop/Snooze).
        if (justPickedFile) justPickedFile = false
        else if (!Beeper.alarmScreenShowing) Beeper.stopAlarmSound()
        handler.post(ticker)
        refreshControls()
        refreshAlarms()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    // ---------- UI ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun buildUi(): ScrollView {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#222222"))
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }

        root.addView(TextView(this).apply {
            text = "H O U R L Y   B E E P"
            setTextColor(Color.parseColor("#BBBBBB"))
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
        })
        root.addView(TextView(this).apply {
            text = "SIG • ALARM"
            setTextColor(Color.parseColor("#4DA3FF"))
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(18))
        })

        // LCD panel
        val lcd = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = roundedBg(Color.parseColor("#B8C4A8"), 10)
            setPadding(dp(10), dp(18), dp(10), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        dateView = TextView(this).apply {
            setTextColor(Color.parseColor("#1A1F14"))
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
        }
        timeView = TextView(this).apply {
            setTextColor(Color.parseColor("#1A1F14"))
            textSize = 56f
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        sigView = TextView(this).apply {
            setTextColor(Color.parseColor("#1A1F14"))
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
        }
        lcd.addView(dateView)
        lcd.addView(timeView)
        lcd.addView(sigView)
        root.addView(lcd)

        nextView = TextView(this).apply {
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 14f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(16), 0, dp(4))
        }
        root.addView(nextView)

        toggleBtn = Button(this).apply {
            textSize = 16f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            setOnClickListener { onToggle() }
        }
        root.addView(toggleBtn)

        root.addView(Button(this).apply {
            text = "🔔 Test beep now"
            textSize = 16f
            setTextColor(Color.parseColor("#EEEEEE"))
            background = roundedBg(Color.parseColor("#333333"), 12)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            setOnClickListener { Beeper.play(this@MainActivity) }
        })

        // Options row
        val options = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        options.addView(optionBox("Double\nbeep", Prefs.KEY_DOUBLE, true))
        options.addView(optionBox("Vibrate", Prefs.KEY_VIBRATE, true))
        options.addView(optionBox("Night silence\n23–06", Prefs.KEY_NIGHT, false))
        root.addView(options)

        // 12h / 24h clock selection
        val clockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        btn12h = clockFormatBtn("12-hour") { setClockFormat(true) }
        btn24h = clockFormatBtn("24-hour") { setClockFormat(false) }
        clockRow.addView(btn12h)
        clockRow.addView(btn24h)
        root.addView(clockRow)

        // Custom alarms section
        root.addView(TextView(this).apply {
            text = "M Y   A L A R M S"
            setTextColor(Color.parseColor("#BBBBBB"))
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(22), 0, dp(6))
        })
        alarmsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(alarmsContainer)
        root.addView(Button(this).apply {
            text = "＋ Add alarm"
            textSize = 16f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#111111"))
            background = roundedBg(Color.parseColor("#F5C518"), 12)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener { pickAlarmTime(null) }
        })

        permBtn = Button(this).apply {
            text = "⚠️ Allow exact alarms (needed for on-time beep)"
            textSize = 14f
            setTextColor(Color.parseColor("#111111"))
            background = roundedBg(Color.parseColor("#FFB74D"), 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            setOnClickListener { openExactAlarmSettings() }
        }
        root.addView(permBtn)

        // Android 14+: full-screen alarm screen may need a user grant.
        // Button only appears when not granted.
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(NOTIFICATION_SERVICE)
                as android.app.NotificationManager
            if (!nm.canUseFullScreenIntent()) {
                root.addView(Button(this).apply {
                    text = "⚠️ Allow full-screen alarm screen (big Stop/Snooze buttons)"
                    textSize = 14f
                    setTextColor(Color.parseColor("#111111"))
                    background = roundedBg(Color.parseColor("#FFB74D"), 12)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(12) }
                    setOnClickListener {
                        try {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        } catch (e: Exception) {
                            startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:$packageName")
                                )
                            )
                        }
                    }
                })
            }
        }

        root.addView(Button(this).apply {
            text = "Battery: allow background running"
            textSize = 14f
            setTextColor(Color.parseColor("#EEEEEE"))
            background = roundedBg(Color.parseColor("#333333"), 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            setOnClickListener { requestBatteryExemption() }
        })

        root.addView(TextView(this).apply {
            text = "Hourly signal: beep-beep every hour on the hour — " +
                "even with the screen off or the app closed. " +
                "Custom alarms ring every day at the time you set, for 13 seconds. " +
                "Tap Stop on the notification to cancel, or Snooze 5 min.\n\n" +
                "Tip for any Android phone: allow Auto-start / " +
                "unrestricted battery for Hourly Beep in " +
                "Settings → Apps → Hourly Beep, so alarms survive reboot."
            setTextColor(Color.parseColor("#999999"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(16), dp(6), 0)
        })

        root.addView(TextView(this).apply {
            text = "Made by Prasoon Shrestha 🇳🇵"
            setTextColor(Color.parseColor("#BBBBBB"))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(18), dp(6), dp(4))
        })

        return ScrollView(this).apply { addView(root) }
    }

    private fun optionBox(label: String, key: String, default: Boolean): CheckBox =
        CheckBox(this).apply {
            text = label
            setTextColor(Color.parseColor("#EEEEEE"))
            textSize = 13f
            gravity = Gravity.CENTER
            isChecked = Prefs.get(this@MainActivity).getBoolean(key, default)
            background = roundedBg(Color.parseColor("#2E2E2E"), 12)
            setPadding(dp(6), dp(10), dp(6), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(6); marginStart = dp(6) }
            setOnCheckedChangeListener { _, checked ->
                Prefs.set(this@MainActivity, key, checked)
            }
        }

    private fun clockFormatBtn(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(6); marginStart = dp(6) }
            setOnClickListener { onClick() }
        }

    private fun setClockFormat(use12: Boolean) {
        Prefs.set(this, Prefs.KEY_12H, use12)
        refreshControls()
        refreshAlarms()
        updateClock()
    }

    // ---------- Custom alarms UI ----------
    private fun refreshAlarms() {
        if (!::alarmsContainer.isInitialized) return
        alarmsContainer.removeAllViews()
        val alarms = Alarms.load(this)
        if (alarms.isEmpty()) {
            alarmsContainer.addView(TextView(this).apply {
                text = "No custom alarms yet.\nTap ＋ Add alarm — e.g. 6:30 AM \"Wake up\"."
                setTextColor(Color.parseColor("#999999"))
                textSize = 13f
                gravity = Gravity.CENTER
                typeface = Typeface.MONOSPACE
                setPadding(dp(6), dp(10), dp(6), dp(10))
            })
            return
        }
        for (alarm in alarms) alarmsContainer.addView(alarmRow(alarm))
    }

    private fun alarmRow(alarm: CustomAlarm): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(Color.parseColor("#2E2E2E"), 12)
            setPadding(dp(14), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val labelView = TextView(this).apply {
            text = TimeFmt.format(this@MainActivity, alarm.hour, alarm.minute) +
                "\n" + alarm.label.ifBlank { "Alarm" } +
                "\n🔔 " + AlarmSounds.displayName(alarm)
            setTextColor(
                Color.parseColor(if (alarm.enabled) "#EEEEEE" else "#777777")
            )
            textSize = 16f
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
            setOnClickListener { pickAlarmTime(alarm) } // tap to edit
        }
        row.addView(labelView)
        row.addView(Switch(this).apply {
            isChecked = alarm.enabled
            setOnCheckedChangeListener { _, checked ->
                val list = Alarms.load(this@MainActivity)
                list.firstOrNull { it.id == alarm.id }?.let {
                    it.enabled = checked
                    Alarms.save(this@MainActivity, list)
                    if (checked) Scheduler.scheduleCustom(this@MainActivity, it)
                    else Scheduler.cancelCustom(this@MainActivity, it.id)
                }
                refreshAlarms()
            }
        })
        row.addView(Button(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(Color.parseColor("#FF8A80"))
            background = roundedBg(Color.parseColor("#3A3A3A"), 10)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                val list = Alarms.load(this@MainActivity)
                list.removeAll { it.id == alarm.id }
                Alarms.save(this@MainActivity, list)
                Scheduler.cancelCustom(this@MainActivity, alarm.id)
                refreshAlarms()
                Toast.makeText(
                    this@MainActivity, "Alarm deleted", Toast.LENGTH_SHORT
                ).show()
            }
        })
        return row
    }

    /** Step 1: pick time. Step 2: enter label text. existing != null edits it. */
    private fun pickAlarmTime(existing: CustomAlarm?) {
        val cal = Calendar.getInstance()
        val startHour = existing?.hour ?: cal.get(Calendar.HOUR_OF_DAY)
        val startMinute = existing?.minute ?: cal.get(Calendar.MINUTE)
        TimePickerDialog(
            this,
            { _, hour, minute -> pickAlarmLabel(existing, hour, minute) },
            startHour, startMinute, !Prefs.use12Hour(this)
        ).show()
    }

    private fun pickAlarmLabel(existing: CustomAlarm?, hour: Int, minute: Int) {
        val input = EditText(this).apply {
            hint = "Alarm text — e.g. Wake up, Work, Medicine"
            setText(existing?.label ?: "")
            setSelection(text.length)
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Alarm " + TimeFmt.format(this, hour, minute))
            .setView(input)
            .setPositiveButton("Next: sound") { _, _ ->
                draftExisting = existing
                draftHour = hour
                draftMinute = minute
                draftLabel = input.text.toString().trim().ifBlank { "Alarm" }
                draftSoundId = existing?.soundId ?: AlarmSounds.ORIGINAL
                draftSoundUri = existing?.soundUri
                draftSoundName = existing?.soundName
                pickAlarmSound()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveAlarm(existing: CustomAlarm?, hour: Int, minute: Int, label: String) {
        val list = Alarms.load(this)
        val alarm: CustomAlarm
        if (existing == null) {
            alarm = CustomAlarm(
                Alarms.nextId(this), hour, minute, label, true,
                draftSoundId, draftSoundUri, draftSoundName
            )
            list.add(alarm)
            requestNotificationPermission()
        } else {
            alarm = list.firstOrNull { it.id == existing.id }
                ?: CustomAlarm(existing.id, hour, minute, label, true).also { list.add(it) }
            alarm.hour = hour
            alarm.minute = minute
            alarm.label = label
            alarm.enabled = true
            alarm.soundId = draftSoundId
            alarm.soundUri = draftSoundUri
            alarm.soundName = draftSoundName
        }
        Alarms.save(this, list)
        Scheduler.scheduleCustom(this, alarm)
        refreshAlarms()
        Toast.makeText(
            this,
            "Alarm set: " + TimeFmt.format(this, hour, minute) + " — $label",
            Toast.LENGTH_LONG
        ).show()
    }


    /** Step 3: choose alarm sound. Tap a built-in to preview + select. */
    private fun pickAlarmSound() {
        soundRows = mutableMapOf()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        box.addView(TextView(this).apply {
            text = "Tap a sound to hear it, then Save."
            textSize = 13f
            setPadding(0, 0, 0, dp(8))
        })
        for ((id, name) in AlarmSounds.BUILT_INS) {
            val btn = soundRowButton("▶  $name") {
                draftSoundId = id
                draftSoundUri = null
                draftSoundName = null
                refreshSoundRows()
                Beeper.preview(this, id)
            }
            soundRows[id] = btn
            box.addView(btn)
        }
        fileRowBtn = soundRowButton("📁  Choose file from phone") { pickAudioFile() }
        box.addView(fileRowBtn)
        refreshSoundRows()

        AlertDialog.Builder(this)
            .setTitle("Alarm sound — $draftLabel")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save") { _, _ ->
                Beeper.stopAlarmSound()
                saveAlarm(draftExisting, draftHour, draftMinute, draftLabel)
            }
            .setNegativeButton("Cancel") { _, _ -> Beeper.stopAlarmSound() }
            .setOnDismissListener { Beeper.stopAlarmSound() }
            .show()
    }

    private fun soundRowButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 15f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            setOnClickListener { onClick() }
        }

    /** Highlights the currently selected sound row. */
    private fun refreshSoundRows() {
        for ((id, btn) in soundRows) {
            val selected = draftSoundId == id
            btn.background = roundedBg(
                Color.parseColor(if (selected) "#37C978" else "#333333"), 12
            )
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#EEEEEE"))
        }
        fileRowBtn?.let { btn ->
            val selected = draftSoundId == AlarmSounds.FILE
            btn.text = if (selected && !draftSoundName.isNullOrBlank()) {
                "📁  " + draftSoundName
            } else {
                "📁  Choose file from phone"
            }
            btn.background = roundedBg(
                Color.parseColor(if (selected) "#37C978" else "#333333"), 12
            )
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#EEEEEE"))
        }
    }

    private fun pickAudioFile() {
        Beeper.stopAlarmSound()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQ_PICK_AUDIO)
        } catch (e: Exception) {
            Toast.makeText(this, "No file picker found", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_AUDIO || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: Exception) {
            // Some providers don't offer persistable grants; URI may still work
        }
        draftSoundId = AlarmSounds.FILE
        draftSoundUri = uri.toString()
        draftSoundName = queryDisplayName(uri) ?: "My file"
        refreshSoundRows()
        justPickedFile = true
        Beeper.preview(this, AlarmSounds.FILE, draftSoundUri)
    }

    private fun queryDisplayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 5001)
        }
    }

    // ---------- Logic ----------
    private fun onToggle() {
        val nowEnabled = !Prefs.enabled(this)
        Prefs.set(this, Prefs.KEY_ENABLED, nowEnabled)
        if (nowEnabled) {
            Scheduler.scheduleNext(this)
            Beeper.play(this) // confirmation beep, like Casio SIG on
            if (!Scheduler.canScheduleExact(this)) openExactAlarmSettings()
        } else {
            Scheduler.cancel(this)
        }
        refreshControls()
        updateClock()
    }

    private fun refreshControls() {
        val enabled = Prefs.enabled(this)
        toggleBtn.text = if (enabled) "⏸ Turn OFF hourly beep" else "▶ Turn ON hourly beep"
        toggleBtn.setTextColor(if (enabled) Color.WHITE else Color.parseColor("#111111"))
        toggleBtn.background = roundedBg(
            Color.parseColor(if (enabled) "#37C978" else "#F5C518"), 12
        )
        sigView.text = if (enabled) "((•)) SIG ON" else "SIG OFF"
        permBtn.visibility =
            if (Scheduler.canScheduleExact(this)) android.view.View.GONE
            else android.view.View.VISIBLE
        if (::btn12h.isInitialized) {
            val use12 = Prefs.use12Hour(this)
            btn12h.background = roundedBg(
                Color.parseColor(if (use12) "#37C978" else "#333333"), 12
            )
            btn12h.setTextColor(if (use12) Color.WHITE else Color.parseColor("#EEEEEE"))
            btn24h.background = roundedBg(
                Color.parseColor(if (use12) "#333333" else "#37C978"), 12
            )
            btn24h.setTextColor(if (use12) Color.parseColor("#EEEEEE") else Color.WHITE)
        }
    }

    private fun updateClock() {
        val now = Date()
        dateView.text = SimpleDateFormat("EEE yyyy-MM-dd", Locale.US)
            .format(now).uppercase(Locale.US)
        val use12 = Prefs.use12Hour(this)
        timeView.textSize = if (use12) 44f else 56f
        timeView.text = SimpleDateFormat(
            if (use12) "h:mm:ss a" else "HH:mm:ss", Locale.US
        ).format(now)
        nextView.text = if (Prefs.enabled(this)) {
            val nextMillis = Scheduler.nextHourMillis()
            val next = Date(nextMillis)
            val mins = ((next.time - now.time) / 60000).toInt()
            val cal = Calendar.getInstance().apply { timeInMillis = nextMillis }
            "Next beep: " + TimeFmt.format(
                this, cal.get(Calendar.HOUR_OF_DAY), 0
            ) + " (in $mins min)"
        } else {
            "Next beep: --:--"
        }
    }

    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")))
            }
        }
    }

    private fun requestBatteryExemption() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")))
            }
        }
    }
}
