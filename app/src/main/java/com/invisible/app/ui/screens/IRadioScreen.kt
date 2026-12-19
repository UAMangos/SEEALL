package com.invisible.app.ui.screens

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * ORBIT_SHORTWAVE • DX TUNER
 * Полнофункциональный экран радиоприёмника в ретро-футуристичном стиле с 3D-сценой.
 */
@Composable
fun IRadioScreen(
    onBackPress: () -> Unit,
    lifecycleOwner: LifecycleOwner
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // ─── Станции (дефолтные + DataStore) ──────────────────────────────────────────
    val customStations by SettingsRepository.radioCustomStations(context).collectAsState(initial = emptyList())
    val defaultStations = remember {
        listOf(
            SavedRadioStation("ORBIT MAIN", "https://icecast.skyrock.net/s/natio_mp3_128k", 210f),
            SavedRadioStation("NIGHTRIDE FM", "https://stream.nightride.fm/nightride.mp3", 330f),
            SavedRadioStation("FIP RADIO", "https://icecast.radiofrance.fr/fip-midfi.mp3", 40f),
            SavedRadioStation("SOMAFM DRONE", "https://ice1.somafm.com/dronezone-128-mp3", 180f),
            SavedRadioStation("CHILLWAVE DX", "https://ice2.somafm.com/chill-128-mp3", 280f)
        )
    }
    val allStations = remember(customStations) { defaultStations + customStations }

    var currentIndex by remember { mutableIntStateOf(0) }
    val currentStation = allStations.getOrElse(currentIndex) { defaultStations[0] }

    // ─── Плеер ────────────────────────────────────────────────────────────────────
    val player = remember { RadioPlayer(context) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }

    // ─── UI Состояния ─────────────────────────────────────────────────────────────
    var showAddDialog by remember { mutableStateOf(false) }
    var showStationList by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // 5 минут бездействия -> заставка
    val isIdle = remember {
        derivedStateOf { System.currentTimeMillis() - lastInteraction > 300_000L }
    }

    // ─── Lifecycle & Аудио-анализ ─────────────────────────────────────────────────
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

    // Главный цикл тиков (MusicPulse + синхронизация плеера)
    LaunchedEffect(Unit) {
        while (true) {
            MusicPulse.tick()
            isPlaying = player.isPlaying
            isBuffering = player.isBuffering
            if (isPlaying) {
                lastInteraction = System.currentTimeMillis()
            }
            delay(16)
        }
    }

    val switchStation: (Int) -> Unit = { newIndex ->
        currentIndex = newIndex.coerceIn(0, allStations.size - 1)
        player.play(allStations[currentIndex].url)
        playTuneCue()
        lastInteraction = System.currentTimeMillis()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF080706))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            ) { lastInteraction = System.currentTimeMillis() }
    ) {
        // ─── 3D GLOBE TUNER СЦЕНА ─────────────────────────────────────────────────
        OrbitGlobeTuner(
            modifier = Modifier.fillMaxSize(),
            freqMhz = 88.5f + (currentIndex * 3.7f) % 20f,
            stationLatDeg = 48.8566f + (currentIndex * 12f) % 60f,
            stationLonDeg = 2.3522f + (currentIndex * 24f) % 180f,
            activeCity = currentIndex % 5,
            beatFlash = MusicPulse.beatFlash.floatValue,
            waveLabel = if (isBuffering) "TUNING DX SIGNAL..." else currentStation.name,
            onSwipeStation = { delta ->
                val next = (currentIndex + delta + allStations.size) % allStations.size
                switchStation(next)
            },
            onToggleFullscreen = {
                isFullscreen = !isFullscreen
                lastInteraction = System.currentTimeMillis()
            }
        )

        // ─── HUD И ПАНЕЛИ УПРАВЛЕНИЯ ──────────────────────────────────────────────
        AnimatedVisibility(
            visible = !isFullscreen && !isIdle.value,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                OrbitTopHudBar(
                    stationCount = allStations.size,
                    micActive = MusicPulse.micEnabled.value,
                    coordsText = orbitCoordsText(48.8566f, 2.3522f),
                    onBack = onBackPress,
                    onMicTap = {
                        MusicPulse.setMicEnabled(context, !MusicPulse.micEnabled.value)
                        MusicPulse.tryAttach(context)
                    },
                    onAddUrl = { showAddDialog = true },
                    onOpenList = { showStationList = true },
                    beatFlash = MusicPulse.beatFlash.floatValue
                )

                Spacer(modifier = Modifier.weight(1f))

                OrbitBroadcastCard(
                    waveName = currentStation.name,
                    freqMhz = 88.5f + (currentIndex * 3.7f) % 20f,
                    subtitle = if (isPlaying) "SIGNAL LOCKED • 128 KBPS" else if (isBuffering) "BUFFERING..." else "STANDBY",
                    bands = MusicPulse.bands,
                    beatFlash = MusicPulse.beatFlash.floatValue,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )

                OrbitControlDeck(
                    isPlaying = isPlaying,
                    volume = player.volume,
                    selectedPreset = currentIndex % 5,
                    onPrev = {
                        val prev = (currentIndex - 1 + allStations.size) % allStations.size
                        switchStation(prev)
                    },
                    onPlayPause = {
                        if (isPlaying) player.stop() else player.play(currentStation.url)
                        lastInteraction = System.currentTimeMillis()
                    },
                    onNext = {
                        val next = (currentIndex + 1) % allStations.size
                        switchStation(next)
                    },
                    onStationList = { showStationList = true },
                    onVolumeChange = { player.volume = it },
                    onPresetSelect = { preset ->
                        if (preset in allStations.indices) switchStation(preset)
                    },
                    beatFlash = MusicPulse.beatFlash.floatValue,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )
            }
        }

        // ─── 5-МИНУТНЫЙ СКРИНСЕЙВЕР (IDLE CLOCK) ──────────────────────────────────
        if (isFullscreen || isIdle.value) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        isFullscreen = false
                        lastInteraction = System.currentTimeMillis()
                    }
            ) {
                IdleClock(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 48.dp)
                )
            }
        }

        // ─── СПИСОК СТАНЦИЙ OVERLAY ───────────────────────────────────────────────
        if (showStationList) {
            StationListOverlay(
                stations = allStations,
                currentIndex = currentIndex,
                isPlaying = isPlaying,
                onSelect = {
                    switchStation(it)
                    showStationList = false
                },
                onDismiss = { showStationList = false }
            )
        }

        // ─── ДИАЛОГ ДОБАВЛЕНИЯ URL ────────────────────────────────────────────────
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
 * Аудиоплеер интернет-потоков на базе MediaPlayer с передачей сессии в MusicPulse.
 */
