package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import com.invisible.app.ui.theme.NeonMagenta
import com.invisible.app.ui.theme.NeonRed
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// =====================================================================================
//  IRadio — интернет-радиоприёмник: 3D-визуализатор эфира, карусель станций, плеер.
//  Анимации идут от withFrameNanos (одинаково на 60/90/120 Гц); в кадре отрисовки
//  не создаются объекты: пути, кисти, обводки и частицы закэшированы в drawWithCache.
// =====================================================================================

private val IRadioAccent = NeonCyan

private const val MODE_QUANTUM = 0
private const val MODE_FERRO = 1
private const val MODE_HOLO = 2

/** Перспективное сжатие вертикали у голографического 3D-спектра. */
private const val HOLO_SCALE_Y = 0.58f

/** Число лучей объёмного 3D-спектра Holo. */
private const val HOLO_RAYS = 64

/** Число световых частиц вокруг квантовой линзы. */
private const val PARTICLE_COUNT = 22

private const val TWO_PI = 6.2831855f

private val STATION_CARD_WIDTH = 190.dp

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

/**
 * Потоковый плеер поверх MediaPlayer: один активный поток, асинхронная подготовка
 * ([MediaPlayer.prepareAsync]) и полное освобождение при смене станции и уходе с экрана.
 */
private class RadioPlayer {
    private var player: MediaPlayer? = null
    private var released = false

    var onBuffering: () -> Unit = {}
    var onStarted: () -> Unit = {}
    var onStopped: () -> Unit = {}
    var onError: (String) -> Unit = {}

    fun play(url: String) {
        if (released) return
        releaseCurrent()
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(url)
            mp.setOnPreparedListener { ready ->
                if (!released && player === ready) {
                    val ok = runCatching { ready.start() }.isSuccess
                    if (ok) {
                        onStarted()
                    } else {
                        releaseCurrent()
                        onError("Поток не запустился")
                    }
                }
            }
            mp.setOnCompletionListener { done ->
                if (player === done) {
                    releaseCurrent()
                    onStopped()
                }
            }
            mp.setOnErrorListener { failed, what, extra ->
                if (player === failed) {
                    releaseCurrent()
                    onError("Ошибка потока ($what/$extra)")
                }
                true
            }
            onBuffering()
            mp.prepareAsync()
        } catch (_: Exception) {
            releaseCurrent()
            onError("Не удалось открыть поток")
        }
    }

    fun stop() {
        releaseCurrent()
        onStopped()
    }

    fun release() {
        released = true
        releaseCurrent()
        onBuffering = {}
        onStarted = {}
        onStopped = {}
        onError = {}
    }

    private fun releaseCurrent() {
        val mp = player
        player = null
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
    }
}

// =====================================================================================
//  Экран
// =====================================================================================

@Composable
fun IRadioScreen(onBack: () -> Unit) {
    val stations = remember { mutableStateListOf<RadioStation>().apply { addAll(DEFAULT_STATIONS) } }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var playingIndex by remember { mutableIntStateOf(-1) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableIntStateOf(MODE_QUANTUM) }
    var showAddDialog by remember { mutableStateOf(false) }

    val player = remember { RadioPlayer() }
    DisposableEffect(player) {
        player.onBuffering = { buffering = true }
        player.onStarted = {
            buffering = false
            playing = true
            errorText = null
        }
        player.onStopped = {
            buffering = false
            playing = false
            playingIndex = -1
        }
        player.onError = { msg ->
            buffering = false
            playing = false
            playingIndex = -1
            errorText = msg
        }
        onDispose { player.release() }
    }

    // Единый кадровый такт для всех визуализаторов: dt берётся из времени кадра.
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    time.floatValue += dt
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
        errorText = null
        player.play(station.url)
    }

    fun stopStream() {
        player.stop()
        playingIndex = -1
        buffering = false
        playing = false
    }

    fun togglePlayback() {
        if (playing || buffering) stopStream() else startStream(selectedIndex)
    }

    fun stepStation(delta: Int) {
        if (stations.isEmpty()) return
        val next = ((selectedIndex + delta) % stations.size + stations.size) % stations.size
        selectedIndex = next
        errorText = null
        if (playing || buffering || playingIndex >= 0) startStream(next)
    }

    fun tapStation(index: Int) {
        if (index !in stations.indices) return
        if (index == selectedIndex && (playing || buffering)) return
        selectedIndex = index
        errorText = null
        startStream(index)
    }

    ScreenScaffold(title = "IRadio", onBack = onBack, accent = IRadioAccent) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModeChips(selected = mode) { picked ->
                if (picked != mode) {
                    AudioEngine.click()
                    mode = picked
                }
            }

            VisualizerPanel(mode = mode, hueState = hueState, time = time)

            NowPlayingRow(
                station = stations.getOrNull(selectedIndex) ?: DEFAULT_STATIONS[0],
                hueState = hueState,
                playing = playing,
                buffering = buffering,
                errorText = errorText,
                time = time
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ЭФИР КИЕВА",
                    style = CaptionStyle.copy(
                        color = NeonCyan.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                )
                AddUrlChip {
                    AudioEngine.click()
                    showAddDialog = true
                }
            }

            StationCarousel(
                stations = stations,
                selectedIndex = selectedIndex,
                playingIndex = playingIndex,
                playing = playing,
                buffering = buffering,
                onSelect = { index ->
                    AudioEngine.click()
                    tapStation(index)
                }
            )

            ControlDock(
                hueState = hueState,
                playing = playing,
                buffering = buffering,
                time = time,
                onPrev = {
                    AudioEngine.click()
                    stepStation(-1)
                },
                onToggle = {
                    AudioEngine.click()
                    togglePlayback()
                },
                onNext = {
                    AudioEngine.click()
                    stepStation(1)
                }
            )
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
                showAddDialog = false
                selectedIndex = idx
                errorText = null
                startStream(idx)
            }
        )
    }
}

