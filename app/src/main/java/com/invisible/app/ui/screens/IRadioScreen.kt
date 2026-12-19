package com.invisible.app.ui.screens

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.invisible.app.audio.MusicPulse
import com.invisible.app.data.datastore.SavedRadioStation
import com.invisible.app.data.datastore.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * ORBIT_SHORTWAVE • DX TUNER
 * Радиоприёмник с 3D-глобусом, реальным поиском станций (Radio Browser),
 * «♥ Свои» (SettingsRepository) и полноэкранным режимом.
 */
@Composable
fun IRadioScreen(
    onBackPress: () -> Unit,
    lifecycleOwner: LifecycleOwner
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val customStations by SettingsRepository.radioCustomStations(context).collectAsState(initial = emptyList())
    val favorites by SettingsRepository.radioFavorites(context).collectAsState(initial = emptyList())

    val defaults = remember {
        listOf(
            SavedRadioStation("ORBIT MAIN", "https://icecast.skyrock.net/s/natio_mp3_128k", 210f),
            SavedRadioStation("NIGHTRIDE FM", "https://stream.nightride.fm/nightride.mp3", 330f),
            SavedRadioStation("FIP RADIO", "https://icecast.radiofrance.fr/fip-midfi.mp3", 40f),
            SavedRadioStation("SOMAFM DRONE", "https://ice1.somafm.com/dronezone-128-mp3", 180f),
            SavedRadioStation("CHILLWAVE DX", "https://ice2.somafm.com/chill-128-mp3", 280f)
        )
    }

    val discovered = remember { mutableStateListOf<RadioStation>() }

    // Единый воспроизводимый список: дефолты + свои (URL) + любимые + найденные
    val playable = remember(defaults, customStations, favorites, discovered.toList()) {
        val all = ArrayList<RadioStation>()
        fun add(s: RadioStation) { if (all.none { it.id == s.id }) all.add(s) }
        defaults.forEach { add(RadioStation(it.name, it.url)) }
        customStations.forEach { add(RadioStation(it.name, it.url)) }
        favorites.forEach { add(it) }
        discovered.forEach { add(it) }
        all
    }

    var currentIndex by remember { mutableIntStateOf(0) }
    val safeIndex = currentIndex.coerceIn(0, (playable.size - 1).coerceAtLeast(0))
    val currentStation = playable.getOrNull(safeIndex) ?: RadioStation(defaults[0].name, defaults[0].url)

    // Ручная настройка частоты (шкала на глобусе) и координаты прицела
    var tunedFreq by remember { mutableFloatStateOf(92.3f) }
    var reticleLat by remember { mutableStateOf(49.0) }
    var reticleLon by remember { mutableStateOf(32.0) }

    // Плеер
    val player = remember { RadioPlayer(context, scope) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var playerStatus by remember { mutableStateOf("") }

    // UI
    var showAddDialog by remember { mutableStateOf(false) }
    var showStationList by remember { mutableStateOf(false) }
    var showBrowser by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val isIdle = remember { mutableStateOf(false) }

    // Режим простоя: 5 минут без касаний и без воспроизведения
    LaunchedEffect(Unit) {
        while (true) {
            isIdle.value = System.currentTimeMillis() - lastInteraction > 300_000L
            delay(1000)
        }
    }

    // Синхронизация статусов плеера
    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            isBuffering = player.isBuffering
            playerStatus = player.status
            if (isPlaying) lastInteraction = System.currentTimeMillis()
            delay(100)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                MusicPulse.tryAttach(context)
            }
            override fun onPause(owner: LifecycleOwner) {
                if (!player.isPlaying) MusicPulse.release()
            }
            override fun onDestroy(owner: LifecycleOwner) {
                player.release()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.release()
        }
    }

    // Живой цикл: MusicPulse + тик
    LaunchedEffect(Unit) {
        while (true) {
            MusicPulse.tick()
            delay(16)
        }
    }

    fun selectAt(index: Int) {
        if (playable.isEmpty()) return
        currentIndex = index.coerceIn(0, playable.size - 1)
        val st = playable[currentIndex]
        player.play(st.url)
        playTuneCue()
        lastInteraction = System.currentTimeMillis()
    }

    // Станция из браузера попадает в playable только после рекомпозиции,
    // поэтому запоминаем id и запускаем воспроизведение, когда она появится в списке.
    var pendingPlayId by remember { mutableStateOf<String?>(null) }

    fun playFromBrowser(st: RadioStation) {
        if (playable.none { it.id == st.id }) discovered.add(st)
        pendingPlayId = st.id
        showBrowser = false
    }

    LaunchedEffect(pendingPlayId, playable) {
        val id = pendingPlayId ?: return@LaunchedEffect
        val idx = playable.indexOfFirst { it.id == id }
        if (idx >= 0) {
            pendingPlayId = null
            selectAt(idx)
        }
    }

    fun toggleFavorite(st: RadioStation) {
        scope.launch { SettingsRepository.toggleFavorite(context, st) }
    }

    // ─── Шкала частот 88..108 MHz = список станций: станция i стоит в центре своей «ячейки» ───
    fun freqOf(i: Int, n: Int): Float = 88f + 20f * (i + 0.5f) / n.coerceAtLeast(1)
    var scrubIndex by remember { mutableIntStateOf(-1) }

    // Станция сменилась (кнопки, список, свайп) — стрелка шкалы встаёт на её отметку
    LaunchedEffect(safeIndex, playable.size) {
        if (scrubIndex < 0) tunedFreq = freqOf(safeIndex, playable.size)
    }

    // Провели по шкале: станция включается, когда палец остановился на ячейке (без «дребезга» потоков)
    LaunchedEffect(scrubIndex) {
        if (scrubIndex < 0) return@LaunchedEffect
        delay(400)
        val target = scrubIndex
        if (target in playable.indices && target != currentIndex) selectAt(target)
        // стрелка встаёт на отметку выбранной станции
        tunedFreq = freqOf(currentIndex.coerceIn(0, (playable.size - 1).coerceAtLeast(0)), playable.size)
        scrubIndex = -1
    }

    // «Назад» сначала закрывает верхнюю панель, потом полный экран
    BackHandler(enabled = showBrowser || showStationList || showAddDialog || isFullscreen) {
        when {
            showBrowser -> showBrowser = false
            showStationList -> showStationList = false
            showAddDialog -> showAddDialog = false
            else -> isFullscreen = false
        }
    }

    // Куда смотрит глобус: координаты станции, иначе центр её страны.
    // Нет ни того ни другого — остаёмся там, где были (а не «прыгаем» в Украину).
    var globeLat by remember { mutableFloatStateOf(49.0f) }
    var globeLon by remember { mutableFloatStateOf(32.0f) }
    val currentPoint = remember(currentStation) { currentStation.mapLatLon() }
    LaunchedEffect(currentPoint) {
        currentPoint?.let { globeLat = it.first; globeLon = it.second }
    }

    // Режим сцены (СССР / ORBIT / HYPERION) — запоминается между запусками
    var radioMode by remember { mutableStateOf(RadioModeStore.load(context)) }
    fun setMode(m: RadioMode) {
        radioMode = m
        RadioModeStore.save(context, m)
        lastInteraction = System.currentTimeMillis()
    }

    // Маркеры на глобусе: станции списка + результаты последнего поиска в браузере (до 150)
    var browserResults by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    val markerStations = remember(playable, browserResults) {
        val out = ArrayList<RadioStation>()
        val seen = HashSet<String>()
        for (st in playable + browserResults) {
            if (out.size >= 150) break
            if (st.mapLatLon() != null && seen.add(st.id)) out.add(st)
        }
        out
    }
    val markerLat = remember(markerStations) { FloatArray(markerStations.size) { markerStations[it].mapLatLon()!!.first } }
    val markerLon = remember(markerStations) { FloatArray(markerStations.size) { markerStations[it].mapLatLon()!!.second } }
    val markerActive = markerStations.indexOfFirst { it.id == currentStation.id }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080706))
    ) {
        if (radioMode != RadioMode.ORBIT) {
            RadioModeScene(
                mode = radioMode,
                state = RadioSceneState(
                    stationName = currentStation.name,
                    freqMhz = tunedFreq,
                    index = safeIndex,
                    count = playable.size,
                    isPlaying = isPlaying,
                    isBuffering = isBuffering,
                    status = playerStatus,
                ),
                beatFlash = MusicPulse.beatFlash.floatValue,
                onFreqSeek = { f ->
                    tunedFreq = f
                    val n = playable.size
                    if (n > 0) scrubIndex = (((f - 88f) / 20f) * n).toInt().coerceIn(0, n - 1)
                    lastInteraction = System.currentTimeMillis()
                },
                onTap = {
                    isFullscreen = !isFullscreen
                    lastInteraction = System.currentTimeMillis()
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else OrbitGlobeTuner(
            modifier = Modifier.fillMaxSize(),
            freqMhz = tunedFreq,
            stationLatDeg = globeLat,
            stationLonDeg = globeLon,
            activeCity = 0,
            beatFlash = MusicPulse.beatFlash.floatValue,
            waveLabel = currentStation.name,
            onSwipeStation = { d -> selectAt(safeIndex + d) },
            onToggleFullscreen = {
                isFullscreen = !isFullscreen
                lastInteraction = System.currentTimeMillis()
            },
            onFreqSeek = { f ->
                tunedFreq = f
                val n = playable.size
                if (n > 0) scrubIndex = (((f - 88f) / 20f) * n).toInt().coerceIn(0, n - 1)
                lastInteraction = System.currentTimeMillis()
            },
            onReticleCoords = { lat, lon -> reticleLat = lat; reticleLon = lon },
            markerLat = markerLat,
            markerLon = markerLon,
            markerActive = markerActive,
            onMarkerTap = { i -> markerStations.getOrNull(i)?.let { playFromBrowser(it) } },
        )

        // ─── HUD И ПАНЕЛИ (с учётом статус/навигационных баров) ───
        AnimatedVisibility(
            visible = !isFullscreen && !isIdle.value,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                OrbitTopHudBar(
                    stationCount = playable.size,
                    micActive = MusicPulse.micEnabled.value,
                    coordsText = if (radioMode == RadioMode.ORBIT) orbitCoordsText(reticleLat.toFloat(), reticleLon.toFloat())
                                 else orbitCoordsText(globeLat, globeLon),
                    title = radioMode.hudTitle,
                    onBack = onBackPress,
                    onMicTap = {
                        MusicPulse.setMicEnabled(context, !MusicPulse.micEnabled.value)
                        MusicPulse.tryAttach(context)
                    },
                    onAddUrl = { showAddDialog = true },
                    onOpenList = { showStationList = true },
                    beatFlash = MusicPulse.beatFlash.floatValue,
                    onOpenBrowser = { showBrowser = true },
                )

                Spacer(modifier = Modifier.height(6.dp))
                RadioModeSwitcher(mode = radioMode, onSelect = ::setMode)

                Spacer(modifier = Modifier.weight(1f))

                // Карточка эфира со свайпом смены станции
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .pointerInput(Unit) {
                            var acc = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { acc = 0f },
                                onDragEnd = {
                                    val thr = 48f
                                    if (acc <= -thr) selectAt(safeIndex + 1) else if (acc >= thr) selectAt(safeIndex - 1)
                                    acc = 0f
                                },
                                onHorizontalDrag = { change, amount ->
                                    change.consume()
                                    acc += amount
                                },
                            )
                        }
                ) {
                    OrbitBroadcastCard(
                        waveName = currentStation.name,
                        freqMhz = tunedFreq,
                        subtitle = when {
                            isBuffering -> "BUFFERING…"
                            isPlaying -> if (currentStation.bitrate > 0) "SIGNAL LOCKED • ${currentStation.bitrate} KBPS" else "SIGNAL LOCKED • LIVE"
                            else -> playerStatus.ifBlank { "STANDBY" }
                        },
                        bands = MusicPulse.bands,
                        beatFlash = MusicPulse.beatFlash.floatValue,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OrbitControlDeck(
                    isPlaying = isPlaying,
                    volume = player.volume,
                    selectedPreset = safeIndex % 5,
                    onPrev = { selectAt(safeIndex - 1) },
                    onPlayPause = {
                        if (isPlaying) player.stop() else player.play(currentStation.url)
                        lastInteraction = System.currentTimeMillis()
                    },
                    onNext = { selectAt(safeIndex + 1) },
                    onStationList = { showStationList = true },
                    onVolumeChange = { player.volume = it },
                    onPresetSelect = { p ->
                        when (p) {
                            0 -> selectAt(safeIndex - 1)
                            1 -> if (isPlaying) player.stop() else player.play(currentStation.url)
                            2 -> selectAt(safeIndex + 1)
                            3 -> toggleFavorite(currentStation)
                            4 -> showStationList = true
                        }
                    },
                    presets = listOf("◀", "▶", "▶|", "♥", "LIST"),
                    beatFlash = MusicPulse.beatFlash.floatValue,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )
            }
        }

        // ─── ПОЛНОЭКРАННЫЙ РЕЖИМ + ЗАСТАВКА ───
        if (isFullscreen || isIdle.value) {
            // В полном экране касания проходят к глобусу (вращение, шкала); тап-ловушка только в простое
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isFullscreen) Modifier
                        else Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { lastInteraction = System.currentTimeMillis() }
                    )
            ) {
                IdleClock(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 56.dp)
                )
            }
        }

        if (isFullscreen) {
            FullscreenStrip(
                modifier = Modifier.align(Alignment.BottomCenter),
                name = currentStation.name,
                counter = "${safeIndex + 1} / ${playable.size}",
                isPlaying = isPlaying,
                onPrev = { selectAt(safeIndex - 1) },
                onPlayPause = {
                    if (isPlaying) player.stop() else player.play(currentStation.url)
                },
                onNext = { selectAt(safeIndex + 1) },
                onExit = { isFullscreen = false; lastInteraction = System.currentTimeMillis() }
            )
        }

        // ─── СПИСОК СТАНЦИЙ (3 / N) ───
        if (showStationList) {
            StationListOverlay(
                stations = playable,
                currentIndex = safeIndex,
                isPlaying = isPlaying,
                favorites = favorites,
                onSelect = {
                    selectAt(it)
                    showStationList = false
                },
                onToggleFavorite = ::toggleFavorite,
                onDismiss = { showStationList = false }
            )
        }

        // ─── БРАУЗЕР СТАНЦИЙ Radio Browser ───
        if (showBrowser) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f))) {
                RadioBrowserOverlay(
                    onDismiss = { showBrowser = false },
                    onPlay = ::playFromBrowser,
                    favorites = favorites,
                    onToggleFavorite = ::toggleFavorite,
                    reticleLat = reticleLat,
                    reticleLon = reticleLon,
                    onResults = { browserResults = it },
                )
            }
        }

        // ─── ДИАЛОГ ДОБАВЛЕНИЯ URL ───
        if (showAddDialog) {
            AddStationDialog(
                onDismiss = { showAddDialog = false },
                onAdd = { name, url ->
                    scope.launch {
                        val updated = customStations + SavedRadioStation(name, url, 200f)
                        SettingsRepository.saveRadioCustomStations(context, updated)
                        showAddDialog = false
                    }
                }
            )
        }
    }
}

