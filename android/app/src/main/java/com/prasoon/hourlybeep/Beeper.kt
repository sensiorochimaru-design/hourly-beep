package com.prasoon.hourlybeep

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.PowerManager
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Built-in alarm sounds a custom alarm can use. */
object AlarmSounds {
    const val ORIGINAL = "original"
    const val CHIME = "chime"
    const val DIGITAL = "digital"
    const val BELL = "bell"
    const val FILE = "file"

    /** id -> display name, in chooser order. */
    val BUILT_INS: List<Pair<String, String>> = listOf(
        ORIGINAL to "Original beep",
        CHIME to "Gentle chime",
        DIGITAL to "Digital alarm",
        BELL to "Bell"
    )

    fun displayName(alarm: CustomAlarm): String =
        if (alarm.soundId == FILE) {
            alarm.soundName?.ifBlank { null } ?: "My file"
        } else {
            BUILT_INS.firstOrNull { it.first == alarm.soundId }?.second ?: "Original beep"
        }
}

/**
 * Hourly beep (sampled original double-beep, one AudioTrack buffer) and
 * custom-alarm sounds (built-in synthesized patterns or a user file).
 *
 * Alarm/preview playback registers itself in [currentTrack]/[currentPlayer]
 * so opening the app (MainActivity onCreate/onResume) can stop it.
 */
object Beeper {

    /** Default custom-alarm sound length: 13 seconds, then auto-stop. */
    const val ALARM_SOUND_MS = 13_000L

    @Volatile private var currentTrack: AudioTrack? = null
    @Volatile private var currentPlayer: MediaPlayer? = null
    @Volatile private var currentVibrator: Vibrator? = null
    /** Incremented on every stop/new playback; stale threads check it. */
    @Volatile private var generation = 0
    /** When the currently ringing alarm sound ends (epoch ms), 0 if none. */
    @Volatile var ringingUntilMs: Long = 0L
    /** True while the big-button AlarmActivity is on screen. MainActivity
     *  must not stop the alarm in that case. */
    @Volatile var alarmScreenShowing: Boolean = false

    // ---------- Hourly beep (unchanged) ----------

    fun play(ctx: Context) {
        val double = Prefs.doubleBeep(ctx)
        Thread {
            // One single audio buffer containing BOTH beeps exactly as
            // recorded from Prasoon's watch (original gap preserved).
            // Playing two separate clips glitched (sometimes 1, sometimes 2).
            if (!playPcmAsset(ctx, if (double) "casio_double.pcm" else "casio_single.pcm", -1)) {
                beepOnce()
            }
        }.start()
        if (Prefs.vibrate(ctx)) vibrate(ctx, double)
    }

    // ---------- Custom alarm ringing ----------