// =====================================================================================
//  Верхние чипы режимов
// =====================================================================================

@Composable
private fun ModeChips(selected: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(15.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xCC0B1020))
            .border(1.2.dp, NeonCyan.copy(alpha = 0.32f), shape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (i in MODE_TITLES.indices) {
            val active = i == selected
            val k by animateFloatAsState(
                targetValue = if (active) 1f else 0f,
                animationSpec = tween(durationMillis = 260),
                label = "modeChip$i"
            )
            val tint = when (i) {
                MODE_QUANTUM -> NeonCyan
                MODE_FERRO -> NeonMagenta
                else -> NeonAmber
            }
            val chipShape = RoundedCornerShape(11.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(chipShape)
                    .background(tint.copy(alpha = 0.08f + 0.24f * k))
                    .border(1.2.dp, tint.copy(alpha = 0.22f + 0.78f * k), chipShape)
                    .clickable { onSelect(i) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = MODE_TITLES[i],
                    maxLines = 1,
                    style = BodyStyle.copy(
                        color = Color.White.copy(alpha = 0.62f + 0.38f * k),
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = 0.4.sp
                    )
                )
            }
        }
    }
}

// =====================================================================================
//  Панель визуализатора
// =====================================================================================

@Composable
private fun VisualizerPanel(mode: Int, hueState: State<Float>, time: MutableFloatState) {
    val shape = RoundedCornerShape(26.dp)
    val panelBg = remember {
        Brush.verticalGradient(
            listOf(Color(0xFF111C34), Color(0xFF070C1A), Color(0xFF03050B))
        )
    }
    val borderBrush = remember {
        Brush.linearGradient(
            listOf(
                NeonCyan.copy(alpha = 0.70f),
                Color.White.copy(alpha = 0.14f),
                NeonMagenta.copy(alpha = 0.38f)
            )
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(272.dp)
            .clip(shape)
            .background(panelBg)
            .border(1.4.dp, borderBrush, shape)
    ) {
        // Вся фаза отрисовки читает hue/time только внутри onDrawBehind:
        // кадр не вызывает рекомпозиций и не пересоздаёт кэш путей и кистей.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val vc = VisualCache(this)
                    onDrawBehind {
                        val hue = hueState.value
                        val t = time.floatValue
                        when (mode) {
                            MODE_FERRO -> drawFerro(vc, t, hue)
                            MODE_HOLO -> drawHolo(vc, t, hue)
                            else -> drawQuantum(vc, t, hue)
                        }
                    }
                }
        ) { }
        VisualizerBadge(mode = mode, hueState = hueState)
    }
}

@Composable
private fun BoxScope.VisualizerBadge(mode: Int, hueState: State<Float>) {
    val hue = hueNorm(hueState.value)
    val chip = Color.hsv(hue, 0.80f, 1f)
    Row(
        modifier = Modifier
            .align(Alignment.TopStart)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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
                MODE_FERRO -> "FERRO FLUID · 3D"
                MODE_HOLO -> "HOLO GYRO · 64 RAYS"
                else -> "QUANTUM LENS · 3D"
            },
            style = TextStyle(
                color = Color.White.copy(alpha = 0.74f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.4.sp
            )
        )
    }
    Text(
        text = "withFrameNanos",
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(14.dp),
        style = TextStyle(
            color = Color.White.copy(alpha = 0.30f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.8.sp
        )
    )
}

/**
 * Кэш графики визуализатора: создаётся один раз на размер Canvas в drawWithCache.
 * Кисти, обводки, пути и массивы частиц переиспользуются каждый кадр (Zero-GC в кадре).
 */
private class VisualCache(scope: CacheDrawScope) {
    val w: Float = scope.size.width
    val h: Float = scope.size.height
    val u: Float = scope.density
    val cx: Float = w * 0.5f
    val cy: Float = h * 0.5f
    val unit: Float = minOf(w, h)
    val sphereR: Float = unit * 0.265f
    val sphereCenter: Offset = Offset(cx, cy)
    val holoCenter: Offset = Offset(cx, cy + sphereR * 0.30f)

    val spherePath: Path = Path().apply {
        addOval(Rect(cx - sphereR, cy - sphereR, cx + sphereR, cy + sphereR))
    }
    val wavePath: Path = Path()
    val ferroPaths: Array<Path> = Array(5) { Path() }

    val orbitSquash = floatArrayOf(0.34f, 0.46f, 0.28f, 0.40f)
    val orbitTilt = floatArrayOf(-22f, 26f, 62f, -58f)
    val orbitRx = FloatArray(4) { sphereR * (1.36f + 0.14f * it) }
    val orbitRy = FloatArray(4) { orbitRx[it] * orbitSquash[it] }

    // 4 параметра на частицу: стартовый угол, скорость, множитель радиуса, фаза мерцания.
    val particles = FloatArray(PARTICLE_COUNT * 4) { idx ->
        val k = idx / 4
        when (idx % 4) {
            0 -> k * 2.399963f
            1 -> 0.35f + 0.20f * ((k * 7) % 9) / 9f
            2 -> 1.14f + 0.062f * (k % 11)
            else -> 0.5f + 0.11f * (k % 7)
        }
    }

