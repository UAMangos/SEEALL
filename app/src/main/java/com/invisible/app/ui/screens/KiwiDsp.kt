package com.invisible.app.ui.screens

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

/** Чистая математика приёма (без Android), поэтому проверяется отдельно. */

private val STEPS = intArrayOf(
    7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97,
    107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796,
    876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428,
    4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350,
    22385, 24623, 27086, 29794, 32767
)
private val SHIFT = intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8)

/** IMA ADPCM: состояние сохраняется между пакетами, сначала младший полубайт. */
internal class ImaAdpcm {
    private var index = 0
    private var previous = 0

    private fun sample(code: Int): Short {
        val step = STEPS[index]
        index = (index + SHIFT[code and 7]).coerceIn(0, STEPS.lastIndex)
        var diff = step shr 3
        if (code and 1 != 0) diff += step shr 2
        if (code and 2 != 0) diff += step shr 1
        if (code and 4 != 0) diff += step
        previous = (if (code and 8 != 0) previous - diff else previous + diff).coerceIn(-32768, 32767)
        return previous.toShort()
    }

    /** Возвращает число отсчётов; out должен вмещать length * 2. */
    fun decode(data: ByteArray, offset: Int, length: Int, out: ShortArray): Int {
        var n = 0
        for (i in offset until offset + length) {
            val b = data[i].toInt() and 0xFF
            out[n++] = sample(b and 0x0F)
            out[n++] = sample(b shr 4)
        }
        return n
    }
}

/** Спектр звука: 512 точек, окно Ханна; levels — 0..1 для первых BINS бинов (0–3 кГц при 12 кГц). */
internal class Spectrum {
    private val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / (SIZE - 1))).toFloat() }
    private val cosT = FloatArray(SIZE / 2) { cos(2 * PI * it / SIZE).toFloat() }
    private val sinT = FloatArray(SIZE / 2) { -sin(2 * PI * it / SIZE).toFloat() }
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val input = ShortArray(SIZE)
    private var filled = 0
    val levels = FloatArray(BINS)

    /** onRow вызывается, когда накопилось окно и levels обновлены. */
    fun push(pcm: ShortArray, count: Int, onRow: () -> Unit) {
        for (i in 0 until count) {
            input[filled++] = pcm[i]
            if (filled == SIZE) {
                filled = 0
                compute()
                onRow()
            }
        }
    }

    private fun compute() {
        var j = 0
        for (i in 0 until SIZE) {
            re[j] = input[i] / 32768f * window[i]
            im[j] = 0f
            var bit = SIZE shr 1
            while (bit > 0 && j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
        }
        var len = 2
        while (len <= SIZE) {
            val half = len / 2
            val stride = SIZE / len
            var start = 0
            while (start < SIZE) {
                for (k in 0 until half) {
                    val a = start + k
                    val b = a + half
                    val tr = re[b] * cosT[k * stride] - im[b] * sinT[k * stride]
                    val ti = re[b] * sinT[k * stride] + im[b] * cosT[k * stride]
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
                start += len
            }
            len *= 2
        }
        for (i in 0 until BINS) {
            val db = 4.343f * ln(re[i] * re[i] + im[i] * im[i] + 1e-9f)
            levels[i] = ((db + 25f) / 55f).coerceIn(0f, 1f)
        }
    }

    companion object {
        const val SIZE = 512
        const val BINS = 128
    }
}

internal fun sideband(khz: Double) = if (khz < 10000.0) "lsb" else "usb"

internal fun modCommand(mode: String, khz: Double): String {
    val (low, high) = when (mode) {
        "lsb" -> -2700 to -300
        "usb" -> 300 to 2700
        else -> -4900 to 4900
    }
    return "SET mod=$mode low_cut=$low high_cut=$high freq=" + String.format(java.util.Locale.US, "%.3f", khz)
}
