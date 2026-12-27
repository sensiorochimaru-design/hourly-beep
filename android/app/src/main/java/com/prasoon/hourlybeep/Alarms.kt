package com.prasoon.hourlybeep

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/** A user-created daily alarm with a label, e.g. 06:30 "Wake up". */
data class CustomAlarm(
    val id: Long,
    var hour: Int,
    var minute: Int,
    var label: String,
    var enabled: Boolean,
    /** AlarmSounds id: original/chime/digital/bell, or "file" for own file. */
    var soundId: String = AlarmSounds.ORIGINAL,
    /** Persisted content URI when soundId == "file". */
    var soundUri: String? = null,
    /** Display name of the picked file when soundId == "file". */
    var soundName: String? = null
)

/** Persistence for custom alarms in SharedPreferences as JSON. */
object Alarms {
    private const val KEY_ALARMS = "custom_alarms"
    private const val KEY_NEXT_ID = "custom_alarm_next_id"

    fun load(ctx: Context): MutableList<CustomAlarm> {
        val raw = Prefs.get(ctx).getString(KEY_ALARMS, null) ?: return mutableListOf()
        val list = mutableListOf<CustomAlarm>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    CustomAlarm(
                        id = o.getLong("id"),
                        hour = o.getInt("hour"),
                        minute = o.getInt("minute"),
                        label = o.optString("label", "Alarm"),
                        enabled = o.optBoolean("enabled", true),
                        // Alarms saved before v1.5 have no sound: original beep
                        soundId = o.optString("soundId", AlarmSounds.ORIGINAL)
                            .ifBlank { AlarmSounds.ORIGINAL },
                        soundUri = o.optString("soundUri", "").ifBlank { null },
                        soundName = o.optString("soundName", "").ifBlank { null }
                    )
                )
            }
        } catch (e: Exception) {
            // Corrupt data: start fresh rather than crash
            return mutableListOf()
        }
        return list.sortedWith(compareBy({ it.hour }, { it.minute })).toMutableList()
    }

    fun save(ctx: Context, alarms: List<CustomAlarm>) {
        val arr = JSONArray()
        for (a in alarms) {
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("hour", a.hour)
                    .put("minute", a.minute)
                    .put("label", a.label)
                    .put("enabled", a.enabled)
                    .put("soundId", a.soundId)
                    .put("soundUri", a.soundUri ?: "")
                    .put("soundName", a.soundName ?: "")
            )
        }
        Prefs.get(ctx).edit().putString(KEY_ALARMS, arr.toString()).apply()
    }

    fun nextId(ctx: Context): Long {
        val prefs = Prefs.get(ctx)
        val id = prefs.getLong(KEY_NEXT_ID, 1L)
        prefs.edit().putLong(KEY_NEXT_ID, id + 1).apply()
        return id
    }

    fun find(ctx: Context, id: Long): CustomAlarm? = load(ctx).firstOrNull { it.id == id }

    /** Next daily trigger time (today if still ahead, otherwise tomorrow). */
    fun nextTriggerMillis(hour: Int, minute: Int, from: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = from
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= from) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }
}

/** Time display honoring the user's 12h / 24h choice. */
object TimeFmt {
    fun format(ctx: Context, hour: Int, minute: Int): String =
        if (Prefs.use12Hour(ctx)) {
            val h12 = when {
                hour == 0 -> 12
                hour > 12 -> hour - 12
                else -> hour
            }
            val ampm = if (hour < 12) "AM" else "PM"
            String.format(Locale.US, "%d:%02d %s", h12, minute, ampm)
        } else {
            String.format(Locale.US, "%02d:%02d", hour, minute)
        }
}