    // Обводки (создаются один раз, не на каждый кадр).
    val orbitStroke = Stroke(1.7f * u)
    val orbitGlow = Stroke(5.5f * u, cap = StrokeCap.Round)
    val lensRing = Stroke(1.2f * u)
    val rimThin = Stroke(1.6f * u)
    val rimGlow = Stroke(5f * u)
    val rimBright = Stroke(3.0f * u, cap = StrokeCap.Round)
    val rimMid = Stroke(2.2f * u, cap = StrokeCap.Round)
    val waveGlow = Stroke(4.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val waveCore = Stroke(1.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val lineThin = Stroke(1.4f * u, cap = StrokeCap.Round)
    val ringThin = Stroke(1.6f * u)
    val ringGlow = Stroke(6f * u)
    val ellipseStroke = Stroke(1.6f * u)
    val ellipseGlow = Stroke(5f * u)
    val holoGlowStroke = Stroke(7f * u, cap = StrokeCap.Round)
    val holoMidStroke = Stroke(3.4f * u, cap = StrokeCap.Round)
    val holoCoreStroke = Stroke(1.3f * u, cap = StrokeCap.Round)

    // Радиальные градиенты без привязки к оттенку станции (оттенок накладывается слоями цвета).
    val glassSpec: Brush = Brush.radialGradient(
        0.00f to Color.White.copy(alpha = 0.50f),
        0.22f to Color.White.copy(alpha = 0.10f),
        0.56f to Color.Transparent,
        0.84f to Color.Black.copy(alpha = 0.25f),
        1.00f to Color.Black.copy(alpha = 0.62f),
        center = Offset(cx - sphereR * 0.34f, cy - sphereR * 0.40f),
        radius = sphereR * 1.78f
    )
    val coreGlow: Brush = Brush.radialGradient(
        0.00f to Color.White.copy(alpha = 0.65f),
        0.35f to Color.White.copy(alpha = 0.16f),
        1.00f to Color.Transparent,
        center = sphereCenter,
        radius = sphereR * 0.60f
    )
    val holoOrbGlow: Brush = Brush.radialGradient(
        0.00f to Color.White.copy(alpha = 0.70f),
        0.32f to Color.White.copy(alpha = 0.18f),
        1.00f to Color.Transparent,
        center = holoCenter,
        radius = sphereR * 0.80f
    )
    val mirrorBrush: Brush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.88f),
            Color.White.copy(alpha = 0.22f),
            Color.Transparent,
            Color.Black.copy(alpha = 0.55f)
        ),
        start = Offset(cx - sphereR * 0.38f, cy - sphereR * 0.46f),
        end = Offset(cx + sphereR * 0.46f, cy + sphereR * 0.52f)
    )
}

// ------------------------------------------------------------------ Вариант 1: Quantum

/**
 * Квантовая 3D-линза: стеклянная сфера с радиальным преломлением и бликами,
 * 4 вращающихся орбитальных кольца с электронами и плавающие световые частицы.
 */
