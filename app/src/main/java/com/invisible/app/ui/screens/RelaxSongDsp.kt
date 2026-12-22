package com.invisible.app.ui.screens

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/** Слово и кусок записи с ним (44100 Гц). */
internal class SungWord(val text: String, val pcm: FloatArray)

/** starts: с какого сэмпла звучит каждое слово. */
internal class Song(val pcm: ShortArray, val starts: IntArray)

private const val SR = VOICE_RATE

internal fun syllables(word: String) = maxOf(1, word.lowercase().count { it in "аеёиоуыэюяіїєaeiouy" })

/** Высота голоса через каждые 512 сэмплов, 0 — глухой звук или тишина. */
private fun pitchTrack(x: FloatArray, analyzer: VoiceAnalyzer): FloatArray {
    val window = FloatArray(VOICE_WINDOW)
    return FloatArray(x.size / 512 + 1) { n ->
        val from = n * 512 - VOICE_WINDOW / 2
        for (i in window.indices) window[i] = x.getOrElse(from + i) { 0f }
        analyzer.pitch(window).let { if (it in 65f..600f) it else 0f }
    }
}

/**
 * TD-PSOLA: меняет длину куска без «буратино» и при target > 0 ставит голос на нужную ноту.
 */
private fun psola(x: FloatArray, outLength: Int, target: (Float) -> Float, track: FloatArray): FloatArray {
    val out = FloatArray(outLength)
    val weight = FloatArray(outLength)
    fun periodAt(i: Int): Int {
        val hz = track[(i / 512).coerceIn(0, track.size - 1)]
        return if (hz > 0f) (SR / hz).toInt() else 0
    }
    // метки на пиках периодов исходного голоса
    val marks = ArrayList<Int>()
    var m = 0
    while (m < x.size) {
        marks.add(m)
        val p = periodAt(m)
        if (p == 0) m += 220 else {
            var best = m + p
            var i = m + p * 3 / 4
            while (i <= m + p * 5 / 4 && i < x.size) {
                if (best >= x.size || x[i] > x[best]) best = i
                i++
            }
            m = best
        }
    }
    var t = 0f
    var k = 0
    while (t < outLength) {
        val inTime = t / outLength * x.size
        while (k + 1 < marks.size && abs(marks[k + 1] - inTime) <= abs(marks[k] - inTime)) k++
        val own = periodAt(marks[k])
        val half = if (own > 0) own else 220
        val at = t.toInt()
        for (j in -half until half) {
            val src = marks[k] + j
            val dst = at + j
            if (src < 0 || src >= x.size || dst < 0 || dst >= outLength) continue
            val w = 0.5f + 0.5f * kotlin.math.cos(PI.toFloat() * j / half)
            out[dst] += x[src] * w
            weight[dst] += w
        }
        val wanted = target(t / outLength)
        t += if (own > 0 && wanted > 0f) SR / wanted else half.toFloat()
    }
    for (i in out.indices) if (weight[i] > 1f) out[i] /= weight[i]
    val fade = minOf(330, outLength / 4)
    for (i in 0 until fade) {
        out[i] *= i / fade.toFloat()
        out[outLength - 1 - i] *= i / fade.toFloat()
    }
    return out
}

private fun midiHz(m: Float) = 440f * 2f.pow((m - 69f) / 12f)

private fun add(mix: FloatArray, at: Int, length: Int, gain: Float, wave: (Float) -> Float) {
    for (i in 0 until length) if (at + i in mix.indices) mix[at + i] += wave(i / SR.toFloat()) * gain
}

