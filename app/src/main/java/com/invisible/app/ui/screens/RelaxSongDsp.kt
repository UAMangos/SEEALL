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

internal class Genre(
    val title: String, val about: String, val bpm: Int, val meter: Int,
    val melody: IntArray, val shift: Int, val vibrato: Float
)

internal val GENRES = listOf(
    Genre("рэп", "бит и бас, голос в ритме", 92, 4, intArrayOf(0), 0, 0f),
    Genre("соло", "аккорды и ноты мелодии", 76, 4, intArrayOf(0, 3, 5, 7, 5, 3, 7, 10, 7, 5, 3, 0), 0, 0.25f),
    Genre("ретро-эстрада", "струнные, долгие ноты, вибрато", 72, 4, intArrayOf(0, 4, 7, 9, 7, 5, 4, 2, 4, 7, 5, 0), 0, 0.45f),
    Genre("диско 80–90-х", "прямая бочка и синтезаторы", 118, 4, intArrayOf(7, 7, 10, 7, 5, 3, 5, 7, 3, 5, 3, 0), 0, 0f),
    Genre("французский шансон", "вальс и аккордеон", 126, 3, intArrayOf(0, 3, 7, 8, 7, 5, 3, 2, 3, 5, 2, 0), 0, 0.35f),
    Genre("городской романс", "гитара и бас, голос ниже, с хрипотцой", 80, 4, intArrayOf(0, 0, 3, 5, 3, 2, 0, -2, 0, 3, 2, 0), -3, 0.2f),
    Genre("бардовская", "одна гитара, голос почти как в речи", 84, 4, intArrayOf(0), 0, 0f)
)

internal val EFFECTS = listOf("по жанру", "без эффектов", "эхо", "концертный зал", "хор", "робот", "старое радио")

private fun tau(t: Float) = 2 * PI.toFloat() * t

/** Щипок гитарной струны (алгоритм Карплуса — Стронга). */
private fun pluck(mix: FloatArray, at: Int, hz: Float, gain: Float) {
    val line = FloatArray((SR / hz).toInt().coerceAtLeast(2))
    val noise = Random(at + hz.toInt())
    for (i in line.indices) line[i] = noise.nextFloat() * 2f - 1f
    var k = 0
    for (i in 0 until SR) {
        if (at + i >= mix.size) break
        val next = (k + 1) % line.size
        val v = line[k]
        line[k] = (v + line[next]) * 0.498f
        k = next
        mix[at + i] += v * gain
    }
}

/** Протяжный аккорд: partials задаёт тембр (струнные, аккордеон, синтезатор). */
private fun pad(mix: FloatArray, at: Int, length: Int, root: Float, minor: Boolean, gain: Float, partials: FloatArray, attack: Float) {
    for (step in intArrayOf(0, if (minor) 3 else 4, 7)) {
        val hz = midiHz(root + step)
        add(mix, at, length, gain) { t ->
            val env = minOf(1f, t * attack, (length / SR.toFloat() - t) * 8f)
            var v = 0f
            for (h in partials.indices) v += partials[h] * (sin(tau(hz * (h + 1) * t)) + sin(tau(hz * (h + 1) * 1.005f * t)))
            v * env
        }
    }
}

private fun kick(mix: FloatArray, at: Int, gain: Float) =
    add(mix, at, SR / 5, gain) { t -> sin(tau(50f * t + 3f * (1f - exp(-t * 30f)))) * exp(-t * 18f) }

private fun noiseHit(mix: FloatArray, at: Int, length: Int, gain: Float, decay: Float) {
    val noise = Random(at)
    add(mix, at, length, gain) { t -> (noise.nextFloat() - noise.nextFloat()) * exp(-t * decay) }
}

private fun bass(mix: FloatArray, at: Int, length: Int, midi: Float, gain: Float) {
    val hz = midiHz(midi)
    add(mix, at, length, gain) { t -> sin(tau(hz * t)) * minOf(1f, t * 200f) * exp(-t * 3f) }
}

