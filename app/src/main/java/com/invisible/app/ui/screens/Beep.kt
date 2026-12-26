package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.invisible.app.audio.AudioEngine
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Короткий синтезированный звук: частота скользит от from к to. */
internal fun beep(from: Float, to: Float, ms: Int, noise: Float = 0f) {
    if (!AudioEngine.enabled) return
    runCatching {
        val rate = 22050
        val n = rate * ms / 1000
        var phase = 0.0
        val data = ShortArray(n) { i ->
            val k = i / n.toFloat()
            phase += 2 * PI * (from + (to - from) * k) / rate
            val v = sin(phase).toFloat() * (1f - noise) + (Random.nextFloat() * 2f - 1f) * noise
            (v * (1f - k) * minOf(1f, i / 200f) * 9000f).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(n * 2).build()
        track.write(data, 0, n)
        track.notificationMarkerPosition = n - 1
        track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(t: AudioTrack) { t.release() }
            override fun onPeriodicNotification(t: AudioTrack) {}
        })
        track.play()
    }
}
