# Hourly Beep

A digital-watch style hourly signal app: beep-beep every hour, on
the hour, exactly on time — plus custom alarms with your own text
and sounds.

**Made by Prasoon Shrestha 🇳🇵** while learning GitHub and Android.

## Android app (v1.8)

Native Kotlin app in [`android/`](android/) — no AndroidX, no
external dependencies, Android 8.0+.

- Hourly beep exactly on the hour (alarm-clock alarm, works with
  screen off / app closed), sampled real watch beep sound
- Custom alarms with label text (e.g. "Wake up", "Work"), daily
- Alarm sounds: original beep, gentle chime, digital alarm, bell,
  or your own music/sound file from the phone
- Alarm rings 13 seconds; big full-screen **Stop** / **Snooze
  5 min** buttons
- 12-hour / 24-hour clock selection
- Double beep, vibrate, night silence options

Build instructions: [`android/BUILD.md`](android/BUILD.md).
Note: the sampled beep PCM assets are binary and not in this repo;
see `android/app/src/main/assets/README.md` to recreate them
(the app falls back to a synthesized beep without them).

## Web version

`index.html` + `manifest.json` — a small mobile web app with an
LCD watch face that beeps on the hour while the page stays open.
Installable to the home screen (PWA manifest).

## Roadmap

- [x] Native Android version (Kotlin) with exact alarms
- [x] Custom alarms with text and sounds
- [ ] Google Play Store release
- [ ] Half-hour beep option
