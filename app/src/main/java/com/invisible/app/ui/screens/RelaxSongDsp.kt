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

internal val EFFECTS = listOf("по жанру", "без эффектов", "эхо", "концертный зал", "хор", "робот", "старое радио", "двухголосие")

private fun tau(t: Float) = 2 * PI.toFloat() * t

/** Аккорд: бас (midi) и признак минора. */
private class Chord(val root: Int, val minor: Boolean) {
    val tones get() = intArrayOf(root + 12, root + 12 + if (minor) 3 else 4, root + 19)
}

private val PROGRESSIONS = listOf(
    listOf(Chord(45, true), Chord(41, false), Chord(48, false), Chord(43, false)),
    listOf(Chord(45, true), Chord(50, true), Chord(43, false), Chord(48, false)),
    listOf(Chord(45, true), Chord(43, false), Chord(41, false), Chord(40, false)),
    listOf(Chord(48, false), Chord(43, false), Chord(45, true), Chord(41, false)),
    listOf(Chord(45, true), Chord(40, true), Chord(41, false), Chord(43, false))
)

/** Мелодия варианта: плавные шаги по ля минору с возвратом в тонику. */
private fun melodyFor(style: Genre, variant: Int): IntArray {
    if (variant == 0) return style.melody
    val scale = intArrayOf(-2, 0, 2, 3, 5, 7, 8, 10, 12)
    val random = Random(variant * 31 + style.bpm)
    var i = 1 + random.nextInt(4)
    return IntArray(16) { n ->
        i = (i + intArrayOf(-2, -1, -1, 1, 1, 2)[random.nextInt(6)]).coerceIn(0, scale.lastIndex)
        if (n == 15) 0 else scale[i]
    }
}

/** Аккомпанемент живыми инструментами. */
private fun backing(bank: SampleBank, l: FloatArray, r: FloatArray, beat: Int, genre: Int, chords: List<Chord>) {
    val meter = GENRES[genre].meter
    fun hit(at: Int, name: String, midi: Int, length: Int, gain: Float, pan: Float = 0f) =
        bank.play(l, r, at, name, midi.toFloat(), length, gain, pan)
    fun chord(at: Int, name: String, c: Chord, length: Int, gain: Float, pan: Float, strum: Int = 0) =
        c.tones.forEachIndexed { k, m -> hit(at + k * strum, name, m, length, gain, pan) }
    fun kick(at: Int, gain: Float) = hit(at, "kick", 60, SR, gain)
    fun snare(at: Int, gain: Float) = hit(at, "snare", 60, SR / 2, gain, 0.15f)

    for (n in 0 until l.size / beat) {
        val at = n * beat
        val c = chords[(n / meter) % chords.size]
        val i = n % meter
        val bar = beat * meter
        when (genre) {
            0 -> {
                if (i == 0 || i == 2) kick(at, 0.55f) else snare(at, 0.3f)
                snare(at + beat / 2, 0.04f)
                hit(at, "bass", c.root, beat * 3 / 4, 0.4f)
                if (i == 0) chord(at, "piano", c, beat * 2, 0.11f, -0.3f)
            }
            1 -> {
                if (i == 0) { chord(at, "strings", c, bar, 0.08f, 0.3f); hit(at, "bass", c.root, beat * 2, 0.25f) }
                for (h in 0..1) hit(at + h * beat / 2, "piano", c.tones[(i * 2 + h) % 3] + if (i >= 2) 12 else 0, beat, 0.14f, -0.3f)
            }
            2 -> {
                if (i == 0) chord(at, "strings", c, bar, 0.12f, 0f)
                if (i == 0 || i == 2) { hit(at, "bass", c.root, beat, 0.35f); kick(at, 0.2f) }
                else { chord(at, "piano", c, beat / 2, 0.09f, -0.35f); snare(at, 0.08f) }
            }
            3 -> {
                kick(at, 0.55f)
                if (i % 2 == 1) snare(at, 0.28f)
                snare(at + beat / 2, 0.05f)
                hit(at, "bass", c.root, beat / 2, 0.4f)
                hit(at + beat / 2, "bass", c.root + 12, beat / 3, 0.3f)
                chord(at + beat / 2, "guitar", c, beat / 3, 0.12f, 0.4f, 200)
                if (i == 0) chord(at, "strings", c, bar, 0.07f, -0.35f)
            }
            4 -> if (i == 0) {
                hit(at, "bass", c.root, beat, 0.45f)
                hit(at, "accordion", c.root + 24, bar, 0.07f, -0.3f)
            } else chord(at, "accordion", c, beat / 2, 0.09f, 0.3f)
            5 -> {
                if (i % 2 == 0) {
                    hit(at, "bass", c.root, beat, 0.35f)
                    hit(at, "guitar", c.root + if (i == 0) 0 else 7, beat * 2, 0.3f, -0.25f)
                } else chord(at, "guitar", c, beat, 0.17f, 0.25f, 600)
                if (i == 0) chord(at, "strings", c, bar, 0.05f, 0.3f)
            }
            else -> { // перебор
                for (h in 0..1) {
                    val step = (i * 2 + h) % 8
                    val midi = if (step % 4 == 0) c.root else c.tones[intArrayOf(0, 1, 2, 1)[step % 4]]
                    hit(at + h * beat / 2, "guitar", midi, beat * 2, 0.24f, if (h == 0) -0.2f else 0.2f)
                }
            }
        }
    }
}

