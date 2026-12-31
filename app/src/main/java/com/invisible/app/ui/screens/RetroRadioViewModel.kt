package com.invisible.app.ui.screens

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*

internal class RetroRadioViewModel(app: Application) : AndroidViewModel(app) {
    private val store = RadioStore(app)
    private val synth = RadioSynth()
    private val player = ExoPlayer.Builder(app).build().apply {
        setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true
        )
        setHandleAudioBecomingNoisy(true)
    }
    private var scanJob: Job? = null
    private var retries = 0
    val ham = HamReceiver(app, viewModelScope, synth)

    var band by mutableIntStateOf(0); private set
    var land by mutableStateOf(store.land); private set
    var stations by mutableStateOf(store.mine() + store.cached(land.code)); private set
    private var loadJob: Job? = null
    var current by mutableStateOf<Station?>(null); private set
    var favorites by mutableStateOf(store.favorites); private set
    var dead by mutableStateOf(store.dead); private set
    /** Название песни из ICY-метаданных потока. */
    var song by mutableStateOf(""); private set
    /** Для списков: не открывшиеся станции в конце. */
    val ordered get() = stations.sortedBy { it.url in dead }
    private val network = app.getSystemService(ConnectivityManager::class.java)
    var playing by mutableStateOf(false); private set
    var scanning by mutableStateOf(false); private set
    var linked by mutableStateOf(false); private set
    val audioSession get() = player.audioSessionId
    var message by mutableStateOf(""); private set
    var kiwi by mutableStateOf(mapOf<Kiwi, String>()); private set

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                playing = p.playWhenReady && (p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_READY)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                linked = isPlaying
                val url = current?.url
                if (isPlaying && url != null && url in dead) { dead = dead - url; store.dead = dead }
                if (isPlaying) message = ""
            }
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val raw = mediaMetadata.title?.toString()?.trim().orEmpty()
                song = if (land.code == "UA" || land.code == "RU") fixCyrillic(raw) else raw
            }
            override fun onPlayerError(error: PlaybackException) {
                if (scanning) markDead() else recover()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && !scanning) recover()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // пауза не по кнопке: пишем на табло, кто её поставил
                if (playWhenReady) return
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) message = "Звук забрало другое приложение"
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) message = "Наушники отключены"
            }
        })
        load()
    }

    private fun load() {
        loadJob?.cancel()
        val code = land.code
        loadJob = viewModelScope.launch {
            message = if (stations.isEmpty()) "Ищем станции…" else ""
            val fresh = withContext(Dispatchers.IO) { store.load(code) }
            ensureActive() // пока грузили, страну могли сменить
            if (fresh != null) stations = store.mine() + fresh
            message = if (stations.isEmpty()) "Нет связи со списком станций" else ""
        }
    }

    fun chooseLand(value: Land) {
        if (value == land) return
        stopScan()
        player.stop()
        current = null
        land = value
        store.land = value
        stations = store.mine() + store.cached(value.code)
        load()
    }

    private fun start(station: Station) {
        current = station
        song = ""
        retries = 0
        player.stop()
        player.setMediaItem(MediaItem.fromUri(station.url))
        player.prepare()
        player.play()
    }

    /** Поток оборвался сам: одно переподключение, потом следующая станция. */
    private fun recover() {
        if (current == null || !player.playWhenReady) return
        if (retries++ < 1) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        val caps = network.getNetworkCapabilities(network.activeNetwork)
        if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true) {
            message = "Нет интернета"
            return
        }
        markDead()
        scan()
    }

    private fun stopScan() {
        scanJob?.cancel()
        scanning = false
        synth.stop()
        player.volume = 1f
    }

    fun select(station: Station) {
        stopScan()
        start(station)
        synth.click()
    }

    /** Соседняя по шкале, не открывшиеся пропускаются. */
    private fun neighbor(step: Int): Station? {
        if (stations.isEmpty()) return null
        val from = stations.indexOf(current)
        for (i in 1..stations.size) {
            val s = stations[(from + step * i).mod(stations.size)]
            if (s.url !in dead) return s
        }
        return stations[(from + step).mod(stations.size)]
    }

    /** Без интернета виновата не станция, такие ошибки не запоминаем. */
    private fun markDead() {
        val url = current?.url ?: return
        val caps = network.getNetworkCapabilities(network.activeNetwork)
        if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true) return
        dead = dead + (url to System.currentTimeMillis())
        store.dead = dead
    }

    /** Старые станции шлют названия в windows-1251, а плеер читает их как латиницу. */
    private fun fixCyrillic(text: String): String {
        val letters = text.count { it.isLetter() }
        if (letters == 0 || text.count { it in 'À'..'ÿ' } * 2 < letters || text.any { it.code > 255 }) return text
        return String(text.toByteArray(Charsets.ISO_8859_1), charset("windows-1251"))
    }

    fun step(step: Int) { neighbor(step)?.let(::select) }

    /** Колесико: под шипение двигаем бегунок, станция включается после отпускания. */
    fun tune(step: Int) {
        stopScan()
        player.pause()
        synth.play(0, 0.35f)
        current = neighbor(step)
    }
    fun tuned() { current?.let(::select) }

    fun toggle() {
        if (scanning) return // поиск сам остановится на станции
        stopScan()
        if (playing) player.stop() else current?.let(::start) ?: step(1)
    }

    fun scan() {
        // повторное нажатие во время поиска — сразу к следующей станции
        stopScan()
        if (stations.isEmpty()) return
        scanning = true
        synth.play(0, 0.5f)
        scanJob = viewModelScope.launch {
            player.volume = 0f
            var found = false
            var tries = 0
            while (!found && tries++ < minOf(20, stations.size)) {
                start(neighbor(1)!!)
                delay(350)
                // станция годится, только если звук реально пошёл и не оборвался
                found = withTimeoutOrNull(6000) {
                    while (!player.isPlaying && player.playerError == null) {
                        if (!player.playWhenReady) player.play()
                        delay(100)
                    }
                    delay(1200)
                    player.playerError == null && player.isPlaying
                } == true
                if (!found) markDead()
            }
            synth.stop()
            player.volume = 1f
            scanning = false
            if (found) { player.play(); synth.click() } else { player.stop(); message = "Ничего не найдено, проверьте сеть" }
        }
    }

    fun switchBand(value: Int) {
        stopScan()
        player.pause()
        ham.stop()
        band = value
        probeJob?.cancel()
        if (value == 1) { refreshKiwi(); probe() }
    }

    var country by mutableStateOf(COUNTRIES.first()); private set
    var mine by mutableStateOf(store.myReceivers()); private set
    private var nodes by mutableStateOf(store.nodes())
    private var probeJob: Job? = null
    var nodesInfo by mutableStateOf(""); private set
    var updatingNodes by mutableStateOf(false); private set

    /** Встроенные и каталожные узлы в порядке регионов: Украина, Польша, … США. */
    private val shared get() = (KIWIS + nodes).distinctBy { it.url.trimEnd('/') }.sortedBy { COUNTRIES.indexOf(it.country) }
    val receivers get() = if (country == MY_RECEIVERS) mine else shared.filter { it.country == country }

    /** По очереди, по 2 секунды на узел: первый свободный становится приёмником для ▶ и SCAN. */
    private fun probe() {
        probeJob?.cancel()
        probeJob = viewModelScope.launch {
            for (k in preferred) {
                if (ham.on) break
                val s = withContext(Dispatchers.IO) { store.status(k) }
                kiwi = kiwi + (k to s)
                if (s == "свободен") { ham.prefer(k); break }
            }
        }
    }

    fun updateNodes() {
        if (updatingNodes) return
        updatingNodes = true
        nodesInfo = "Обновляем список…"
        viewModelScope.launch {
            val fresh = withContext(Dispatchers.IO) { KiwiDirectory.download() }
            updatingNodes = false
            if (fresh == null) nodesInfo = "Каталог недоступен, оставлен прежний список"
            else {
                nodes = fresh
                store.saveNodes(fresh)
                nodesInfo = "Из каталога: ${fresh.size} узлов"
                refreshKiwi()
                probe()
            }
        }
    }

    val allReceivers get() = shared + mine

    fun chooseCountry(value: String) {
        country = value
        refreshKiwi()
        val first = receivers.firstOrNull() ?: return
        // играющее радио сразу переходит на приёмник этой страны, выключенное запоминает его
        if (ham.on) ham.connect(first, preferred) else { ham.prefer(first); probe() }
    }

    /** Все приёмники, выбранная страна первой: с неё начинают ▶ и SCAN. */
    val preferred get() = allReceivers.sortedByDescending { it.country == country }

    fun refreshKiwi() {
        receivers.forEach { k ->
            kiwi = kiwi + (k to "проверяем…")
            viewModelScope.launch {
                val s = withContext(Dispatchers.IO) { store.status(k) }
                kiwi = kiwi + (k to s)
            }
        }
    }

    fun addReceiver(text: String): Boolean {
        val added = store.receiver(text) ?: return false
        if (mine.none { it.url == added.url }) {
            mine = mine + added
            store.saveReceivers(mine)
        }
        chooseCountry(MY_RECEIVERS)
        return true
    }

    fun removeReceiver(receiver: Kiwi) {
        mine = mine - receiver
        store.saveReceivers(mine)
    }

    fun favorite(station: Station) {
        favorites = if (station.url in favorites) favorites - station.url else favorites + station.url
        store.favorites = favorites
    }

    /** Частота — ближайшая станция; ссылка — новая запись в «Мои волны». */
    fun enter(text: String) {
        val freq = text.trim().replace(',', '.').toFloatOrNull()
        if (freq != null) {
            stations.minByOrNull { kotlin.math.abs(it.freq - freq) }?.let(::select)
        } else {
            val added = store.addMine(text.trim())
            if (added == null) message = "Нужна частота или ссылка http(s)://"
            else { stations = listOf(added) + stations; select(added) }
        }
    }

    fun pause() {
        stopScan()
        player.pause()
        ham.stop()
    }

    override fun onCleared() {
        ham.stop()
        synth.release()
        player.release()
    }
}