private fun DrawScope.drawQuantum(vc: VisualCache, t: Float, hue: Float) {
    val h = hueNorm(hue)
    val c = vc.sphereCenter
    val r = vc.sphereR
    val accent = Color.hsv(h, 0.82f, 1f)
    val soft = Color.hsv((h + 32f) % 360f, 0.70f, 1f)
    val deep = Color.hsv((h + 12f) % 360f, 0.90f, 0.40f)
    val mid = Color.hsv((h + 340f) % 360f, 0.78f, 0.72f)
    val pulse = 1f + 0.035f * sin(t * 2.4f)

    // 1) атмосферное гало (слои вместо размытия)
    drawCircle(color = accent, radius = r * 1.82f * pulse, center = c, alpha = 0.04f)
    drawCircle(color = accent, radius = r * 1.54f * pulse, center = c, alpha = 0.065f)
    drawCircle(color = accent, radius = r * 1.28f * pulse, center = c, alpha = 0.10f)
    drawCircle(color = accent, radius = r * 1.09f * pulse, center = c, alpha = 0.15f)

    // 2) задние половины четырёх орбитальных колец
    for (k in 0 until 4) {
        val rx = vc.orbitRx[k]
        val ry = vc.orbitRy[k]
        val rot = vc.orbitTilt[k] + sin(t * (0.20f + 0.04f * k) + k * 1.3f) * 12f
        val a = t * (0.85f + 0.18f * k) + k * 1.9f
        rotate(degrees = rot, pivot = c) {
            drawArc(
                color = accent,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(c.x - rx, c.y - ry),
                size = Size(rx * 2f, ry * 2f),
                alpha = 0.40f,
                style = vc.orbitStroke
            )
            if (sin(a) < 0f) {
                val pt = Offset(c.x + cos(a) * rx, c.y + sin(a) * ry)
                drawCircle(color = accent, radius = vc.u * 7f, center = pt, alpha = 0.18f)
                drawCircle(color = Color.White, radius = vc.u * 2.1f, center = pt, alpha = 0.60f)
            }
        }
    }

    // 3) стеклянная сфера-линза (лёгкая пульсация масштаба)
    scale(pulse, pulse, pivot = c) {
        drawCircle(color = deep, radius = r, center = c)
        drawCircle(color = mid, radius = r * 0.86f, center = c, alpha = 0.85f)
        drawCircle(color = Color.hsv(h, 0.70f, 0.95f), radius = r * 0.64f, center = c, alpha = 0.55f)

        clipPath(vc.spherePath) {
            // радиальное преломление: сдвинутые концентрические мениски
            val ox = c.x - r * 0.16f * sin(t * 0.9f)
            val oy = c.y + r * 0.10f * cos(t * 0.7f)
            val shifted = Offset(ox, oy)
            for (i in 1..4) {
                drawCircle(
                    color = Color.White,
                    radius = r * (0.20f + 0.19f * i),
                    center = shifted,
                    alpha = 0.10f,
                    style = vc.lensRing
                )
            }
            // преломлённая радиоволна внутри линзы (путь переиспользуется)
            vc.wavePath.reset()
            val amp = r * 0.16f
            val y0 = c.y + r * 0.10f
            val steps = 36
            for (i in 0..steps) {
                val f = i / steps.toFloat()
                val x = c.x - r + 2f * r * f
                val env = sin(f * PI.toFloat())
                val y = y0 + sin(f * 18f - t * 5.2f) * amp * env * env +
                    sin(f * 7f + t * 1.4f) * r * 0.06f
                if (i == 0) vc.wavePath.moveTo(x, y) else vc.wavePath.lineTo(x, y)
            }
            drawPath(vc.wavePath, accent, alpha = 0.80f, style = vc.waveGlow)
            drawPath(vc.wavePath, Color.White, alpha = 0.90f, style = vc.waveCore)
            // внутренний блик-ядро (кэшированный радиальный градиент)
            drawCircle(brush = vc.coreGlow, radius = r * 0.56f, center = c)
        }

        // 4) стеклянная выпуклость: кэшированный радиальный градиент (свет / тень)
        drawCircle(brush = vc.glassSpec, radius = r, center = c)

        // 5) обод стекла: тонкое кольцо и две симметричные дуги
        drawCircle(color = accent, radius = r, center = c, alpha = 0.35f, style = vc.rimGlow)
        drawCircle(color = Color.White, radius = r, center = c, alpha = 0.55f, style = vc.rimThin)
        drawArc(
            color = Color.White,
            startAngle = -152f,
            sweepAngle = 62f,
            useCenter = false,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2f, r * 2f),
            alpha = 0.90f,
            style = vc.rimBright
        )
        drawArc(
            color = accent,
            startAngle = 26f,
            sweepAngle = 76f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.94f, c.y - r * 0.94f),
            size = Size(r * 1.88f, r * 1.88f),
            alpha = 0.80f,
            style = vc.rimMid
        )

        // 6) чёткие блики в верхней левой четверти
        drawCircle(
            color = Color.White,
            radius = r * 0.115f,
            center = Offset(c.x - r * 0.42f, c.y - r * 0.46f),
            alpha = 0.82f
        )
        drawCircle(
            color = Color.White,
            radius = r * 0.042f,
            center = Offset(c.x - r * 0.28f, c.y - r * 0.58f),
            alpha = 0.70f
        )
    }

    // 7) передние половины орбит и светящиеся электроны
    for (k in 0 until 4) {
        val rx = vc.orbitRx[k]
        val ry = vc.orbitRy[k]
        val rot = vc.orbitTilt[k] + sin(t * (0.20f + 0.04f * k) + k * 1.3f) * 12f
        val a = t * (0.85f + 0.18f * k) + k * 1.9f
        rotate(degrees = rot, pivot = c) {
            drawArc(
                color = accent,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(c.x - rx, c.y - ry),
                size = Size(rx * 2f, ry * 2f),
                alpha = 0.42f,
                style = vc.orbitGlow
            )
            drawArc(
                color = soft,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(c.x - rx, c.y - ry),
                size = Size(rx * 2f, ry * 2f),
                alpha = 0.80f,
                style = vc.orbitStroke
            )
            if (sin(a) >= 0f) {
                val pt = Offset(c.x + cos(a) * rx, c.y + sin(a) * ry)
                val glow = 1.4f + 0.4f * sin(t * 3f + k)
                drawCircle(color = accent, radius = vc.u * 9f * glow, center = pt, alpha = 0.22f)
                drawCircle(color = accent, radius = vc.u * 4.5f * glow, center = pt, alpha = 0.45f)
                drawCircle(color = Color.White, radius = vc.u * 2.6f, center = pt, alpha = 0.95f)
            }
        }
    }

    // 8) плавающие световые частицы вокруг линзы
    val rr = r * 1.03f
    for (i in 0 until PARTICLE_COUNT) {
        val base = i * 4
        val ang = vc.particles[base] + t * vc.particles[base + 1]
        val rad = r * vc.particles[base + 2] * pulse
        val px = c.x + cos(ang) * rad
        val py = c.y + sin(ang) * rad * 0.86f - r * 0.08f
        val dx = px - c.x
        val dy = py - c.y
        if (dx * dx + dy * dy <= rr * rr) continue
        val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * 2.1f + vc.particles[base + 3] * 9f))
        val dot = vc.u * (1.1f + 1.7f * vc.particles[base + 3])
        drawCircle(color = accent, radius = dot * 1.9f, center = Offset(px, py), alpha = 0.18f * tw)
        drawCircle(color = Color.White, radius = dot * 0.75f, center = Offset(px, py), alpha = 0.85f * tw)
    }
}

// ------------------------------------------------------------------ Вариант 2: Ferro 3D

