package com.invisible.app.compass

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private const val RATE = 44_100
private const val LENGTH = RATE / 2 // полсекунды

/** Тембры сигнала захвата Севера (N) на выбор пользователя. */
enum class NorthTone(val id: String, val title: String, val subtitle: String) {
    PULSE("pulse", "Глубокий пульс", "мягкий тактильный отклик без высоких частот"),
    MARIMBA("marimba", "Тёплая маримба", "бархатная нота Соль4 с деревянным затуханием"),
    CHORD("chord", "Мягкий аккорд", "плавное двухнотное созвучие До5 → Соль5"),
    CRYSTAL("crystal", "Хрустальный звон", "классический высокий колокольчик"),
    OFF("off", "Без звука", "только визуальная индикация и вибрация");

    companion object {
        fun fromId(id: String?): NorthTone = entries.firstOrNull { it.id == id } ?: PULSE
    }
}

/** Три сигнала Compass, синтезируются в коде: вход, захват севера, подмена GPS. */
class CompassSound {

    enum class Cue { ENTER, NORTH, SPOOF }

    var northTone: NorthTone = NorthTone.PULSE

    private val tracks = HashMap<String, AudioTrack>()

    fun play(cue: Cue) {
        if (cue == Cue.NORTH && northTone == NorthTone.OFF) return
        val key = if (cue == Cue.NORTH) "NORTH_${northTone.id}" else cue.name
        playKey(key) { build(cue, northTone) }
    }

    fun previewNorth(tone: NorthTone) {
        if (tone == NorthTone.OFF) return
        playKey("NORTH_${tone.id}") { build(Cue.NORTH, tone) }
    }

    private fun playKey(key: String, factory: () -> AudioTrack) {
        runCatching {
            val old = tracks[key]
            val track = old ?: factory().also { tracks[key] = it }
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

    private fun build(cue: Cue, tone: NorthTone): AudioTrack {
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
                Cue.NORTH -> when (tone) {
                    NorthTone.PULSE -> {
                        val env = exp(-22.0 * t) * (t / 0.003).coerceAtMost(1.0)
                        val f = 195.0 - 55.0 * x
                        sin(2 * PI * f * t) * env * 0.48
                    }
                    NorthTone.MARIMBA -> {
                        val env = exp(-9.5 * t) * (t / 0.006).coerceAtMost(1.0)
                        (sin(2 * PI * 392.0 * t) + 0.25 * sin(2 * PI * 784.0 * t) * exp(-18.0 * t)) * env * (1.0 - x) * 0.36
                    }
                    NorthTone.CHORD -> {
                        val env = exp(-6.5 * t) * (t / 0.012).coerceAtMost(1.0)
                        val n1 = sin(2 * PI * 523.25 * t)
                        val n2 = if (t > 0.055) sin(2 * PI * 783.99 * (t - 0.055)) * ((t - 0.055) / 0.015).coerceAtMost(1.0) else 0.0
                        (n1 * 0.65 + n2 * 0.55) * env * (1.0 - x) * 0.32
                    }
                    NorthTone.CRYSTAL ->
                        (sin(2 * PI * 1318.5 * t) + 0.5 * sin(2 * PI * 1975.5 * t)) *
                            exp(-7.0 * t) * (t / 0.005).coerceAtMost(1.0) * (1.0 - x) * 0.22
                    NorthTone.OFF -> 0.0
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
        return track
    }
}