/**
 * Аудиоплеер интернет-потоков на базе MediaPlayer: таймаут подключения 15 с,
 * понятные статусы ошибок, реальная громкость, индикация буферизации.
 */
class RadioPlayer(private val context: Context, private val scope: CoroutineScope) {
    private var mediaPlayer: MediaPlayer? = null
    private var watchdog: Job? = null
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(false)
    var status by mutableStateOf("")

    private val volumeState = mutableFloatStateOf(0.85f)

    /** 0..1; применяется к текущему потоку сразу (раньше ползунок ничего не менял). */
    var volume: Float
        get() = volumeState.floatValue
        set(v) {
            val c = v.coerceIn(0f, 1f)
            volumeState.floatValue = c
            mediaPlayer?.let { runCatching { it.setVolume(c, c) } }
        }

    private fun errorText(what: Int, extra: Int): String = when (extra) {
        -1004 -> "NETWORK ERROR"          // MEDIA_ERROR_IO
        -1007, -1010 -> "FORMAT NOT SUPPORTED"
        -110 -> "TIMEOUT"                 // MEDIA_ERROR_TIMED_OUT
        else -> if (what == MediaPlayer.MEDIA_ERROR_SERVER_DIED) "PLAYER RESTART" else "STREAM ERROR ($what/$extra)"
    }