/** Органический контур феррожидкости: гармоническая волна по кругу, путь переиспользуется. */
private fun buildBlob(path: Path, c: Offset, baseR: Float, t: Float, layer: Int, amp: Float) {
    path.reset()
    val n = 64
    val seed = layer * 1.37f
    for (i in 0 until n) {
        val a = i * (TWO_PI / n)
        val wobble = 1f +
            amp * sin(3f * a + t * 1.25f + seed) +
            0.055f * sin(5f * a - t * 1.8f + seed * 1.7f) +
            0.035f * sin(2f * a + t * 0.9f - seed)
        val r = baseR * wobble
        val x = c.x + cos(a) * r
        val y = c.y + sin(a) * r * 0.94f
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
}

/**
 * Ferro 3D: многослойная неоновая феррожидкость с зеркальным ядром
 * и расходящимися звуковыми кольцами.
 */
private fun DrawScope.drawFerro(vc: VisualCache, t: Float, hue: Float) {
    val h = hueNorm(hue)
    val c = vc.sphereCenter
    val r = vc.sphereR
    val accent = Color.hsv(h, 0.86f, 1f)
    val beat = 0.5f + 0.5f * sin(t * 3.0f)

    // 1) расходящиеся звуковые кольца
    for (k in 0 until 3) {
        val ph = ((t / 2.6f) + k / 3f) % 1f
        val rad = r * (1.05f + 1.15f * ph)
        val a = (1f - ph) * (1f - ph) * 0.55f
        drawCircle(color = accent, radius = rad, center = c, alpha = a * 0.35f, style = vc.ringGlow)
        drawCircle(color = accent, radius = rad, center = c, alpha = a, style = vc.ringThin)
    }

    // 2) слои феррожидкости: от внешнего ореола к тёмному зеркальному ядру
    for (layer in 0 until 5) {
        val path = vc.ferroPaths[layer]
        val baseR = r * (1.24f - layer * 0.17f) * (1f + 0.035f * sin(t * 2.1f + layer * 0.8f))
        val amp = 0.085f + layer * 0.018f
        buildBlob(path, c, baseR, t, layer, amp)
        when (layer) {
            0 -> {
                drawPath(path, accent.copy(alpha = 0.16f))
            }
            1 -> {
                drawPath(path, accent.copy(alpha = 0.30f))
                drawPath(path, accent, alpha = 0.35f, style = vc.lineThin)
            }
            2 -> {
                drawPath(path, Color.hsv(h, 0.88f, 0.72f).copy(alpha = 0.88f))
                drawPath(path, accent, alpha = 0.80f, style = vc.lineThin)
            }
            3 -> {
                drawPath(path, Color.hsv((h + 14f) % 360f, 0.90f, 0.42f).copy(alpha = 0.96f))
            }
            else -> {
                drawPath(path, Color.hsv((h + 30f) % 360f, 0.72f, 0.20f).copy(alpha = 0.98f))
            }
        }
    }

    // 3) зеркальное ядро: кэшированный градиент внутри контура + бегущий блик
    val core = vc.ferroPaths[4]
    clipPath(core) {
        drawRect(
            brush = vc.mirrorBrush,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2f, r * 2f)
        )
        val sweepX = c.x - r + 2f * r * ((t * 0.35f) % 1f)
        drawLine(
            color = Color.White,
            start = Offset(sweepX - r * 0.12f, c.y - r * 0.5f),
            end = Offset(sweepX + r * 0.10f, c.y + r * 0.55f),
            strokeWidth = r * 0.10f,
            alpha = 0.22f,
            cap = StrokeCap.Round
        )
    }

    // 4) влажные блики на поверхности жидкости
    val hl = 0.72f + 0.24f * sin(t * 4.1f)
    drawCircle(
        color = Color.White,
        radius = r * 0.16f,
        center = Offset(c.x - r * 0.42f, c.y - r * 0.48f),
        alpha = 0.28f * hl
    )
    drawCircle(
        color = Color.White,
        radius = r * 0.055f,
        center = Offset(c.x - r * 0.50f, c.y - r * 0.56f),
        alpha = 0.90f * hl
    )
    drawCircle(
        color = accent,
        radius = r * 0.07f,
        center = Offset(c.x + r * 0.52f, c.y + r * 0.36f),
        alpha = 0.25f
    )
    drawCircle(color = accent, radius = r * (0.38f + 0.04f * beat), center = c, alpha = 0.18f, style = vc.ringThin)

    // 5) орбитальные капли феррожидкости
    for (k in 0 until 3) {
        val a = t * (0.55f + 0.14f * k) + k * 2.1f
        val rad = r * (1.44f + 0.16f * k) + vc.u * 4f * sin(t * 3.4f + k)
        val px = c.x + cos(a) * rad
        val py = c.y + sin(a) * rad * 0.72f
        val drop = r * (0.055f + 0.018f * (k % 2)) * (1f + 0.25f * beat)
        val pt = Offset(px, py)
        drawCircle(color = accent, radius = drop * 2.1f, center = pt, alpha = 0.16f)
        drawCircle(color = accent, radius = drop, center = pt, alpha = 0.90f)
        drawCircle(
            color = Color.White,
            radius = drop * 0.30f,
            center = Offset(px - drop * 0.30f, py - drop * 0.30f),
            alpha = 0.85f
        )
    }
}

// ------------------------------------------------------------------ Вариант 3: Holo 3D

