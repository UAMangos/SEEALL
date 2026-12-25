package com.invisible.app.ui.screens

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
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

    var band by mutableIntStateOf(0); private set
    var stations by mutableStateOf(store.mine() + store.cached()); private set
    var current by mutableStateOf<Station?>(null); private set
    var favorites by mutableStateOf(store.favorites); private set
    var playing by mutableStateOf(false); private set
    var scanning by mutableStateOf(false); private set
    var message by mutableStateOf(""); private set
    var scene by mutableIntStateOf(-1); private set
    var kiwi by mutableStateOf(mapOf<Kiwi, String>()); private set

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) message = ""
            }
            override fun onPlayerError(error: PlaybackException) {
                if (!scanning) message = "Станция не отвечает, нажмите SCAN"
            }
        })
        viewModelScope.launch {
            message = if (stations.isEmpty()) "Ищем станции…" else ""
            val fresh = withContext(Dispatchers.IO) { store.load() }
            if (fresh != null) stations = store.mine() + fresh
            message = if (stations.isEmpty()) "Нет связи со списком станций" else ""
        }
    }

    private fun start(station: Station) {
        current = station
        player.stop()
        player.setMediaItem(MediaItem.fromUri(station.url))
        player.prepare()
        player.play()
    }

    private fun stopScan() {
        scanJob?.cancel()
        scanning = false
        synth.stop()
        player.volume = 1f
    }

    fun select(station: Station) {
        stopScan()
        scene = -1
        start(station)
        synth.click()
    }

    private fun neighbor(step: Int): Station? =
        if (stations.isEmpty()) null else stations[(stations.indexOf(current) + step).mod(stations.size)]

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
        stopScan()
        if (player.isPlaying) player.pause() else current?.let(::start) ?: step(1)
    }

    fun scan() {
        stopScan()
        if (stations.isEmpty()) return
        scene = -1
        scanning = true
        synth.play(0, 0.5f)
        scanJob = viewModelScope.launch {
            player.volume = 0f
            var found = false
            var tries = 0
            while (!found && tries++ < minOf(20, stations.size)) {
                start(neighbor(1)!!)
                delay(350)
                found = withTimeoutOrNull(5000) {
                    while (player.playbackState != Player.STATE_READY && player.playerError == null) delay(100)
                    player.playerError == null
                } == true
            }
            synth.stop()
            player.volume = 1f
            scanning = false
            if (found) synth.click() else { player.stop(); message = "Ничего не найдено, проверьте сеть" }
        }
    }

    fun switchBand(value: Int) {
        stopScan()
        player.pause()
        scene = -1
        band = value
        if (value == 1) refreshKiwi()
    }

    var country by mutableStateOf(COUNTRIES.first()); private set
    var mine by mutableStateOf(store.myReceivers()); private set
    val receivers get() = if (country == MY_RECEIVERS) mine else KIWIS.filter { it.country == country }

    fun chooseCountry(value: String) {
        country = value
        refreshKiwi()
    }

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

    fun atmosphere(kind: Int) {
        if (scene == kind) { synth.stop(); scene = -1 } else { synth.play(kind); scene = kind }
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
        scene = -1
    }

    override fun onCleared() {
        synth.release()
        player.release()
    }
}
