package com.invisible.app.ui.screens

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.graphics.RuntimeShader
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.invisible.app.IdleClock
import com.invisible.app.audio.MusicPulse
import com.invisible.app.data.datastore.SavedRadioStation
import com.invisible.app.data.datastore.SettingsRepository
import com.invisible.app.ui.components.NeonBackground
import com.invisible.app.ui.components.findActivity
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import com.invisible.app.ui.theme.NeonMagenta
import com.invisible.app.ui.theme.NeonRed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

// =====================================================================================
//  IRadio — интернет-радио в один экран: AGSL 3D-визуализатор эфира, 3D-переворот
//  в полноэкранный screensaver, объёмный док и мягкие «бархатные» синтез-звуки.
// =====================================================================================

private const val MODE_QUANTUM = 0
private const val MODE_FERRO = 1
private const val MODE_HOLO = 2

private const val TWO_PI = 6.2831855f
private const val KEEP_ON_5_MIN_MS = 300_000L

/** Растворение между режимами Quantum / Ferro 3D / Holo 3D. */
private const val MODE_FADE_S = 0.38f

/** Жизнь ударной волны (как life у waveProgress на SplashScreen). */
private const val WAVE_LIFE_S = 0.95f

/** Свежий FFT-кадр не старше этого возраста: «живой» бит (дальше MusicPulse гасит уровень). */
private const val LIVE_FRAME_MAX_MS = 350L

private val STATION_CARD_WIDTH = 128.dp
private val STATION_CARD_HEIGHT = 66.dp

private val MODE_TITLES = arrayOf("Quantum", "Ferro 3D", "Holo 3D")

/** Станция эфира: название, частота, жанр, ссылка на поток и базовый оттенок визуализатора. */
private data class RadioStation(
    val name: String,
    val freq: String,
    val genre: String,
    val url: String,
    val hue: Float,
    val custom: Boolean = false
)

private val DEFAULT_STATIONS = listOf(
    RadioStation(
        name = "Hit FM",
        freq = "96.4 FM",
        genre = "поп-хиты · Киев",
        url = "https://online.hitfm.ua/HitFM",
        hue = 328f
    ),
    RadioStation(
        name = "Radio ROKS",
        freq = "103.6 FM",
        genre = "рок · Киев",
        url = "https://online.radioroks.ua/RadioROKS",
        hue = 18f
    ),
    RadioStation(
        name = "Kiss FM",
        freq = "106.5 FM",
        genre = "танцы · Киев",
        url = "https://online.kissfm.ua/KissFM",
        hue = 288f
    ),
    RadioStation(
        name = "Radio NV",
        freq = "96.0 FM",
        genre = "новости · Киев",
        url = "https://online-radio.nv.ua/radionv.mp3",
        hue = 205f
    ),
    RadioStation(
        name = "Lounge FM",
        freq = "106.0 FM",
        genre = "лаунж · Киев",
        url = "https://cast.mediaonline.net.ua/loungefm320",
        hue = 262f
    ),
    RadioStation(
        name = "SomaFM Groove",
        freq = "WEB",
        genre = "groove salad · web",
        url = "https://ice1.somafm.com/groovesalad-128-mp3",
        hue = 152f
    )
)

private fun hueNorm(h: Float): Float {
    val v = h % 360f
    return if (v < 0f) v + 360f else v
}

// =====================================================================================
//  Плеер
// =====================================================================================

/** Тяжёлое освобождение MediaPlayer уходит с UI-потока: смена станции не подмораживает 120 Гц. */
private val releaseScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Потоковый плеер поверх MediaPlayer: один активный поток, асинхронная подготовка
 * ([MediaPlayer.prepareAsync]), аудиофокус ([AudioFocusRequest]), автопереподключение при обрыве
 * (до [MAX_RETRIES] попыток) и освобождение `stop/reset/release` в [Dispatchers.IO].
 * [activeSessionId] — аудиосессия живого MediaPlayer для [MusicPulse.attachExternal].
 */
private class RadioPlayer(context: Context) {
    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private var player: MediaPlayer? = null
    private var released = false
    private var currentUrl: String? = null
    private var wantPlaying = false
    private var retries = 0
    private var focusRequest: AudioFocusRequest? = null
    private var pausedByFocus = false
    private var ducked = false

    var activeSessionId: Int = 0
        private set

    var onBuffering: () -> Unit = {}
    var onReconnecting: (Int) -> Unit = {}
    var onStarted: () -> Unit = {}
    var onStopped: () -> Unit = {}
    var onError: (String) -> Unit = {}

    private val reconnect = Runnable {
        val url = currentUrl
        if (url != null && wantPlaying && !released) open(url, isRetry = true)
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> if (!released) stop()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val mp = player
                if (mp != null && !released) {
                    pausedByFocus = runCatching { mp.pause() }.isSuccess
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                ducked = true
                runCatching { player?.setVolume(0.25f, 0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByFocus) {
                    pausedByFocus = false
                    runCatching { player?.start() }
                }
                if (ducked) {
                    ducked = false
                    runCatching { player?.setVolume(1f, 1f) }
                }
            }
        }
    }

    fun play(url: String) {
        if (released) return
        main.removeCallbacks(reconnect)
        currentUrl = url
        wantPlaying = true
        retries = 0
        open(url, isRetry = false)
    }

    fun stop() {
        main.removeCallbacks(reconnect)
        wantPlaying = false
        pausedByFocus = false
        releaseCurrent()
        abandonFocus()
        onStopped()
    }

    fun release() {
        released = true
        main.removeCallbacks(reconnect)
        wantPlaying = false
        releaseCurrent()
        abandonFocus()
        onBuffering = {}
        onReconnecting = {}
        onStarted = {}
        onStopped = {}
        onError = {}
    }

    private fun open(url: String, isRetry: Boolean) {
        if (released) return
        releaseCurrent()
        if (!requestFocus()) {
            fail("Аудио занято другим приложением")
            return
        }
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(url)
            mp.setOnPreparedListener { ready ->
                if (!released && player === ready) {
                    activeSessionId = runCatching { ready.audioSessionId }.getOrDefault(0)
                    val ok = runCatching { ready.start() }.isSuccess
                    if (ok) {
                        retries = 0
                        onStarted()
                    } else {
                        dropped("Поток не запустился")
                    }
                }
            }
            mp.setOnCompletionListener { done ->
                if (player === done) dropped("Поток завершён")
            }
            mp.setOnErrorListener { failed, what, extra ->
                if (player === failed) dropped("Ошибка потока ($what/$extra)")
                true
            }
            if (!isRetry) onBuffering()
            mp.prepareAsync()
        } catch (_: Exception) {
            fail("Не удалось открыть поток")
        }
    }

    /** Обрыв потока: до [MAX_RETRIES] попыток переподключиться, затем показываем ошибку. */
    private fun dropped(msg: String) {
        releaseCurrent()
        if (wantPlaying && !released && retries < MAX_RETRIES) {
            retries++
            onReconnecting(retries)
            main.postDelayed(reconnect, 900L * retries)
        } else {
            fail(msg)
        }
    }

    private fun fail(msg: String) {
        wantPlaying = false
        releaseCurrent()
        abandonFocus()
        onError(msg)
    }

    private fun requestFocus(): Boolean {
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(focusListener, main)
            .build()
            .also { focusRequest = it }
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        val req = focusRequest ?: return
        runCatching { audioManager.abandonAudioFocusRequest(req) }
        focusRequest = null
        ducked = false
    }

    private fun releaseCurrent() {
        val mp = player
        player = null
        activeSessionId = 0
        if (mp != null) {
            runCatching { mp.setOnPreparedListener(null) }
            runCatching { mp.setOnCompletionListener(null) }
            runCatching { mp.setOnErrorListener(null) }
            releaseScope.launch {
                runCatching { mp.stop() }
                runCatching { mp.reset() }
                runCatching { mp.release() }
            }
        }
    }

    companion object {
        const val MAX_RETRIES = 3
    }
}

// =====================================================================================
//  Бархатные синтез-звуки (AudioTrack MODE_STATIC, без высоких частот)
// =====================================================================================

private enum class IRadioCue { TAP, TOGGLE, FLIP_IN, FLIP_OUT, TUNE }

/**
 * Мягкие тактильные звуки интернет-радио, синтезируются в коде:
 *  - TAP: тёплый глубокий «тук» 210→155 Гц (переключатель винтажного Hi-Fi);
 *  - TOGGLE: мягкий двухнотный отклик 261.6 Гц + 392.0 Гц (Play/Stop);
 *  - FLIP_IN / FLIP_OUT: низкочастотный пространственный свип 140↔260 Гц;
 *  - TUNE: «настройка волны» — приглушённый эфирный шум + плавный свип ~180 мс.
 */
private class IRadioSound {
    private val tracks = HashMap<IRadioCue, AudioTrack>()

    fun play(cue: IRadioCue) {
        runCatching {
            val old = tracks[cue]
            if (old != null) {
                runCatching { old.stop() }
                runCatching { old.reloadStaticData() }
                old.play()
            } else {
                val fresh = build(cue)
                tracks[cue] = fresh
                fresh.play()
            }
        }
    }

    fun release() {
        tracks.values.forEach { runCatching { it.release() } }
        tracks.clear()
    }

