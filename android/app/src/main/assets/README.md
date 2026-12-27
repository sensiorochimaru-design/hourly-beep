# Beep sound assets (not in repo)

The app plays sampled beep sounds from two binary PCM files that are
not stored in this repository:

- `casio_double.pcm` — double beep (beep-beep), raw 16-bit mono
  44100 Hz PCM, both beeps in one buffer with the original gap
- `casio_single.pcm` — single beep, same format

They were sampled from a recording of a real digital watch hourly
signal. To recreate: record a watch beeping, extract one beep and
the double-beep pair, normalize, add 3 ms fades, and export as raw
signed 16-bit little-endian mono PCM at 44100 Hz with the names
above. Without these files the app falls back to a synthesized
smooth sine beep (see Beeper.kt).
