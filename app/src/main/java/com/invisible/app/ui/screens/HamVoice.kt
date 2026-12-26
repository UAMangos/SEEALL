package com.invisible.app.ui.screens

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin

/**
 * Детектор живой речи в SSB (чистый Kotlin). Кадры 256 отсчётов, анализ только 300–2700 Гц.
 * Речь: огибающая «всплески — паузы» в темпе слогов и неплоский спектр без одинокого тона.
 * Ровный шум и цифровые сигналы не модулированы, телеграф — один тон, треск — плоские щелчки.
 */
internal class VoiceDetector(private val rate: Int) {
    private val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }
    private val cosT = FloatArray(N / 2) { cos(2 * PI * it / N).toFloat() }
    private val sinT = FloatArray(N / 2) { -sin(2 * PI * it / N).toFloat() }
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val frame = ShortArray(N)
    private var filled = 0
    private val low = (300 * N / rate).coerceAtLeast(1)
    private val high = (2700 * N / rate).coerceAtMost(N / 2 - 1)

    private val levels = ArrayList<Float>()
    private val flat = ArrayList<Float>()
    private val tone = ArrayList<Float>()

    val seconds get() = levels.size * N / rate.toFloat()

    fun push(pcm: ShortArray, count: Int) {
        for (i in 0 until count) {
            frame[filled++] = pcm[i]
            if (filled == N) { filled = 0; analyze() }
        }
    }

    private fun analyze() {
        var j = 0
        for (i in 0 until N) {
            re[j] = frame[i] / 32768f * window[i]
            im[j] = 0f
            var bit = N shr 1
            while (bit > 0 && j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
        }
        var len = 2
        while (len <= N) {
            val half = len / 2
            val stride = N / len
            for (start in 0 until N step len) for (k in 0 until half) {
                val a = start + k
                val b = a + half
                val tr = re[b] * cosT[k * stride] - im[b] * sinT[k * stride]
                val ti = re[b] * sinT[k * stride] + im[b] * cosT[k * stride]
                re[b] = re[a] - tr; im[b] = im[a] - ti
                re[a] += tr; im[a] += ti
            }
            len *= 2
        }
        var sum = 0f
        var logs = 0f
        var peak = low
        for (i in low..high) {
            re[i] = re[i] * re[i] + im[i] * im[i] + 1e-9f
            sum += re[i]
            logs += ln(re[i])
            if (re[i] > re[peak]) peak = i
        }
        val bins = high - low + 1
        var near = 0f
        for (i in (peak - 2).coerceAtLeast(low)..(peak + 2).coerceAtMost(high)) near += re[i]
        levels.add(10f * log10(sum))
        flat.add(exp(logs / bins) / (sum / bins))
        tone.add(near / sum)
    }

    fun isSpeech(): Boolean {
        if (seconds < 1.2f) return false
        val sorted = levels.sorted()
        val floor = sorted[sorted.size * 10 / 100]
        val top = sorted[sorted.size * 90 / 100]
        if (top - floor < 9f) return false // монотонный шум или несущая

        val on = floor + (top - floor) * 0.6f
        val off = floor + (top - floor) * 0.35f
        val minRun = (0.06f * rate / N).toInt().coerceAtLeast(2) // щелчки короче слога
        var active = false
        var run = 0
        var bursts = 0
        val loud = ArrayList<Int>()
        for (i in levels.indices) {
            active = if (active) levels[i] > off else levels[i] > on
            if (active) {
                run++
                if (run == minRun) bursts++
                loud.add(i)
            } else run = 0
        }
        if (bursts !in 2..12 || loud.size > levels.size * 0.9f) return false
        val flatness = loud.sumOf { flat[it].toDouble() } / loud.size
        val single = loud.sumOf { tone[it].toDouble() } / loud.size
        return flatness < 0.4 && single < 0.82
    }

    private companion object { const val N = 256 }
}

/** Порог «шум + 10 дБ»: шум — нижняя пятая часть минимумов S-метра по пройденным частотам диапазона. */
internal class NoiseFloor {
    private val seen = HashMap<Int, ArrayDeque<Int>>()

    private fun band(khz: Double) = (khz / 1000).toInt()

    fun add(khz: Double, dbm: Int) {
        val list = seen.getOrPut(band(khz)) { ArrayDeque() }
        list.addLast(dbm)
        if (list.size > 40) list.removeFirst()
    }

    /** Пока замеров мало, ничего не пропускаем: решает детектор речи. */
    fun passes(khz: Double, peak: Int): Boolean {
        val list = seen[band(khz)] ?: return true
        if (list.size < 5) return true
        return peak >= list.sorted()[list.size / 5] + 10
    }
}