    /**
     * Rings with the alarm's chosen sound for [ALARM_SOUND_MS] (13 s),
     * then stops automatically. Built-ins repeat their pattern to fill
     * 13 s (one buffer, gentle fade-out at the end); a user file loops
     * if shorter than 13 s and fades out at 13 s. Stop / Snooze on the
     * notification, or opening the app, ends it early.
     * [onDone] runs when playback ends or is stopped (used for goAsync).
     */
    fun playAlarm(ctx: Context, alarm: CustomAlarm, onDone: () -> Unit = {}) {
        val gen = nextGeneration()
        ringingUntilMs = System.currentTimeMillis() + ALARM_SOUND_MS
        val wakeLock = try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HourlyBeep:alarm").apply {
                setReferenceCounted(false)
                acquire(ALARM_SOUND_MS + 5_000)
            }
        } catch (e: Exception) { null }
        Thread {
            try {
                val playedFile = alarm.soundId == AlarmSounds.FILE &&
                    !alarm.soundUri.isNullOrBlank() &&
                    playFile(ctx, Uri.parse(alarm.soundUri), gen,
                        maxMs = ALARM_SOUND_MS, loop = true, fadeOut = true)
                if (!playedFile && gen == generation) {
                    // Built-in, or fallback when the file is unavailable
                    val id = if (alarm.soundId == AlarmSounds.FILE) {
                        AlarmSounds.ORIGINAL
                    } else alarm.soundId
                    playSamples(alarmBuffer(ctx, id), gen)
                }
            } catch (e: Exception) {
                // Never crash the receiver over sound
            } finally {
                if (gen == generation) stopVibration()
                try { if (wakeLock?.isHeld == true) wakeLock.release() } catch (e: Exception) {}
                onDone()
            }
        }.start()
        if (Prefs.vibrate(ctx)) vibrateAlarm(ctx)
    }

    /** Short preview for the sound chooser (one pattern / file start). */
    fun preview(ctx: Context, soundId: String, soundUri: String? = null) {
        val gen = nextGeneration()
        Thread {
            try {
                val playedFile = soundId == AlarmSounds.FILE &&
                    !soundUri.isNullOrBlank() &&
                    playFile(ctx, Uri.parse(soundUri), gen, maxMs = 6_000)
                if (!playedFile && gen == generation) {
                    playBuiltInOnce(
                        ctx,
                        if (soundId == AlarmSounds.FILE) AlarmSounds.ORIGINAL else soundId,
                        gen
                    )
                }
            } catch (e: Exception) {
                // Preview failure is non-fatal
            }
        }.start()
    }

    /**
     * Stops any ringing alarm / preview INSTANTLY and never blocks the
     * caller. v1.6 did AudioTrack.flush()/release() and MediaPlayer.stop()
     * on the main thread — those can block, so Stop/Snooze taps queued up
     * and needed 3-4 clicks. Now: silence immediately (volume 0 + pause,
     * both fast), release on a background thread.
     */
    fun stopAlarmSound() {
        generation++
        ringingUntilMs = 0L
        stopVibration()
        val track = currentTrack; currentTrack = null
        val player = currentPlayer; currentPlayer = null
        try { track?.setVolume(0f) } catch (e: Exception) {}
        try { track?.pause() } catch (e: Exception) {}
        try { player?.setVolume(0f, 0f) } catch (e: Exception) {}
        if (track != null || player != null) {
            Thread {
                try { track?.flush() } catch (e: Exception) {}
                try { track?.release() } catch (e: Exception) {}
                try { player?.stop() } catch (e: Exception) {}
                try { player?.release() } catch (e: Exception) {}
            }.start()
        }
    }

    private fun stopVibration() {
        try { currentVibrator?.cancel() } catch (e: Exception) {}
        currentVibrator = null
    }

    private fun nextGeneration(): Int {
        stopAlarmSound()
        return generation
    }

    // ---------- Built-in patterns (synthesized, smooth envelopes) ----------

    private fun playBuiltInOnce(ctx: Context, soundId: String, gen: Int) {
        playSamples(patternSamples(ctx, soundId), gen)
    }

    /** One pattern of a built-in sound (preview / building block). */
    private fun patternSamples(ctx: Context, soundId: String): ShortArray =
        when (soundId) {
            AlarmSounds.CHIME -> chimeSamples()
            AlarmSounds.DIGITAL -> digitalSamples()
            AlarmSounds.BELL -> bellSamples()
            else -> pcmAssetSamples(ctx, "casio_double.pcm") ?: fallbackBeepSamples()
        }

    /**
     * The built-in pattern repeated with a short gap to fill exactly
     * [ALARM_SOUND_MS], with a gentle fade-out over the last 400 ms so
     * the automatic stop has no click. One buffer = no glitching.
     */
    private fun alarmBuffer(ctx: Context, soundId: String): ShortArray {
        val pattern = patternSamples(ctx, soundId)
        val total = (SR * ALARM_SOUND_MS / 1000).toInt()
        val gap = SR * 500 / 1000
        val out = ShortArray(total)
        var pos = 0
        while (pos < total) {
            val n = minOf(pattern.size, total - pos)
            System.arraycopy(pattern, 0, out, pos, n)
            pos += pattern.size + gap
        }
        val fade = SR * 400 / 1000
        for (i in 0 until fade) {
            val idx = total - fade + i
            val g = 0.5 + 0.5 * kotlin.math.cos(PI * i / fade) // 1 -> 0
            out[idx] = (out[idx] * g).toInt().toShort()
        }
        return out
    }

    private const val SR = 44100

    /** Gentle chime: E5-G5-B5-E6 sine bells, staggered, decaying. */
    private fun chimeSamples(): ShortArray {
        val durationMs = 1700
        val out = DoubleArray(SR * durationMs / 1000)
        val notes = doubleArrayOf(659.25, 783.99, 987.77, 1318.51)
        for ((idx, freq) in notes.withIndex()) {
            val start = SR * 190 * idx / 1000
            for (i in start until out.size) {
                val t = (i - start).toDouble() / SR
                val env = exp(-3.2 * t) * (1 - exp(-90 * t)) // soft attack, decay
                out[i] += env * (sin(2 * PI * freq * t) + 0.25 * sin(2 * PI * freq * 2 * t))
            }
        }
        return toPcm(out, 0.55)
    }

    /** Digital alarm: beep-beep-beep-beep, 1568 Hz sine, smooth edges. */
    private fun digitalSamples(): ShortArray {
        val beepMs = 130
        val gapMs = 90
        val totalMs = 4 * beepMs + 3 * gapMs
        val out = DoubleArray(SR * totalMs / 1000)
        val freq = 1567.98 // G6
        for (b in 0 until 4) {
            val start = SR * b * (beepMs + gapMs) / 1000
            val len = SR * beepMs / 1000
            val attack = SR * 12 / 1000
            val release = SR * 25 / 1000
            for (i in 0 until len) {
                val t = i.toDouble() / SR
                val fade = when {
                    i < attack -> 0.5 - 0.5 * kotlin.math.cos(PI * i / attack)
                    i > len - release -> 0.5 - 0.5 * kotlin.math.cos(PI * (len - i) / release)
                    else -> 1.0
                }
                out[start + i] = fade * (sin(2 * PI * freq * t) + 0.12 * sin(2 * PI * freq * 2 * t))
            }
        }
        return toPcm(out, 0.5)
    }

    /** Bell: 880 Hz with inharmonic partials, long decay, struck twice. */
    private fun bellSamples(): ShortArray {
        val durationMs = 2100
        val out = DoubleArray(SR * durationMs / 1000)
        val partials = arrayOf(
            880.0 to 1.0, 1318.5 to 0.55, 1760.0 to 0.45,
            2637.0 to 0.28, 3520.0 to 0.16
        )
        for (strike in 0..1) {
            val start = SR * 950 * strike / 1000
            for (i in start until out.size) {
                val t = (i - start).toDouble() / SR
                val env = exp(-2.6 * t) * (1 - exp(-160 * t))
                var v = 0.0
                for ((freq, amp) in partials) v += amp * sin(2 * PI * freq * t)
                out[i] += env * v
            }
        }
        return toPcm(out, 0.5)
    }

    private fun toPcm(samples: DoubleArray, gain: Double): ShortArray {
        val peak = samples.maxOfOrNull { kotlin.math.abs(it) } ?: 1.0
        val scale = if (peak > 0) gain / peak else gain
        return ShortArray(samples.size) {
            (samples[it] * scale * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    // ---------- Playback engines ----------

    /** Reads a raw 16-bit mono 44100 Hz PCM asset into samples. */
    private fun pcmAssetSamples(ctx: Context, asset: String): ShortArray? = try {
        val bytes = ctx.assets.open(asset).use { it.readBytes() }
        ShortArray(bytes.size / 2) { i ->
            ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort()
        }
    } catch (e: Exception) {
        null
    }

    /** Plays raw 16-bit mono 44100 Hz PCM asset in one AudioTrack buffer. */
    private fun playPcmAsset(ctx: Context, asset: String, gen: Int): Boolean {
        val samples = pcmAssetSamples(ctx, asset) ?: return false
        playSamples(samples, gen)
        return true
    }

    private fun playSamples(samples: ShortArray, gen: Int) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(alarmAttributes())
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SR)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(samples, 0, samples.size)
        if (gen >= 0) {
            if (gen != generation) { track.release(); return }
            currentTrack = track
        }
        track.play()
        var remaining = samples.size * 1000L / SR + 80
        while (remaining > 0 && (gen < 0 || gen == generation)) {
            val step = minOf(remaining, 100L)
            Thread.sleep(step)
            remaining -= step
        }
        try { track.release() } catch (e: Exception) {}
        if (currentTrack === track) currentTrack = null
    }

    /** Plays a user-picked audio file on the alarm stream. False if unavailable. */
    private fun playFile(
        ctx: Context, uri: Uri, gen: Int, maxMs: Long,
        loop: Boolean = false, fadeOut: Boolean = false
    ): Boolean {
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(alarmAttributes())
            player.setDataSource(ctx, uri)
            player.prepare()
            if (gen != generation) { player.release(); return true }
            currentPlayer = player
            player.isLooping = loop // short files repeat to fill the time
            player.start()
            val deadline = System.currentTimeMillis() + maxMs
            while (gen == generation && System.currentTimeMillis() < deadline) {
                if (!player.isPlaying && !loop) break
                if (fadeOut) {
                    val left = deadline - System.currentTimeMillis()
                    if (left < 600) {
                        val v = (left.coerceAtLeast(0) / 600f)
                        try { player.setVolume(v, v) } catch (e: Exception) {}
                    }
                }
                Thread.sleep(100)
            }
            try { if (player.isPlaying) player.stop() } catch (e: Exception) {}
            player.release()
            if (currentPlayer === player) currentPlayer = null
            true
        } catch (e: Exception) {
            try { player.release() } catch (e2: Exception) {}
            if (currentPlayer === player) currentPlayer = null
            false
        }
    }

    private fun alarmAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Fallback synthesized beep samples if the sampled asset cannot be read. */
    private fun fallbackBeepSamples(): ShortArray {
        val durationMs = 140
        val freq = 2048.0
        val numSamples = SR * durationMs / 1000
        val samples = ShortArray(numSamples)
        val attack = SR * 15 / 1000
        val release = SR * 35 / 1000
        for (i in 0 until numSamples) {
            val t = i.toDouble() / SR
            val raw = sin(2 * PI * freq * t) + 0.12 * sin(2 * PI * freq * 2 * t)
            val fade = when {
                i < attack -> 0.5 - 0.5 * kotlin.math.cos(PI * i / attack)
                i > numSamples - release ->
                    0.5 - 0.5 * kotlin.math.cos(PI * (numSamples - i) / release)
                else -> 1.0
            }
            samples[i] = (raw * fade * 0.42 * Short.MAX_VALUE).toInt().toShort()
        }
        return samples
    }

    private fun beepOnce() = playSamples(fallbackBeepSamples(), -1)

    // ---------- Vibration ----------

    private fun vibrator(ctx: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    private fun vibrate(ctx: Context, double: Boolean) {
        val pattern = if (double) longArrayOf(0, 120, 100, 120) else longArrayOf(0, 120)
        vibrator(ctx)?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

    private fun vibrateAlarm(ctx: Context) {
        val v = vibrator(ctx) ?: return
        currentVibrator = v
        // Repeats while the alarm rings; stopAlarmSound()/sound end cancels
        v.vibrate(
            VibrationEffect.createWaveform(
                longArrayOf(0, 300, 200, 300, 700), 0
            )
        )
    }
}