    fun play(url: String) {
        stop()
        isBuffering = true
        status = "CONNECTING…"
        val mp = MediaPlayer()
        mediaPlayer = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mp.setVolume(volume, volume)
            mp.setDataSource(url)
            mp.setOnPreparedListener { p ->
                if (mediaPlayer !== p) return@setOnPreparedListener
                p.start()
                isPlaying = true
                isBuffering = false
                status = "LIVE"
                watchdog?.cancel()
                MusicPulse.attachExternal(context, p.audioSessionId)
            }
            mp.setOnInfoListener { p, what, _ ->
                if (mediaPlayer === p) {
                    when (what) {
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> { isBuffering = true; status = "BUFFERING…" }
                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> { isBuffering = false; status = "LIVE" }
                    }
                }
                false
            }
            mp.setOnErrorListener { p, what, extra ->
                if (mediaPlayer === p) {
                    watchdog?.cancel()
                    isBuffering = false
                    isPlaying = false
                    status = errorText(what, extra)
                    MusicPulse.detachExternal()
                }
                true
            }
            mp.setOnCompletionListener { p ->
                if (mediaPlayer === p) {
                    isPlaying = false
                    status = "STREAM ENDED"
                    MusicPulse.detachExternal()
                }
            }
            mp.prepareAsync()
        } catch (t: Throwable) {
            isBuffering = false
            isPlaying = false
            status = "BAD URL"
            runCatching { mp.release() }
            if (mediaPlayer === mp) mediaPlayer = null
            return
        }
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(15000)
            if (!isPlaying && isBuffering) {
                stop()
                status = "NO RESPONSE • TRY NEXT"
            }
        }
    }

    fun stop() {
        watchdog?.cancel()
        watchdog = null
        mediaPlayer?.let {
            runCatching { if (it.isPlaying) it.stop() }
            runCatching { it.release() }
        }
        mediaPlayer = null
        isPlaying = false
        isBuffering = false
        MusicPulse.detachExternal()
    }

    fun release() {
        stop()
    }
}

