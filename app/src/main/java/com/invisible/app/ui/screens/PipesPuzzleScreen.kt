package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.displayCutoutPadding
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.invisible.app.ui.theme.BodyStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Стороны плитки битами: 1 верх, 2 право, 4 низ, 8 лево
private val SIDES = intArrayOf(1, 2, 4, 8)
private fun opposite(s: Int) = if (s < 4) s * 4 else s / 4
private fun next(i: Int, s: Int, n: Int): Int = when {
    s == 1 && i >= n -> i - n
    s == 2 && i % n < n - 1 -> i + 1
    s == 4 && i < n * (n - 1) -> i + n
    s == 8 && i % n > 0 -> i - 1
    else -> -1
}

private data class Board(val level: Int, val tiles: List<Int>, val fixed: List<Int>, val start: Int, val lamps: List<Int>, val empty: Int) {
    val n get() = if (level == 0) 3 else 4
    fun canMove(i: Int) = i !in fixed && SIDES.any { next(empty, it, n) == i }
    fun move(i: Int) = copy(tiles = tiles.toMutableList().also { it[empty] = it[i]; it[i] = 0 }, empty = i)

    /** Расстояние тока от батарейки до каждой клетки, -1 — тока нет. */
    fun power(): IntArray {
        val d = IntArray(n * n) { -1 }
        if (tiles[start] and 8 == 0) return d
        d[start] = 0
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            for (s in SIDES) {
                val j = next(i, s, n)
                if (j >= 0 && d[j] < 0 && tiles[i] and s != 0 && tiles[j] and opposite(s) != 0) {
                    d[j] = d[i] + 1
                    queue.add(j)
                }
            }
        }
        return d
    }
    fun solved(): Boolean {
        val d = power()
        return lamps.all { d[it] >= 0 && tiles[it] and 2 != 0 }
    }
}

private fun route(from: Int, goal: Int, n: Int, seen: MutableSet<Int>): List<Int>? {
    if (from == goal) return listOf(from)
    for (s in SIDES.toList().shuffled()) {
        val j = next(from, s, n)
        if (j >= 0 && seen.add(j)) route(j, goal, n, seen)?.let { return listOf(from) + it }
    }
    return null
}

/** Строит решённое поле и перемешивает его только допустимыми ходами: решение всегда есть. */
private fun newBoard(level: Int): Board {
    val n = if (level == 0) 3 else 4
    val burnt = if (level == 2) 2 else 0
    while (true) {
        val rows = (0 until n).shuffled()
        val start = Random.nextInt(n) * n
        val lamps = if (level == 0) listOf(rows[0] * n + n - 1) else listOf(rows[0] * n + n - 1, rows[1] * n + n - 1)
        val m = IntArray(n * n)
        fun lay(path: List<Int>) = path.zipWithNext { a, b ->
            val s = SIDES.first { next(a, it, n) == b }
            m[a] = m[a] or s
            m[b] = m[b] or opposite(s)
        }
        val main = route(start, lamps[0], n, mutableSetOf(start)) ?: continue
        lay(main)
        if (lamps.size > 1) {
            val branch = main.shuffled().firstNotNullOfOrNull { p -> route(p, lamps[1], n, main.toMutableSet()) } ?: continue
            lay(branch)
        }
        m[start] = m[start] or 8
        lamps.forEach { m[it] = m[it] or 2 }
        val free = m.indices.filter { m[it] == 0 }.shuffled()
        if (free.size < burnt + 1) continue
        free.drop(1).forEach { m[it] = listOf(3, 6, 12, 9, 5, 10).random() }
        var board = Board(level, m.toList(), free.drop(1).take(burnt), start, lamps, free[0])
        var last = -1
        repeat(n * n * 12) {
            val options = m.indices.filter { board.canMove(it) && it != last }
            if (options.isNotEmpty()) {
                last = board.empty
                board = board.move(options.random())
            } else last = -1
        }
        if (!board.solved()) return board
    }
}

