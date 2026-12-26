package com.invisible.app.ui.screens

import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/** Водопад: новая строка сверху; tick читается только в фазе рисования. */
internal class Waterfall {
    private val rows = 40
    private val pixels = IntArray(Spectrum.BINS * rows) { 0xFF07131A.toInt() }
    val bitmap: Bitmap = Bitmap.createBitmap(Spectrum.BINS, rows, Bitmap.Config.ARGB_8888)
    val levels = FloatArray(Spectrum.BINS)
    val tick = mutableIntStateOf(0)
    private var count = 0

    init { bitmap.setPixels(pixels, 0, Spectrum.BINS, 0, 0, Spectrum.BINS, rows) }

    @Synchronized
    fun push(row: FloatArray) {
        row.copyInto(levels)
        System.arraycopy(pixels, 0, pixels, Spectrum.BINS, pixels.size - Spectrum.BINS)
        for (i in 0 until Spectrum.BINS) {
            val v = row[i]
            val r = (255 * (v * 2f - 1f).coerceIn(0f, 1f)).toInt()
            val g = (19 + 236 * (v * 1.4f - 0.2f).coerceIn(0f, 1f)).toInt()
            val b = (26 + 150 * (v * 2.5f).coerceIn(0f, 1f) * (1f - v * 0.6f)).toInt()
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        bitmap.setPixels(pixels, 0, Spectrum.BINS, 0, 0, Spectrum.BINS, rows)
        tick.intValue = ++count
    }
}

/**
 * Одно соединение с аудиосокетом KiwiSDR. Наружу уходят только служебные SET-команды.
 * Колбэки приходят из потока OkHttp.
 */
internal class KiwiStream(
    http: OkHttpClient,
    host: String,
    port: Int,
    @Volatile private var mode: String,
    @Volatile private var khz: Double,
    private val waterfall: Waterfall,
    private val onAudio: (KiwiStream, Int) -> Unit,
    private val onFail: (KiwiStream, String) -> Unit
) : WebSocketListener() {
    private val adpcm = ImaAdpcm()
    private val spectrum = Spectrum()
    private val pcm = ShortArray(MAX_FRAME * 2)
    private val lock = Any()
    private var track: AudioTrack? = null
    private var lastKeepalive = 0L
    private var lastReport = 0L
    @Volatile private var ready = false
    @Volatile private var closed = false
    @Volatile var lastAudio = 0L; private set
    val opened = SystemClock.elapsedRealtime()
    /** Отвод звука для SCAN: PCM, число отсчётов, S-метр. Вызывается из потока OkHttp. */
    @Volatile var tap: ((ShortArray, Int, Int) -> Unit)? = null
    @Volatile var rate = 12000; private set
    private val socket: WebSocket

    init {
        // путь официального клиента; "/kiwi/<ts>/SND" современный сервер не принимает
        val url = "ws://$host:$port/${System.currentTimeMillis() / 1000}/SND"
        socket = http.newWebSocket(Request.Builder().url(url).header("User-Agent", "SEEALL/1.0").build(), this)
    }

    fun tune(newMode: String, newKhz: Double) {
        mode = newMode
        khz = newKhz
        if (ready) socket.send(modCommand(mode, khz))
    }

    override fun onOpen(webSocket: WebSocket, response: Response) {
        webSocket.send("SET auth t=kiwi p=#")
    }

    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        if (closed || bytes.size < 4) return
        when (bytes.substring(0, 3).utf8()) {
            "MSG" -> message(webSocket, bytes.substring(4).utf8())
            "SND" -> if (bytes.size in 11..MAX_FRAME) sound(webSocket, bytes.toByteArray())
        }
    }

    private fun message(ws: WebSocket, text: String) {
        for (pair in text.split(' ')) {
            val name = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            when (name) {
                "too_busy" -> fail("все места заняты")
                "badp" -> if (value != "0") fail("нужен пароль или нет мест")
                "down" -> fail("приёмник выключен")
                "redirect" -> fail("переадресует на другой адрес")
                "ip_limit" -> fail("лимит времени на сегодня")
                "inactivity_timeout" -> fail(IDLE)
                "audio_rate" -> value.toIntOrNull()?.takeIf { it in 8000..48000 }?.let {
                    open(it)
                    ws.send("SET AR OK in=$it out=44100")
                }
                "sample_rate" -> {
                    ws.send("SET squelch=0 max=0")
                    ws.send("SET genattn=0")
                    ws.send("SET gen=0 mix=-1")
                    ws.send(modCommand(mode, khz))
                    ws.send("SET agc=1 hang=0 thresh=-100 slope=6 decay=1000 manGain=50")
                    ws.send("SET compression=1")
                    ws.send("SET ident_user=SEEALL")
                    ws.send("SET keepalive")
                    ready = true
                }
            }
        }
    }

    private fun open(rate: Int) = synchronized(lock) {
        this.rate = rate
        if (closed || track != null) return@synchronized
        track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(rate * 2).build()
                .apply { setStartThresholdInFrames(rate / 4); play() }
        }.getOrNull()
        if (track == null) fail("не удалось открыть звук")
    }

    /** Кадр: "SND", флаги, номер (4 байта), S-метр (2 байта), звук. */
    private fun sound(ws: WebSocket, frame: ByteArray) {
        val flags = frame[3].toInt()
        if (flags and 0x08 != 0) return // стерео/IQ не используем
        val length = frame.size - HEADER
        val count = if (flags and 0x10 != 0) adpcm.decode(frame, HEADER, length, pcm) else {
            val little = flags and 0x80 != 0
            for (i in 0 until length / 2) {
                val a = frame[HEADER + i * 2].toInt() and 0xFF
                val b = frame[HEADER + i * 2 + 1].toInt() and 0xFF
                pcm[i] = (if (little) (b shl 8) or a else (a shl 8) or b).toShort()
            }
            length / 2
        }
        synchronized(lock) { if (!closed) track?.write(pcm, 0, count, AudioTrack.WRITE_NON_BLOCKING) }
        spectrum.push(pcm, count) { waterfall.push(spectrum.levels) }
        val meter = (((frame[8].toInt() and 0xFF) shl 8) or (frame[9].toInt() and 0xFF)) / 10 - 127
        tap?.invoke(pcm, count, meter)
        val now = SystemClock.elapsedRealtime()
        lastAudio = now
        if (now - lastKeepalive > 1000) {
            lastKeepalive = now
            ws.send("SET keepalive")
        }
        if (now - lastReport > 500) {
            lastReport = now
            onAudio(this, meter)
        }
    }

    private fun fail(reason: String) {
        if (closed) return
        close()
        onFail(this, reason)
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = fail("нет связи")
    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = fail("сервер закрыл соединение")

    fun close() {
        synchronized(lock) {
            closed = true
            track?.release()
            track = null
        }
        socket.close(1000, null)
    }

    companion object {
        const val IDLE = "сервер отключил за бездействие"
        private const val HEADER = 10
        private const val MAX_FRAME = 8192
    }
}