@Composable
private fun IdleClock(modifier: Modifier = Modifier) {
    var time by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val c = java.util.Calendar.getInstance()
            time = String.format(
                "%02d:%02d:%02d",
                c.get(java.util.Calendar.HOUR_OF_DAY),
                c.get(java.util.Calendar.MINUTE),
                c.get(java.util.Calendar.SECOND)
            )
            delay(1000)
        }
    }
    Text(
        text = time,
        color = Color(0xFFFFB347).copy(alpha = 0.4f),
        fontSize = 42.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 4.sp,
        modifier = modifier
    )
}

/** Компактная полупрозрачная полоска для полного экрана. */
@Composable
private fun FullscreenStrip(
    modifier: Modifier = Modifier,
    name: String,
    counter: String,
    isPlaying: Boolean,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onExit: () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .background(Color(0xCC0B0A09))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = name,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(counter, color = Color(0xFFFF6B4A), fontSize = 12.sp)
            OrbitKeyCompact(Modifier.size(40.dp), onClick = onPrev) { Text("⏮", color = Color.White, fontSize = 16.sp) }
            OrbitKeyCompact(Modifier.size(44.dp), onClick = onPlayPause) {
                Text(if (isPlaying) "❚❚" else "▶", color = Color.White, fontSize = 16.sp)
            }
            OrbitKeyCompact(Modifier.size(40.dp), onClick = onNext) { Text("⏭", color = Color.White, fontSize = 16.sp) }
            OrbitKeyCompact(Modifier.size(40.dp), onClick = onExit) { Text("✕", color = Color(0xFFFF6B4A), fontSize = 16.sp) }
        }
    }
}

