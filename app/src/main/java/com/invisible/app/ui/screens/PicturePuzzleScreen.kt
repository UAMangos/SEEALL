package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.ui.geometry.CornerRadius
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SCENES = listOf("Космос", "Аквариум", "Огонь")

/** Соседи клетки на поле n×n. */
private fun near(a: Int, b: Int, n: Int) = abs(a / n - b / n) + abs(a % n - b % n) == 1

/** Перемешиваем только ходами пустой клетки, поэтому картину всегда можно собрать. */
private fun shuffled(n: Int): List<Int> {
    val t = MutableList(n * n) { it }
    var empty = n * n - 1
    var last = -1
    repeat(n * n * 14) {
        val j = t.indices.filter { near(it, empty, n) && it != last }.random()
        t[empty] = t[j]
        t[j] = n * n - 1
        last = empty
        empty = j
    }
    return if (t.indices.all { t[it] == it }) shuffled(n) else ArrayList(t)
}

private fun frac(i: Int, k: Float) = (i * k + 0.13f) % 1f

/** Вся сцена в квадрате s×s; [party] — прошло от победы 0..1. */
private fun DrawScope.scene(kind: Int, s: Float, t: Float, sky: Brush, party: Float, path: Path) {
    fun p(x: Float, y: Float) = Offset(x * s, y * s)
    fun tri(c: Color, a: Offset, b: Offset, d: Offset) {
        path.reset()
        path.moveTo(a.x, a.y)
        path.lineTo(b.x, b.y)
        path.lineTo(d.x, d.y)
        path.close()
        drawPath(path, c)
    }
    fun fish(x: Float, y: Float, r: Float, c: Color, dir: Float) {
        val wag = sin(t * 7f + x * 20f) * r * 0.3f
        tri(c, p(x - dir * r * 0.7f, y), p(x - dir * r * 1.7f, y - r * 0.7f + wag), p(x - dir * r * 1.7f, y + r * 0.7f + wag))
        drawOval(c, p(x - r, y - r * 0.6f), Size(r * 2 * s, r * 1.2f * s))
        drawCircle(Color.Black, r * 0.14f * s, p(x + dir * r * 0.55f, y - r * 0.12f))
    }
    drawRect(sky, size = Size(s, s))
    when (kind) {
        0 -> {
            // цветные туманности медленно плывут и меняют оттенок
            for (i in 0 until 6) {
                val at = p(frac(i, 0.618f) + sin(t * 0.3f + i) * 0.1f, frac(i, 0.381f) + sin(t * 0.23f + i * 2f) * 0.1f)
                for (r in 1..3) drawCircle(Color.hsv((200f + i * 35f + t * 12f) % 360f, 0.8f, 1f, 0.07f), s * 0.09f * r, at)
            }
            for (i in 0 until 3) {
                val life = (t * 0.3f + i * 0.37f) % 1f
                val tip = p(frac(i, 0.71f) + life * 0.5f, life * 0.8f)
                drawLine(Color.hsv(i * 120f + 40f, 0.5f, 1f, 1f - life), tip - p(0.1f, 0.16f), tip, s * 0.008f, StrokeCap.Round)
            }
            for (i in 0 until 45) drawCircle(
                Color.White.copy(alpha = 0.35f + 0.6f * abs(sin(t + i))), s * (0.003f + 0.004f * frac(i, 0.37f)),
                p(frac(i, 0.618f), frac(i, 0.291f))
            )
            drawCircle(Color(0x33B66CFF), s * 0.22f, p(0.75f, 0.62f))
            drawCircle(Color(0x2200E5FF), s * 0.17f, p(0.62f, 0.7f))
            drawCircle(Color(0xFFFF7A59), s * 0.17f, p(0.32f, 0.36f))
            drawCircle(Color(0x66FFD54A), s * 0.1f, p(0.28f, 0.31f))
            drawOval(Color(0xFFFFE3A0), p(0.06f, 0.33f), Size(s * 0.52f, s * 0.09f), style = Stroke(s * 0.018f))
            drawCircle(Color(0xFFE8ECFF), s * 0.08f, p(0.82f, 0.17f))
            drawCircle(Color(0xFFAAB2D0), s * 0.02f, p(0.8f, 0.15f))
            drawCircle(Color(0xFF00E5FF), s * 0.025f, p(0.32f + 0.3f * sin(t * 0.8f), 0.36f + 0.09f * sin(t * 0.8f + 1.57f)))
            tri(Color(0xFF2B1B55), p(0f, 1f), p(0.22f, 0.72f), p(0.5f, 1f))
            tri(Color(0xFF45257A), p(0.3f, 1f), p(0.68f, 0.8f), p(1f, 1f))
            if (party > 0f) for (i in 0 until 30) drawCircle(
                lerp(Color.White, Color(0xFF00E5FF), i / 30f).copy(alpha = 1f - i / 30f), s * 0.025f * (1f - i / 34f),
                p((t * 0.35f) % 1.6f - i * 0.018f, 0.1f + (t * 0.35f) % 1.6f * 0.4f - i * 0.007f)
            )
        }
        1 -> {
            // лучи солнца сквозь воду и светящиеся медузы
            for (i in 0 until 5) {
                val x = 0.1f + i * 0.22f + sin(t * 0.5f + i) * 0.06f
                drawLine(Color(0x22BFFFF4), p(x, 0f), p(x + 0.2f, 0.9f), s * (0.05f + 0.02f * sin(t + i)))
            }
            for (i in 0 until 4) {
                val x = 0.15f + i * 0.24f + sin(t * 0.7f + i * 2f) * 0.05f
                val y = 1.1f - (t * 0.045f + i * 0.29f) % 1.2f
                val pulse = 1f + 0.15f * sin(t * 3f + i)
                val c = Color.hsv((280f + i * 55f + t * 20f) % 360f, 0.6f, 1f)
                drawCircle(c.copy(alpha = 0.25f), s * 0.07f * pulse, p(x, y))
                drawOval(c.copy(alpha = 0.85f), p(x - 0.04f * pulse, y - 0.035f), Size(s * 0.08f * pulse, s * 0.055f))
                for (k in -2..2) drawLine(c.copy(alpha = 0.7f), p(x + k * 0.015f, y + 0.015f),
                    p(x + k * 0.02f + sin(t * 4f + k + i) * 0.015f, y + 0.09f), s * 0.005f, StrokeCap.Round)
            }
            drawRect(Color(0xFFC9A45C), p(0f, 0.9f), Size(s, s * 0.1f))
            for (i in 0 until 6) {
                var from = p(0.08f + i * 0.17f, 0.92f)
                for (k in 1..5) {
                    val to = p(0.08f + i * 0.17f + sin(t * 1.4f + i + k * 0.6f) * 0.012f * k, 0.92f - k * (0.035f + 0.012f * (i % 3)))
                    drawLine(Color(0xFF2FBF71), from, to, s * 0.022f, StrokeCap.Round)
                    from = to
                }
            }
            drawCircle(Color(0xFFFF5C8A), s * 0.08f, p(0.78f, 0.9f))
            drawCircle(Color(0xFF7A5CFF), s * 0.1f, p(0.24f, 0.93f))
            val colors = listOf(Color(0xFFFF8A2D), Color(0xFFFFD54A), Color(0xFFFF4FD8), Color(0xFF7CFF6B), Color(0xFFEAF6FF))
            for (i in 0 until 5) {
                val dir = if (i % 2 == 0) 1f else -1f
                val x = (t * (0.035f + 0.012f * i) + i * 0.23f) % 1.3f - 0.15f
                fish(if (dir > 0) x else 1f - x, 0.14f + i * 0.14f, 0.045f + 0.012f * (i % 3), colors[i], dir)
            }
            for (i in 0 until 14) drawCircle(
                Color.White.copy(alpha = 0.5f), s * (0.008f + 0.008f * frac(i, 0.43f)),
                p(frac(i, 0.618f), 1f - (t * 0.08f + frac(i, 0.77f)) % 1f), style = Stroke(s * 0.003f)
            )
            if (party > 0f) for (i in 0 until 28) fish(
                (t * 0.25f + frac(i, 0.137f) * 0.4f) % 1.6f - 0.3f, 0.25f + frac(i, 0.618f) * 0.45f, 0.022f, colors[i % 5], 1f
            )
        }
        else -> {
            // кирпичная арка камина, чтобы куски по краям различались
            for (row in 0 until 10) for (col in 0 until 6) {
                val x = col * 0.18f - (row % 2) * 0.09f
                if (row < 2 || x < 0.08f || x > 0.74f) drawRect(
                    Color(0xFF6B2D1F).copy(alpha = 0.55f + 0.45f * frac(row * 6 + col, 0.618f)),
                    p(x, row * 0.1f), Size(s * 0.17f, s * 0.09f)
                )
            }
            for (i in 0 until 36) {
                val life = (t * (0.2f + 0.2f * frac(i, 0.43f)) + frac(i, 0.291f)) % 1f
                drawCircle(
                    Color.hsv((frac(i, 0.618f) * 70f + 340f) % 360f, 0.85f, 1f, 1f - life), s * 0.009f,
                    p(frac(i, 0.754f) + sin(t * 2f + i) * 0.04f, 0.9f - life * 0.9f)
                )
            }
            for (r in 1..3) drawCircle(Color.hsv(20f + 20f * sin(t * 2.3f), 0.9f, 1f, 0.07f), s * 0.16f * r, p(0.5f, 0.75f))
            drawCircle(Color(0x55FF7A18), s * (0.3f + 0.02f * sin(t * 9f)), p(0.5f, 0.78f))
            for (i in 0 until 60) {
                val life = (t * (0.35f + 0.25f * frac(i, 0.31f)) + frac(i, 0.618f)) % 1f
                val x = 0.5f + (frac(i, 0.754f) - 0.5f) * 0.5f * (1f - life) + sin(t * 3f + i) * 0.02f
                val c = lerp(Color(0xFFFFF2A0), Color(0xFFFF2D20), life)
                drawCircle(c.copy(alpha = (1f - life) * 0.8f), s * 0.065f * (1f - life * 0.7f), p(x, 0.84f - life * 0.6f))
            }
            drawLine(Color(0xFF5A3218), p(0.2f, 0.92f), p(0.78f, 0.82f), s * 0.07f, StrokeCap.Round)
            drawLine(Color(0xFF7A4522), p(0.22f, 0.83f), p(0.8f, 0.93f), s * 0.07f, StrokeCap.Round)
            if (party > 0f) {
                val y = 0.75f - 0.45f * party
                val flap = sin(t * 5f) * 0.1f
                for (d in listOf(-1f, 1f)) for (k in 0 until 4) tri(
                    lerp(Color(0xFFFFE27A), Color(0xFFFF3D00), k / 4f).copy(alpha = 0.9f),
                    p(0.5f, y), p(0.5f + d * (0.42f - k * 0.06f), y - 0.14f + flap + k * 0.055f), p(0.5f + d * 0.1f, y + 0.09f)
                )
                drawOval(Color(0xFFFFF2A0), p(0.46f, y - 0.09f), Size(s * 0.08f, s * 0.22f))
                drawCircle(Color(0xFFFFD54A), s * 0.045f, p(0.5f, y - 0.11f))
            }
        }
    }
}

