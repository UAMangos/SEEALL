package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.invisible.app.audio.AudioEngine
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private const val RATE = 22050
private const val LOOP_S = 32

/** Спокойная музыка и мягкие сигналы игры. Всё синтезируется в коде, без файлов. */
internal class GameSounds {
    private var music: AudioTrack? = null
    private var chime: AudioTrack? = null
    private var thud: AudioTrack? = null
    private var tick: AudioTrack? = null
    private var released = false

    /** Считает петлю и сигналы. Вызывать из фонового потока. */
    fun prepare() {
        val loop = track(renderMusic())
        loop?.setLoopPoints(0, RATE * LOOP_S, -1)
        val found = track(renderSignal(0.9, listOf(523.25, 659.25, 783.99), 0.09, 4.0, 0.16))
        val miss = track(renderSignal(0.25, listOf(110.0), 0.0, 16.0, 0.30))
        val clock = track(renderSignal(0.12, listOf(392.0), 0.0, 35.0, 0.14))
        synchronized(this) {
            if (released) {
                listOf(loop, found, miss, clock).forEach { it?.release() }
            } else {
                music = loop
                chime = found
                thud = miss
                tick = clock
            }
        }
    }

    @Synchronized
    fun playMusic() {
        if (AudioEngine.enabled) runCatching { music?.play() }
    }

    @Synchronized
    fun pauseMusic() {
        runCatching { music?.pause() }
    }

    /** Приглушает музыку, пока звучит реплика. */
    @Synchronized
    fun duck(quiet: Boolean) {
        runCatching { music?.setVolume(if (quiet) 0.3f else 1f) }
    }

    fun found() = shot(chime, 1f)
    fun miss() = shot(thud, 1f)
    fun tick(volume: Float) = shot(tick, volume)

    @Synchronized
    private fun shot(track: AudioTrack?, volume: Float) {
        if (released || !AudioEngine.enabled || track == null) return
        runCatching {
            track.stop()
            track.reloadStaticData()
            track.setVolume(volume)
            track.play()
        }
    }

    @Synchronized
    fun release() {
        released = true
        listOf(music, chime, thud, tick).forEach { runCatching { it?.release() } }
        music = null
        chime = null
        thud = null
        tick = null
    }

    private fun track(data: ShortArray): AudioTrack? = runCatching {
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(data.size * 2)
            .build()
            .also { it.write(data, 0, data.size) }
    }.getOrNull()

    /** 32 секунды тёплых аккордов и редких нот. Хвосты заворачиваются в начало, поэтому стыка не слышно. */
    private fun renderMusic(): ShortArray {
        val mix = FloatArray(RATE * LOOP_S)
        fun note(startS: Double, lengthS: Double, hz: Double, level: Double, attackS: Double, decay: Double) {
            val start = (startS * RATE).toInt()
            val n = (lengthS * RATE).toInt()
            for (i in 0 until n) {
                val s = i / RATE.toDouble()
                val envelope = minOf(1.0, s / attackS) * minOf(1.0, (lengthS - s) / 1.5) * exp(-s * decay)
                val wave = sin(2 * PI * hz * s) + 0.18 * sin(4 * PI * hz * s)
                mix[(start + i) % mix.size] += (wave * envelope * level).toFloat()
            }
        }
        val chords = listOf(
            doubleArrayOf(130.81, 196.00, 246.94, 329.63),
            doubleArrayOf(110.00, 164.81, 196.00, 261.63),
            doubleArrayOf(87.31, 174.61, 220.00, 329.63),
            doubleArrayOf(98.00, 146.83, 220.00, 293.66)
        )
        chords.forEachIndexed { i, chord -> chord.forEach { note(i * 8.0, 9.5, it, 0.045, 1.8, 0.08) } }
        val melody = doubleArrayOf(523.25, 392.00, 440.00, 329.63, 440.00, 523.25, 392.00, 293.66)
        melody.forEachIndexed { i, hz -> note(i * 4.0 + 1.5, 3.5, hz, 0.05, 0.05, 1.1) }
        return ShortArray(mix.size) { (mix[it].coerceIn(-1f, 1f) * 26000f).toInt().toShort() }
    }

    private fun renderSignal(lengthS: Double, notes: List<Double>, stepS: Double, decay: Double, level: Double): ShortArray =
        ShortArray((lengthS * RATE).toInt()) { i ->
            val time = i / RATE.toDouble()
            var v = 0.0
            notes.forEachIndexed { k, hz ->
                val s = time - k * stepS
                if (s > 0) v += sin(2 * PI * hz * s) * minOf(1.0, s / 0.008) * exp(-s * decay)
            }
            val tail = minOf(1.0, (lengthS - time) / 0.02)
            (v * tail * level * 32000.0).toInt().coerceIn(-32000, 32000).toShort()
        }
}