class RadioPlayer(private val context: Context) {
    private var mediaPlayer: MediaPlayer? = null
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(false)
    var volume by mutableFloatStateOf(0.85f)

    fun play(url: String) {
        stop()
        isBuffering = true
        mediaPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setDataSource(url)
            setOnPreparedListener { mp ->
                mp.start()
                this@RadioPlayer.isPlaying = true
                this@RadioPlayer.isBuffering = false
                MusicPulse.attachExternal(context, mp.audioSessionId)
            }
            setOnErrorListener { _, _, _ ->
                this@RadioPlayer.isBuffering = false
                this@RadioPlayer.isPlaying = false
                true
            }
            setOnCompletionListener {
                this@RadioPlayer.isPlaying = false
                MusicPulse.detachExternal()
            }
            prepareAsync()
        }
    }

    fun stop() {
        mediaPlayer?.let {
            if (it.isPlaying) runCatching { it.stop() }
            it.release()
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
            time = String.format("%02d:%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), c.get(java.util.Calendar.SECOND))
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

@Composable
private fun StationListOverlay(
    stations: List<SavedRadioStation>,
    currentIndex: Int,
    isPlaying: Boolean,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.7f),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF141210))
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "DX STATION DIRECTORY",
                    color = Color(0xFFFFB347),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                LazyColumn(modifier = Modifier.weight(1f)) {
                    itemsIndexed(stations) { idx, st ->
                        val selected = idx == currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .background(
                                    if (selected) Color(0xFFFFB347).copy(alpha = 0.15f) else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { onSelect(idx) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = st.name,
                                color = if (selected) Color(0xFFFFB347) else Color.White,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected && isPlaying) {
                                Text("LIVE", color = Color(0xFFFF6B4A), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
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
                    TextButton(onClick = onDismiss) {
                        Text("CANCEL", color = Color.Gray)
                    }
                    TextButton(onClick = {
                        if (url.isNotBlank()) onAdd(name.ifBlank { "DX FEED" }, url)
                    }) {
                        Text("CONNECT", color = Color(0xFFFFB347), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/**
 * Синтезирует короткий радио-бип смены частоты без создания постоянных аллокаций.
 */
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
