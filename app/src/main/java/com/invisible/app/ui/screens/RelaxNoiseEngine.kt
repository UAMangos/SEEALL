package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Синтез фоновых звуков в реальном времени (без файлов): дождь, океан, ветер, огонь, ночь.
 * Громкости задаются из UI через [vols] (0..1), общая громкость — [master].
 */
internal class RelaxNoiseEngine {
    companion object {
        const val SR = 22050
        val NAMES = listOf("Дождь", "Океан", "Ветер", "Огонь", "Ночь")
    }

    val vols = FloatArray(NAMES.size)
    @Volatile var master = 1f
    @Volatile var level = 0f
    @Volatile private var running = false
    @Volatile private var gen = 0

    val isRunning: Boolean get() = running

    fun start() {
        if (running) return
        running = true
        gen++
        val g = gen
        Thread({ loop(g) }, "relax-noise").also { it.isDaemon = true }.start()
    }

    fun stop() {
        running = false
    }

    private fun loop(g: Int) {
        val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SR)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuf, 8192))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            running = false
            return
        }
        try {
            track.play()
            val rnd = java.util.Random()
            val buf = ShortArray(1024)
            val twoPi = 2.0 * PI
            var tt = 0.0
            var b0 = 0f; var b1 = 0f; var b2 = 0f; var b3 = 0f; var b4 = 0f; var b5 = 0f; var b6 = 0f
            var brown = 0f
            var lpR = 0f; var lpO = 0f; var lpW = 0f; var lpF = 0f
            var dropAmp = 0f; var dropF = 3000f; var dropPh = 0f
            var crack = 0f
            var gate = 0f; var cricketPh = 0.0
            var smoothLevel = 0f
            while (running && g == gen) {
                var sumSq = 0f
                for (i in buf.indices) {
                    val w = rnd.nextFloat() * 2f - 1f
                    b0 = 0.99886f * b0 + w * 0.0555179f
                    b1 = 0.99332f * b1 + w * 0.0750759f
                    b2 = 0.96900f * b2 + w * 0.1538520f
                    b3 = 0.86650f * b3 + w * 0.3104856f
                    b4 = 0.55000f * b4 + w * 0.5329522f
                    b5 = -0.7616f * b5 - w * 0.0168980f
                    val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362f) * 0.11f
                    b6 = w * 0.115926f
                    brown = (brown + 0.02f * w) / 1.02f
                    tt += 1.0 / SR

                    // дождь: яркий шум + капли
                    lpR += 0.6f * (w - lpR)
                    if (rnd.nextFloat() < 0.0012f) {
                        dropAmp = 0.5f * rnd.nextFloat()
                        dropF = 2500f + 2500f * rnd.nextFloat()
                        dropPh = 0f
                    }
                    val drop = sin(dropPh.toDouble()).toFloat() * dropAmp
                    dropPh += (twoPi * dropF / SR).toFloat()
                    dropAmp *= 0.993f
                    val rain = lpR * 0.30f + drop

                    // океан: медленные волны
                    val wave = 0.5 + 0.5 * sin(twoPi * tt / 9.0 + 0.7 * sin(twoPi * tt / 23.0))
                    val waveAmp = (0.15 + 0.85 * wave * wave).toFloat()
                    lpO += 0.12f * (pink * 2f - lpO)
                    val ocean = lpO * waveAmp * 1.6f

                    // ветер: порывы
                    val gust = (0.4 + 0.6 * (0.5 + 0.5 * sin(twoPi * tt / 7.3)) * (0.5 + 0.5 * sin(twoPi * tt / 11.7 + 1.0))).toFloat()
                    lpW += (0.02f + 0.06f * gust) * (w - lpW)
                    val wind = lpW * gust * 3.2f

                    // огонь: гул + потрескивание
                    lpF += 0.02f * (w - lpF)
                    if (rnd.nextFloat() < 0.0008f) crack = 0.7f * rnd.nextFloat()
                    val fire = lpF * 1.2f + crack * w
                    crack *= 0.995f

                    // ночь: сверчки + тихий фон
                    val chirp = if ((tt % 0.55) < 0.22 && ((tt * 35.0) % 1.0) < 0.55) 1f else 0f
                    gate += 0.05f * (chirp - gate)
                    cricketPh += twoPi * 4300.0 / SR
                    val night = sin(cricketPh).toFloat() * gate * 0.10f + brown * 0.9f

                    var x = rain * vols[0] + ocean * vols[1] + wind * vols[2] + fire * vols[3] + night * vols[4]
                    x *= master
                    val y = x / (1f + abs(x))
                    sumSq += y * y
                    buf[i] = (y * 30000f).toInt().toShort()
                }
                val rms = sqrt(sumSq / buf.size)
                smoothLevel += 0.4f * (rms - smoothLevel)
                level = smoothLevel
                track.write(buf, 0, buf.size)
            }
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
            level = 0f
        }
    }
}