private fun echo(x: FloatArray, delay: Int, gain: Float) {
    for (i in delay until x.size) x[i] += x[i - delay] * gain
}

/** Обработка голоса: характер жанра, затем выбранный эффект. */
private fun colour(voice: FloatArray, beat: Int, genre: Int, effect: Int) {
    if (effect == 1 || effect == 7) return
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

/** Убирает гул и шум в паузах, выравнивает громкость слов. */
private fun polish(x: FloatArray) {
    var previous = 0f
    var high = 0f
    var envelope = 0f
    for (i in x.indices) {
        high = 0.987f * (high + x[i] - previous)
        previous = x[i]
        val level = abs(high)
        envelope += (level - envelope) * if (level > envelope) 0.01f else 0.0008f
        val gate = ((envelope - 0.004f) / 0.012f).coerceIn(0f, 1f)
        val compress = 1f / (0.35f + envelope * 2.5f).coerceAtLeast(0.5f)
        x[i] = high * gate * compress
    }
}

/** Мягкий стерео-зал для всего микса: разные задержки слева и справа. */
private fun room(source: FloatArray, out: FloatArray, delays: IntArray, amount: Float) {
    for (delay in delays) {
        val line = FloatArray(delay)
        var k = 0
        var damp = 0f
        for (i in out.indices) {
            val v = line[k]
            damp += (v - damp) * 0.5f
            line[k] = source[i] + damp * 0.72f
            k = (k + 1) % delay
            out[i] += v * amount / delays.size
        }
    }
}

/** Терция вверх внутри ля минора. */
private fun thirdAbove(hz: Float): Float {
    val m = (69f + 12f * ln(hz / 440f) / ln(2f)).roundToInt()
    val step = if (((m - 9) % 12 + 12) % 12 in intArrayOf(3, 8, 10)) 4 else 3
    return midiHz((m + step).toFloat())
}

internal fun renderSong(bank: SampleBank, words: List<SungWord>, genre: Int, effect: Int, variant: Int): Song {
    val style = GENRES[genre]
    val chords = PROGRESSIONS[variant % PROGRESSIONS.size]
    val melody = melodyFor(style, variant)
    val analyzer = VoiceAnalyzer()
    // медиана по пяти точкам убирает скачки на октаву
    val tracks = words.map { w ->
        val raw = pitchTrack(w.pcm, analyzer)
        FloatArray(raw.size) { i ->
            val near = FloatArray(5) { raw[(i + it - 2).coerceIn(0, raw.size - 1)] }
            near.sort()
            near[2]
        }
    }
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
    var last = 0f
    val harmony = ArrayList<FloatArray>()
    words.forEachIndexed { i, word ->
        val count = syllables(word.text)
        var slots = if (speech) maxOf(2, count, ceil(word.pcm.size * (if (genre == 0) 0.7f else 0.95f) / step).toInt())
            else maxOf(count, ceil(word.pcm.size * 0.6f / step).toInt())
        if (!speech && (i % 4 == 3 || i == words.lastIndex)) slots += 1 // конец строки тянем
        val length = slots * step
        val first = note
        val previous = last
        val outLength = if (speech) minOf((length * 0.95f).toInt(), (word.pcm.size * 1.35f).toInt()) else (length * 0.97f).toInt()
        val target: (Float) -> Float = when {
            robot -> { _ -> midiHz(base.toFloat()) }
            speech -> { _ -> 0f }
            else -> { u ->
                val exact = u * count
                val n = exact.toInt().coerceAtMost(count - 1)
                fun pitchOf(k: Int): Float {
                    var m = base + melody[k % melody.size]
                    // первая нота слова попадает в аккорд этого такта
                    if (k == first) {
                        val tones = chords[((at / beat) / style.meter) % chords.size].tones
                        m += tones.map { (((it - m) % 12) + 18) % 12 - 6 }.minBy { abs(it) }
                    }
                    return m.toFloat()
                }
                val to = pitchOf(first + n)
                // плавный переход между нотами и вибрато только на протяжной части
                val from = if (n > 0) pitchOf(first + n - 1) else if (previous > 0f) previous else to
                val part = exact - n
                val glide = (part / 0.22f).coerceIn(0f, 1f)
                val vibrato = style.vibrato * ((part - 0.4f) * 2f).coerceIn(0f, 1f) * sin(u * length / SR * 34f)
                midiHz(from + (to - from) * glide + vibrato)
            }
        }
        if (!speech) last = (base + melody[(first + count - 1) % melody.size]).toFloat()
        note += count
        starts[i] = at
        parts.add(psola(word.pcm, outLength, target, tracks[i]))
        if (effect == 7) harmony.add(psola(word.pcm, outLength, { u ->
            val hz = target(u).takeIf { it > 0f } ?: tracks[i][(u * (tracks[i].size - 1)).toInt()]
            if (hz > 0f) thirdAbove(hz) else 0f
        }, tracks[i]))
        at += length
        if (genre == 0 && at % (step * 2) != 0) at += step // следующее слово с сильной доли
    }
    val bar = beat * style.meter
    val total = ((at + bar - 1) / bar + 1) * bar
    val voice = FloatArray(total)
    parts.forEachIndexed { i, p -> for (j in p.indices) voice[starts[i] + j] += p[j] }
    harmony.forEachIndexed { i, p -> for (j in p.indices) voice[starts[i] + j] += p[j] * 0.55f }
    fun level() {
        val peak = voice.maxOf { abs(it) }.coerceAtLeast(0.01f)
        for (i in voice.indices) voice[i] *= 0.8f / peak
    }
    if (effect != 1) polish(voice)
    level()
    colour(voice, beat, genre, effect)
    level()
    val left = FloatArray(total)
    val right = FloatArray(total)
    backing(bank, left, right, beat, genre, chords)
    val send = FloatArray(total) { voice[it] * 0.8f + (left[it] + right[it]) * 0.25f }
    for (i in 0 until total) {
        left[i] = left[i] * 0.75f + voice[i]
        right[i] = right[i] * 0.75f + voice[i]
    }
    if (effect != 1) {
        room(send, left, intArrayOf(1557, 2617, 3491), 0.2f)
        room(send, right, intArrayOf(1801, 2903, 3767), 0.2f)
    }
    var peak = 0.01f
    for (i in 0 until total) peak = maxOf(peak, abs(left[i]), abs(right[i]))
    val gain = 30000f / peak
    return Song(ShortArray(total * 2) { ((if (it % 2 == 0) left else right)[it / 2] * gain).toInt().toShort() }, starts)
}
