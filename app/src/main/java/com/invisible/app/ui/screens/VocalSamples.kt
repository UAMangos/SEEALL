package com.invisible.app.ui.screens

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.pow

/** Живые записи инструментов из assets/vocal. Имя файла: инструмент_нота.mp3 или kick.mp3. */
internal class SampleBank(context: Context) {
    private val notes = HashMap<String, ArrayList<Pair<Int, FloatArray>>>()

    init {
        for (file in context.assets.list("vocal").orEmpty()) {
            if (!file.endsWith(".mp3")) continue
            val name = file.removeSuffix(".mp3")
            notes.getOrPut(name.substringBefore('_')) { ArrayList() }
                .add((name.substringAfter('_', "60").toInt()) to decode(context, "vocal/$file"))
        }
    }

    /** Кладёт ноту в стерео-микс. pan: -1 слева, 1 справа. */
    fun play(left: FloatArray, right: FloatArray, at: Int, name: String, midi: Float, length: Int, gain: Float, pan: Float = 0f) {
        val (base, pcm) = notes[name]?.minByOrNull { abs(it.first - midi) } ?: return
        val drum = name == "kick" || name == "snare"
        val rate = if (drum) 1.0 else 2.0.pow((midi - base) / 12.0)
        val release = VOICE_RATE / 6
        val gl = gain * (1f - pan.coerceAtLeast(0f))
        val gr = gain * (1f + pan.coerceAtMost(0f))
        var pos = 0.0
        for (i in 0 until length + release) {
            val k = pos.toInt()
            val o = at + i
            if (k + 1 >= pcm.size || o >= left.size) break
            var v = pcm[k] + (pcm[k + 1] - pcm[k]) * (pos - k).toFloat()
            if (i > length) v *= 1f - (i - length) / release.toFloat()
            left[o] += v * gl
            right[o] += v * gr
            pos += rate
        }
    }

    private fun decode(context: Context, path: String): FloatArray {
        val extractor = MediaExtractor()
        context.assets.openFd(path).use { extractor.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        val format = extractor.getTrackFormat(0)
        extractor.selectTrack(0)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        var out = FloatArray(VOICE_RATE * 4)
        var size = 0
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var idle = 0
            while (idle < 200) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (o < 0) { idle++; continue }
                idle = 0
                val data = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                val frames = info.size / 2 / channels
                if (size + frames > out.size) out = out.copyOf((size + frames) * 2)
                for (f in 0 until frames) {
                    var s = 0f
                    for (c in 0 until channels) s += data.get(f * channels + c) / 32768f
                    out[size++] = s / channels
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } finally {
            codec.release()
            extractor.release()
        }
        // убираем тишину в начале и выравниваем громкость
        var start = 0
        while (start < size && abs(out[start]) < 0.004f) start++
        var peak = 0.01f
        for (i in start until size) peak = maxOf(peak, abs(out[i]))
        return FloatArray(size - start) { out[start + it] / peak }
    }
}