@Composable
private fun OrbitKeyCompact(modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .background(Color(0x33FFFFFF), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        contentAlignment = Alignment.Center,
        content = { content() }
    )
}

@Composable
private fun StationListOverlay(
    stations: List<RadioStation>,
    currentIndex: Int,
    isPlaying: Boolean,
    favorites: List<RadioStation>,
    onSelect: (Int) -> Unit,
    onToggleFavorite: (RadioStation) -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.75f),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF141210))
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "DX STATION DIRECTORY",
                        color = Color(0xFFFFB347),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text("${currentIndex + 1} / ${stations.size}", color = Color(0xFFFF6B4A), fontSize = 12.sp)
                    TextButton(onClick = onDismiss) { Text("✕", color = Color.White) }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(stations) { idx, st ->
                        val selected = idx == currentIndex
                        val fav = favorites.any { it.id == st.id }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (selected) Color(0xFFFFB347).copy(alpha = 0.15f) else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { onSelect(idx) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = st.name,
                                    color = if (selected) Color(0xFFFFB347) else Color.White,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = listOfNotNull(st.locationText, st.bitrateText).joinToString(" · "),
                                    color = Color.White.copy(alpha = 0.6f),
                                    fontSize = 11.sp,
                                )
                            }
                            if (selected && isPlaying) {
                                Text("LIVE", color = Color(0xFFFF6B4A), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = if (fav) "♥" else "♡",
                                color = if (fav) Color(0xFFFF6B4A) else Color.White.copy(alpha = 0.45f),
                                fontSize = 18.sp,
                                modifier = Modifier.clickable { onToggleFavorite(st) }.padding(6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddStationDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1815)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.padding(8.dp)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("ADD NEW STREAM", color = Color(0xFFFFB347), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Station Label") },
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.LightGray,
                        focusedContainerColor = Color(0xFF24201C),
                        unfocusedContainerColor = Color(0xFF24201C)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Stream URL (https://...)") },
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.LightGray,
                        focusedContainerColor = Color(0xFF24201C),
                        unfocusedContainerColor = Color(0xFF24201C)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("CANCEL", color = Color.Gray) }
                    TextButton(onClick = {
                        if (url.isNotBlank()) onAdd(name.ifBlank { "DX FEED" }, url)
                    }) { Text("CONNECT", color = Color(0xFFFFB347), fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

/** Короткий радио-бип смены частоты. */
fun playTuneCue() {
    val sampleRate = 44100
    val duration = 0.10f
    val numSamples = (duration * sampleRate).toInt()
    val samples = ShortArray(numSamples)
    for (i in 0 until numSamples) {
        val t = i.toDouble() / sampleRate
        val freq = 900.0 - (i.toDouble() / numSamples) * 350.0
        samples[i] = (sin(2.0 * PI * freq * t) * 0.25 * Short.MAX_VALUE).toInt().toShort()
    }
    val audioTrack = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        )
        .setBufferSizeInBytes(samples.size * 2)
        .build()
    audioTrack.write(samples, 0, samples.size)
    audioTrack.play()
    audioTrack.release()
}