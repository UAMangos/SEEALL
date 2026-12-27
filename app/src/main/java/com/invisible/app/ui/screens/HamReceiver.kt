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

    var khz by mutableDoubleStateOf(3600.0); private set
    var mode by mutableStateOf("lsb"); private set
    var server by mutableStateOf<Kiwi?>(null); private set
    var status by mutableStateOf("Выберите приёмник или нажмите ▶"); private set
    var on by mutableStateOf(false); private set
    var live by mutableStateOf(false); private set
    var dbm by mutableIntStateOf(-127); private set
    var scanning by mutableStateOf(false); private set
    var spot by mutableStateOf(""); private set
    /** Страна позывного текущего спота и услышанные за этот сеанс. */
    var dx by mutableStateOf<Dx?>(null); private set
    var heard by mutableStateOf(listOf<Dx>()); private set
    private var found by mutableStateOf(false)
    private val prefs = context.getSharedPreferences("retro_radio", Context.MODE_PRIVATE)
    var saved by mutableStateOf(prefs.getStringSet("ham_fav", emptySet())!!.toSet()); private set
    init { khz = prefs.getFloat("ham_khz_lsb", 3600f).toDouble() }
    private val key get() = String.format(java.util.Locale.US, "%.1f", khz)
    val liked get() = key in saved
    /** Сердечко видно после найденного голоса и на уже сохранённых частотах. */
    val canLike get() = found || liked
    /** true — слушаем найденный голос: глобус замирает и показывает связь. */
    val voiceFound get() = found && scanJob == null
    /** Режимы, в участках которых радиолюбители недавно кого-то слышали. */
    var liveModes by mutableStateOf(emptySet<String>()); private set

    suspend fun refreshLive() {
        val list = withContext(Dispatchers.IO) { spots.load() }
        liveModes = listOf("lsb", "usb", "am").filter { m -> list.any { inRange(m, it.khz) } }.toSet()
    }
    private val noise = NoiseFloor()

    fun like() {
        saved = if (liked) saved - key else saved + key
        prefs.edit().putStringSet("ham_fav", saved).apply()
    }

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
        status = "Приёмник: ${server?.name}"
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
        found = false
        dx = null
        // у каждого режима своя последняя частота
        prefs.edit().putFloat("ham_khz_$mode", khz.toFloat()).apply()
        stream?.tune(mode, khz)
    }

    fun enter(text: String): Boolean {
        val value = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 10.0..30000.0 } ?: return false
        stopScan()
        mode = modeFor(value)
        apply(value)
        spot = ""
        synth.click()
        return true
    }

    /** Каждый режим возвращается на свою последнюю частоту, в первый раз — в начало участка. */
    fun force(value: String) {
        if (value == mode) return
        mode = value
        spot = ""
        apply(prefs.getFloat("ham_khz_$value", rangeStart(value).toFloat()).toDouble())
    }

    private fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        scanning = false
        stream?.tap = null
    }

    /** Замеры одной частоты; заполняется из потока звука. */
    private class Probe(rate: Int) {
        private val voice = VoiceDetector(rate)
        var peak = -127; private set
        var min = 0; private set

        @Synchronized fun push(pcm: ShortArray, count: Int, dbm: Int) {
            voice.push(pcm, count)
            peak = maxOf(peak, dbm)
            min = minOf(min, dbm)
        }
        @Synchronized fun seconds() = voice.seconds
        @Synchronized fun isSpeech() = voice.isSpeech()
    }

    /** null — приёмник сменился или звук пропал, частоту надо проверить заново. */
    private suspend fun listen(): Boolean? {
        delay(600) // сеть и буфер сервера: сначала ещё идёт звук прежней частоты
        val source = stream ?: return null
        val probe = Probe(source.rate)
        source.tap = probe::push
        try {
            delay(400)
            if (source !== stream || probe.seconds() == 0f) return null
            val strong = noise.passes(khz, probe.peak)
            noise.add(khz, probe.min)
            if (!strong) return false
            var waited = 0
            while (probe.seconds() < 1.5f && waited < 20) { delay(100); waited++ }
            return if (source === stream) probe.isSpeech() else null
        } finally {
            source.tap = null
        }
    }

    /** Идёт вверх по участкам режима и останавливается на живом голосе; следующий запуск продолжает. */
    fun scan(receivers: List<Kiwi>) {
        if (scanning) return stopScan()
        // выключенное радио начинает с приёмника выбранной страны
        // список начинается с выбранной страны: прежний приёмник берём, только если он из неё же
        if (!on) (server?.takeIf { it.country == receivers.firstOrNull()?.country } ?: receivers.firstOrNull())?.let { connect(it, receivers) }
        if (!on) return
        // после найденного голоса — дальше, иначе начиная с частоты на табло
        var from = if (found) khz else rangeStart(mode) - 1.0
        var silent = 0 // сколько режимов подряд пройдено без голоса
        found = false
        scanning = true
        scanJob = scope.launch {
            // споты нужны только для подписи: чей позывной рядом с частотой
            val cluster = withContext(Dispatchers.IO) { spots.load() }
            while (true) {
                while (!live) delay(200)
                val band = mode
                val target = nextStep(band, from)
                if (target <= from) {
                    // участки режима кончились: переходим к следующему, после трёх останавливаемся
                    if (++silent >= 3) break
                    val order = listOf("lsb", "usb", "am")
                    mode = order[(order.indexOf(band) + 1) % order.size]
                    from = rangeStart(mode) - 1.0
                    continue
                }
                val call = cluster.firstOrNull { kotlin.math.abs(it.khz - target) <= 2.0 }?.label.orEmpty()
                apply(target)
                dx = findDx(call)
                spot = call.ifEmpty { "Поиск ${band.uppercase()}" }
                val voice = listen()
                if (band != mode) { from = khz - 1.0; silent = 0; continue } // режим сменили во время поиска
                if (voice == null) continue
                from = target
                if (voice) break
            }
            scanning = false
            scanJob = null
            if (silent >= 3) {
                dx = null
                spot = "Сейчас тихо, попробуйте позже"
                return@launch
            }
            found = true
            dx?.let { d -> heard = (heard.filter { it.country != d.country } + d).takeLast(8) }
            spot = "Найден голос · $spot"
            synth.click()
        }
    }
}