    private fun build(cue: IRadioCue): AudioTrack {
        val rate = 44_100
        val length = when (cue) {
            IRadioCue.TAP -> (rate * 0.17f).toInt()
            IRadioCue.TOGGLE -> (rate * 0.56f).toInt()
            IRadioCue.FLIP_IN, IRadioCue.FLIP_OUT -> (rate * 0.62f).toInt()
            IRadioCue.TUNE -> (rate * 0.34f).toInt()
        }
        val data = ShortArray(length)
        var phase = 0.0
        var seed = 12345
        var noiseLp = 0.0
        for (i in 0 until length) {
            val t = i / rate.toDouble()
            val x = i / length.toDouble()
            val fadeOut = ((length - 1 - i) / (rate * 0.018)).coerceIn(0.0, 1.0)
            val v = when (cue) {
                IRadioCue.TAP -> {
                    // «тук»: короткая мягкая атака, деревянный спад, лёгкая вторая гармоника
                    val f = 210.0 - 55.0 * x
                    phase += TWO_PI * f / rate
                    val env = (1.0 - exp(-t / 0.0028)) * exp(-t * 25.0)
                    val body = sin(phase) + 0.20 * sin(2.0 * phase) * exp(-t * 15.0)
                    body * env * 0.46
                }
                IRadioCue.TOGGLE -> {
                    // мягкое двухнотное созвучие C4 + G4 с тёплой низкой подложкой
                    val envA = (1.0 - exp(-t / 0.022)) * exp(-t * 5.6)
                    val t2 = max(t - 0.045, 0.0)
                    val envB = (1.0 - exp(-t2 / 0.022)) * exp(-t2 * 6.2)
                    val sub = (1.0 - exp(-t / 0.030)) * exp(-t * 7.5)
                    val a = 0.27 * sin(TWO_PI * 261.63 * t) * envA
                    val b = 0.20 * sin(TWO_PI * 392.0 * t2) * envB
                    a + b + 0.06 * sin(TWO_PI * 130.81 * t) * sub
                }
                IRadioCue.FLIP_IN, IRadioCue.FLIP_OUT -> {
                    // пространственный свип: вход снизу вверх, выход сверху вниз
                    val s = x * x * (3.0 - 2.0 * x)
                    val f = if (cue == IRadioCue.FLIP_IN) 140.0 + 120.0 * s else 260.0 - 120.0 * s
                    phase += TWO_PI * f / rate
                    val env = sin(PI * x).coerceAtLeast(0.0)
                    val soft = env * env * (3.0 - 2.0 * env)
                    val body = sin(phase) + 0.28 * sin(1.5 * phase + 0.4) + 0.10 * sin(2.0 * phase)
                    body * soft * 0.30
                }
                IRadioCue.TUNE -> {
                    // эфирный шум (фильтр ~1 кГц, тёплый, без шипения) + плавный свип 300→820 Гц за ~180 мс
                    seed = seed * 1664525 + 1013904223
                    val n = ((seed ushr 8) and 0xFFFF) / 32768.0 - 1.0
                    noiseLp += 0.14 * (n - noiseLp)
                    val nEnv = (1.0 - exp(-t / 0.012)) * exp(-t * 8.5)
                    val wob = 0.65 + 0.35 * sin(TWO_PI * 7.0 * t)
                    val sx = (t / 0.18).coerceIn(0.0, 1.0)
                    val sweep = sx * sx * (3.0 - 2.0 * sx)
                    val f = 300.0 + 520.0 * sweep
                    phase += TWO_PI * f / rate
                    val sEnv = if (t < 0.18) sin(PI * t / 0.18).let { it * it } else 0.0
                    noiseLp * nEnv * wob * 0.62 + (sin(phase) + 0.18 * sin(2.0 * phase)) * sEnv * 0.11
                }
            }
            data[i] = (v * fadeOut).coerceIn(-1.0, 1.0).times(Short.MAX_VALUE.toDouble()).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(length * 2)
            .build()
        track.write(data, 0, length)
        return track
    }
}

/** Органический резервный ритм, если Visualizer недоступен: медленное «дыхание» без рывков. */
private fun fallbackRhythm(t: Float, active: Boolean): Float {
    return if (!active) {
        0.24f + 0.05f * sin(t * 0.55f)
    } else {
        val a = 0.5f - 0.5f * cos(t * 1.15f)
        val b = 0.5f - 0.5f * cos(t * 0.47f + 1.1f)
        0.32f + 0.30f * a * (0.55f + 0.45f * b) + 0.05f * (0.5f + 0.5f * sin(t * 2.1f + 0.5f))
    }
}

// =====================================================================================
//  Экран
// =====================================================================================

/**
 * Жесты по сфере: одиночный тап ([onTap]) и горизонтальный свайп ([onSwipe]: +1 = следующая станция,
 * -1 = предыдущая). Тап и свайп не мешают друг другу: после порога сдвига тап отменяется.
 */
@Composable
private fun Modifier.sphereGestures(onTap: () -> Unit, onSwipe: (Int) -> Unit): Modifier {
    val tapState = rememberUpdatedState(onTap)
    val swipeState = rememberUpdatedState(onSwipe)
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    return this
        .pointerInput(Unit) {
            detectTapGestures(onTap = { tapState.value.invoke() })
        }
        .pointerInput(threshold) {
            var dx = 0f
            detectHorizontalDragGestures(
                onDragStart = { dx = 0f },
                onDragEnd = {
                    if (abs(dx) > threshold) swipeState.value.invoke(if (dx < 0f) 1 else -1)
                    dx = 0f
                },
                onDragCancel = { dx = 0f },
                onHorizontalDrag = { change, amount ->
                    change.consume()
                    dx += amount
                }
            )
        }
}

@Composable
fun IRadioScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stations = remember { mutableStateListOf<RadioStation>().apply { addAll(DEFAULT_STATIONS) } }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var playingIndex by remember { mutableIntStateOf(-1) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var reconnectN by remember { mutableIntStateOf(0) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableIntStateOf(MODE_QUANTUM) }
    var showAddDialog by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var audioSession by remember { mutableIntStateOf(0) }

    val sound = remember { IRadioSound() }
    val player = remember { RadioPlayer(context) }

    // Сохранённые пользователем станции подгружаются один раз при открытии экрана.
    LaunchedEffect(Unit) {
        val saved = runCatching { SettingsRepository.radioCustomStations(context).first() }
            .getOrDefault(emptyList())
        for (s in saved) {
            if (stations.none { it.url == s.url }) {
                stations.add(RadioStation(s.name, "WEB", "свой поток", s.url, s.hue, true))
            }
        }
    }

    DisposableEffect(player, sound) {
        player.onBuffering = { buffering = true }
        player.onReconnecting = { n ->
            reconnectN = n
            buffering = true
            playing = false
            audioSession = 0
            sound.play(IRadioCue.TUNE)
        }
        player.onStarted = {
            buffering = false
            playing = true
            errorText = null
            reconnectN = 0
            audioSession = player.activeSessionId
        }
        player.onStopped = {
            buffering = false
            playing = false
            playingIndex = -1
            audioSession = 0
            reconnectN = 0
        }
        player.onError = { msg ->
            buffering = false
            playing = false
            playingIndex = -1
            audioSession = 0
            reconnectN = 0
            errorText = msg
        }
        onDispose {
            player.release()
            sound.release()
            MusicPulse.detachExternal()
            IdleClock.releaseHold()
        }
    }

    // Разрешение RECORD_AUDIO: без него Visualizer недоступен и бит не «живой».
    var permTick by remember { mutableIntStateOf(0) }
    var askedRecordOnce by remember { mutableStateOf(false) }
    var deniedCount by remember { mutableIntStateOf(0) }
    val micGranted = remember(permTick) { MusicPulse.hasPermission(context) }
    val audioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) permTick++ else deniedCount++
    }
    val requestMic: () -> Unit = {
        if (deniedCount >= 2) {
            // система уже не покажет диалог: открываем настройки приложения
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        } else {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        Unit
    }
    LaunchedEffect(playing, micGranted) {
        if (playing && !micGranted && !askedRecordOnce) {
            askedRecordOnce = true
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Анализатор MusicPulse подключается к аудиосессии живого MediaPlayer радио (не к Visualizer(0)).
    DisposableEffect(audioSession, playing, permTick, context) {
        if (playing && audioSession > 0) {
            MusicPulse.attachExternal(context, audioSession)
        } else {
            MusicPulse.detachExternal()
        }
        onDispose { }
    }

    // Единый кадровый такт: время для AGSL-сцен, пульс (энергия басов/средних), всплеск удара и ударные волны.
    val time = remember { mutableFloatStateOf(0f) }
    val pulse = remember { mutableFloatStateOf(0.24f) }
    val beatFlash = remember { mutableFloatStateOf(0f) }
    val beatLive = remember { mutableStateOf(false) }
    val waves = remember { floatArrayOf(-1f, 0f, -1f, 0f) } // прогресс/сила двух ударных волн (uW)
    val playingNow = rememberUpdatedState(playing)
    LaunchedEffect(Unit) {
        var last = 0L
        var lp = 0.24f
        var seenSeq = MusicPulse.beatSeq
        var flashPeak = 0f
        var flash = 0f
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val t = time.floatValue + dt
                    time.floatValue = t
                    val active = playingNow.value
                    MusicPulse.tick()

                    // Свежие FFT-кадры: если поток встал и кадров нет > 350 мс, MusicPulse уже гасит уровень.
                    val live = active && MusicPulse.isLive && MusicPulse.frameAgeMs() < LIVE_FRAME_MAX_MS
                    if (beatLive.value != live) beatLive.value = live

                    var hit = false
                    var hitStrength = 0f
                    val target: Float
                    if (active && MusicPulse.isLive) {
                        val seq = MusicPulse.beatSeq
                        val d = seq - seenSeq
                        if (d in 1..8) {
                            hit = true
                            hitStrength = MusicPulse.beatStrength
                        }
                        seenSeq = seq
                        val e = (MusicPulse.bass.floatValue * 0.62f + MusicPulse.mid.floatValue * 0.38f).coerceIn(0f, 1f)
                        target = (0.14f + 0.86f * e * (1.2f - 0.2f * e)).coerceIn(0f, 1f)
                    } else if (active) {
                        // нет доступа к анализатору: мягкое органическое «дыхание», без ложных ударов
                        val beat = ((sin(t * 2.35f) * 0.5f + 0.5f) * (sin(t * 1.15f + 0.7f) * 0.5f + 0.5f))
                        val sub = (sin(t * 4.70f) * 0.5f + 0.5f) * 0.35f
                        target = (0.26f + 0.68f * (beat * 0.75f + sub)).coerceIn(0f, 1f)
                    } else {
                        target = fallbackRhythm(t, false)
                    }
                    // Живой бит: быстрая атака ~40 мс, спад ~220 мс. Без звука: прежнее медленное «дыхание».
                    val tau = if (active && MusicPulse.isLive) {
                        if (target > lp) 0.040f else 0.220f
                    } else {
                        if (target > lp) 0.42f else 1.25f
                    }
                    lp += (target - lp) * (1f - exp(-dt / tau))
                    pulse.floatValue = lp.coerceIn(0f, 1f)

                    // Всплеск удара beatFlash (uT.w): быстро вспыхивает, мягко гаснет за ~160 мс.
                    if (hit) flashPeak = max(flashPeak, 0.55f + 0.45f * hitStrength)
                    flashPeak *= exp(-dt / 0.16f)
                    flash += (flashPeak - flash) * (1f - exp(-dt / 0.025f))
                    beatFlash.floatValue = flash.coerceIn(0f, 1f)

                    // Ударные волны (механика waveProgress из SplashScreen): две независимые ячейки.
                    if (waves[0] >= 0f) {
                        waves[0] += dt / WAVE_LIFE_S
                        if (waves[0] >= 1f) waves[0] = -1f
                    }
                    if (waves[2] >= 0f) {
                        waves[2] += dt / WAVE_LIFE_S
                        if (waves[2] >= 1f) waves[2] = -1f
                    }
                    if (hit) {
                        val amp = 0.55f + 0.45f * hitStrength
                        val slot = when {
                            waves[0] < 0f -> 0
                            waves[2] < 0f -> 2
                            waves[0] >= waves[2] -> 0
                            else -> 2
                        }
                        waves[slot] = 0f
                        waves[slot + 1] = amp
                    }
                    if (!active) {
                        waves[0] = -1f
                        waves[2] = -1f
                    }
                }
                last = now
            }
        }
    }

    val targetHue = stations.getOrNull(selectedIndex)?.hue ?: 200f
    val hueState = animateFloatAsState(
        targetValue = targetHue,
        animationSpec = tween(durationMillis = 750),
        label = "iradioHue"
    )

    fun startStream(index: Int) {
        val station = stations.getOrNull(index) ?: return
        playingIndex = index
        buffering = true
        playing = false
        audioSession = 0
        reconnectN = 0
        errorText = null
        sound.play(IRadioCue.TUNE) // мягкая «настройка волны» при смене станции
        player.play(station.url)
    }

    fun stopStream() {
        player.stop()
        playingIndex = -1
        buffering = false
        playing = false
        audioSession = 0
        reconnectN = 0
    }

    fun togglePlayback() {
        if (playing || buffering) stopStream() else startStream(selectedIndex)
    }

    fun stepStation(delta: Int) {
        if (stations.isEmpty()) return
        val next = ((selectedIndex + delta) % stations.size + stations.size) % stations.size
        selectedIndex = next
        errorText = null
        if (playing || buffering || playingIndex >= 0) startStream(next) else sound.play(IRadioCue.TUNE)
    }

    fun tapStation(index: Int) {
        if (index !in stations.indices) return
        if (index == selectedIndex && (playing || buffering)) return
        selectedIndex = index
        errorText = null
        startStream(index)
    }

    // Наушники выдернуты / Bluetooth отключён: радио останавливается, а не орёт из динамика.
    val noisyHandler = rememberUpdatedState<() -> Unit> {
        if (playing || buffering || playingIndex >= 0) stopStream()
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) noisyHandler.value.invoke()
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    // 5 минут удержания экрана в полноэкранном режиме при играющем радио.
    // IdleClock.holdScreenFor() не даёт таймеру бездействия MainActivity (120 с) снять FLAG_KEEP_SCREEN_ON раньше.
    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window }
    LaunchedEffect(isFullscreen, playing) {
        val w = window ?: return@LaunchedEffect
        if (isFullscreen && playing) {
            IdleClock.holdScreenFor(KEEP_ON_5_MIN_MS)
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            try {
                delay(KEEP_ON_5_MIN_MS)
            } finally {
                // флаг дальше ведёт MainActivity: после конца защиты его снимет её таймер бездействия
                IdleClock.releaseHold()
            }
        }
    }

    // 3D-переворот всего экрана в полноэкранный визуализатор и обратно.
    val flipState = animateFloatAsState(
        targetValue = if (isFullscreen) 1f else 0f,
        animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
        label = "iradioFlip"
    )
    val showFullscreen by remember { derivedStateOf { flipState.value >= 0.5f } }
    val cameraPx = with(LocalDensity.current) { 12f * density }

    val enterFullscreen = {
        sound.play(IRadioCue.FLIP_IN)
        isFullscreen = true
    }
    val exitFullscreen = {
        sound.play(IRadioCue.FLIP_OUT)
        isFullscreen = false
    }

    BackHandler(enabled = isFullscreen) { exitFullscreen() }

    val currentStation = stations.getOrNull(selectedIndex) ?: DEFAULT_STATIONS[0]

    Box(Modifier.fillMaxSize()) {
        NeonBackground()

        if (!showFullscreen) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val f = flipState.value
                        rotationY = f * 180f
                        cameraDistance = cameraPx
                        alpha = (1f - f * 2f).coerceIn(0f, 1f)
                    }
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                TopBar(
                    mode = mode,
                    onBack = {
                        sound.play(IRadioCue.TAP)
                        onBack()
                    },
                    onMode = { picked ->
                        if (picked != mode) {
                            sound.play(IRadioCue.TAP)
                            mode = picked
                        }
                    },
                    onAddUrl = {
                        sound.play(IRadioCue.TAP)
                        showAddDialog = true
                    }
                )
                Spacer(Modifier.height(8.dp))
                VisualizerPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    mode = mode,
                    hueState = hueState,
                    pulseState = pulse,
                    flashState = beatFlash,
                    waves = waves,
                    time = time,
                    station = currentStation,
                    playing = playing,
                    buffering = buffering,
                    bufferNote = if (reconnectN > 0) "Переподключение $reconnectN/${RadioPlayer.MAX_RETRIES}…" else "Буферизация…",
                    errorText = errorText,
                    beatLive = beatLive,
                    micGranted = micGranted,
                    onRequestMic = requestMic,
                    onTap = enterFullscreen,
                    onSwipe = { stepStation(it) }
                )
                Spacer(Modifier.height(8.dp))
                StationCarousel(
                    stations = stations,
                    selectedIndex = selectedIndex,
                    playingIndex = playingIndex,
                    playing = playing,
                    buffering = buffering,
                    onSelect = { index -> tapStation(index) }
                )
                Spacer(Modifier.height(6.dp))
                ControlDock(
                    hueState = hueState,
                    pulseState = pulse,
                    playing = playing,
                    buffering = buffering,
                    onPrev = { stepStation(-1) },
                    onToggle = {
                        sound.play(IRadioCue.TOGGLE)
                        togglePlayback()
                    },
                    onNext = { stepStation(1) }
                )
            }
        }

        if (showFullscreen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val f = flipState.value
                        rotationY = -90f + (f - 0.5f) * 180f
                        cameraDistance = cameraPx
                        alpha = ((f - 0.5f) * 2f).coerceIn(0f, 1f)
                    }
                    .sphereGestures(onTap = { exitFullscreen() }, onSwipe = { stepStation(it) })
            ) {
                IRadioScene(
                    modifier = Modifier.fillMaxSize(),
                    mode = mode,
                    hueState = hueState,
                    pulseState = pulse,
                    flashState = beatFlash,
                    waves = waves,
                    time = time,
                    fullscreen = true
                )
            }
        }
    }

    if (showAddDialog) {
        AddStationDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { rawName, rawUrl ->
                val idx = stations.size
                val station = RadioStation(
                    name = rawName.ifBlank { "Мой поток ${stations.count { it.custom } + 1}" },
                    freq = "WEB",
                    genre = "свой поток",
                    url = rawUrl,
                    hue = hueNorm(188f + idx * 47f),
                    custom = true
                )
                stations.add(station)
                // сохраняем все добавленные пользователем станции в DataStore
                val toSave = stations.filter { it.custom }.map { SavedRadioStation(it.name, it.url, it.hue) }
                scope.launch { runCatching { SettingsRepository.saveRadioCustomStations(context, toSave) } }
                showAddDialog = false
                selectedIndex = idx
                errorText = null
                startStream(idx)
            }
        )
    }
}