private val BoardSaver = listSaver<MutableState<Board>, Any>(
    save = { val b = it.value; listOf(b.level, ArrayList(b.tiles), ArrayList(b.fixed), b.start, ArrayList(b.lamps), b.empty) },
    restore = {
        @Suppress("UNCHECKED_CAST")
        mutableStateOf(Board(it[0] as Int, it[1] as List<Int>, it[2] as List<Int>, it[3] as Int, it[4] as List<Int>, it[5] as Int))
    }
)

/** Мягкие «стеклянные колокольчики»: пентатоника 260–660 Гц, плавная атака и тихое эхо. */
internal object PipeSounds {
    private const val RATE = 22050
    private fun tone(notes: List<Double>, gap: Double, length: Double): ShortArray {
        val out = DoubleArray((RATE * (gap * notes.size + length + 0.3)).toInt())
        notes.forEachIndexed { k, f ->
            val from = (RATE * gap * k).toInt()
            for (i in 0 until (RATE * length).toInt()) {
                val t = i / RATE.toDouble()
                val env = minOf(1.0, t / 0.03) * exp(-t * 6.0 / length) * minOf(1.0, (length - t) / 0.05)
                val v = (sin(2 * PI * f * t) + 0.18 * sin(4 * PI * f * t)) * env
                out[from + i] += v
                val echo = from + i + RATE * 13 / 100
                if (echo < out.size) out[echo] += v * 0.25
            }
        }
        return ShortArray(out.size) { (out[it].coerceIn(-2.0, 2.0) * 3800).toInt().toShort() }
    }
    val moves by lazy { listOf(261.6, 293.7, 329.6, 392.0, 440.0, 523.3).map { tone(listOf(it, it * 1.5 / 2), 0.05, 0.35) } }
    val win by lazy { tone(listOf(261.6, 329.6, 392.0, 440.0, 523.3, 659.3), 0.22, 0.7) }

    /** Секундная петля: целые частоты сходятся на стыке без щелчка. */
    val hum by lazy {
        ShortArray(RATE) {
            val t = it / RATE.toDouble()
            val v = sin(2 * PI * 200 * t) + 0.4 * sin(2 * PI * 300 * t) + 0.15 * sin(2 * PI * 400 * t)
            (v * (0.85 + 0.15 * sin(2 * PI * 7 * t)) * 1600).toInt().toShort()
        }
    }

    fun loop(data: ShortArray): AudioTrack? = runCatching {
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(data.size * 2).build()
            .also {
                it.write(data, 0, data.size)
                it.setLoopPoints(0, data.size, -1)
                it.setVolume(0f)
                it.play()
            }
    }.getOrNull()

    fun play(data: ShortArray) {
        runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(data.size * 2).build()
            track.write(data, 0, data.size)
            track.play()
            Handler(Looper.getMainLooper()).postDelayed({ track.release() }, data.size * 1000L / RATE + 200)
        }
    }
}

