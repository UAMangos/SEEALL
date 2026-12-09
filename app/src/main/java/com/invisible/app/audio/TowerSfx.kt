package com.invisible.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Звуки вышки, которые синтезируются прямо в коде (файлов и библиотек не нужно): тихий треск искр и молний
 * и низкий гул при передаче в сторону телефона. Всё в стиле звука приёма: короткие, негромкие, без наложения
 * друг на друга больше нескольких голосов. [enabled] выключает все звуки сразу.
 */
class TowerSfx {

    @Volatile var enabled = true

    private val rate = 22050
    private var smallTracks: Array<AudioTrack?> = emptyArray()
    private var bigTracks: Array<AudioTrack?> = emptyArray()
    private var humTrack: AudioTrack? = null
    private var si = 0
    private var bi = 0
    @Volatile private var ready = false
    @Volatile private var released = false

    /** Синтез и загрузка буферов: вызывать с фонового потока при входе на экран. */
    fun preload() {
        if (ready || released) return
        val small = crackle(0.10, 26.0, 0.10f, false, 11)
        val big = crackle(0.32, 11.0, 0.07f, true, 29)
        val hum = hum(1.8)
        smallTracks = Array(3) { track(small) }
        bigTracks = Array(2) { track(big) }
        humTrack = track(hum)
        ready = !released
    }

    /** Треск: [big] — разряд молнии (дольше, с низким хлопком), иначе искра на антенне. [strength] 0..1. */
    fun crackle(strength: Float, big: Boolean) {
        if (!enabled || !ready || released) return
        val pool = if (big) bigTracks else smallTracks
        if (pool.isEmpty()) return
        val idx = if (big) bi++ % pool.size else si++ % pool.size
        play(pool[idx], (0.18f + 0.55f * strength.coerceIn(0f, 1f)) * (if (big) 1f else 0.7f))
    }

    /** Гул передачи: стартует вместе с импульсом волны. */
    fun hum() {
        if (!enabled || !ready || released) return
        play(humTrack, 0.22f)
    }

    /** Мгновенная остановка всех звуков (уход с экрана). */
    fun stop() {
        for (t in smallTracks) halt(t)
        for (t in bigTracks) halt(t)
        halt(humTrack)
    }

    fun release() {
        released = true
        ready = false
        stop()
        for (t in smallTracks) t?.release()
        for (t in bigTracks) t?.release()
        humTrack?.release()
        smallTracks = emptyArray()
        bigTracks = emptyArray()
        humTrack = null
    }

    private fun play(t: AudioTrack?, volume: Float) {
        if (t == null) return
        try {
            t.stop()
            t.reloadStaticData()
            t.setVolume(volume.coerceIn(0f, 1f))
            t.play()
        } catch (_: Throwable) {
            // звук необязателен: при любой ошибке аудио просто молчим
        }
    }

    private fun halt(t: AudioTrack?) {
        try {
            t?.stop()
        } catch (_: Throwable) {
        }
    }

    private fun track(data: ShortArray): AudioTrack? = try {
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(data.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(data, 0, data.size)
        t
    } catch (_: Throwable) {
        null
    }

    /** Треск: щелчки белого шума с быстрым затуханием и фильтром, убирающим гул; у молнии ещё низкий хлопок. */
    private fun crackle(sec: Double, decay: Double, gain: Float, thump: Boolean, seed: Int): ShortArray {
        val n = (rate * sec).toInt()
        val rnd = Random(seed)
        val out = ShortArray(n)
        var lp = 0f
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val env = exp(-t * decay).toFloat()
            // щелчки: редкие сильные выбросы на фоне тихого шума
            val click = if (rnd.nextFloat() < 0.07f + 0.25f * env) 1f else 0.12f
            val x = (rnd.nextFloat() * 2f - 1f) * click
            lp += 0.35f * (x - lp)
            var y = (x - lp) * env
            if (thump) y += (sin(2.0 * PI * 62.0 * t) * exp(-t * 16.0) * 0.55).toFloat()
            out[i] = (y.coerceIn(-1f, 1f) * gain * 32767f * 6f).coerceIn(-32767f, 32767f).toInt().toShort()
        }
        return out
    }

    /** Гул трансформатора: низкий тон с гармониками, лёгкой дрожью и плавным нарастанием/спадом. */
    private fun hum(sec: Double): ShortArray {
        val n = (rate * sec).toInt()
        val out = ShortArray(n)
        val f = 104.0
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val e = sin(PI * t / sec)
            val env = e * e
            val am = 1.0 + 0.15 * sin(2.0 * PI * 7.0 * t)
            val s = 0.50 * sin(2.0 * PI * f * t) + 0.24 * sin(2.0 * PI * 2.0 * f * t + 0.3) +
                0.11 * sin(2.0 * PI * 3.0 * f * t + 1.1)
            out[i] = (s * env * am * 0.55 * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }
}