// =====================================================================================
//  AGSL RuntimeShader сцены (реальный GPU: 3D-нормали, преломление, объём, перспектива)
// =====================================================================================

/**
 * Общий кэш трёх [RuntimeShader] (по одному на режим) и их [ShaderBrush]. Один на всё приложение:
 * [IRadioShaderWarmup] на SplashScreen заранее компилирует шейдеры, экран радио использует те же объекты.
 * При любой ошибке компиляции/отрисовки режим помечается failed и рисуется запасная сцена.
 * В кадре — только setFloatUniform (без аллокаций).
 */
internal object IRadioShaderCache {
    private val shaders = arrayOfNulls<RuntimeShader>(3)
    private val brushes = arrayOfNulls<ShaderBrush>(3)
    private val failed = BooleanArray(3)
    private val sources = arrayOf(QUANTUM_AGSL, FERRO_AGSL, HOLO_AGSL)

    /** Компиляция SkSL всех трёх режимов (безопасно вызывать с фонового потока). */
    @Synchronized
    fun prebuild() {
        for (i in 0 until 3) ensure(i)
    }

    @Synchronized
    private fun ensure(idx: Int): ShaderBrush? {
        if (failed[idx]) return null
        brushes[idx]?.let { return it }
        return try {
            val sh = RuntimeShader(sources[idx])
            val br = ShaderBrush(sh)
            shaders[idx] = sh
            brushes[idx] = br
            br
        } catch (_: Throwable) {
            failed[idx] = true
            null
        }
    }

    /**
     * Рисует режим [mode]. [flash] -> uT.w (всплеск удара), [pulse] -> uT.y (энергия басов/средних),
     * [waves] -> uW (прогресс и сила двух ударных волн). [alpha] нужен для растворения между режимами.
     */
    fun draw(
        scope: DrawScope,
        mode: Int,
        t: Float,
        pulse: Float,
        flash: Float,
        waves: FloatArray,
        cA: Color,
        cB: Color,
        fullscreen: Float,
        alpha: Float
    ): Boolean {
        val idx = mode.coerceIn(0, 2)
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 0f || h <= 0f) return true
        val brush = ensure(idx) ?: return false
        val sh = shaders[idx] ?: return false
        try {
            sh.setFloatUniform("uRes", w, h)
            sh.setFloatUniform("uT", t, pulse.coerceIn(0f, 1f), fullscreen, flash.coerceIn(0f, 1f))
            sh.setFloatUniform("uW", waves[0], waves[1], waves[2], waves[3])
            sh.setFloatUniform("uC0", cA.red, cA.green, cA.blue)
            sh.setFloatUniform("uC1", cB.red, cB.green, cB.blue)
            with(scope) { drawRect(brush = brush, alpha = alpha) }
            return true
        } catch (_: Throwable) {
            failed[idx] = true
            return false
        }
    }
}

private val WARMUP_WAVES = floatArrayOf(-1f, 0f, -1f, 0f)

/**
 * Невидимый прогрев (16 dp, alpha 0.02) на SplashScreen: SkSL компилируется на фоновом потоке, затем
 * по одному кадру на режим рисуется на GPU, чтобы программы были готовы к первому входу в IRadio.
 */
@Composable
internal fun IRadioShaderWarmup() {
    val step = remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) { IRadioShaderCache.prebuild() }
        for (i in 0 until 3) {
            step.intValue = i
            withFrameNanos { }
            withFrameNanos { }
        }
        step.intValue = 3
    }
    Box(
        Modifier
            .size(16.dp)
            .graphicsLayer { alpha = 0.02f }
            .drawWithCache {
                onDrawBehind {
                    val s = step.intValue
                    if (s in 0..2) {
                        IRadioShaderCache.draw(
                            this, s, 0f, 0.3f, 0f, WARMUP_WAVES,
                            Color(0xFF22CCFF), Color(0xFFCC44FF), 0f, 1f
                        )
                    }
                }
            }
    )
}

/**
 * Запасная сцена (только если AGSL недоступен на устройстве): мягкий светящийся шар.
 * В штатном режиме не вызывается.
 */
private fun DrawScope.drawFallbackScene(t: Float, pulse: Float, cA: Color, cB: Color) {
    drawRect(
        brush = Brush.verticalGradient(
            listOf(Color(0xFF0C1226), Color(0xFF050813), Color(0xFF02040A))
        )
    )
    val cx = size.width * 0.5f
    val cy = size.height * 0.47f
    val radius = minOf(size.width, size.height) * 0.28f * (1f + 0.045f * pulse)
    drawCircle(
        brush = Brush.radialGradient(
            0f to cB.copy(alpha = 0.42f),
            0.45f to cA.copy(alpha = 0.26f),
            1f to Color.Transparent,
            center = Offset(cx, cy),
            radius = radius * 2.1f
        ),
        radius = radius * 2.1f,
        center = Offset(cx, cy)
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.70f),
            0.25f to cA.copy(alpha = 0.78f),
            0.62f to cB.copy(alpha = 0.45f),
            1f to Color(0xFF040814),
            center = Offset(cx - radius * 0.32f, cy - radius * 0.36f),
            radius = radius * 1.45f
        ),
        radius = radius,
        center = Offset(cx, cy)
    )
    drawCircle(
        color = cA.copy(alpha = 0.55f),
        radius = radius * 1.42f,
        center = Offset(cx, cy),
        style = Stroke(2.dp.toPx())
    )
    drawCircle(
        brush = Brush.sweepGradient(
            listOf(cA.copy(alpha = 0.45f), Color.Transparent, cB.copy(alpha = 0.40f), Color.Transparent, cA.copy(alpha = 0.45f)),
            center = Offset(cx, cy)
        ),
        radius = radius * 1.60f,
        center = Offset(cx, cy),
        style = Stroke(max(2.dp.toPx(), radius * 0.035f)),
        alpha = 0.55f + 0.35f * pulse
    )
    val ph = (t * 0.45f) % TWO_PI
    drawCircle(
        color = Color.White.copy(alpha = 0.85f),
        radius = radius * 0.07f,
        center = Offset(cx + cos(ph) * radius * 1.60f, cy + sin(ph) * radius * 0.34f)
    )
}

// ------------------------------------------------------------------ Mode 1: Quantum (AGSL)

private const val IRADIO_AGSL_COMMON = """
uniform float4 uW;   // x/z = прогресс двух ударных волн 0..1 (-1 = нет), y/w = их сила

// Единый главный источник света для всех сцен: normalize(vec3(-0.42, 0.58, 0.70))
float3 irLight() {
    return normalize(float3(-0.42, 0.58, 0.70));
}

// Лёгкий единый дизеринг (interleaved gradient noise), -0.5..0.5
float irDither(float2 fc) {
    return fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
}

float3 irRing(float r, float R, float reach, float pr, float am, float3 cA, float3 cB) {
    if (pr < 0.0) {
        return float3(0.0);
    }
    float e = 1.0 - (1.0 - pr) * (1.0 - pr);
    float rad = R * (1.02 + reach * e);
    float wd = R * (0.030 + 0.075 * pr);
    float d = (r - rad) / wd;
    float fall = (1.0 - pr) * (1.0 - pr) * am;
    float ring = exp(-d * d) * fall;
    float halo = exp(-d * d * 0.12) * fall * 0.12;
    return mix(cA, cB, pr) * (ring * 0.95 + halo) + float3(1.0, 0.96, 0.92) * ring * 0.30;
}

// Мягкая неоновая ударная волна от сферы (две независимые ячейки uW)
float3 irShock(float r, float R, float reach, float3 cA, float3 cB) {
    return irRing(r, R, reach, uW.x, uW.y, cA, cB) + irRing(r, R, reach, uW.z, uW.w, cA, cB);
}
"""

