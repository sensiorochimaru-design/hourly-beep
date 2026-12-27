package com.prasoon.hourlybeep

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val NAME = "hourly_beep"
    const val KEY_ENABLED = "enabled"
    const val KEY_DOUBLE = "double_beep"
    const val KEY_VIBRATE = "vibrate"
    const val KEY_NIGHT = "night_silence"
    const val KEY_12H = "use_12_hour"

    fun get(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = get(ctx).getBoolean(KEY_ENABLED, false)
    fun doubleBeep(ctx: Context) = get(ctx).getBoolean(KEY_DOUBLE, true)
    fun vibrate(ctx: Context) = get(ctx).getBoolean(KEY_VIBRATE, true)
    fun nightSilence(ctx: Context) = get(ctx).getBoolean(KEY_NIGHT, false)
    fun use12Hour(ctx: Context) = get(ctx).getBoolean(KEY_12H, false)

    fun set(ctx: Context, key: String, value: Boolean) {
        get(ctx).edit().putBoolean(key, value).apply()
    }
}