/** Мягкие ноты своей сцены: космос — долгие «подушки», вода — капли вверх, огонь — тёплое дерево с треском. */
private fun note(kind: Int, freqs: List<Double>): ShortArray {
    val rate = 22050
    val len = if (kind == 0) 0.7 else 0.35
    val gap = if (freqs.size > 1) 0.25 else 0.0
    val out = DoubleArray((rate * (gap * freqs.size + len + 0.3)).toInt())
    freqs.forEachIndexed { k, f ->
        var phase = 0.0
        for (i in 0 until (rate * len).toInt()) {
            val t = i / rate.toDouble()
            val glide = if (kind == 1) 1.0 + 0.35 * minOf(1.0, t / 0.09) else 1.0
            phase += 2 * PI * f * glide / rate
            val attack = if (kind == 0) 0.15 else 0.02
            val env = minOf(1.0, t / attack) * exp(-t * 5.0 / len) * minOf(1.0, (len - t) / 0.05)
            val crack = if (kind == 2 && Random.nextInt(300) == 0) Random.nextDouble(-0.5, 0.5) else 0.0
            val v = (sin(phase) + 0.2 * sin(phase * 2)) * env + crack * env
            val at = (rate * gap * k).toInt() + i
            out[at] += v
            val echo = at + rate * 15 / 100
            if (echo < out.size) out[echo] += v * 0.25
        }
    }
    return ShortArray(out.size) { (out[it].coerceIn(-2.0, 2.0) * 3800).toInt().toShort() }
}