private const val QUANTUM_AGSL = """
uniform float2 uRes;
uniform float4 uT;   // x = time, y = энергия баса/середины 0..1, z = fullscreen 0..1, w = beatFlash (всплеск удара)
uniform float3 uC0;  // primary station color
uniform float3 uC1;  // secondary station color
${IRADIO_AGSL_COMMON}

float hash21(float2 p) {
    p = fract(p * float2(127.1, 311.7));
    p += dot(p, p + 34.5);
    return fract(p.x * p.y);
}

float3 rotYs(float3 v, float a) {
    float c = cos(a);
    float s = sin(a);
    return float3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
}

// Tilted 3D orbit ring. Returns the back half color, frontOut receives the front half.
// Ring lies in a rotated plane with true z depth: back arcs are dim, front arcs bright;
// the sphere hides ring fragments that pass behind its front surface.
float3 ringLayer(float2 pw, float R, float rr, float ax, float az, float ay, float w, float phase, float t,
                 float3 cA, float3 cB, out float3 frontOut) {
    frontOut = float3(0.0);
    float ca = cos(ax);
    float sa = sin(ax);
    float cz = cos(az);
    float sz = sin(az);
    float3 e1 = float3(cz, sz, 0.0);
    float3 e2 = float3(-sz * ca, cz * ca, sa);
    e1 = rotYs(e1, ay);
    e2 = rotYs(e2, ay);
    float3 n = cross(e1, e2);
    if (abs(n.z) < 0.03) {
        return float3(0.0);
    }
    float z = -(n.x * pw.x + n.y * pw.y) / n.z;
    float3 hit = float3(pw.x, pw.y, z);
    float ringR = R * rr;
    float2 q2 = float2(dot(hit, e1), dot(hit, e2)) / ringR;
    float rho = length(q2);
    float px = 1.0 / min(uRes.x, uRes.y);
    float d = abs(rho - 1.0) * ringR;
    float aa = px * 1.7;
    float line = 1.0 - smoothstep(w - aa, w + aa, d);
    float halo = exp(-d * d / (w * w * 18.0 + 0.0000001)) * 0.42;
    float phi = atan(q2.y, q2.x);
    float bead = pow(0.5 + 0.5 * cos(phi - t * (1.05 + 0.18 * phase) + phase * 2.3), 24.0);
    float bead2 = pow(0.5 + 0.5 * cos(phi + t * 0.82 + phase * 4.1 + 1.0), 42.0);
    float sweep = 0.70 + 0.30 * sin(phi - t * 0.6 + phase * 1.7);
    float3 base = mix(cA, cB, 0.5 + 0.5 * sin(phi + phase * 1.9 + t * 0.21));
    float front = smoothstep(-0.28, 0.28, z);
    float depthK = mix(0.20, 1.0, front);
    float3 c = base * (line * sweep * 1.25 + halo);
    c += float3(1.0, 0.96, 0.92) * (line * (bead * 1.55 + bead2 * 0.9));
    c *= depthK * (0.80 + 0.36 * uT.y);
    float rs = length(pw) / R;
    float occ = 1.0;
    if (rs < 1.02) {
        float zs = R * sqrt(max(1.0 - rs * rs, 0.0));
        occ = smoothstep(zs - R * 0.02, zs + R * 0.02, z);
    }
    c *= occ;
    if (z >= 0.0) {
        frontOut = c;
        return float3(0.0);
    }
    return c;
}

half4 main(float2 fc) {
    float mn = min(uRes.x, uRes.y);
    float2 p = (fc - 0.5 * uRes) / mn;
    p.y += 0.022;
    float t = uT.x;
    float pulse = uT.y;
    float fs = uT.z;
    float bf = uT.w;
    float px = 1.0 / mn;
    float3 cA = uC0;
    float3 cB = uC1;
    float R = 0.28 * (1.0 + 0.034 * pulse + 0.014 * bf + 0.008 * sin(t * 0.8)) * (1.0 + 0.06 * fs);
    float r = length(p);

    // ---------- backdrop: deep void, aurora wash, drifting bokeh dust ----------
    float2 sc = fc / uRes - 0.5;
    float bgd = length(sc);
    float3 col = mix(float3(0.020, 0.034, 0.074), float3(0.004, 0.006, 0.015), smoothstep(0.0, 0.72, bgd));
    col += cA * 0.040 * exp(-r * 3.0) * (0.8 + 0.4 * pulse);
    float au = 0.5 + 0.5 * sin(sc.y * 7.0 + sin(sc.x * 5.5 + t * 0.17) * 1.5 + t * 0.11);
    float auMask = 1.0 - smoothstep(0.12, 0.80, bgd);
    col += mix(cA, cB, 0.5 + 0.5 * sin(sc.x * 4.2 - t * 0.10 + 1.0)) * 0.032 * au * auMask;
    float2 bg = fc / (6.5 + 2.5 * fs);
    float2 gi = floor(bg);
    float2 gf = fract(bg) - 0.5;
    float h = hash21(gi);
    float2 jit = float2(hash21(gi + 3.1), hash21(gi + 7.7)) - 0.5;
    float sd = length(gf - jit * 0.55);
    float tw = 0.5 + 0.5 * sin(t * (0.7 + 1.6 * h) + h * 40.0);
    float dust = (1.0 - smoothstep(0.02, 0.17, sd)) * step(0.80, h) * (0.35 + 0.65 * tw);
    col += mix(cA, float3(1.0, 0.95, 0.90), 0.55) * dust * (0.35 + 0.55 * smoothstep(0.15, 0.80, bgd));

    // deep soft contact shadow under the orb
    float2 shp = (p - float2(0.02, R * 0.99)) / float2(R * 1.06, R * 0.25);
    col *= 1.0 - 0.78 * exp(-dot(shp, shp) * 1.9);

    // outer aura
    float outside = max(r - R, 0.0);
    float aura = exp(-outside * 11.0) * 0.50 + exp(-outside * 3.6) * 0.15;
    col += mix(cA, cB, 0.4 + 0.25 * sin(t * 0.37)) * aura * (0.55 + 0.45 * pulse + 0.65 * bf);

    // ---------- back arcs of three tilted rings ----------
    float2 pw = float2(p.x, -p.y);
    float3 frontR = float3(0.0);
    float3 fr;
    col += ringLayer(pw, R, 1.42, 1.12, 0.10, 0.30, 0.0140, 0.0, t, cA, cB, fr);
    frontR += fr;
    col += ringLayer(pw, R, 1.60, 0.95, -0.88, -0.38, 0.0110, 1.7, t, mix(cB, cA, 0.30), cA, fr);
    frontR += fr;
    col += ringLayer(pw, R, 1.22, 1.22, 0.78, 0.48, 0.0085, 4.1, t, cB, mix(cA, float3(1.0, 0.95, 0.90), 0.35), fr);
    frontR += fr;

    // ---------- glass plasma sphere: normals, refraction, volumetric energy flows ----------
    float3 L = irLight();
    float3 L2 = normalize(float3(0.62, 0.16, -0.30));
    float3 L3 = normalize(float3(0.54, -0.46, 0.42));
    float3 orbCol = float3(0.0);
    if (r < R + px * 2.5) {
        float rr = clamp(r / R, 0.0, 1.0);
        float z = sqrt(max(1.0 - rr * rr, 0.0));
        float3 N = normalize(float3(p.x / R, -p.y / R, z + 0.0001));
        float ndv = clamp(N.z, 0.0, 1.0);
        float fres = pow(1.0 - ndv, 3.1);
        float3 hit = N * R;

        // refract the view ray into the glass ball
        float3 I = float3(0.0, 0.0, -1.0);
        float eta = 0.70;
        float cosi = -dot(I, N);
        float kk = 1.0 - eta * eta * (1.0 - cosi * cosi);
        float3 T = normalize(eta * I + N * (eta * cosi - sqrt(max(kk, 0.0001))));

        // march five samples inside along the refracted ray: flowing plasma filaments
        float3 acc = float3(0.0);
        for (int i = 0; i < 5; i++) {
            float fi = (float(i) + 0.5) / 5.0;
            float3 q = (hit + T * (fi * R * 2.08)) / R;
            float a1 = 0.5 + 0.5 * sin(q.x * 4.4 + q.y * 2.0 + 1.45 * sin(q.y * 3.2 - q.z * 2.1 + t * 0.52) + t * 0.81 + q.z * 1.7);
            float a2 = 0.5 + 0.5 * sin(q.y * 4.9 - q.z * 2.6 + q.x * 1.9 + 1.35 * sin(q.z * 3.4 + q.x * 2.3 - t * 0.44) - t * 0.66 + 1.9);
            float a3 = 0.5 + 0.5 * sin(q.z * 5.2 + q.x * 2.8 - q.y * 1.4 + 1.2 * sin(q.x * 3.0 + q.y * 2.5 + t * 0.38) + t * 0.54 + 3.2);
            float f1 = smoothstep(0.50, 0.97, a1);
            float f2 = smoothstep(0.56, 0.98, a2);
            float fil = f1 * (0.40 + 0.60 * smoothstep(0.20, 0.85, a3)) + 0.72 * f2
                      + 0.50 * smoothstep(0.70, 0.985, a3) * smoothstep(0.35, 0.90, a1);
            float hotf = smoothstep(0.84, 0.995, a1) * smoothstep(0.78, 0.99, a2);
            float3 ec = mix(cA, cB, clamp(0.5 + 0.5 * (a1 - a2) + 0.22 * sin(q.z * 3.5 + t * 0.30), 0.0, 1.0));
            acc += ec * fil * 0.60 + mix(cB, float3(1.0, 0.96, 0.90), 0.62) * hotf * 1.65;
        }
        acc /= 5.0;

        // glowing plasma nucleus drifting inside
        float2 nc = float2(p.x / R, -p.y / R) - float2(0.20 * sin(t * 0.42), 0.15 * cos(t * 0.37));
        float nuc = exp(-dot(nc, nc) * 5.2);
        float3 coreCol = mix(cA, float3(1.0, 0.97, 0.93), 0.55) * nuc;

        // glass body + energy seen through its thickness
        float3 body = mix(float3(0.014, 0.026, 0.058), cA * 0.34 + cB * 0.10, 0.28 + 0.34 * (1.0 - ndv));
        float thick = pow(z, 0.62);
        float3 inner = (acc * (0.34 + 0.95 * thick) * (0.70 + 0.45 * pulse + 0.60 * bf) + coreCol * (0.50 + 0.60 * thick + 0.50 * bf)) * (0.38 + 0.62 * thick);

        // lighting: Fresnel rim, point-light specular, colored rim / bounce
        float ndl = max(dot(N, L), 0.0);
        float3 H1 = normalize(L + float3(0.0, 0.0, 1.0));
        float nh1 = max(dot(N, H1), 0.0);
        float spec = pow(nh1, 110.0) * 1.55 + pow(nh1, 16.0) * 0.20;
        float3 H3 = normalize(L3 + float3(0.0, 0.0, 1.0));
        float spec3 = pow(max(dot(N, H3), 0.0), 34.0) * 0.42;
        float rimL = pow(max(dot(N, L2), 0.0), 2.6) * 0.55;
        float3 rimC = mix(cA, cB, 0.35 + 0.35 * sin(t * 0.33 + N.y * 2.2 + N.x * 1.4));
        float rim = fres * (1.10 + 0.50 * pulse + 0.90 * bf) + pow(1.0 - ndv, 6.5) * 0.70;

        orbCol = body + inner * (0.60 + 0.55 * (1.0 - ndv * 0.5));
        orbCol += (cA * 0.42 + float3(0.06, 0.08, 0.12)) * ndl * 0.24;
        orbCol += rimC * rim + cB * rimL * 0.85;
        orbCol += float3(1.0, 0.97, 0.92) * spec;
        orbCol += cB * spec3;
    }
    float sa = clamp((R - r) / (px * 1.6) + 0.5, 0.0, 1.0);
    col = mix(col, orbCol, sa);

    // ---------- front arcs of the rings (in front of the sphere) ----------
    col += frontR;

    // ударная волна от сферы
    col += irShock(r, R, 1.10, cA, cB) * (0.80 + 0.40 * pulse);

    // subtle anamorphic flare + tone map + vignette
    float flare = exp(-abs(p.y) * 95.0) * exp(-abs(p.x) * 7.5) * 0.30
                + exp(-abs(p.x) * 110.0) * exp(-abs(p.y) * 12.0) * 0.16;
    col += mix(cA, float3(1.0, 0.96, 0.90), 0.35) * flare * (0.45 + 0.55 * pulse);
    col = max(col, float3(0.0));
    col = col / (1.0 + 0.20 * col);
    float vig = 1.0 - 0.40 * smoothstep(0.30, 0.98, length(sc * float2(1.0, 0.92)));
    col *= vig;
    col += irDither(fc) * (1.5 / 255.0);
    return half4(float4(col, 1.0));
}
"""

// ------------------------------------------------------------------ Mode 2: Ferro 3D (AGSL)

