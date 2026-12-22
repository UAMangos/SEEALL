package com.invisible.app.ui.screens

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal const val VOICE_RATE = 44100
internal const val VOICE_WINDOW = 2048
internal const val VOICE_BINS = 60 // полутоны от до2 до си6

/** midi < 0: голос не слышен. */
internal class VoiceFrame(val midi: Float, val hz: Float, val level: Float, val bins: FloatArray)

internal val NOTE_NAMES = listOf("до", "до♯", "ре", "ре♯", "ми", "фа", "фа♯", "соль", "соль♯", "ля", "ля♯", "си")

internal class VoiceAnalyzer {
    private val minLag = VOICE_RATE / 1100
    private val maxLag = VOICE_RATE / 65
    private val diff = FloatArray(maxLag + 1)
    private val coeff = FloatArray(VOICE_BINS) { (2.0 * cos(2.0 * PI * midiHz(36 + it) / VOICE_RATE)).toFloat() }
    private val hann = FloatArray(VOICE_WINDOW) { (0.5 - 0.5 * cos(2.0 * PI * it / (VOICE_WINDOW - 1))).toFloat() }

    private fun midiHz(m: Int) = 440.0 * 2.0.pow((m - 69) / 12.0)

    fun analyze(x: FloatArray): VoiceFrame {
        var sum = 0f
        for (v in x) sum += v * v
        val level = sqrt(sum / x.size)
        // спектр по полутонам (алгоритм Гёрцеля)
        val bins = FloatArray(VOICE_BINS) { b ->
            var s1 = 0f
            var s2 = 0f
            for (i in x.indices) {
                val s = x[i] * hann[i] + coeff[b] * s1 - s2
                s2 = s1
                s1 = s
            }
            (sqrt(maxOf(0f, s1 * s1 + s2 * s2 - coeff[b] * s1 * s2)) / (VOICE_WINDOW / 8f)).coerceIn(0f, 1f)
        }
        if (level < 0.008f) return VoiceFrame(-1f, 0f, level, bins)
        val hz = pitch(x)
        val midi = if (hz > 0f) (69.0 + 12.0 * ln(hz / 440.0) / ln(2.0)).toFloat() else -1f
        return VoiceFrame(midi, hz, level, bins)
    }

    /** YIN (de Cheveigné, Kawahara, 2002): нормированная разностная функция. */
    private fun pitch(x: FloatArray): Float {
        val n = x.size - maxLag
        var running = 0f
        diff[0] = 1f
        for (lag in 1..maxLag) {
            var d = 0f
            for (i in 0 until n) {
                val e = x[i] - x[i + lag]
                d += e * e
            }
            running += d
            diff[lag] = if (running > 0f) d * lag / running else 1f
        }
        var lag = minLag
        while (lag < maxLag && diff[lag] >= 0.15f) lag++
        if (lag >= maxLag) return 0f
        while (lag + 1 < maxLag && diff[lag + 1] < diff[lag]) lag++
        val a = diff[lag - 1]
        val b = diff[lag]
        val c = diff[lag + 1]
        val den = a - 2f * b + c
        val shift = if (den != 0f) (0.5f * (a - c) / den).coerceIn(-1f, 1f) else 0f
        return VOICE_RATE / (lag + shift)
    }
}

/** Тональность по накопленным нотам: профили Крумхансл — Шмуклера. */
internal class KeyFinder {
    private val major = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
    private val minor = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)
    private val heard = FloatArray(12)
    private var total = 0

    fun add(midi: Float) {
        for (i in 0 until 12) heard[i] *= 0.998f // старые ноты постепенно забываются
        heard[((midi.roundToInt() % 12) + 12) % 12] += 1f
        total++
    }

    fun reset() {
        heard.fill(0f)
        total = 0
    }

    private fun match(profile: FloatArray, root: Int): Float {
        val mh = heard.sum() / 12f
        val mp = profile.sum() / 12f
        var top = 0f
        var a = 0f
        var b = 0f
        for (i in 0 until 12) {
            val h = heard[(root + i) % 12] - mh
            val p = profile[i] - mp
            top += h * p
            a += h * h
            b += p * p
        }
        return if (a > 0f) top / sqrt(a * b) else 0f
    }

    /** null, пока спето мало разных нот. */
    fun key(): String? {
        if (total < 80 || heard.count { it > 4f } < 3) return null
        var best = -2f
        var name = ""
        for (root in 0 until 12) for (isMajor in listOf(true, false)) {
            val m = match(if (isMajor) major else minor, root)
            if (m > best) {
                best = m
                name = NOTE_NAMES[root] + if (isMajor) " мажор" else " минор"
            }
        }
        return name
    }
}
