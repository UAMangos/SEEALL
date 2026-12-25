package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

private const val SR = 22050

/** Звуки эфира синтезируются в коде: одна петля за раз плюс щелчок. */
internal class RadioSynth {
    private var loop: AudioTrack? = null
    private var click: AudioTrack? = null

    private fun track(data: ShortArray) = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(data.size * 2).build()
        .also { it.write(data, 0, data.size) }

    private fun noise(seconds: Int, level: Float): ShortArray {
        var low = 0f
        return ShortArray(SR * seconds) {
            low = low * 0.85f + (Random.nextFloat() - 0.5f) * 0.3f
            val swell = 0.75f + 0.25f * sin(2 * PI * it / SR).toFloat()
            (low * swell * level).toInt().toShort()
        }
    }

    /** 0 — шум, 1 — морзянка «CQ», 2 — сигналы рации. */
    private fun scene(kind: Int): ShortArray {
        if (kind == 0) return noise(4, 9000f)
        val out = noise(6, 2500f)
        fun beep(from: Double, length: Double, hz: Double) {
            val start = (from * SR).toInt()
            val n = (length * SR).toInt()
            for (i in 0 until n) {
                val fade = minOf(1.0, i / 200.0, (n - i) / 200.0)
                out[start + i] = (out[start + i] + sin(2 * PI * hz * i / SR) * 4000 * fade).toInt().toShort()
            }
        }
        if (kind == 1) {
            var t = 0.2
            for (c in "-.-. --.-") {
                val length = if (c == '-') 0.24 else 0.08
                if (c != ' ') beep(t, length, 650.0)
                t += length + if (c == ' ') 0.2 else 0.08
            }
        } else {
            beep(0.5, 0.12, 880.0); beep(0.66, 0.18, 660.0); beep(3.8, 0.25, 520.0)
        }
        return out
    }

    fun play(kind: Int, volume: Float = 1f) {
        stop()
        loop = runCatching {
            val data = scene(kind)
            track(data).apply { setLoopPoints(0, data.size, -1); setVolume(volume); play() }
        }.getOrNull()
    }

    fun stop() {
        loop?.release()
        loop = null
    }

    fun click() {
        runCatching {
            val t = click ?: track(ShortArray(SR / 20) {
                (sin(2 * PI * 320 * it / SR) * exp(-it / 150.0) * 9000).toInt().toShort()
            }).also { click = it }
            t.stop(); t.reloadStaticData(); t.play()
        }
    }

    fun release() {
        stop()
        click?.release()
        click = null
    }
}