private const val FERRO_AGSL = """
uniform float2 uRes;
uniform float4 uT;   // x = time, y = энергия баса/середины 0..1, z = fullscreen 0..1, w = beatFlash (всплеск удара)
uniform float3 uC0;
uniform float3 uC1;
${IRADIO_AGSL_COMMON}
float hash21(float2 p) {
    p = fract(p * float2(127.1, 311.7));
    p += dot(p, p + 34.5);
    return fract(p.x * p.y);
}

float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

// Signed distance of the ferrofluid mass: molten core + orbiting metaball lobes
// merging through smooth-min + radial 3D ripple driven by the audio pulse.
float ferroMap(float3 q, float t, float pulse) {
    float lump = sin(q.x * 2.4 + t * 0.55) * sin(q.y * 2.8 - t * 0.47) * sin(q.z * 2.2 + t * 0.39);
    lump += 0.5 * sin(q.y * 4.1 + t * 0.71 + q.x * 1.7) * sin(q.z * 3.7 - t * 0.58 + q.y * 1.3);
    float r = length(q);
    float coreR = 0.62 + 0.030 * pulse + 0.045 * lump + 0.020 * sin(r * 6.0 - t * 2.1) * (0.3 + 0.7 * pulse);
    float d = r - coreR;

    float3 s1 = float3(cos(t * 0.52) * 0.58, sin(t * 0.44 + 0.5) * 0.44, sin(t * 0.37 + 1.1) * 0.50);
    float3 s2 = float3(cos(t * 0.41 + 2.1) * 0.62, sin(t * 0.49 + 1.4) * 0.47, cos(t * 0.35 + 0.4) * 0.46);
    float3 s3 = float3(cos(-t * 0.57 + 4.0) * 0.55, sin(-t * 0.43 + 2.8) * 0.45, sin(t * 0.50 + 2.2) * 0.50);
    float3 s4 = float3(cos(t * 0.33 + 5.2) * 0.36, 0.62 + 0.12 * pulse + 0.05 * sin(t * 0.55), cos(t * 0.47 + 1.7) * 0.34);
    float sr = 0.25 + 0.07 * pulse + 0.02 * sin(t * 1.2);
    float d1 = length(q - s1) - (sr + 0.05);
    float d2 = length(q - s2) - (sr + 0.035);
    float d3 = length(q - s3) - (sr + 0.02);
    float d4 = length(q - s4) - (sr + 0.015);
    d = smin(d, d1, 0.30);
    d = smin(d, d2, 0.30);
    d = smin(d, d3, 0.30);
    d = smin(d, d4, 0.26);

    float rip = sin(r * 8.5 - t * 2.6 + lump * 2.0);
    float ripFade = clamp(1.15 - r * 0.42, 0.0, 1.0);
    return d - 0.030 * rip * (0.25 + 0.75 * pulse) * ripFade;
}

half4 main(float2 fc) {
    float mn = min(uRes.x, uRes.y);
    float2 p = (fc - 0.5 * uRes) / mn;
    p.y += 0.020;
    float t = uT.x;
    float bf = uT.w;
    float pulse = clamp(uT.y + 0.35 * bf, 0.0, 1.0);
    float fs = uT.z;
    float3 cA = uC0;
    float3 cB = uC1;
    float2 sc = fc / uRes - 0.5;
    float bgd = length(sc);
    float rp = length(p);
    float F = 0.86 * (1.0 + 0.10 * fs);
    float Re = 0.30 * (1.0 + 0.10 * fs);

    // ---------- backdrop ----------
    float3 col = mix(float3(0.018, 0.022, 0.056), float3(0.004, 0.005, 0.013), smoothstep(0.0, 0.72, bgd));
    col += mix(cA, cB, 0.4 + 0.3 * sin(t * 0.26)) * 0.040 * exp(-rp * 3.0) * (0.7 + 0.5 * pulse);
    // faint magnetic force rings around the blob
    float ringW = abs(sin(rp * 15.0 - t * 0.8));
    float forceRings = pow(1.0 - ringW, 14.0);
    float ringMask = smoothstep(Re * 0.95, Re * 1.35, rp) * exp(-max(rp - Re, 0.0) * 3.4);
    col += mix(cA, cB, 0.45 + 0.3 * sin(t * 0.21 + rp * 3.0)) * forceRings * ringMask * 0.16 * (0.6 + 0.4 * pulse);
    // drifting bokeh dust
    float2 bg = fc / (6.5 + 2.5 * fs);
    float2 gi = floor(bg);
    float2 gf = fract(bg) - 0.5;
    float h = hash21(gi);
    float2 jit = float2(hash21(gi + 3.1), hash21(gi + 7.7)) - 0.5;
    float sd = length(gf - jit * 0.55);
    float tw = 0.5 + 0.5 * sin(t * (0.7 + 1.6 * h) + h * 40.0);
    float dust = (1.0 - smoothstep(0.02, 0.17, sd)) * step(0.82, h) * (0.35 + 0.65 * tw);
    col += mix(cB, float3(1.0, 0.95, 0.90), 0.5) * dust * (0.35 + 0.55 * smoothstep(0.15, 0.80, bgd));

    // soft contact shadow + aura
    float2 shp = (p - float2(0.02, Re * 1.00)) / float2(Re * 1.04, Re * 0.26);
    col *= 1.0 - 0.78 * exp(-dot(shp, shp) * 1.9);
    float outside = max(rp - Re, 0.0);
    col += mix(cA, cB, 0.45 + 0.25 * sin(t * 0.31)) * (exp(-outside * 9.0) * 0.40 + exp(-outside * 3.2) * 0.13) * (0.55 + 0.45 * pulse);

    // ---------- raymarch the volumetric ferrofluid blob ----------
    float3 ro = float3(0.0, 0.0, 3.2);
    float3 rd = normalize(float3(p.x, -p.y, -F));
    float b = dot(ro, rd);
    float cc = dot(ro, ro) - 1.42 * 1.42;
    float disc = b * b - cc;
    float hit = 0.0;
    float dist = 0.0;
    if (disc > 0.0) {
        float sq = sqrt(disc);
        float t0 = max(-b - sq, 0.0);
        float t1 = -b + sq;
        float tcur = t0;
        float alive = 1.0;
        for (int i = 0; i < 30; i++) {
            if (alive > 0.5) {
                float3 q = ro + rd * tcur;
                float dd = ferroMap(q, t, pulse);
                if (dd < 0.0025) {
                    hit = 1.0;
                    alive = 0.0;
                    dist = tcur;
                } else {
                    tcur += dd * 0.82;
                    if (tcur > t1) alive = 0.0;
                }
            }
        }
    }

    if (hit > 0.5) {
        float3 pos = ro + rd * dist;
        float e = 0.008;
        float3 N = normalize(
            float3(1.0, -1.0, -1.0) * ferroMap(pos + float3(1.0, -1.0, -1.0) * e, t, pulse)
          + float3(-1.0, -1.0, 1.0) * ferroMap(pos + float3(-1.0, -1.0, 1.0) * e, t, pulse)
          + float3(-1.0, 1.0, -1.0) * ferroMap(pos + float3(-1.0, 1.0, -1.0) * e, t, pulse)
          + float3(1.0, 1.0, 1.0) * ferroMap(pos + float3(1.0, 1.0, 1.0) * e, t, pulse));
        float3 V = -rd;
        float3 L1 = irLight();
        float3 L2 = normalize(float3(0.72, 0.24, 0.30));
        float3 L3 = normalize(float3(0.20, -0.55, 0.52));
        float ndv = max(dot(N, V), 0.0);
        float fresh = clamp(1.0 - ndv, 0.0, 1.0);
        float ndl = max(dot(N, L1), 0.0);
        float3 H1 = normalize(L1 + V);
        float nh1 = max(dot(N, H1), 0.0);
        float3 H2 = normalize(L2 + V);
        float nh2 = max(dot(N, H2), 0.0);
        float3 H3 = normalize(L3 + V);
        float nh3 = max(dot(N, H3), 0.0);

        // dark glossy ferrofluid base with colored key / bounce light
        float3 body = (float3(0.028, 0.024, 0.048) + cA * 0.09 + cB * 0.035) * (0.55 + 0.45 * ndl);
        body += (cA * 0.38 + cB * 0.14) * max(dot(N, L2), 0.0) * 0.55;
        body += cB * max(dot(N, -L1), 0.0) * 0.20;

        // Blinn-Phong highlights: white key + two colored neon lights
        float spec = pow(nh1, 120.0) * 1.75 + pow(nh1, 22.0) * 0.24;
        float spec2 = pow(nh2, 46.0) * 0.95 + pow(nh2, 8.0) * 0.12;
        float spec3 = pow(nh3, 36.0) * 0.80 + pow(nh3, 9.0) * 0.10;

        // chromatic neon Fresnel rim: separate exponents per channel split the rim colors
        float fr1 = pow(fresh, 2.3);
        float fr2 = pow(fresh, 3.3);
        float fr3 = pow(fresh, 4.5);
        float rimSide = 0.62 + 0.55 * max(dot(N, L2), 0.0) + 0.30 * max(dot(N, -L1), 0.0);
        float3 chroma = float3(
            fr1 * (0.55 + 0.95 * cA.r),
            fr2 * (0.45 + 0.85 * cA.g + 0.40 * cB.g),
            fr3 * (0.55 + 0.95 * cB.b));
        float3 rimGlow = chroma * rimSide * (1.35 + 0.55 * pulse + 0.90 * bf);
        float3 rimLine = mix(cA, cB, 0.5 + 0.5 * sin(pos.y * 3.0 + pos.x * 2.0 + t * 0.4)) * pow(fresh, 7.0) * 1.25;

        // tinted environment reflection
        float3 Rf = reflect(rd, N);
        float sky = 0.5 + 0.5 * Rf.y;
        float3 env = mix(cA * 0.18, cB * 0.24 + float3(0.04, 0.06, 0.11), sky);
        body += env * (0.20 + 1.15 * fr1);

        // glowing magnetic veins flowing over the surface with the pulse
        float vn = 0.5 + 0.5 * sin(pos.x * 6.0 + pos.y * 5.0 - t * 1.5 + sin(pos.z * 4.0 + t * 0.7) * 1.5);
        float vm = 0.5 + 0.5 * sin(pos.y * 5.5 - pos.z * 4.5 + t * 1.1 + sin(pos.x * 3.5 - t * 0.5) * 1.3);
        float vein = pow(vn, 7.0) * (0.35 + 0.65 * pow(vm, 3.0));
        float3 veinCol = mix(cA, cB, 0.5 + 0.5 * sin(pos.z * 3.0 + t * 0.4));
        body += veinCol * vein * (0.20 + 0.50 * pulse + 0.70 * bf) * (0.25 + 0.75 * ndv);

        col = body + float3(1.0, 0.97, 0.93) * spec + cB * spec2 + cA * spec3 + rimGlow + rimLine;
    }

    col += irShock(rp, Re, 1.10, cA, cB) * (0.80 + 0.40 * pulse);

    float flare = exp(-abs(p.y) * 100.0) * exp(-abs(p.x) * 8.0) * 0.20;
    col += mix(cA, cB, 0.5) * flare * (0.45 + 0.55 * pulse);
    col = max(col, float3(0.0));
    col = col / (1.0 + 0.20 * col);
    float vig = 1.0 - 0.40 * smoothstep(0.30, 0.98, length(sc * float2(1.0, 0.92)));
    col *= vig;
    col += irDither(fc) * (1.5 / 255.0);
    return half4(float4(col, 1.0));
}
"""

// ------------------------------------------------------------------ Mode 3: Holo 3D (AGSL)

