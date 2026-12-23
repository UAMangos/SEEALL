package com.invisible.app.ui.screens

import android.graphics.Bitmap
import java.io.OutputStream

private val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

private fun channel(c: Int, ch: Int) = (c shr (10 - ch * 5)) and 31

/** Общая палитра на все кадры (медианное сечение), чтобы цвета не мерцали. */
private fun palette(frames: List<IntArray>): IntArray {
    val hist = IntArray(32768)
    for (f in frames) for (i in f.indices step 3) {
        val p = f[i]
        hist[((p shr 9) and 0x7C00) or ((p shr 6) and 0x3E0) or ((p shr 3) and 31)]++
    }
    val boxes = mutableListOf((0 until 32768).filter { hist[it] > 0 })
    fun spread(b: List<Int>, ch: Int) = b.maxOf { channel(it, ch) } - b.minOf { channel(it, ch) }
    while (boxes.size < 256) {
        val box = boxes.filter { it.size > 1 }.maxByOrNull { b -> b.sumOf { hist[it].toLong() } * maxOf(spread(b, 0), spread(b, 1), spread(b, 2)) } ?: break
        val ch = (0..2).maxBy { spread(box, it) }
        val sorted = box.sortedBy { channel(it, ch) }
        val half = sorted.sumOf { hist[it].toLong() } / 2
        var seen = 0L
        var cut = 0
        while (cut < sorted.size - 1 && seen < half) seen += hist[sorted[cut++]]
        cut = cut.coerceAtLeast(1)
        boxes.remove(box)
        boxes.add(sorted.subList(0, cut))
        boxes.add(sorted.subList(cut, sorted.size))
    }
    return IntArray(256) { i ->
        val b = boxes.getOrNull(i) ?: return@IntArray 0
        val n = b.sumOf { hist[it].toLong() }.coerceAtLeast(1)
        fun avg(ch: Int) = (b.sumOf { channel(it, ch).toLong() * hist[it] } * 255 / (n * 31)).toInt()
        (avg(0) shl 16) or (avg(1) shl 8) or avg(2)
    }
}

/** Бесконечно повторяющийся GIF89a. */
internal fun writeGif(out: OutputStream, frames: List<Bitmap>, delayCs: Int) {
    val w = frames[0].width
    val h = frames[0].height
    val pixels = frames.map { b -> IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) } }
    val pal = palette(pixels)
    val near = IntArray(32768) { -1 }
    fun index(r: Int, g: Int, b: Int): Int {
        val key = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
        if (near[key] < 0) near[key] = (0 until 256).minBy {
            val dr = r - ((pal[it] shr 16) and 255)
            val dg = g - ((pal[it] shr 8) and 255)
            val db = b - (pal[it] and 255)
            2 * dr * dr + 4 * dg * dg + db * db
        }
        return near[key]
    }
    fun short(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
    out.write("GIF89a".toByteArray())
    short(w); short(h)
    out.write(0xF7); out.write(0); out.write(0)
    for (c in pal) { out.write(c shr 16); out.write(c shr 8); out.write(c) }
    out.write(byteArrayOf(0x21, -1, 11))
    out.write("NETSCAPE2.0".toByteArray())
    out.write(byteArrayOf(3, 1, 0, 0, 0))
    val table = IntArray(4096 * 256)
    val block = ByteArray(255)
    for (frame in pixels) {
        out.write(byteArrayOf(0x21, -7, 4, 4))
        short(delayCs); out.write(0); out.write(0)
        out.write(0x2C); short(0); short(0); short(w); short(h); out.write(0)
        out.write(8)
        var bits = 0
        var held = 0
        var used = 0
        var size = 9
        var next = 258
        fun put(code: Int) {
            bits = bits or (code shl held)
            held += size
            while (held >= 8) {
                block[used++] = bits.toByte()
                bits = bits ushr 8
                held -= 8
                if (used == 255) { out.write(255); out.write(block); used = 0 }
            }
        }
        table.fill(0)
        put(256)
        var prefix = -1
        for (i in frame.indices) {
            val p = frame[i]
            val d = BAYER[((i / w) and 3) * 4 + ((i % w) and 3)] - 8
            val k = index((((p shr 16) and 255) + d).coerceIn(0, 255), (((p shr 8) and 255) + d).coerceIn(0, 255), ((p and 255) + d).coerceIn(0, 255))
            if (prefix < 0) { prefix = k; continue }
            val key = (prefix shl 8) or k
            if (table[key] != 0) { prefix = table[key]; continue }
            put(prefix)
            if (next < 4095) {
                table[key] = next
                if (next >= (1 shl size)) size++
                next++
            } else {
                put(256)
                table.fill(0)
                size = 9
                next = 258
            }
            prefix = k
        }
        put(prefix)
        put(257)
        if (held > 0) block[used++] = bits.toByte()
        if (used > 0) { out.write(used); out.write(block, 0, used) }
        out.write(0)
    }
    out.write(0x3B)
}