/**
 * Holo 3D: голографический гироскоп — объёмный спектр из 64 лучей,
 * расставленных по эллипсу перспективы (scaleY = 0.58) и пульсирующих в такт.
 */
private fun DrawScope.drawHolo(vc: VisualCache, t: Float, hue: Float) {
    val h = hueNorm(hue)
    val c = vc.holoCenter
    val r = vc.sphereR * 1.52f
    val accent = Color.hsv(h, 0.82f, 1f)
    val cool = Color.hsv((h + 42f) % 360f, 0.72f, 1f)
    val beat = 0.75f + 0.25f * sin(t * 2.7f)
    val rot = t * 0.42f

    // 1) голографическая платформа (эллипсы в перспективе)
    for (k in 0 until 4) {
        val rr = r * (0.42f + 0.20f * k)
        drawOval(
            color = accent,
            topLeft = Offset(c.x - rr, c.y - rr * HOLO_SCALE_Y),
            size = Size(rr * 2f, rr * 2f * HOLO_SCALE_Y),
            alpha = 0.26f - 0.05f * k,
            style = vc.ellipseStroke
        )
    }

    // 2) дальняя половина лучей (за ядром)
    drawHoloRays(vc, c, r, rot, t, accent, cool, back = true)

    // 3) плазменное ядро гироскопа
    drawCircle(color = accent, radius = r * 0.27f * beat, center = c, alpha = 0.12f)
    drawCircle(color = accent, radius = r * 0.16f * beat, center = c, alpha = 0.20f)
    drawCircle(brush = vc.holoOrbGlow, radius = r * 0.48f, center = c)
    drawCircle(color = Color.White, radius = r * 0.055f, center = c, alpha = 0.95f)
    drawCircle(color = cool, radius = r * 0.20f * beat, center = c, alpha = 0.65f, style = vc.ellipseStroke)

    // 4) ближняя половина лучей (перед ядром)
    drawHoloRays(vc, c, r, rot, t, accent, cool, back = false)

    // 5) наклонные орбиты-гироскопы
    val o1 = vc.orbitRx[0] * 1.02f
    rotate(degrees = -24f + sin(t * 0.6f) * 8f, pivot = c) {
        drawOval(
            color = cool,
            topLeft = Offset(c.x - o1, c.y - o1 * 0.30f),
            size = Size(o1 * 2f, o1 * 0.60f),
            alpha = 0.28f,
            style = vc.ellipseGlow
        )
        drawOval(
            color = Color.White,
            topLeft = Offset(c.x - o1, c.y - o1 * 0.30f),
            size = Size(o1 * 2f, o1 * 0.60f),
            alpha = 0.55f,
            style = vc.ellipseStroke
        )
    }
    val o2 = o1 * 0.82f
    rotate(degrees = 36f + sin(t * 0.5f + 1f) * 10f, pivot = c) {
        drawOval(
            color = accent,
            topLeft = Offset(c.x - o2, c.y - o2 * 0.34f),
            size = Size(o2 * 2f, o2 * 0.68f),
            alpha = 0.55f,
            style = vc.ellipseStroke
        )
        val a = t * 1.1f
        val pt = Offset(c.x + cos(a) * o2, c.y + sin(a) * o2 * 0.34f)
        drawCircle(color = accent, radius = vc.u * 7f, center = pt, alpha = 0.25f)
        drawCircle(color = Color.White, radius = vc.u * 2.6f, center = pt, alpha = 0.95f)
    }

    // 6) бегущая скан-линия голограммы
    val scanPh = (t * 0.32f) % 1f
    val scanY = c.y - r * 0.62f + scanPh * r * 1.16f
    drawLine(
        color = cool,
        start = Offset(c.x - r * 0.98f, scanY),
        end = Offset(c.x + r * 0.98f, scanY),
        strokeWidth = vc.u * 1.2f,
        alpha = 0.10f + 0.14f * sin(scanPh * PI.toFloat()),
        cap = StrokeCap.Round
    )
}

/** 32 дальних или 32 ближних луча спектра: высота и яркость зависят от глубины. */
private fun DrawScope.drawHoloRays(
    vc: VisualCache,
    c: Offset,
    r: Float,
    rot: Float,
    t: Float,
    accent: Color,
    cool: Color,
    back: Boolean
) {
    val beat = 0.75f + 0.25f * sin(t * 2.7f)
    for (i in 0 until HOLO_RAYS) {
        val a = rot + i * (TWO_PI / HOLO_RAYS)
        val sn = sin(a)
        if ((sn < 0f) != back) continue
        val cs = cos(a)
        val depth = (sn + 1f) * 0.5f
        val bx = c.x + cs * r
        val by = c.y + sn * r * HOLO_SCALE_Y

        val s1 = 0.5f + 0.5f * sin(t * 2.3f + i * 0.55f)
        val s2 = 0.5f + 0.5f * sin(t * 3.7f - i * 0.31f + 1.3f)
        val s3 = 0.5f + 0.5f * sin(t * 1.6f + i * 0.19f + 2.1f)
        val spec = (0.45f * s1 + 0.35f * s2 + 0.20f * s3) * beat
        val rayH = r * (0.07f + 0.50f * depth * (0.22f + 0.78f * spec))

        val base = Offset(bx, by)
        val top = Offset(bx, by - rayH)
        val col = if (i % 2 == 0) accent else cool
        val k = if (back) 0.45f + 0.25f * depth else 0.75f + 0.25f * depth

        drawLine(color = col, start = base, end = top, strokeWidth = vc.holoGlowStroke.width, alpha = 0.18f * k, cap = StrokeCap.Round)
        drawLine(color = col, start = base, end = top, strokeWidth = vc.holoMidStroke.width, alpha = 0.45f * k, cap = StrokeCap.Round)
        drawLine(color = Color.White, start = base, end = top, strokeWidth = vc.holoCoreStroke.width, alpha = 0.82f * k, cap = StrokeCap.Round)
        drawCircle(color = col, radius = vc.u * (3.2f + 1.6f * depth), center = top, alpha = 0.20f * k)
        drawCircle(color = Color.White, radius = vc.u * (1.3f + 1.4f * depth), center = top, alpha = 0.90f * k)
    }
}