private const val HOLO_AGSL = """
uniform float2 uRes;
uniform float4 uT;   // x = time, y = энергия баса/середины 0..1, z = fullscreen 0..1, w = beatFlash (всплеск удара)
uniform float3 uC0;
uniform float3 uC1;
${IRADIO_AGSL_COMMON}
float hash21(float2 p) {
    p = fract(p * float2(127.1, 311.7));
    p += dot(p, p + 34.5);
    return fract(p.x * p.y);
}

float shaft(float x, float cx, float w) {
    float d = (x - cx) / w;
    return exp(-d * d);
}

void gyroBasis(float ax, float ay, float az, out float3 e1, out float3 e2) {
    float3 a = float3(1.0, 0.0, 0.0);
    float3 b = float3(0.0, 1.0, 0.0);
    float cx = cos(ax);
    float sx = sin(ax);
    a = float3(a.x, a.y * cx - a.z * sx, a.y * sx + a.z * cx);
    b = float3(b.x, b.y * cx - b.z * sx, b.y * sx + b.z * cx);
    float cy = cos(ay);
    float sy = sin(ay);
    a = float3(a.x * cy + a.z * sy, a.y, -a.x * sy + a.z * cy);
    b = float3(b.x * cy + b.z * sy, b.y, -b.x * sy + b.z * cy);
    float cz = cos(az);
    float sz = sin(az);
    a = float3(a.x * cz - a.y * sz, a.x * sz + a.y * cz, a.z);
    b = float3(b.x * cz - b.y * sz, b.x * sz + b.y * cz, b.z);
    e1 = a;
    e2 = b;
}

// Perspective-projected 3D gyroscope ring around C (camera at origin looking +z).
// Ray/plane intersection gives exact projected ellipse, z-depth tint and orb occlusion.
float3 gyroRing(float3 rd, float3 C, float r, float ax, float ay, float az, float t, float w, float phase,
                float3 cA, float3 cB, float orbR) {
    float3 e1;
    float3 e2;
    gyroBasis(ax, ay, az, e1, e2);
    float3 n = cross(e1, e2);
    float3 ro = -C;
    float den = dot(rd, n);
    if (abs(den) < 0.002) {
        return float3(0.0);
    }
    float tt = -dot(ro, n) / den;
    if (tt < 0.35) {
        return float3(0.0);
    }
    float3 H = ro + rd * tt;
    float2 q = float2(dot(H, e1), dot(H, e2)) / r;
    float rho = length(q);
    float px = 1.0 / min(uRes.x, uRes.y);
    float F = 0.95;
    float ds = abs(rho - 1.0) * r * F / tt;
    float aa = px * 1.7;
    float line = 1.0 - smoothstep(w - aa, w + aa, ds);
    float halo = exp(-ds * ds / (w * w * 16.0 + 0.0000001)) * 0.34;
    float phi = atan(q.y, q.x);
    float bead = pow(0.5 + 0.5 * cos(phi - t * (1.3 + 0.15 * phase) + phase * 2.2), 26.0);
    float sweep = 0.68 + 0.32 * sin(phi + phase * 1.3 - t * 0.7);
    float3 base = mix(cA, cB, 0.5 + 0.5 * sin(phi + phase * 1.7 + t * 0.25));
    // H.z < 0 means closer to the camera than the resonator center -> front arc
    float front = 1.0 - smoothstep(-0.22 * r, 0.22 * r, H.z);
    float depthK = mix(0.24, 1.0, front);

    // hide ring points that sit behind the near surface of the orb
    float bq = dot(ro, rd);
    float cq = dot(ro, ro) - orbR * orbR;
    float dq = bq * bq - cq;
    float occ = 1.0;
    if (dq > 0.0) {
        float th = -bq - sqrt(dq);
        if (th > 0.05 && tt > th + 0.02) {
            occ = 0.0;
        }
    }
    float3 c = base * (line * sweep * 1.2 + halo);
    c += float3(1.0, 0.96, 0.92) * line * bead * 1.35;
    c *= depthK * (0.80 + 0.35 * uT.y) * occ;
    return c;
}

half4 main(float2 fc) {
    float mn = min(uRes.x, uRes.y);
    float2 p = (fc - 0.5 * uRes) / mn;
    p.y += 0.030;
    float t = uT.x;
    float pulse = uT.y;
    float bf = uT.w;
    float3 cA = uC0;
    float3 cB = uC1;
    float px = 1.0 / mn;
    float F = 0.95;
    float zc = 2.55;
    float orbR = 0.30;
    float Ro = orbR * F / zc;

    float2 sc = fc / uRes - 0.5;
    float bgd = length(sc);
    float r = length(p);
    float3 col = mix(float3(0.016, 0.026, 0.060), float3(0.003, 0.005, 0.014), smoothstep(0.0, 0.75, bgd));
    col += mix(cA, cB, 0.4 + 0.3 * sin(t * 0.3)) * 0.045 * exp(-r * 2.4) * (0.7 + 0.5 * pulse);

    // ---------- deep receding tunnel wall: analytic cylinder hit, true perspective z ----------
    float2 pl = float2(p.x, -p.y);
    float lenP = sqrt(dot(pl, pl) + F * F);
    float3 rd = float3(pl, F) / lenP;
    float rho2 = max(length(pl), 0.035);
    float tW = 1.25 * lenP / rho2;
    float3 W = rd * tW;
    float zW = W.z;
    float th = atan(W.y, W.x);
    float fogW = exp(-zW * 0.20);
    float cells = 14.0;
    float a = (th / 6.2831853 + 0.5) * cells;
    float ai = floor(a);
    float af = a - ai;
    float rowf = zW * 0.95 - t * 0.55;
    float ri = floor(rowf);
    float rf = rowf - ri;
    float edgeA = min(af, 1.0 - af);
    float edgeR = min(rf, 1.0 - rf);
    float pxW = px * tW / F;
    float lineA = 1.0 - smoothstep(0.050, 0.085 + 3.2 * pxW, edgeA);
    float lineR = 1.0 - smoothstep(0.060, 0.100 + 3.6 * pxW, edgeR);
    float h = hash21(float2(ai + 1.3, ri + 7.1));
    float twk = 0.60 + 0.40 * sin(t * (0.7 + 1.3 * h) + h * 6.28 + zW * 0.6);
    float panel = (0.20 + 0.55 * h) * twk
                * smoothstep(0.10, 0.42, af) * smoothstep(0.10, 0.42, 1.0 - af)
                * smoothstep(0.12, 0.45, rf) * smoothstep(0.12, 0.45, 1.0 - rf);
    float travel = pow(0.5 + 0.5 * sin(zW * 2.6 - t * 2.8 + th * 2.0), 6.0);
    float3 wallTint = mix(cA, cB, clamp(0.25 + 0.55 * (zW - 1.2) / 3.5 + 0.22 * sin(th * 2.0 + t * 0.25), 0.0, 1.0));
    float3 wall = wallTint * (lineA * 1.15 + lineR * 1.30 + panel * 0.36 + travel * 0.42) * fogW * (0.78 + 0.32 * pulse);
    wall += float3(1.0, 0.95, 0.90) * (lineR * 0.35 * smoothstep(0.55, 1.0, 0.35 + 0.65 * h) * fogW);
    col += wall;

    // ---------- volumetric light columns standing behind the resonator ----------
    float vy = -p.y * 3.05 / F;
    float bMask = smoothstep(-0.62, -0.30, vy) * (1.0 - smoothstep(0.55, 1.02, vy));
    float beamFlick = 0.75 + 0.25 * sin(t * 1.6);
    float3 beamCol = float3(0.0);
    beamCol += mix(cB, cA, 0.25) * shaft(p.x, -0.66 * F / 3.05, 0.036) * 0.30;
    beamCol += cA * shaft(p.x, -0.34 * F / 3.05, 0.026) * 0.24;
    beamCol += cB * shaft(p.x, 0.38 * F / 3.05, 0.028) * 0.26;
    beamCol += mix(cA, cB, 0.40) * shaft(p.x, 0.68 * F / 3.05, 0.038) * 0.30;
    beamCol += mix(cA, cB, 0.50) * (shaft(p.x, -0.50 * F / 3.05, 0.110) + shaft(p.x, 0.52 * F / 3.05, 0.110)) * 0.10;
    beamCol *= bMask * (0.62 + 0.48 * pulse) * beamFlick;
    col += beamCol;

    // ---------- glossy reflective floor (world-space ray/plane hit) ----------
    if (p.y > 0.004) {
        float py = max(p.y, 0.012);
        float Hf = 0.62;
        float Xf = p.x / py * Hf;
        float Zf = F / py * Hf;
        float fogF = exp(-Zf * 0.20);
        float gx = abs(fract(Xf * 1.35) - 0.5);
        float gz = abs(fract(Zf * 0.85 - t * 0.10) - 0.5);
        float aaF = 0.030 + 0.035 * smoothstep(0.02, 0.35, p.y);
        float lineX = 1.0 - smoothstep(0.0, aaF, 0.5 - gx);
        float lineZ = 1.0 - smoothstep(0.0, aaF * 1.2, 0.5 - gz);
        float3 floorC = mix(float3(0.010, 0.016, 0.038), cA * 0.08 + cB * 0.05, 0.30 + 0.30 * pulse);
        floorC += mix(cA, cB, 0.45) * (lineX * 0.42 + lineZ * 0.34) * fogF * (0.75 + 0.30 * pulse);

        // mirrored resonator glow, vertical streak and soft ripples
        float2 rq = (p - float2(0.0, 2.0 * Hf * F / zc)) / float2(Ro * 1.35, Ro * 1.05);
        float refl = exp(-dot(rq, rq) * 1.55);
        float2 rq2 = rq / float2(1.6, 1.0);
        float ripple = 0.80 + 0.20 * sin(p.y * 95.0 - t * 3.2);
        float3 reflCol = mix(cA, float3(1.0, 0.96, 0.92), 0.28) * refl * 0.62;
        reflCol += cB * exp(-dot(rq2, rq2) * 2.2) * 0.22;
        float streak = exp(-p.x * p.x * 85.0) * exp(-max(p.y - 2.0 * Hf * F / zc, 0.0) * 4.8) * smoothstep(0.05, 0.23, p.y);
        reflCol += cA * streak * 0.34;
        floorC += reflCol * ripple * (0.62 + 0.42 * pulse) * (0.45 + 0.55 * fogF);
        floorC += mix(cA, cB, 0.5) * 0.22 * exp(-abs(p.y) * 50.0);

        float fmask = smoothstep(0.0, 0.022, p.y);
        col = mix(col, floorC, fmask);
    }

    // halo around the resonator before compositing the solid orb
    col += mix(cA, cB, 0.45) * (exp(-r * 14.0) * 0.50 + exp(-r * 5.0) * 0.13) * (0.60 + 0.45 * pulse + 0.70 * bf);

    // ---------- central holo resonator orb ----------
    float rOrb = r / Ro;
    float orbMask = 0.0;
    float3 orbCol = float3(0.0);
    if (r < Ro + px * 2.0) {
        float rr = clamp(rOrb, 0.0, 1.0);
        float zz = sqrt(max(1.0 - rr * rr, 0.0));
        float ang = atan(p.y, p.x);
        float fres = pow(1.0 - zz, 2.6);
        float sw = ang + (1.0 - zz) * 2.4 + t * 0.55;
        float f1 = 0.5 + 0.5 * sin(sw * 3.0 + sin(rr * 7.0 - t * 1.6) * 1.6);
        float f2 = 0.5 + 0.5 * sin(ang * 5.0 - t * 1.1 + rr * 9.0 + 1.3);
        float fil = smoothstep(0.55, 0.98, f1) * 0.85 + smoothstep(0.62, 0.99, f2) * 0.55;
        float core = exp(-rr * rr * 3.2);
        float3 plasma = mix(cA, cB, clamp(0.45 + 0.45 * sin(ang * 2.0 + rr * 5.0 - t * 0.7), 0.0, 1.0));
        orbCol = float3(0.02, 0.035, 0.075) * (0.4 + 0.6 * zz);
        orbCol += plasma * (core * 0.85 + fil * (0.35 + 0.55 * zz)) * (0.70 + 0.55 * pulse + 0.90 * bf);
        orbCol += float3(1.0, 0.96, 0.92) * smoothstep(0.86, 0.995, core) * 0.35;
        orbCol += mix(cA, cB, 0.4 + 0.4 * sin(ang * 2.0 + t * 0.8)) * fres * (1.55 + 0.75 * pulse + 1.10 * bf);
        float3 Hk = normalize(irLight() + float3(0.0, 0.0, 1.0));
        float2 hp = float2(p.x, p.y) / Ro - float2(Hk.x, -Hk.y) * 1.15;
        orbCol += float3(1.0, 0.97, 0.93) * exp(-dot(hp, hp) * 26.0) * 1.15;
        orbMask = clamp((Ro - r) / (px * 1.6) + 0.5, 0.0, 1.0);
    }
    col = mix(col, orbCol, orbMask);

    // ---------- three gyroscopic armillary rings around the resonator ----------
    float3 C = float3(0.0, 0.0, zc);
    float3 rings = float3(0.0);
    rings += gyroRing(rd, C, 0.50, 1.22 + 0.14 * sin(t * 0.31), t * 0.52, 0.25, t, 0.0075, 0.0, cA, cB, orbR);
    rings += gyroRing(rd, C, 0.64, -1.02 + 0.16 * cos(t * 0.27), -t * 0.36 + 0.9, 0.8 + 0.25 * sin(t * 0.21), t, 0.0062, 1.9, mix(cB, cA, 0.30), cA, orbR);
    rings += gyroRing(rd, C, 0.78, 0.72 + 0.10 * sin(t * 0.19 + 1.0), t * 0.23 + 2.2, -t * 0.40, t, 0.0052, 3.7, cA, mix(cB, float3(1.0, 0.95, 0.90), 0.30), orbR);
    col += rings;

    col += irShock(r, Ro, 3.0, cA, cB) * (0.80 + 0.40 * pulse);

    float flare = exp(-abs(p.y) * 105.0) * exp(-abs(p.x) * 9.0) * 0.42
                + exp(-abs(p.x) * 120.0) * exp(-abs(p.y) * 11.0) * 0.22;
    col += mix(cA, float3(1.0, 0.96, 0.90), 0.40) * flare * (0.50 + 0.55 * pulse);
    col = max(col, float3(0.0));
    col = col / (1.0 + 0.22 * col);
    float vig = 1.0 - 0.42 * smoothstep(0.30, 0.98, length(sc * float2(1.0, 0.92)));
    col *= vig;
    col += irDither(fc) * (1.5 / 255.0);
    return half4(float4(col, 1.0));
}
"""