/** Собственный синтезированный аккомпанемент на аккордах Am F C G. */
private fun backing(mix: FloatArray, beat: Int, genre: Int) {
    val meter = GENRES[genre].meter
    val roots = intArrayOf(45, 41, 48, 43)
    for (n in 0 until mix.size / beat) {
        val at = n * beat
        val bar = (n / meter) % 4
        val i = n % meter
        val root = roots[bar].toFloat()
        val minor = bar == 0
        val third = if (minor) 3 else 4
        when (genre) {
            0 -> {
                if (i == 0 || i == 2) kick(mix, at, 0.5f) else noiseHit(mix, at, SR / 6, 0.2f, 28f)
                for (h in 0..1) noiseHit(mix, at + h * beat / 2, SR / 30, 0.08f, 120f)
                bass(mix, at, beat * 3 / 4, root - 12, 0.2f)
            }
            1 -> if (i == 0) {
                pad(mix, at, beat * 4, root + 12, minor, 0.05f, floatArrayOf(1f), 3f)
                kick(mix, at, 0.3f)
            }
            2 -> {
                if (i == 0) pad(mix, at, beat * 4, root + 12, minor, 0.03f, floatArrayOf(1f, 0.5f, 0.33f, 0.25f), 2f)
                if (i == 0 || i == 2) bass(mix, at, beat, root - 12, 0.2f)
                if (i == 1 || i == 3) noiseHit(mix, at, SR / 8, 0.05f, 30f)
            }
            3 -> {
                kick(mix, at, 0.55f)
                if (i % 2 == 1) noiseHit(mix, at, SR / 6, 0.18f, 26f)
                noiseHit(mix, at + beat / 2, SR / 12, 0.1f, 45f)
                bass(mix, at, beat / 2, root - 12, 0.25f)
                bass(mix, at + beat / 2, beat / 2, root, 0.2f)
                pad(mix, at + beat / 2, beat / 3, root + 12, minor, 0.035f, floatArrayOf(1f, 0f, 0.33f, 0f, 0.2f), 60f)
            }
            4 -> if (i == 0) bass(mix, at, beat, root - 12, 0.3f)
                else pad(mix, at, beat * 2 / 3, root + 12, minor, 0.035f, floatArrayOf(1f, 0.6f, 0.5f, 0.2f, 0.15f), 25f)
            else -> {
                if (i % 2 == 0) bass(mix, at, beat, root - if (i == 0) 12 else 5, if (genre == 5) 0.22f else 0f)
                if (i % 2 == 0) pluck(mix, at, midiHz(root + if (i == 0) 0 else 7), 0.22f)
                else for ((k, step) in intArrayOf(12, 12 + third, 19).withIndex()) pluck(mix, at + k * 500, midiHz(root + step), 0.12f)
                if (genre == 5) pluck(mix, at + beat / 2, midiHz(root + 19), 0.08f)
            }
        }
    }
}

private fun echo(x: FloatArray, delay: Int, gain: Float) {
    for (i in delay until x.size) x[i] += x[i - delay] * gain
}

/** Обработка голоса: характер жанра, затем выбранный эффект. */
private fun colour(voice: FloatArray, beat: Int, genre: Int, effect: Int) {
    if (effect == 1) return
    if (genre == 5) { // хрипотца
        val noise = Random(3)
        for (i in voice.indices) voice[i] = tanh(voice[i] * 2.2f) * 0.62f * (1f + (noise.nextFloat() - 0.5f) * 0.35f)
    }
    when (effect) {
        0 -> when (genre) {
            1 -> echo(voice, beat * 3 / 4, 0.22f)
            2 -> hall(voice, 0.3f)
            3 -> { double(voice); echo(voice, beat / 2, 0.25f) }
            4, 5 -> hall(voice, 0.15f)
        }
        2 -> echo(voice, beat * 3 / 4, 0.4f)
        3 -> hall(voice, 0.45f)
        4 -> double(voice)
        6 -> { // узкая полоса частот и лёгкая перегрузка
            var low = 0f
            var slow = 0f
            for (i in voice.indices) {
                low += (voice[i] - low) * 0.35f
                slow += (low - slow) * 0.04f
                voice[i] = tanh((low - slow) * 3f) * 0.6f
            }
        }
    }
}