@Composable
fun PipesPuzzleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val owner = LocalLifecycleOwner.current
    val prefs = remember { context.getSharedPreferences("pipes", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val time = rememberRelaxTime()
    val state = rememberSaveable(saver = BoardSaver) { mutableStateOf(newBoard(0)) }
    val board = state.value
    var moves by rememberSaveable { mutableIntStateOf(0) }
    var seconds by rememberSaveable { mutableIntStateOf(0) }
    var history by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var sound by remember { mutableStateOf(PuzzleStore.sound(context)) }
    var help by remember { mutableStateOf(!PuzzleStore.seen(context, "pipes")) }
    var lastNote by remember { mutableIntStateOf(0) }
    var movedFrom by remember { mutableIntStateOf(-1) }
    var movedTo by remember { mutableIntStateOf(-1) }
    val slide = remember { Animatable(1f) }
    val power = remember(board) { board.power() }
    val won = remember(board) { board.solved() }
    val best = prefs.getInt("best${board.level}", 0)

    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { PipeSounds.moves; PipeSounds.win; PipeSounds.hum } }
    LaunchedEffect(won) {
        if (won) { PuzzleStore.saveTime(prefs, board.level, seconds) }
        if (!won) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { delay(1000); if (!help) seconds++ }
        }
    }

    // гул только пока ток идёт и экран виден
    val current = power[board.start] >= 0
    LaunchedEffect(current, sound) {
        if (current && sound) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val data = withContext(Dispatchers.Default) { PipeSounds.hum }
            val track = PipeSounds.loop(data) ?: return@repeatOnLifecycle
            var volume = 0f
            try {
                while (volume < 1f) { volume = minOf(1f, volume + 0.1f); track.setVolume(volume); delay(20) }
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    while (volume > 0f) { volume = maxOf(0f, volume - 0.2f); track.setVolume(volume); delay(12) }
                    track.release()
                }
            }
        }
    }

    fun restart(level: Int) {
        state.value = newBoard(level)
        moves = 0; seconds = 0; history = emptyList(); movedTo = -1
    }
    fun slideTile(i: Int) {
        movedFrom = i
        movedTo = state.value.empty
        state.value = state.value.move(i)
        scope.launch { slide.snapTo(0f); slide.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 500f)) }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    fun tap(i: Int) {
        val b = state.value
        if (b.solved() || !b.canMove(i)) return
        history = history + b.empty
        moves++
        slideTile(i)
        val done = state.value.solved()
        val record = prefs.getInt("best${b.level}", 0)
        if (done && (record == 0 || moves < record)) prefs.edit().putInt("best${b.level}", moves).apply()
        lastNote = (lastNote + 1 + Random.nextInt(5)) % 6   // одна нота не звучит дважды подряд
        if (sound) scope.launch(Dispatchers.Default) { PipeSounds.play(if (done) PipeSounds.win else PipeSounds.moves[lastNote]) }
    }

    PuzzleFullScreen()
    RelaxFrame(title = "Трубки", onBack = onBack, accent = Color(0xFF00F3FF), background = Color(0xFF070519)) {
        Column(
            Modifier.fillMaxSize().displayCutoutPadding().padding(start = 6.dp, end = 6.dp, top = 92.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("3×3", "4×4", "Неподвижные").forEachIndexed { i, name ->
                    RelaxChip(name, board.level == i, Color(0xFFFF4FD8)) { restart(i) }
                }
                RelaxChip(if (sound) "🔊" else "🔇", sound, Color(0xFF7CFF6B)) {
                    sound = !sound
                    PuzzleStore.setSound(context, sound)
                }
            }
            Text("Ходы $moves · %d:%02d".format(seconds / 60, seconds % 60) + (if (best > 0) " · рекорд $best" else "") + PuzzleStore.timeLabel(prefs, board.level),
                style = BodyStyle.copy(color = Color.White))
            Spacer(Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (waitForUpOrCancellation() != null) {
                        val n = state.value.n
                        // поля по краям (8% ширины) заняты батарейкой и лампами
                        val side = size.width * 0.84f / n
                        val col = ((down.position.x - size.width * 0.08f) / side).toInt()
                        val row = ((down.position.y - size.width * 0.08f) / side).toInt()
                        if (col in 0 until n && row in 0 until n) tap(row * n + col)
                    }
                }
            }.drawWithCache {
                val n = board.n
                val margin = size.width * 0.08f
                val side = size.width * 0.84f / n
                val gap = side * 0.04f
                val depth = side * 0.09f
                val tileSize = Size(side - gap * 2, side - gap * 2 - depth)
                val round = CornerRadius(side * 0.18f)
                val glass = Brush.linearGradient(listOf(Color(0xFF4A3D8F), Color(0xFF1B1650), Color(0xFF0C0A2A)), Offset.Zero, Offset(side, side))
                val rim = Brush.linearGradient(listOf(Color(0xCCB9F6FF), Color(0x22FFFFFF), Color(0x88FF4FD8)), Offset.Zero, Offset(side, side))
                val burntGlass = Brush.linearGradient(listOf(Color(0xFF3A2A22), Color(0xFF140D0B)), Offset.Zero, Offset(side, side))
                onDrawBehind {
                    val t = time.value
                    for (i in 0 until n * n) {
                        val mask = board.tiles[i]
                        if (mask == 0) continue
                        val k = if (i == movedTo) 1f - slide.value else 0f
                        val x = margin + (i % n + (movedFrom % n - i % n) * k) * side
                        val y = margin + (i / n + (movedFrom / n - i / n) * k) * side
                        val live = power[i] >= 0
                        val wave = 0.5f + 0.5f * sin(t * (if (won) 5f else 2f) - (if (won) i % n + i / n else power[i]) * 0.8f)
                        val neon = if (live) lerp(Color(0xFF00F3FF), Color(0xFFFF4FD8), wave) else Color(0xFF6D63A8)
                        translate(x, y) {
                            tileSide(if (i in board.fixed) Color(0xFF8A6A55) else Color(0xFF7460D8), Offset(gap, gap), tileSize, round, depth)
                            drawRoundRect(if (i in board.fixed) burntGlass else glass, Offset(gap, gap), tileSize, round)
                            if (won) drawRoundRect(neon.copy(alpha = 0.25f * wave), Offset(gap, gap), tileSize, round)
                            drawRoundRect(rim, Offset(gap, gap), tileSize, round, style = Stroke(1.5.dp.toPx()))
                            drawRoundRect(Color.White.copy(alpha = 0.12f), Offset(gap * 3, gap * 2), Size(side - gap * 6, side * 0.22f), round)
                            val c = Offset(side / 2, side / 2 - depth / 2)
                            for (s in SIDES) {
                                if (mask and s == 0) continue
                                val end = when (s) { 1 -> Offset(c.x, 0f); 2 -> Offset(side, c.y); 4 -> Offset(c.x, side - depth); else -> Offset(0f, c.y) }
                                if (live) drawLine(neon.copy(alpha = 0.22f), c, end, side * 0.28f, StrokeCap.Round)
                                val lift = Offset(0f, side * 0.035f)
                                drawLine(lerp(neon, Color.Black, 0.6f), c + lift, end + lift, side * 0.17f, StrokeCap.Round)
                                drawLine(neon, c, end, side * 0.14f, StrokeCap.Round)
                                drawLine(Color.White.copy(alpha = if (live) 0.75f else 0.3f), c - lift * 0.7f, end - lift * 0.7f, side * 0.035f, StrokeCap.Round)
                                if (live) {
                                    val p = (t * 1.4f + s * 0.17f) % 1f
                                    drawCircle(Color.White.copy(alpha = 1f - abs(p - 0.5f)), side * 0.045f, c + (end - c) * p)
                                }
                            }
                        }
                    }
                    // батарейка слева и лампы справа
                    val by = margin + (board.start / n + 0.5f) * side
                    drawRoundRect(Color(0xFF7CFF6B), Offset(margin * 0.15f, by - margin * 0.5f), Size(margin * 0.6f, margin), CornerRadius(6f))
                    drawLine(Color(0xFF7CFF6B), Offset(margin * 0.75f, by), Offset(margin, by), side * 0.1f)
                    for (lamp in board.lamps) {
                        val at = Offset(size.width - margin * 0.5f, margin + (lamp / n + 0.5f) * side)
                        val lit = power[lamp] >= 0 && board.tiles[lamp] and 2 != 0
                        if (lit) drawCircle(Color(0xFFFFD54A).copy(alpha = 0.2f + 0.1f * sin(t * 4f)), margin * 1.1f, at)
                        drawCircle(if (lit) Color(0xFFFFE89A) else Color(0xFF3B3560), margin * 0.42f, at)
                    }
                }
            })
            Text(
                if (won) "Свет есть! Цепь собрана ✨" else "Двигайте плитки рядом с пустой клеткой: проведите ток от батарейки ко всем лампам",
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.75f))
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RelaxChip("↶ отменить", false, Color(0xFF00F3FF)) {
                    if (!won && history.isNotEmpty()) {
                        val back = history.last()
                        history = history.dropLast(1)
                        moves++
                        slideTile(back)
                    }
                }
                RelaxChip("⟳ новое поле", false, Color(0xFFFFD54A)) { restart(board.level) }
            }
        }
        if (help) PuzzleHint("Двигайте плитки в пустую клетку. Соедините батарейку слева со всеми лампами справа.", Color(0xFF00E5FF)) { help = false; PuzzleStore.markSeen(context, "pipes") }
    }
}
