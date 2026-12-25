package com.invisible.app.ui.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.runtime.*
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import okhttp3.OkHttpClient

/** Состояние второго диапазона: соединение, перебор приёмников, настройка и SCAN. Всё на главном потоке. */
internal class HamReceiver(private val context: Context, private val scope: CoroutineScope, private val synth: RadioSynth) {
    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    private val spots = HamSpots()
    val waterfall = Waterfall()

    var khz by mutableDoubleStateOf(3690.0); private set
    var forced by mutableStateOf<String?>(null); private set
    val mode get() = forced ?: sideband(khz)
    var server by mutableStateOf<Kiwi?>(null); private set
    var status by mutableStateOf("Выберите приёмник или нажмите ▶"); private set
    var on by mutableStateOf(false); private set
    var live by mutableStateOf(false); private set
    var dbm by mutableIntStateOf(-127); private set
    var scanning by mutableStateOf(false); private set
    var spot by mutableStateOf(""); private set

    private var stream: KiwiStream? = null
    private var queue = ArrayDeque<Kiwi>()
    private var all = emptyList<Kiwi>()
    private var liveSince = 0L
    private var watchdog: Job? = null
    private var scanJob: Job? = null

    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }
        .build()
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = stop()
    }
    private var registered = false

    /** Начинает с выбранного; если занят — идёт по остальным по кругу. */
    fun connect(first: Kiwi, receivers: List<Kiwi>) {
        if (!on) {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            context.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), Context.RECEIVER_NOT_EXPORTED)
            registered = true
            on = true
        }
        all = receivers
        queue = ArrayDeque(listOf(first) + receivers.filter { it.url != first.url })
        next()
    }

    /** Результат фоновой проверки узлов; играющий приёмник не трогаем. */
    fun prefer(kiwi: Kiwi) {
        if (on) return
        server = kiwi
        status = "Готов: ${kiwi.name}"
    }

    fun toggle(receivers: List<Kiwi>) {
        if (on) stop() else (server ?: receivers.firstOrNull())?.let { connect(it, receivers) }
    }

    /** Переключение молчаливое: причина не показывается, только новый приёмник. */
    private fun next() {
        stream?.close()
        stream = null
        watchdog?.cancel()
        live = false
        liveSince = 0L
        val kiwi = queue.removeFirstOrNull() ?: return stop("Нет свободных приёмников, попробуйте позже")
        val uri = runCatching { URI(kiwi.url) }.getOrNull()
        val host = uri?.host ?: return next()
        server = kiwi
        status = "${kiwi.name}: подключаемся…"
        synth.play(0, 0.25f)
        stream = KiwiStream(http, host, if (uri.port > 0) uri.port else 8073, mode, khz, waterfall,
            onAudio = { s, level -> scope.launch { if (s === stream) heard(level) } },
            onFail = { s, reason -> scope.launch { if (s === stream) failed(reason) } })
        watchdog = scope.launch {
            while (true) {
                delay(1000)
                val s = stream ?: break
                val since = if (s.lastAudio > 0) s.lastAudio else s.opened
                if (SystemClock.elapsedRealtime() - since > 10_000) { failed("нет звука"); break }
            }
        }
    }

    private fun heard(level: Int) {
        dbm = level
        if (live) return
        live = true
        liveSince = SystemClock.elapsedRealtime()
        synth.stop()
        status = "В эфире: ${server?.name}"
    }

    private fun failed(reason: String) {
        val name = server?.name
        if (reason == KiwiStream.IDLE) return stop("$name: $reason")
        // после долгого приёма снова доступен весь список, иначе — только ещё не пробованные
        if (liveSince > 0 && SystemClock.elapsedRealtime() - liveSince > 30_000) {
            val at = all.indexOfFirst { it.url == server?.url }
            queue = ArrayDeque(all.drop(at + 1) + all.take(at.coerceAtLeast(0)))
        }
        next()
    }

    fun stop(message: String = "Приём остановлен") {
        stopScan()
        watchdog?.cancel()
        stream?.close()
        stream = null
        synth.stop()
        if (on) {
            audio.abandonAudioFocusRequest(focus)
            status = message
        }
        if (registered) { context.unregisterReceiver(noisy); registered = false }
        on = false
        live = false
    }

    private fun apply(value: Double) {
        khz = value.coerceIn(10.0, 30000.0)
        stream?.tune(mode, khz)
    }

    fun knob(step: Int) {
        stopScan()
        apply(((khz * 2).roundToInt() + step) / 2.0)
        spot = ""
    }

    fun enter(text: String): Boolean {
        val value = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 10.0..30000.0 } ?: return false
        stopScan()
        apply(value)
        spot = ""
        synth.click()
        return true
    }

    fun force(value: String?) {
        forced = value
        stream?.tune(mode, khz)
    }

    private fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        scanning = false
    }

    /** Переходит по живым спотам каждые 7 секунд, пока SCAN не нажат снова. */
    fun scan(receivers: List<Kiwi>) {
        if (scanning) return stopScan()
        if (!on) toggle(receivers)
        if (!on) return
        forced = null
        scanning = true
        scanJob = scope.launch {
            var list = emptyList<HamSpot>()
            var i = 0
            while (true) {
                if (i >= list.size) {
                    list = withContext(Dispatchers.IO) { spots.load() }
                    i = 0
                }
                while (!live) delay(200)
                val s = list[i++]
                spot = "${s.label} · $i из ${list.size}"
                apply(s.khz)
                synth.click()
                delay(7000)
            }
        }
    }
}