private fun hall(x: FloatArray, amount: Float) {
    val dry = x.copyOf()
    for (delay in intArrayOf(1557, 2617, 3491, 4421)) {
        val line = FloatArray(delay)
        var k = 0
        for (i in x.indices) {
            val v = line[k]
            line[k] = dry[i] + v * 0.75f
            k = (k + 1) % delay
            x[i] += v * amount * 0.4f
        }
    }
}

/** Два «подпевающих» голоса с плавающей задержкой. */
private fun double(x: FloatArray) {
    val dry = x.copyOf()
    for (i in x.indices) for (n in 1..2) {
        val from = i - n * 900 - (220 * sin(i * n * 0.00009f)).toInt()
        if (from >= 0 && from < dry.size) x[i] += dry[from] * 0.4f
    }
}

internal fun renderSong(words: List<SungWord>, genre: Int, effect: Int): Song {
    val style = GENRES[genre]
    val analyzer = VoiceAnalyzer()
    val tracks = words.map { pitchTrack(it.pcm, analyzer) }
    val voiced = tracks.flatMap { t -> t.filter { it > 0f } }.sorted()
    val own = if (voiced.isEmpty()) 160f else voiced[voiced.size / 2]
    // тоника «ля», ближайшая к обычной высоте вашего голоса
    val own69 = 69f + 12f * ln(own / 440f) / ln(2f)
    val base = 57 + 12 * ((own69 - 57f) / 12f).roundToInt() + style.shift
    val robot = effect == 5
    val speech = genre == 0 || genre == 6 // ритм и мелодика речи, без нот

    val beat = SR * 60 / style.bpm
    val step = if (genre == 0) beat / 4 else if (genre == 3 || genre == 4) beat else beat / 2
    val starts = IntArray(words.size)
    val parts = ArrayList<FloatArray>()
    var at = beat * style.meter // такт вступления
    var note = 0
    words.forEachIndexed { i, word ->
        val count = syllables(word.text)
        var slots = if (speech) maxOf(2, count, ceil(word.pcm.size * (if (genre == 0) 0.7f else 0.95f) / step).toInt())
            else maxOf(count, ceil(word.pcm.size * 0.6f / step).toInt())
        if (!speech && (i % 4 == 3 || i == words.lastIndex)) slots += 1 // конец строки тянем
        val length = slots * step
        val first = note
        val outLength = if (speech) minOf((length * 0.95f).toInt(), (word.pcm.size * 1.35f).toInt()) else (length * 0.97f).toInt()
        val target: (Float) -> Float = when {
            robot -> { _ -> midiHz(base.toFloat()) }
            speech -> { _ -> 0f }
            else -> { u ->
                val n = first + (u * count).toInt().coerceAtMost(count - 1)
                midiHz(base + style.melody[n % style.melody.size] + style.vibrato * sin(u * length / SR * 34f))
            }
        }
        note += count
        starts[i] = at
        parts.add(psola(word.pcm, outLength, target, tracks[i]))
        at += length
        if (genre == 0 && at % (step * 2) != 0) at += step // следующее слово с сильной доли
    }
    val bar = beat * style.meter
    val total = ((at + bar - 1) / bar + 1) * bar
    val voice = FloatArray(total)
    parts.forEachIndexed { i, p -> for (j in p.indices) voice[starts[i] + j] += p[j] }
    fun level() {
        val peak = voice.maxOf { abs(it) }.coerceAtLeast(0.01f)
        for (i in voice.indices) voice[i] *= 0.8f / peak
    }
    level()
    colour(voice, beat, genre, effect)
    level()
    val mix = FloatArray(total)
    backing(mix, beat, genre)
    return Song(ShortArray(total) { (tanh(voice[it] + mix[it] * 0.7f) * 32000f).toInt().toShort() }, starts)
}
