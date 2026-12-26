# Hourly Beep — Casio Style

A small mobile web app that beeps every hour on the hour, like the
hourly signal (SIG) on a Casio F-91W digital watch.

Built by Prasoon (sensiorochimaru-design) while learning GitHub.

## Features

- Casio-style LCD watch face with live time and date
- Double beep (beep-beep) every hour, on the hour
- Optional vibration
- Optional night silence (23:00–06:00)
- Test beep button
- Keeps the screen awake while enabled (where supported)
- Installable to the home screen (PWA manifest)

## How to use

1. Open `index.html` in a mobile browser.
2. Tap **Turn ON hourly beep** — you will hear a confirmation beep,
   just like turning on SIG on the watch.
3. Keep the page open. It beeps at :00 every hour.

> Note: browsers can pause sound when a tab is fully closed.
> For a true always-on alarm, a native Android app with a
> foreground service / exact alarm is the next step.

## Tech

Plain HTML, CSS and JavaScript. The beep is generated with the
Web Audio API (square wave, ~2 kHz) — no audio files needed.

## Roadmap

- [ ] Native Android version (Kotlin) with exact alarms
- [ ] Half-hour beep option
- [ ] Different beep sounds
