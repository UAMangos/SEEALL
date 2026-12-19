package com.invisible.app.compass

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

private const val RATE = 44_100
private const val LENGTH = RATE / 2 // полсекунды

/** Три сигнала Compass, синтезируются в коде: вход, захват севера (глубокий пульс), подмена GPS. */
class CompassSound {

    enum class Cue { ENTER, NORTH, SPOOF }

    private val tracks = HashMap<Cue, AudioTrack>()

    fun play(cue: Cue) {
        // звук не обязателен: при ошибке аудиосистемы компас работает дальше
        runCatching {
            val old = tracks[cue]
            val track = old ?: build(cue).also { tracks[cue] = it }
            if (old != null) {
                track.stop()
                track.reloadStaticData()
            }
            track.play()
        }
    }

    fun release() {
        tracks.values.forEach { it.release() }
        tracks.clear()
    }

    private fun build(cue: Cue): AudioTrack {
        val data = ShortArray(LENGTH)
        var phase = 0.0
        var phase2 = 0.0
        for (i in 0 until LENGTH) {
            val t = i / RATE.toDouble()
            val x = i / LENGTH.toDouble()
            val v = when (cue) {
                // мягкий «взлёт»: тон плавно поднимается, вторая нота на квинту выше
                Cue.ENTER -> {
                    val f = 330.0 + 550.0 * x * x
                    phase += 2 * PI * f / RATE
                    phase2 += 2 * PI * f * 1.5 / RATE
                    (sin(phase) + 0.4 * sin(phase2)) * sin(PI * x) * 0.20
                }
                // маяк Севера: основной тон + 2-я и 3-я гармоники (динамик телефона плохо играет ниже ~300 Гц,
                // а гармоники слышны отчётливо) + короткий «щелчок» атаки. Мягкий лимитер tanh не даёт клиппинга:
                // выход строго меньше 1, при этом средняя громкость в разы выше прежней (пик 0.48 на одном тоне)
                Cue.NORTH -> {
                    val env = exp(-6.5 * t) * (t / 0.002).coerceAtMost(1.0)
                    val f = 440.0 + 220.0 * (1.0 - exp(-18.0 * t))
                    phase += 2 * PI * f / RATE
                    val click = exp(-420.0 * t) * sin(2 * PI * 2200.0 * t) * 0.45
                    val raw = (sin(phase) * 0.65 + sin(2 * phase) * 0.48 + sin(3 * phase) * 0.35) * env + click
                    tanh(2.1 * raw) * 0.99
                }
                // два нисходящих тревожных сигнала
                Cue.SPOOF -> {
                    val half = (x * 2.0) % 1.0
                    phase += 2 * PI * (if (x < 0.5) 740.0 else 554.0) / RATE
                    (sin(phase) + 0.25 * sin(3 * phase)) * sin(PI * half).coerceAtLeast(0.0) * 0.28
                }
            }
            data[i] = (v.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(LENGTH * 2)
            .build()
        track.write(data, 0, LENGTH)
        // сигнал Севера играет на полной громкости потока
        if (cue == Cue.NORTH) track.setVolume(AudioTrack.getMaxVolume())
        return track
    }
}