// =====================================================================================
//  3D-сцена: AGSL RuntimeShader (или запасной рисунок, если GPU-шейдер недоступен)
// =====================================================================================

/** Состояние растворения между режимами (меняется только в потоке рисования). */
private class ModeBlend {
    var cur = -1
    var prev = -1
    var start = 0f
}

@Composable
private fun IRadioScene(
    mode: Int,
    hueState: State<Float>,
    pulseState: State<Float>,
    flashState: State<Float>,
    waves: FloatArray,
    time: State<Float>,
    fullscreen: Boolean,
    modifier: Modifier = Modifier
) {
    val blend = remember { ModeBlend() }
    Canvas(
        modifier = modifier.drawWithCache {
            onDrawBehind {
                val hue = hueNorm(hueState.value)
                val t = time.value
                val pulse = pulseState.value
                val flash = flashState.value
                val cA = Color.hsv(hue, 0.82f, 1f)
                val cB = Color.hsv((hue + 52f) % 360f, 0.78f, 1f)
                val fs = if (fullscreen) 1f else 0f
                if (blend.cur != mode) {
                    blend.prev = blend.cur
                    blend.cur = mode
                    blend.start = t
                }
                val drawn = IRadioShaderCache.draw(this, mode, t, pulse, flash, waves, cA, cB, fs, 1f)
                if (!drawn) {
                    drawFallbackScene(t, pulse, cA, cB)
                } else if (blend.prev >= 0) {
                    // растворение ~380 мс: прежний режим поверх нового с падающей непрозрачностью
                    val k = ((t - blend.start) / MODE_FADE_S).coerceIn(0f, 1f)
                    if (k < 1f) {
                        val a = 1f - k * k * (3f - 2f * k)
                        IRadioShaderCache.draw(this, blend.prev, t, pulse, flash, waves, cA, cB, fs, a)
                    } else {
                        blend.prev = -1
                    }
                }
            }
        }
    ) { }
}

// =====================================================================================
//  Верхняя компактная панель: назад, чипы режимов, + URL
// =====================================================================================

@Composable
private fun TopBar(mode: Int, onBack: () -> Unit, onMode: (Int) -> Unit, onAddUrl: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        VolumetricButton(
            icon = DockIcon.BACK,
            faceSize = 32.dp,
            depth = 4.dp,
            accent = NeonCyan,
            active = false,
            onClick = onBack
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .height(38.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xCC0B1020))
                .border(1.dp, NeonCyan.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in MODE_TITLES.indices) {
                val active = i == mode
                val k by animateFloatAsState(
                    targetValue = if (active) 1f else 0f,
                    animationSpec = tween(durationMillis = 240),
                    label = "modeChip$i"
                )
                val tint = when (i) {
                    MODE_FERRO -> NeonMagenta
                    MODE_HOLO -> NeonAmber
                    else -> NeonCyan
                }
                val chipShape = RoundedCornerShape(10.dp)
                val chipSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(chipShape)
                        .background(tint.copy(alpha = 0.05f + 0.24f * k))
                        .border(1.dp, tint.copy(alpha = 0.15f + 0.70f * k), chipShape)
                        .clickable(interactionSource = chipSource, indication = null) { onMode(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = MODE_TITLES[i],
                        maxLines = 1,
                        softWrap = false,
                        style = BodyStyle.copy(
                            color = Color.White.copy(alpha = 0.58f + 0.42f * k),
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 0.2.sp
                        )
                    )
                }
            }
        }
        AddUrlChip(onClick = onAddUrl)
    }
}

// =====================================================================================
//  Панель визуализатора с наложением текущей станции
// =====================================================================================

@Composable
private fun VisualizerPanel(
    modifier: Modifier,
    mode: Int,
    hueState: State<Float>,
    pulseState: State<Float>,
    flashState: State<Float>,
    waves: FloatArray,
    time: State<Float>,
    station: RadioStation,
    playing: Boolean,
    buffering: Boolean,
    bufferNote: String,
    errorText: String?,
    beatLive: State<Boolean>,
    micGranted: Boolean,
    onRequestMic: () -> Unit,
    onTap: () -> Unit,
    onSwipe: (Int) -> Unit
) {
    val shape = RoundedCornerShape(26.dp)
    val borderBrush = remember {
        Brush.linearGradient(
            listOf(
                NeonCyan.copy(alpha = 0.72f),
                Color.White.copy(alpha = 0.14f),
                NeonMagenta.copy(alpha = 0.42f)
            )
        )
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF050812))
            .border(1.4.dp, borderBrush, shape)
            .sphereGestures(onTap = onTap, onSwipe = onSwipe)
    ) {
        IRadioScene(
            modifier = Modifier.fillMaxSize(),
            mode = mode,
            hueState = hueState,
            pulseState = pulseState,
            flashState = flashState,
            waves = waves,
            time = time,
            fullscreen = false
        )
        // мягкий нижний скрим под названием станции
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(116.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xB8060A16), Color(0xF2050812))
                    )
                )
        )
        VisualizerBadge(
            mode = mode,
            hueState = hueState,
            playing = playing,
            beatLive = beatLive.value,
            micGranted = micGranted,
            onRequestMic = onRequestMic
        )
        NowPlayingOverlay(
            modifier = Modifier.align(Alignment.BottomStart),
            station = station,
            hueState = hueState,
            pulseState = pulseState,
            playing = playing,
            buffering = buffering,
            errorText = errorText,
            bufferNote = bufferNote
        )
    }
}

@Composable
private fun BoxScope.VisualizerBadge(
    mode: Int,
    hueState: State<Float>,
    playing: Boolean,
    beatLive: Boolean,
    micGranted: Boolean,
    onRequestMic: () -> Unit
) {
    val hue = hueNorm(hueState.value)
    val chip = Color.hsv(hue, 0.82f, 1f)
    Column(
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(chip)
                    .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = when (mode) {
                    MODE_FERRO -> "FERRO FLUID · GPU 3D"
                    MODE_HOLO -> "HOLO GYRO · PERSPECTIVE"
                    else -> "QUANTUM LENS · GPU 3D"
                },
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
            )
        }
        // LIVE BEAT: реальный захват звука; NO MIC: нет RECORD_AUDIO, нажатие запрашивает право
        if (!micGranted) {
            BeatChip(text = "NO MIC · TAP", color = NeonAmber, onClick = onRequestMic)
        } else if (playing && beatLive) {
            BeatChip(text = "LIVE BEAT", color = NeonGreen, onClick = null)
        }
    }
    Text(
        text = "TAP · 3D  ·  SWIPE",
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(13.dp),
        style = TextStyle(
            color = Color.White.copy(alpha = 0.45f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 1.0.sp
        )
    )
}

@Composable
private fun BeatChip(text: String, color: Color, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(8.dp)
    val base = Modifier
        .clip(shape)
        .background(color.copy(alpha = 0.14f))
        .border(1.dp, color.copy(alpha = 0.70f), shape)
    val withClick = if (onClick != null) {
        base.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        )
    } else base
    Box(
        modifier = withClick.padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = TextStyle(
                color = color,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp
            )
        )
    }
}

@Composable
private fun NowPlayingOverlay(
    modifier: Modifier,
    station: RadioStation,
    hueState: State<Float>,
    pulseState: State<Float>,
    playing: Boolean,
    buffering: Boolean,
    errorText: String?,
    bufferNote: String
) {
    val hue = hueNorm(hueState.value)
    val accent = Color.hsv(hue, 0.82f, 1f)
    val live = playing && !buffering && errorText == null
    val badgeColor = when {
        errorText != null -> NeonRed
        buffering -> NeonAmber
        live -> NeonGreen
        else -> Color.White.copy(alpha = 0.55f)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.14f))
                .border(1.2.dp, accent.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            EqualizerBadge(active = live, accent = accent, pulseState = pulseState)
        }
        Spacer(Modifier.width(10.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = station.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.2.sp
                )
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = station.freq,
                    maxLines = 1,
                    style = TextStyle(
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                )
                Text(
                    text = "  ·  " + when {
                        errorText != null -> errorText
                        buffering -> bufferNote
                        live -> station.genre
                        else -> "нажмите Play"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                    style = CaptionStyle.copy(
                        fontSize = 11.sp,
                        color = when {
                            errorText != null -> NeonRed
                            buffering -> NeonAmber
                            live -> Color.White.copy(alpha = 0.78f)
                            else -> Color.White.copy(alpha = 0.55f)
                        }
                    )
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        val badgeShape = RoundedCornerShape(9.dp)
        Box(
            modifier = Modifier
                .clip(badgeShape)
                .background(badgeColor.copy(alpha = 0.14f))
                .border(1.dp, badgeColor.copy(alpha = 0.70f), badgeShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = when {
                    errorText != null -> "ERR"
                    buffering -> "LOAD"
                    live -> "LIVE"
                    else -> "IDLE"
                },
                style = TextStyle(
                    color = badgeColor,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            )
        }
    }
}

/** Мини-эквалайзер: дышит только сглаженным пульсом, без стробоскопа. */
@Composable
private fun EqualizerBadge(active: Boolean, accent: Color, pulseState: State<Float>) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val step = w / 4f
        val barW = step * 0.42f
        if (!active) {
            for (i in 0 until 4) {
                val x = step * (i + 0.5f)
                drawLine(
                    color = accent.copy(alpha = 0.55f),
                    start = Offset(x, h * 0.68f),
                    end = Offset(x, h * 0.84f),
                    strokeWidth = barW,
                    cap = StrokeCap.Round
                )
            }
            return@Canvas
        }
        val pulse = pulseState.value
        for (i in 0 until 4) {
            val x = step * (i + 0.5f)
            val wave = 0.5f + 0.5f * sin(pulse * (5.2f + i * 0.9f) + i * 1.3f)
            val level = (0.22f + 0.55f * wave * (0.55f + 0.45f * pulse) + 0.23f * pulse).coerceIn(0.12f, 1f)
            val top = h * (0.86f - 0.70f * level)
            drawLine(
                color = accent,
                start = Offset(x, h * 0.86f),
                end = Offset(x, top),
                strokeWidth = barW * 1.9f,
                alpha = 0.25f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White,
                start = Offset(x, h * 0.86f),
                end = Offset(x, top),
                strokeWidth = barW,
                cap = StrokeCap.Round
            )
        }
    }
}

// =====================================================================================
//  Компактная карусель станций (карточки 128×66 dp)
// =====================================================================================

@Composable
private fun StationCarousel(
    stations: List<RadioStation>,
    selectedIndex: Int,
    playingIndex: Int,
    playing: Boolean,
    buffering: Boolean,
    onSelect: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val centerPad = ((maxWidth - STATION_CARD_WIDTH) / 2).coerceAtLeast(0.dp)
        val centerPadPx = with(density) { centerPad.roundToPx() }
        LaunchedEffect(selectedIndex, stations.size, centerPadPx) {
            if (selectedIndex in stations.indices) {
                // отрицательный scrollOffset сдвигает карточку к центру вьюпорта
                listState.animateScrollToItem(selectedIndex, scrollOffset = -centerPadPx)
            }
        }
        LazyRow(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp),
            contentPadding = PaddingValues(horizontal = centerPad),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(stations) { index, station ->
                StationCard(
                    station = station,
                    selected = index == selectedIndex,
                    isActive = index == playingIndex && (playing || buffering),
                    onClick = { onSelect(index) }
                )
            }
        }
    }
}

