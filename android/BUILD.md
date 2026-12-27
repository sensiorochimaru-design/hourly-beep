# Hourly Beep — Android app

Native Android version of Hourly Beep: hourly signal + custom alarms.
Beeps (beep-beep) every hour on the hour, even with the screen off.

- Package: `com.prasoon.hourlybeep`
- Language: Kotlin, single activity, no AndroidX / no external dependencies
- minSdk 26 (Android 8.0), targetSdk/compileSdk 34

## Install on any Android phone

1. Copy `hourly-beep.apk` to the phone (or download it) and tap it.
2. If asked, allow **Install unknown apps** for your file manager/browser.
3. Open the app, tap **Turn ON hourly beep** — you hear a confirmation beep.
4. If an orange button appears, tap it and allow **exact alarms**
   (Settings → Apps → Hourly Beep → Alarms & reminders → Allow).
   Without this, beeps may be a few minutes late.
5. Tap **Battery: allow background running** and allow it, so the battery saver
   battery saver does not kill the hourly alarm.
6. Also enable **Auto-launch** for Hourly Beep
   (Settings → Apps → Hourly Beep → Auto-launch) so it reschedules after reboot.
7. Volume: beep plays on the **alarm volume** stream. Check alarm volume
   is up (Settings → Sound). Vibration works even if volume is low.

Options in the app: double beep (default on), vibrate (default on),
night silence 23:00–06:00 (default off), 12-hour / 24-hour clock
(default 24-hour). Settings are saved automatically.

## Custom alarms (v1.3)

Tap **＋ Add alarm**, pick a time, type a label (e.g. "Wake up",
"Work", "Medicine"), Save. Alarms repeat daily at the exact time
(alarm-clock alarm, screen off OK), play beep-beep twice + vibration,
and show the label as a notification (allow notifications when asked
on Android 13+; beep still works if denied). Tap an alarm to edit it,
use the switch to enable/disable, ✕ to delete. Alarms reschedule
after firing, on app open, and after reboot.

## Alarm sound timing, Stop & Snooze (v1.6)

Custom alarm sound plays for **13 seconds** by default, then stops
automatically (gentle fade-out). Built-in sounds repeat their pattern
to fill 13 s; a file from the phone loops if shorter than 13 s and
fades out at 13 s. When an alarm rings, a pop-out (heads-up)
notification shows the label with two buttons:

- **Stop** — stops the sound immediately and dismisses the notification.
- **Snooze 5 min** — stops the sound and rings again exactly 5 minutes
  later with the same label and sound (can snooze repeatedly). A quiet
  "Snoozed until HH:MM" notification confirms it. Snooze is a one-off;
  the daily alarm keeps its normal schedule. Disabling or deleting an
  alarm also cancels a pending snooze.

Opening the app also stops a ringing alarm. The notification dismisses
itself shortly after the 13 s sound ends if untouched. Hourly beep is
unchanged.

Note: this is a debug-signed APK for personal use, not a Play Store release.

## How scheduling works

- `AlarmManager.setExactAndAllowWhileIdle(RTC_WAKEUP)` schedules the next
  `:00`. No foreground service, so battery use is near zero.
- `BeepReceiver` plays the beep (AudioTrack, ~2093 Hz, 120 ms, double beep
  220 ms apart, alarm stream) + optional vibration, then schedules the
  next hour. Night silence skips the sound but keeps the chain going.
- `BootReceiver` reschedules after reboot if the signal was ON.
- If exact-alarm permission is not granted, it falls back to an inexact
  allow-while-idle alarm and the app shows a button to grant permission.

## Rebuild

Requirements: JDK 17, Android SDK (platform 34, build-tools 34.0.0),
Kotlin compiler 1.9.x. No Gradle needed — the build is a small script:

```bash
cd ~/workspace/hourly-beep-android
./build.sh
# produces ./hourly-beep.apk (debug signed)
```

The script uses `aapt2` (resources + manifest), `kotlinc` (Kotlin → JVM
bytecode against android.jar), `d8` (dex), `zipalign`, and `apksigner`
with a debug keystore it generates at `debug.keystore` if missing.

Expected tool locations (override with env vars `ANDROID_SDK`, `KOTLINC`):
- SDK: `~/workspace/android-sdk`
- Kotlin: `~/workspace/kotlinc`

## Source layout

```
app/src/main/AndroidManifest.xml
app/src/main/java/com/prasoon/hourlybeep/
  MainActivity.kt   Casio-style UI (programmatic, no XML layouts)
  Beeper.kt         tone + vibration
  Scheduler.kt      exact alarm for next hour
  Receivers.kt      hourly beep + boot reschedule
  Prefs.kt          SharedPreferences settings
app/src/main/res/   launcher icon (vector), colors
```

## Alarm sounds (v1.5)

Each custom alarm has its own sound, chosen in the add/edit flow
(time → label → sound). Built-ins, tap to preview: **Original beep**
(sampled double beep, repeated), **Gentle chime** (soft sine arpeggio),
**Digital alarm** (beep-beep-beep-beep), **Bell** (harmonic bell decay).
Or **Choose file from phone** picks any audio file
(`ACTION_OPEN_DOCUMENT`, persistable URI permission, stored per alarm);
it plays on the alarm stream for up to 30 s, falling back to the
original beep if the file is unavailable. Built-ins repeat 3 times.
Opening the app (or tapping the alarm notification) stops the sound.
Existing alarms keep the original beep. Hourly beep is unchanged.

## 13-second ring, Stop / Snooze (v1.6)

Custom alarms ring for 13 seconds by default (built-ins repeat to fill
13 s with a fade-out; own file loops/fades at 13 s), then stop.
Heads-up notification with Stop and Snooze 5 min actions; snooze is a
one-off ring 5 minutes later with the same label/sound.

## Big-button alarm screen (v1.7)

Notification action buttons are system-sized and cannot be enlarged,
so a ringing custom alarm now opens `AlarmActivity`: full-screen
(over lock screen, screen turns on), label + time on the LCD panel,
huge full-width STOP and SNOOZE 5 MIN buttons. Notification uses
`fullScreenIntent` (USE_FULL_SCREEN_INTENT); on Android 14+ the app
shows an orange button to grant it if needed, otherwise the heads-up
notification with actions still shows and tapping it opens the alarm
screen. Opening the alarm screen does not stop the sound; it
auto-closes when the 13 s ring ends.

Responsiveness fix: v1.6 stopped sound with AudioTrack flush/release
and MediaPlayer.stop() on the main thread, which can block — taps
queued and needed 3-4 clicks. `stopAlarmSound()` now silences
instantly (volume 0 + pause) and releases on a background thread, so
Stop/Snooze respond on the first tap.

## Text update (v1.8)

Bottom tip is now phone-brand-neutral ("Tip for any Android phone:
allow Auto-start / unrestricted battery…") instead of realme-specific,
and a "Made by Prasoon Shrestha 🇳🇵" credit line was added at the
bottom of the main screen. No functional changes.
