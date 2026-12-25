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
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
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
    val art = remember { PuzzleArt() }
    val layer = rememberGraphicsLayer()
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
                // сцена записывается один раз за кадр, плитки показывают свои куски
                layer.record(IntSize(s.toInt(), s.toInt())) { scene(art, kind, s, t, party.value) }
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
                            translate(-(id % n) * side, -(id / n) * side) { drawLayer(layer) }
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
            // камера медленно плывёт по сцене, чтобы были видны и края
            val drift = if (kind == 2) 0.12f else 0.5f
            translate((size.width - s) * (0.5f + drift * sin(t * 0.18f)), (size.height - s) / 2f) {
                scene(art, kind, s, t, 1f)
            }
        }
        PuzzleVictory(won)
        if (help) PuzzleHint("Тапайте по плиткам рядом с пустой клеткой и соберите живую сцену. Кнопка 123 покажет номера.", Color(0xFFB66CFF)) { help = false; PuzzleStore.markSeen(context, "picture") }
    }
}