@Composable
private fun StationCard(
    station: RadioStation,
    selected: Boolean,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val k by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 300),
        label = "stationCard"
    )
    val accent = Color.hsv(hueNorm(station.hue), 0.80f, 1f)
    val bg = remember(accent) {
        Brush.linearGradient(
            listOf(accent.copy(alpha = 0.24f), Color(0xFF10162A), Color(0xFF070A14))
        )
    }
    val shape = RoundedCornerShape(15.dp)
    Box(
        modifier = Modifier
            .width(STATION_CARD_WIDTH)
            .height(STATION_CARD_HEIGHT)
            .graphicsLayer {
                val s = 0.90f + 0.10f * k
                scaleX = s
                scaleY = s
                alpha = 0.55f + 0.45f * k
                rotationY = (1f - k) * 14f
                cameraDistance = 16f * density
                translationY = (1f - k) * 3f
            }
            .clip(shape)
            .background(bg)
            .border(1.3.dp, accent.copy(alpha = 0.30f + 0.70f * k), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = station.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.72f + 0.28f * k),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                if (selected) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (isActive) NeonGreen else accent)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                Text(
                    text = station.freq,
                    maxLines = 1,
                    style = TextStyle(
                        color = accent,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                )
                Text(
                    text = if (isActive) "играет сейчас" else station.genre,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = CaptionStyle.copy(
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        color = Color.White.copy(alpha = if (isActive) 0.90f else 0.55f)
                    )
                )
            }
        }
    }
}

// =====================================================================================
//  Кнопка «+ URL» и диалог добавления своего потока
// =====================================================================================

@Composable
private fun AddUrlChip(onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(NeonCyan.copy(alpha = 0.14f))
            .border(1.1.dp, NeonCyan.copy(alpha = 0.80f), shape)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "+ URL",
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                color = Color.White,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp
            )
        )
    }
}

@Composable
private fun AddStationDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = NeonCyan,
        unfocusedBorderColor = NeonCyan.copy(alpha = 0.35f),
        cursorColor = NeonCyan,
        focusedLabelColor = NeonCyan,
        unfocusedLabelColor = Color.White.copy(alpha = 0.55f),
        focusedContainerColor = Color(0xFF0D1322),
        unfocusedContainerColor = Color(0xFF0D1322)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0B1020),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = "Свой поток",
                style = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Вставьте прямую ссылку на аудиопоток (MP3 / AAC / HLS). Название можно не указывать.",
                    style = CaptionStyle.copy(fontSize = 12.sp, color = Color.White.copy(alpha = 0.70f))
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    singleLine = true,
                    label = { Text("Название станции") },
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        if (it.length <= 400) {
                            url = it
                            if (error != null) error = null
                        }
                    },
                    singleLine = true,
                    label = { Text("URL потока (https://…)") },
                    colors = fieldColors,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                val message = error
                if (message != null) {
                    Text(
                        text = message,
                        style = CaptionStyle.copy(color = NeonRed, fontSize = 12.sp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val u = url.trim()
                    when {
                        u.isEmpty() -> error = "Укажите ссылку на поток"
                        !u.startsWith("https://", ignoreCase = true) &&
                            !u.startsWith("http://", ignoreCase = true) ->
                            error = "Ссылка должна начинаться с http:// или https://"
                        else -> onAdd(name.trim(), u)
                    }
                }
            ) {
                Text(
                    text = "Добавить",
                    style = TextStyle(color = NeonCyan, fontWeight = FontWeight.Bold)
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Отмена",
                    style = TextStyle(color = Color.White.copy(alpha = 0.70f))
                )
            }
        }
    )
}

// =====================================================================================
//  Нижний док управления: объёмные 3D-кнопки с многослойной физикой и векторами
// =====================================================================================

private enum class DockIcon { BACK, PREV, PLAY, STOP, NEXT }

@Composable
private fun ControlDock(
    hueState: State<Float>,
    pulseState: State<Float>,
    playing: Boolean,
    buffering: Boolean,
    onPrev: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit
) {
    val accent = Color.hsv(hueNorm(hueState.value), 0.80f, 1f)
    val shape = RoundedCornerShape(26.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(shape)
            .background(Color(0xB80A0F1E))
            .border(1.dp, accent.copy(alpha = 0.34f), shape)
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        VolumetricButton(
            icon = DockIcon.PREV,
            faceSize = 48.dp,
            depth = 6.dp,
            accent = accent,
            active = false,
            onClick = onPrev
        )
        VolumetricButton(
            icon = if (playing || buffering) DockIcon.STOP else DockIcon.PLAY,
            faceSize = 58.dp,
            depth = 8.dp,
            accent = if (playing || buffering) accent else NeonCyan,
            active = playing || buffering,
            pulseState = pulseState,
            onClick = onToggle
        )
        VolumetricButton(
            icon = DockIcon.NEXT,
            faceSize = 48.dp,
            depth = 6.dp,
            accent = accent,
            active = false,
            onClick = onNext
        )
    }
}

/**
 * Объёмная кнопка: тёмная боковая стенка (толщина [depth]), стеклянная верхняя грань,
 * верхний блик, внутренняя тень и пружинное утапливание при нажатии. Иконка рисуется
 * векторно на [Canvas] — без эмодзи и шрифтовых глифов.
 */
@Composable
private fun VolumetricButton(
    icon: DockIcon,
    faceSize: Dp,
    depth: Dp,
    accent: Color,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pulseState: State<Float>? = null
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 900f),
        label = "dockPress"
    )
    Canvas(
        modifier = modifier
            .size(faceSize + 4.dp, faceSize + depth + 4.dp)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
    ) {
        val pad = 2.dp.toPx()
        val face = faceSize.toPx()
        val d = depth.toPx()
        val x = (size.width - face) * 0.5f
        val faceTop = pad + d * press
        val radius = face * 0.34f
        val corner = CornerRadius(radius, radius)
        val pulse = pulseState?.value ?: 0f

        // мягкая внешняя подсветка активной кнопки (дышит сглаженным пульсом)
        if (active) {
            drawRoundRect(
                color = accent.copy(alpha = 0.16f + 0.14f * pulse),
                topLeft = Offset(x - 1.5.dp.toPx(), pad - 0.5.dp.toPx()),
                size = Size(face + 3.dp.toPx(), face + d + 3.dp.toPx()),
                cornerRadius = CornerRadius(radius + 2.dp.toPx(), radius + 2.dp.toPx())
            )
        }

        // контактная тень под кнопкой
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.50f),
            topLeft = Offset(x + 1.dp.toPx(), pad + d * 0.45f + 2.5.dp.toPx()),
            size = Size(face, face + d * 0.55f),
            cornerRadius = corner
        )

        // тёмная нижняя стенка: видна тем сильнее, чем меньше нажата кнопка
        val wallTop = faceTop + face * 0.52f
        val wallBottom = pad + face + d
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    lerp(Color(0xFF1B2338), accent, 0.38f).copy(alpha = 0.95f),
                    lerp(Color(0xFF0A0F1D), accent, 0.14f).copy(alpha = 0.98f),
                    Color(0xFF03050B)
                ),
                startY = wallTop,
                endY = wallBottom
            ),
            topLeft = Offset(x, wallTop),
            size = Size(face, (wallBottom - wallTop).coerceAtLeast(1f)),
            cornerRadius = corner
        )
        // нижний контур стенки
        drawRoundRect(
            color = accent.copy(alpha = 0.22f),
            topLeft = Offset(x + 1.dp.toPx(), wallBottom - 2.dp.toPx()),
            size = Size(face - 2.dp.toPx(), 2.dp.toPx()),
            cornerRadius = CornerRadius(radius, radius)
        )

        // верхняя грань: стекло с цветным отливом
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = if (active) {
                    listOf(
                        lerp(Color(0xFF27304C), accent, 0.48f),
                        lerp(Color(0xFF10172B), accent, 0.26f),
                        Color(0xFF070B16)
                    )
                } else {
                    listOf(
                        lerp(Color(0xFF232C46), accent, 0.26f),
                        Color(0xFF101628),
                        Color(0xFF060912)
                    )
                },
                startY = faceTop,
                endY = faceTop + face
            ),
            topLeft = Offset(x, faceTop),
            size = Size(face, face),
            cornerRadius = corner
        )

        // верхний стеклянный блик (половина грани) + световая кромка
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.24f),
                    Color.White.copy(alpha = 0.05f),
                    Color.Transparent
                ),
                startY = faceTop,
                endY = faceTop + face * 0.54f
            ),
            topLeft = Offset(x + face * 0.06f, faceTop + face * 0.04f),
            size = Size(face * 0.88f, face * 0.46f),
            cornerRadius = CornerRadius(radius * 0.86f, radius * 0.86f)
        )
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.62f),
                    accent.copy(alpha = 0.45f),
                    Color.Transparent
                ),
                startY = faceTop,
                endY = faceTop + face * 0.55f
            ),
            topLeft = Offset(x, faceTop),
            size = Size(face, face),
            cornerRadius = corner,
            style = Stroke(width = 1.2.dp.toPx())
        )
        // внутренняя тень у нижней кромки грани
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.50f)),
                startY = faceTop + face * 0.62f,
                endY = faceTop + face
            ),
            topLeft = Offset(x, faceTop),
            size = Size(face, face),
            cornerRadius = corner,
            style = Stroke(width = 1.6.dp.toPx())
        )

        // векторная иконка на грани
        val cx = x + face * 0.5f
        val cy = faceTop + face * 0.5f
        val r = face * 0.19f
        val tint = if (active) lerp(Color.White, accent, 0.22f) else Color.White.copy(alpha = 0.92f)
        val stroke = Stroke(width = face * 0.072f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (icon) {
            DockIcon.PLAY -> {
                val path = Path().apply {
                    moveTo(cx - r * 0.72f, cy - r * 1.06f)
                    lineTo(cx + r * 1.12f, cy)
                    lineTo(cx - r * 0.72f, cy + r * 1.06f)
                    close()
                }
                drawPath(path, color = tint)
                drawPath(path, color = Color.White.copy(alpha = 0.35f), style = stroke)
            }
            DockIcon.STOP -> {
                val half = r * 0.90f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(cx - half, cy - half),
                    size = Size(half * 2f, half * 2f),
                    cornerRadius = CornerRadius(half * 0.34f, half * 0.34f)
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.30f),
                    topLeft = Offset(cx - half, cy - half),
                    size = Size(half * 2f, half * 2f),
                    cornerRadius = CornerRadius(half * 0.34f, half * 0.34f),
                    style = stroke
                )
            }
            DockIcon.BACK -> {
                drawLine(tint, Offset(cx + r, cy), Offset(cx - r, cy), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(cx - r, cy), Offset(cx - r * 0.12f, cy - r * 0.86f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(cx - r, cy), Offset(cx - r * 0.12f, cy + r * 0.86f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            DockIcon.PREV -> {
                val path = Path().apply {
                    moveTo(cx + r * 0.92f, cy - r * 0.95f)
                    lineTo(cx - r * 0.55f, cy)
                    lineTo(cx + r * 0.92f, cy + r * 0.95f)
                    close()
                }
                drawPath(path, color = tint)
                drawLine(
                    color = tint,
                    start = Offset(cx - r * 0.98f, cy - r * 0.95f),
                    end = Offset(cx - r * 0.98f, cy + r * 0.95f),
                    strokeWidth = stroke.width * 1.15f,
                    cap = StrokeCap.Round
                )
            }
            DockIcon.NEXT -> {
                val path = Path().apply {
                    moveTo(cx - r * 0.92f, cy - r * 0.95f)
                    lineTo(cx + r * 0.55f, cy)
                    lineTo(cx - r * 0.92f, cy + r * 0.95f)
                    close()
                }
                drawPath(path, color = tint)
                drawLine(
                    color = tint,
                    start = Offset(cx + r * 0.98f, cy - r * 0.95f),
                    end = Offset(cx + r * 0.98f, cy + r * 0.95f),
                    strokeWidth = stroke.width * 1.15f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