// =====================================================================================
//  Текущая станция
// =====================================================================================

@Composable
private fun NowPlayingRow(
    station: RadioStation,
    hueState: State<Float>,
    playing: Boolean,
    buffering: Boolean,
    errorText: String?,
    time: MutableFloatState
) {
    val hue = hueNorm(hueState.value)
    val accent = Color.hsv(hue, 0.80f, 1f)
    val live = playing && !buffering && errorText == null
    val badgeColor = when {
        errorText != null -> NeonRed
        buffering -> NeonAmber
        live -> NeonGreen
        else -> Color.White.copy(alpha = 0.55f)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.12f))
                .border(1.2.dp, accent.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            EqualizerBadge(active = live, accent = accent, time = time)
        }
        Spacer(Modifier.width(11.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "${station.name} · ${station.freq}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(
                text = when {
                    errorText != null -> errorText
                    buffering -> "Буферизация потока…"
                    live -> "в эфире · ${station.genre}"
                    else -> "${station.genre} · нажмите Play"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = CaptionStyle.copy(
                    color = when {
                        errorText != null -> NeonRed
                        buffering -> NeonAmber
                        live -> NeonGreen.copy(alpha = 0.9f)
                        else -> Color.White.copy(alpha = 0.55f)
                    },
                    fontSize = 11.5.sp
                )
            )
        }
        Spacer(Modifier.width(8.dp))
        val badgeShape = RoundedCornerShape(9.dp)
        Box(
            modifier = Modifier
                .clip(badgeShape)
                .background(badgeColor.copy(alpha = 0.14f))
                .border(1.dp, badgeColor.copy(alpha = 0.70f), badgeShape)
                .padding(horizontal = 9.dp, vertical = 5.dp),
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
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            )
        }
    }
}

/** Мини-эквалайзер: читает кадровое время только в фазе отрисовки и только когда играет. */
@Composable
private fun EqualizerBadge(active: Boolean, accent: Color, time: MutableFloatState) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val step = w / 4f
        val barW = step * 0.42f
        if (!active) {
            for (i in 0 until 4) {
                val x = step * (i + 0.5f)
                drawLine(
                    color = accent.copy(alpha = 0.45f),
                    start = Offset(x, h * 0.62f),
                    end = Offset(x, h * 0.82f),
                    strokeWidth = barW,
                    cap = StrokeCap.Round
                )
            }
            return@Canvas
        }
        val t = time.floatValue
        for (i in 0 until 4) {
            val x = step * (i + 0.5f)
            val level = 0.5f + 0.5f * sin(t * (4.2f + i * 1.1f) + i * 1.3f)
            val top = h * (0.80f - 0.64f * level)
            drawLine(
                color = Color.White,
                start = Offset(x, h * 0.80f),
                end = Offset(x, top),
                strokeWidth = barW,
                cap = StrokeCap.Round
            )
            drawLine(
                color = accent,
                start = Offset(x, h * 0.80f),
                end = Offset(x, top),
                strokeWidth = barW * 1.8f,
                alpha = 0.22f,
                cap = StrokeCap.Round
            )
        }
    }
}