/** Собственный синтезированный аккомпанемент: бочка, малый, тарелки, бас или аккорды Am F C G. */
private fun backing(mix: FloatArray, beat: Int, rap: Boolean) {
    val roots = intArrayOf(45, 41, 48, 43)
    val noise = Random(7)
    for (n in 0 until mix.size / beat) {
        val at = n * beat
        val bar = (n / 4) % 4
        val inBar = n % 4
        if (rap) {
            if (inBar == 0 || inBar == 2) add(mix, at, SR / 5, 0.5f) { t -> sin(2 * PI.toFloat() * (50f * t + 3f * (1f - exp(-t * 30f)))) * exp(-t * 18f) }
            if (inBar == 1 || inBar == 3) add(mix, at, SR / 6, 0.22f) { t -> (noise.nextFloat() * 2f - 1f) * exp(-t * 28f) }
            for (h in 0..1) add(mix, at + h * beat / 2, SR / 30, 0.08f) { t -> (noise.nextFloat() - noise.nextFloat()) * exp(-t * 120f) }
            val hz = midiHz(roots[bar] - 12f)
            add(mix, at, beat * 3 / 4, 0.2f) { t -> sin(2 * PI.toFloat() * hz * t) * minOf(1f, t * 200f) * exp(-t * 3f) }
        } else if (inBar == 0) {
            val minorChord = bar == 0
            for (step in intArrayOf(0, if (minorChord) 3 else 4, 7, 12)) {
                val hz = midiHz(roots[bar] + 12f + step)
                val length = beat * 4
                add(mix, at, length, 0.05f) { t ->
                    val env = minOf(1f, t * 3f) * minOf(1f, (length / SR.toFloat() - t) * 3f)
                    (sin(2 * PI.toFloat() * hz * t) + sin(2 * PI.toFloat() * hz * 1.004f * t)) * env
                }
            }
            add(mix, at, SR / 4, 0.3f) { t -> sin(2 * PI.toFloat() * (48f * t + 2f * (1f - exp(-t * 30f)))) * exp(-t * 14f) }
        }
    }
}

internal fun renderSong(words: List<SungWord>, rap: Boolean): Song {
    val analyzer = VoiceAnalyzer()
    val tracks = words.map { pitchTrack(it.pcm, analyzer) }
    val voiced = tracks.flatMap { t -> t.filter { it > 0f } }.sorted()
    val own = if (voiced.isEmpty()) 160f else voiced[voiced.size / 2]
    // тоника «ля», ближайшая к обычной высоте вашего голоса
    val own69 = 69f + 12f * ln(own / 440f) / ln(2f)
    val base = 57 + 12 * ((own69 - 57f) / 12f).roundToInt()
    val melody = intArrayOf(0, 3, 5, 7, 5, 3, 7, 10, 7, 5, 3, 0)

    val beat = SR * 60 / if (rap) 92 else 76
    val step = if (rap) beat / 4 else beat / 2
    val starts = IntArray(words.size)
    val parts = ArrayList<FloatArray>()
    var at = beat * 4 // такт вступления
    var note = 0
    words.forEachIndexed { i, word ->
        val count = syllables(word.text)
        var slots = if (rap) maxOf(2, count, ceil(word.pcm.size * 0.7f / step).toInt()) else count
        if (!rap && (i % 4 == 3 || i == words.lastIndex)) slots += 1 // конец строки тянем
        val length = slots * step
        val first = note
        val sung = if (rap) {
            psola(word.pcm, minOf((length * 0.95f).toInt(), (word.pcm.size * 1.35f).toInt()), { 0f }, tracks[i])
        } else {
            psola(word.pcm, (length * 0.97f).toInt(), { u ->
                val n = first + (u * count).toInt().coerceAtMost(count - 1)
                val vibrato = 0.25f * sin(u * length / SR * 34f)
                midiHz(base + melody[n % melody.size] + vibrato)
            }, tracks[i])
        }
        note += count
        starts[i] = at
        parts.add(sung)
        at += length
        if (rap && at % (step * 2) != 0) at += step // следующее слово с сильной доли
    }
    val bar = beat * 4
    val total = ((at + bar - 1) / bar + 1) * bar
    val voice = FloatArray(total)
    parts.forEachIndexed { i, p -> for (j in p.indices) voice[starts[i] + j] += p[j] }
    val peak = voice.maxOf { abs(it) }.coerceAtLeast(0.01f)
    for (i in voice.indices) voice[i] *= 0.8f / peak
    if (!rap) for (i in beat * 3 / 4 until total) voice[i] += voice[i - beat * 3 / 4] * 0.22f // эхо
    val mix = FloatArray(total)
    backing(mix, beat, rap)
    return Song(ShortArray(total) { (tanh(voice[it] + mix[it] * 0.7f) * 32000f).toInt().toShort() }, starts)
}