@Composable
fun PicturePuzzleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val owner = LocalLifecycleOwner.current
    val prefs = remember { context.getSharedPreferences("picture", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val time = rememberRelaxTime()
    val path = remember { Path() }
    val measurer = rememberTextMeasurer()
    val digits = remember(measurer) {
        (1..16).map { measurer.measure("$it", TextStyle(color = Color(0xFFFFD54A), fontSize = 14.sp, fontWeight = FontWeight.Bold)) }
    }

    var kind by rememberSaveable { mutableIntStateOf(0) }
    var tiles by rememberSaveable { mutableStateOf(shuffled(3)) }
    var moves by rememberSaveable { mutableIntStateOf(0) }
    var seconds by rememberSaveable { mutableIntStateOf(0) }
    var history by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var hint by rememberSaveable { mutableStateOf(false) }
    var sound by remember { mutableStateOf(PuzzleStore.sound(context)) }
    var help by remember { mutableStateOf(!PuzzleStore.seen(context, "picture")) }
    var movedFrom by remember { mutableIntStateOf(0) }
    var movedTo by remember { mutableIntStateOf(-1) }
    var last by remember { mutableIntStateOf(0) }
    val slide = remember { Animatable(1f) }
    val party = remember { Animatable(0f) }
    val notes = remember(kind) {
        val scale = listOf(220.0, 261.6, 293.7, 329.6, 392.0)
        lazy { scale.map { note(kind, listOf(it)) } to note(kind, scale + 440.0) }
    }
    // жесты живут дольше одной композиции: берём всегда свежий набор нот
    val currentNotes by rememberUpdatedState(notes)
    var full by rememberSaveable { mutableStateOf(false) }
    val reveal = remember { Animatable(0f) }
    val n = if (tiles.size == 9) 3 else 4
    val won = tiles.indices.all { tiles[it] == it }
    val best = prefs.getInt("best$n", 0)

    LaunchedEffect(notes) { launch(Dispatchers.Default) { notes.value } }
    LaunchedEffect(won) {
        if (won) { PuzzleStore.saveTime(prefs, n, seconds) }
        if (won) {
            party.animateTo(1f, tween(1800))
            delay(500)
            full = true
        } else {
            full = false
            party.snapTo(0f)
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { delay(1000); if (!help) seconds++ } }
        }
    }

    fun restart(size: Int) {
        tiles = shuffled(size)
        moves = 0; seconds = 0; history = emptyList(); movedTo = -1
    }
    fun move(i: Int, undo: Boolean = false) {
        val size = if (tiles.size == 9) 3 else 4
        val blank = tiles.size - 1
        val empty = tiles.indexOf(blank)
        if (tiles.indices.all { tiles[it] == it } || !near(i, empty, size)) return
        if (!undo) history = history + empty
        movedFrom = i
        movedTo = empty
        val next = ArrayList(tiles)
        next[empty] = next[i]
        next[i] = blank
        tiles = next
        moves++
        scope.launch { slide.snapTo(0f); slide.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = 450f)) }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val done = next.indices.all { next[it] == it }
        val record = prefs.getInt("best$size", 0)
        if (done && (record == 0 || moves < record)) prefs.edit().putInt("best$size", moves).apply()
        last = (last + 1 + Random.nextInt(4)) % 5
        val pack = currentNotes
        val pick = last
        if (sound) scope.launch(Dispatchers.Default) { PipeSounds.play(if (done) pack.value.second else pack.value.first[pick]) }
    }
    /** Клетка под пальцем. */
    fun cell(at: Offset, width: Int): Int {
        val size = if (tiles.size == 9) 3 else 4
        val col = (at.x * size / width).toInt().coerceIn(0, size - 1)
        val row = (at.y * size / width).toInt().coerceIn(0, size - 1)
        return row * size + col
    }

    BackHandler(enabled = full) { full = false }
    LaunchedEffect(full) { if (full) reveal.animateTo(1f, tween(900)) else reveal.snapTo(0f) }

    PuzzleFullScreen()
    RelaxFrame(title = "Живая картина", onBack = { if (full) full = false else onBack() }, accent = Color(0xFFB66CFF), background = Color(0xFF05051A)) {
        Column(
            Modifier.fillMaxSize().displayCutoutPadding().padding(start = 4.dp, end = 4.dp, top = 92.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SCENES.forEachIndexed { i, name -> RelaxChip(name, kind == i, Color(0xFFB66CFF)) { kind = i } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RelaxChip("3×3", n == 3, Color(0xFF00E5FF)) { restart(3) }
                RelaxChip("4×4", n == 4, Color(0xFF00E5FF)) { restart(4) }
                RelaxChip("123", hint, Color(0xFFFFD54A)) { hint = !hint }
                RelaxChip(if (sound) "🔊" else "🔇", sound, Color(0xFF7CFF6B)) {
                    sound = !sound
                    PuzzleStore.setSound(context, sound)
                }
            }
            Text("Ходы $moves · %d:%02d".format(seconds / 60, seconds % 60) + (if (best > 0) " · рекорд $best" else "") + PuzzleStore.timeLabel(prefs, n),
                style = BodyStyle.copy(color = Color.White))
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(1f)
                    .pointerInput(Unit) { detectTapGestures { move(cell(it, size.width)) } }
                    .pointerInput(Unit) { detectDragGestures(onDragStart = { move(cell(it, size.width)) }) { change, _ -> change.consume() } }
            ) {
                val s = size.width
                val side = s / n
                val t = time.value
                val sky = Brush.verticalGradient(
                    when (kind) {
                        0 -> listOf(Color(0xFF060A2A), Color(0xFF2A1260))
                        1 -> listOf(Color(0xFF39C6E8), Color(0xFF07285C))
                        else -> listOf(Color(0xFF100606), Color(0xFF35120A))
                    }, 0f, s
                )
                for (i in 0 until n * n) {
                    val id = tiles[i]
                    if (id == n * n - 1 && !won) continue
                    val k = if (i == movedTo) 1f - slide.value else 0f
                    val x = (i % n + (movedFrom % n - i % n) * k) * side
                    val y = (i / n + (movedFrom / n - i / n) * k) * side
                    // верные плитки срастаются без шва
                    val gap = if (id == i) side * 0.004f * (1f - party.value) else side * 0.025f
                    val depth = side * 0.08f * (1f - party.value)
                    translate(x, y) {
                        if (!won) tileSide(
                            if (id == i) Color(0xFF4FD68A) else Color(0xFF9A6BFF),
                            Offset(gap, gap), Size(side - gap * 2, side - gap * 2 - depth), CornerRadius(side * 0.06f), depth
                        )
                        clipRect(gap, gap, side - gap, side - gap - depth) {
                            translate(-(id % n) * side, -(id / n) * side) { scene(kind, s, t, sky, party.value, path) }
                        }
                        if (!won) {
                            val edge = side * 0.035f
                            val right = side - gap
                            val bottom = side - gap - depth
                            val light = Color.White.copy(alpha = 0.6f)
                            val dark = Color.Black.copy(alpha = 0.45f)
                            drawRect(light, Offset(gap, gap), Size(right - gap, edge))
                            drawRect(light, Offset(gap, gap), Size(edge, bottom - gap))
                            drawRect(dark, Offset(gap, bottom - edge), Size(right - gap, edge))
                            drawRect(dark, Offset(right - edge, gap), Size(edge, bottom - gap))
                            if (id == i) drawRect(
                                Color(0xFF7CFF6B).copy(alpha = 0.4f + 0.3f * sin(t * 3f)),
                                Offset(gap, gap), Size(right - gap, bottom - gap), style = Stroke(2.dp.toPx())
                            )
                        }
                        if (hint && !won) {
                            val dot = Offset(side * 0.17f, side * 0.17f)
                            drawCircle(Color(0xAA000000), side * 0.11f, dot)
                            val label = digits[id]
                            drawText(label, topLeft = dot - Offset(label.size.width / 2f, label.size.height / 2f))
                        }
                    }
                }
            }
            Text(
                if (won) "Картина ожила ✨" else "Соберите сцену. Зелёная рамка — плитка на месте",
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.75f))
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RelaxChip("↶ отменить", false, Color(0xFF00E5FF)) {
                    if (history.isNotEmpty() && !won) {
                        val back = history.last()
                        history = history.dropLast(1)
                        move(back, undo = true)
                    }
                }
                RelaxChip("⟳ перемешать", false, Color(0xFFFFD54A)) { restart(n) }
                if (won) RelaxChip("⛶ во весь экран", false, Color(0xFFB66CFF)) { full = true }
            }
        }
        if (full) Canvas(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = reveal.value; scaleX = 0.85f + 0.15f * reveal.value; scaleY = scaleX }
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            val s = maxOf(size.width, size.height)
            val t = time.value
            val sky = Brush.verticalGradient(
                when (kind) {
                    0 -> listOf(Color(0xFF060A2A), Color(0xFF2A1260))
                    1 -> listOf(Color(0xFF39C6E8), Color(0xFF07285C))
                    else -> listOf(Color(0xFF100606), Color(0xFF35120A))
                }, 0f, s
            )
            // камера медленно плывёт по сцене, чтобы были видны и края
            val drift = if (kind == 2) 0.12f else 0.5f
            translate((size.width - s) * (0.5f + drift * sin(t * 0.18f)), (size.height - s) / 2f) {
                scene(kind, s, t, sky, 1f, path)
            }
        }
        if (help) PuzzleHint("Тапайте по плиткам рядом с пустой клеткой и соберите живую сцену. Кнопка 123 покажет номера.", Color(0xFFB66CFF)) { help = false; PuzzleStore.markSeen(context, "picture") }
    }
}