// =====================================================================================
//  Карусель станций (LazyRow + 3D-карточки + автоцентрирование)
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
                .height(112.dp),
            contentPadding = PaddingValues(horizontal = centerPad),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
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
        animationSpec = tween(durationMillis = 320),
        label = "stationCard"
    )
    val accent = Color.hsv(hueNorm(station.hue), 0.80f, 1f)
    val bg = remember(accent) {
        Brush.linearGradient(
            listOf(accent.copy(alpha = 0.26f), Color(0xFF10162A), Color(0xFF070A14))
        )
    }
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .width(STATION_CARD_WIDTH)
            .height(100.dp)
            .graphicsLayer {
                val s = 0.88f + 0.12f * k
                scaleX = s
                scaleY = s
                alpha = 0.50f + 0.50f * k
                rotationY = (1f - k) * 18f
                cameraDistance = 16f * density
                translationY = (1f - k) * 6f
            }
            .clip(shape)
            .background(bg)
            .border(1.4.dp, accent.copy(alpha = 0.35f + 0.65f * k), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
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
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                if (selected) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isActive) NeonGreen else accent)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = station.freq,
                    style = TextStyle(
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.4.sp
                    )
                )
                Text(
                    text = if (isActive) "играет сейчас" else station.genre,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = CaptionStyle.copy(
                        fontSize = 10.5.sp,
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
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(NeonCyan.copy(alpha = 0.14f))
            .border(1.2.dp, NeonCyan.copy(alpha = 0.80f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "+ URL",
            style = TextStyle(
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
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
//  Нижний стеклянный док управления (векторные иконки на Canvas, без эмодзи)
// =====================================================================================

private enum class DockIcon { PREV, PLAY, STOP, NEXT }

@Composable
private fun ControlDock(
    hueState: State<Float>,
    playing: Boolean,
    buffering: Boolean,
    time: MutableFloatState,
    onPrev: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit
) {
    val hue = hueNorm(hueState.value)
    val accent = Color.hsv(hue, 0.80f, 1f)
    val active = playing || buffering
    val shape = RoundedCornerShape(34.dp)
    val glass = remember(accent) {
        Brush.verticalGradient(
            listOf(
                accent.copy(alpha = 0.24f),
                Color(0xFA0C1324),
                Color(0xF7060913)
            )
        )
    }
    val border = remember(accent) {
        Brush.linearGradient(
            listOf(
                accent.copy(alpha = 0.90f),
                Color.White.copy(alpha = 0.25f),
                accent.copy(alpha = 0.45f)
            )
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(shape)
            .background(glass)
            .border(1.5.dp, border, shape),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            DockButton(
                icon = DockIcon.PREV,
                size = 54.dp,
                accent = accent,
                onClick = onPrev
            )
            PlayButton(
                accent = accent,
                active = active,
                buffering = buffering,
                time = time,
                onClick = onToggle
            )
            DockButton(
                icon = DockIcon.NEXT,
                size = 54.dp,
                accent = accent,
                onClick = onNext
            )
        }
    }
}

@Composable
private fun DockButton(icon: DockIcon, size: Dp, accent: Color, onClick: () -> Unit) {
    val shape = CircleShape
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.20f), Color(0xFF0A0F1C))
                )
            )
            .border(1.4.dp, accent.copy(alpha = 0.65f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(24.dp)) {
            drawDockIcon(icon)
        }
    }
}

@Composable
private fun PlayButton(
    accent: Color,
    active: Boolean,
    buffering: Boolean,
    time: MutableFloatState,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier.size(72.dp),
        contentAlignment = Alignment.Center
    ) {
        // Пульсирующее кольцо (или дуга загрузки): кисти-обводки кэшируются, время читается в отрисовке.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val loadStroke = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round)
                    val ringPulse = Stroke(2.2.dp.toPx())
                    val ringSoft = Stroke(1.6.dp.toPx())
                    val inset = 2.dp.toPx()
                    onDrawBehind {
                        if (!active) return@onDrawBehind
                        val t = time.floatValue
                        if (buffering) {
                            drawArc(
                                color = accent,
                                startAngle = (t * 300f) % 360f,
                                sweepAngle = 96f,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = Size(size.width - inset * 2f, size.height - inset * 2f),
                                alpha = 0.95f,
                                style = loadStroke
                            )
                        } else {
                            val ph = (t / 1.6f) % 1f
                            drawCircle(
                                color = accent,
                                radius = size.minDimension * (0.46f + 0.14f * ph),
                                center = center,
                                alpha = 0.42f * (1f - ph),
                                style = ringPulse
                            )
                            drawCircle(
                                color = accent,
                                radius = size.minDimension * 0.44f,
                                center = center,
                                alpha = 0.30f + 0.12f * sin(t * 3f),
                                style = ringSoft
                            )
                        }
                    }
                }
        ) { }
        val shape = CircleShape
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.42f), Color(0xF50A1020))
                    )
                )
                .border(1.8.dp, accent, shape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(26.dp)) {
                drawDockIcon(if (active) DockIcon.STOP else DockIcon.PLAY)
            }
        }
    }
}

/** Векторные иконки дока: треугольник Play, квадрат Stop, Prev/Next с чертой. */
private fun DrawScope.drawDockIcon(icon: DockIcon) {
    val w = size.width
    val h = size.height
    val sw = w * 0.15f
    val cap = StrokeCap.Round
    val join = StrokeJoin.Round
    when (icon) {
        DockIcon.PLAY -> {
            val p = Path().apply {
                moveTo(w * 0.30f, h * 0.18f)
                lineTo(w * 0.82f, h * 0.50f)
                lineTo(w * 0.30f, h * 0.82f)
                close()
            }
            drawPath(p, Color.White)
        }
        DockIcon.STOP -> {
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(w * 0.24f, h * 0.24f),
                size = Size(w * 0.52f, h * 0.52f),
                cornerRadius = CornerRadius(w * 0.10f)
            )
        }
        DockIcon.PREV -> {
            drawLine(
                color = Color.White,
                start = Offset(w * 0.22f, h * 0.22f),
                end = Offset(w * 0.22f, h * 0.78f),
                strokeWidth = sw * 1.15f,
                cap = cap
            )
            val p = Path().apply {
                moveTo(w * 0.80f, h * 0.22f)
                lineTo(w * 0.80f, h * 0.78f)
                lineTo(w * 0.38f, h * 0.50f)
                close()
            }
            drawPath(p, Color.White, style = Stroke(width = sw, join = join))
        }
        DockIcon.NEXT -> {
            drawLine(
                color = Color.White,
                start = Offset(w * 0.78f, h * 0.22f),
                end = Offset(w * 0.78f, h * 0.78f),
                strokeWidth = sw * 1.15f,
                cap = cap
            )
            val p = Path().apply {
                moveTo(w * 0.20f, h * 0.22f)
                lineTo(w * 0.20f, h * 0.78f)
                lineTo(w * 0.62f, h * 0.50f)
                close()
            }
            drawPath(p, Color.White, style = Stroke(width = sw, join = join))
        }
    }
}
