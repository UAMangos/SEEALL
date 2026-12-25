package com.invisible.app.ui.screens

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.invisible.app.ui.theme.BodyStyle
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

private class V(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V) = V(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = V(x * k, y * k, z * k)
    infix fun dot(o: V) = x * o.x + y * o.y + z * o.z
}

/** Клетка на поверхности куба: нормаль грани, центр и четыре угла по кругу. */
private class Cell(val normal: V, val center: V, val corners: List<V>)

/** Куб с n×n клетками на грани; клетка i принадлежит грани i / (n·n). */
private class Geo(n: Int) {
    val per = n * n
    val cells: List<Cell>
    val outlines: List<List<V>>
    val near: List<List<Int>>

    init {
        val x = V(1f, 0f, 0f)
        val y = V(0f, 1f, 0f)
        val z = V(0f, 0f, 1f)
        val faces = listOf(Triple(z, x, y), Triple(x, z * -1f, y), Triple(z * -1f, x * -1f, y),
            Triple(x * -1f, z, y), Triple(y, x, z * -1f), Triple(y * -1f, x, z))
        fun square(c: V, u: V, v: V, h: Float) = listOf(c - u * h + v * h, c + u * h + v * h, c + u * h - v * h, c - u * h - v * h)
        outlines = faces.map { (normal, u, v) -> square(normal, u, v, 1f) }
        cells = faces.flatMap { (normal, u, v) ->
            List(per) { i ->
                val c = normal + u * (-1f + (2 * (i % n) + 1f) / n) + v * (1f - (2 * (i / n) + 1f) / n)
                Cell(normal, c, square(c, u, v, 0.9f / n))
            }
        }
        // соседи по грани и через ребро: у каждой клетки их ровно четыре
        val limit = 4.4f / (n * n)
        near = cells.map { a -> cells.indices.filter { val d = cells[it].center - a.center; cells[it] !== a && (d dot d) < limit } }
    }
}

private val GEO2 = Geo(2)
private val GEO3 = Geo(3)
private fun geo(c: IntArray) = if (c.size == 24) GEO2 else GEO3

private val FACE_COLORS = listOf(Color(0xFF00C8E8), Color(0xFFE83E8C), Color(0xFFF2B227),
    Color(0xFF3FCB6B), Color(0xFF8A5CF6), Color(0xFFF26A3D))

private fun solvedCube(n: Int) = IntArray(6 * n * n) { if (it % (n * n) == n * n - 1) -1 else it / (n * n) }

private fun isSolved(c: IntArray): Boolean {
    val per = c.size / 6
    return (0 until 6).all { f ->
        var first = -1
        var count = 0
        for (i in f * per until (f + 1) * per) {
            if (c[i] < 0) continue
            if (first < 0) first = c[i] else if (c[i] != first) return false
            count++
        }
        count == per - 1
    }
}

/** Перемешиваем обычными ходами из собранного куба: решение есть всегда. */
private fun scrambled(level: Int): IntArray {
    val c = solvedCube(if (level == 3) 3 else 2)
    val near = geo(c).near
    var last = -1
    var done = 0
    while (done < LEVELS[level].second || isSolved(c)) {
        val (from, to) = c.indices.filter { c[it] >= 0 && it != last }
            .flatMap { i -> near[i].filter { c[it] < 0 }.map { i to it } }.random()
        c[to] = c[from]
        c[from] = -1
        last = to
        done++
    }
    return c
}

/** Низкие «дерево и хрусталь»: мягкий тон с быстро гаснущим стеклянным призвуком и эхом. */
private object CubeSounds {
    private fun tone(notes: List<Double>, gap: Double, length: Double): ShortArray {
        val rate = 22050
        val out = DoubleArray((rate * (gap * notes.size + length + 0.3)).toInt())
        notes.forEachIndexed { k, f ->
            for (i in 0 until (rate * length).toInt()) {
                val t = i / rate.toDouble()
                val env = minOf(1.0, t / 0.015) * minOf(1.0, (length - t) / 0.05)
                val v = (sin(2 * Math.PI * f * t) * exp(-t * 7 / length) +
                    0.22 * sin(2 * Math.PI * f * 2.76 * t) * exp(-t * 22 / length)) * env
                val at = (rate * gap * k).toInt() + i
                out[at] += v
                val echo = at + rate * 17 / 100
                if (echo < out.size) out[echo] += v * 0.22
            }
        }
        return ShortArray(out.size) { (out[it].coerceIn(-2.0, 2.0) * 4000).toInt().toShort() }
    }
    val moves by lazy { listOf(196.0, 220.0, 261.6, 293.7, 329.6, 392.0).map { tone(listOf(it), 0.0, 0.45) } }
    val win by lazy { tone(listOf(196.0, 261.6, 329.6, 392.0, 440.0, 523.3), 0.24, 0.9) }
}

/** Поворот вокруг экранных осей: m хранит повёрнутые оси куба. */
private fun turn(m: FloatArray, ax: Float, ay: Float) = FloatArray(9).also { r ->
    for (k in 0 until 3) {
        val x = m[k * 3]
        val y = m[k * 3 + 1]
        val z = m[k * 3 + 2]
        val x1 = x * cos(ay) + z * sin(ay)
        val z1 = z * cos(ay) - x * sin(ay)
        r[k * 3] = x1
        r[k * 3 + 1] = y * cos(ax) - z1 * sin(ax)
        r[k * 3 + 2] = y * sin(ax) + z1 * cos(ax)
    }
}

private fun rotate(m: FloatArray, p: V) =
    V(m[0] * p.x + m[3] * p.y + m[6] * p.z, m[1] * p.x + m[4] * p.y + m[7] * p.z, m[2] * p.x + m[5] * p.y + m[8] * p.z)

private const val CAMERA = 7f

private fun project(m: FloatArray, p: V, size: Float): Offset {
    val r = rotate(m, p)
    val k = CAMERA / (CAMERA - r.z) * size * 0.27f
    return Offset(size / 2 + r.x * k, size / 2 - r.y * k)
}

private fun visible(m: FloatArray, normal: V) = rotate(m, normal).z > 1f / CAMERA

private fun inside(p: Offset, q: List<Offset>): Boolean {
    val sides = q.indices.map { i ->
        val a = q[i]
        val b = q[(i + 1) % q.size]
        (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
    }
    return sides.all { it >= 0 } || sides.all { it <= 0 }
}

/** Углы плитки в пути: при переходе через ребро плитка перегибается по поверхности куба. */
private fun flying(a: Cell, b: Cell, f: Float): List<V> {
    return a.corners.mapIndexed { i, corner ->
        val o = corner - a.center
        val turned = if (a.normal === b.normal) o else
            o - a.normal * (o dot a.normal) - b.normal * (o dot b.normal) + b.normal * (o dot a.normal) - a.normal * (o dot b.normal)
        val p = corner + (b.center + turned - corner) * f
        p * (1.02f / maxOf(abs(p.x), abs(p.y), abs(p.z)))
    }
}

private fun DrawScope.quad(path: Path, q: List<Offset>, color: Color, stroke: Float = 0f) {
    path.reset()
    path.moveTo(q[0].x, q[0].y)
    for (i in 1 until q.size) path.lineTo(q[i].x, q[i].y)
    path.close()
    if (stroke > 0f) drawPath(path, color, style = Stroke(stroke)) else drawPath(path, color)
}

/** Свой знак у каждого цвета, чтобы различать не только по цвету. */
private fun DrawScope.sign(path: Path, q: List<Offset>, kind: Int) {
    val c = (q[0] + q[2]) / 2f
    val p = q.map { c + (it - c) * 0.4f }
    val mid = q.indices.map { (p[it] + p[(it + 1) % 4]) / 2f }
    val ink = Color.White.copy(alpha = 0.85f)
    val w = 3.dp.toPx()
    when (kind) {
        0 -> drawCircle(ink, (p[0] - c).getDistance() * 0.45f, c)
        1 -> quad(path, listOf(mid[0], p[2], p[3]), ink)
        2 -> quad(path, p, ink, w)
        3 -> { drawLine(ink, p[0], p[2], w); drawLine(ink, p[1], p[3], w) }
        4 -> drawCircle(ink, (p[0] - c).getDistance() * 0.55f, c, style = Stroke(w))
        else -> quad(path, mid, ink)
    }
}

private val LEVELS = listOf("легко" to 8, "средне" to 30, "сложно" to 200, "3×3" to 700)

@Composable
fun CubePuzzleScreen(onBack: () -> Unit, onSolved: () -> Unit = {}) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val prefs = remember { context.getSharedPreferences("cube", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val path = remember { Path() }

    var level by rememberSaveable { mutableIntStateOf(0) }
    var cube by rememberSaveable { mutableStateOf(scrambled(0)) }
    var view by rememberSaveable { mutableStateOf(turn(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), 0.5f, -0.6f)) }
    var moves by rememberSaveable { mutableIntStateOf(0) }
    var history by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var sound by remember { mutableStateOf(PuzzleStore.sound(context)) }
    var help by remember { mutableStateOf(!PuzzleStore.seen(context, "cube")) }
    var from by remember { mutableIntStateOf(0) }
    var to by remember { mutableIntStateOf(-1) }
    var note by remember { mutableIntStateOf(0) }
    val slide = remember { Animatable(1f) }
    val won = isSolved(cube)
    val owner = LocalLifecycleOwner.current
    var seconds by rememberSaveable { mutableIntStateOf(0) }
    var spin by remember { mutableStateOf<Job?>(null) }
    val open = remember { Animatable(0f) }

    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { CubeSounds.moves; CubeSounds.win } }

    LaunchedEffect(won) {
        if (won) { PuzzleStore.saveTime(prefs, level, seconds); onSolved() }
        if (won) {
            // финал: грани расходятся вокруг светящегося ядра, куб кружится и складывается
            spin?.cancel()
            launch { open.animateTo(1f, tween(1100)); delay(900); open.animateTo(0f, tween(900)) }
            repeat(300) { withFrameNanos { }; view = turn(view, 0f, (4 * Math.PI / 300).toFloat()) }
        } else {
            open.snapTo(0f)
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { delay(1000); if (!help) seconds++ } }
        }
    }

    fun restart(newLevel: Int) {
        level = newLevel
        spin?.cancel()
        cube = scrambled(newLevel)
        moves = 0; seconds = 0; history = emptyList(); to = -1
    }
    fun move(a: Int, b: Int, undo: Boolean = false) {
        // запись истории: откуда и куда ушла плитка
        if (!undo) history = history + (a * 100 + b)
        cube = cube.clone().also { it[b] = it[a]; it[a] = -1 }
        from = a
        to = b
        moves++
        scope.launch { slide.snapTo(0f); slide.animateTo(1f, tween(280)) }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val done = isSolved(cube)
        val record = prefs.getInt("best$level", 0)
        if (done && !undo && (record == 0 || moves < record)) prefs.edit().putInt("best$level", moves).apply()
        note = (note + 1 + Random.nextInt(5)) % 6
        val pick = note
        if (sound) scope.launch(Dispatchers.Default) { PipeSounds.play(if (done) CubeSounds.win else CubeSounds.moves[pick]) }
    }

    RelaxFrame(title = "Кубик", onBack = onBack, accent = Color(0xFFFFC93C), background = Color(0xFF060414)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 84.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LEVELS.forEachIndexed { i, l -> RelaxChip(l.first, level == i, Color(0xFFFFC93C)) { restart(i) } }
            }
            val best = prefs.getInt("best$level", 0)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Ходы $moves · %d:%02d".format(seconds / 60, seconds % 60) + (if (best > 0) " · рекорд $best" else "") + PuzzleStore.timeLabel(prefs, level), style = BodyStyle.copy(color = Color.White))
                RelaxChip(if (sound) "🔊" else "🔇", sound, Color(0xFF7CFF6B)) {
                    sound = !sound
                    PuzzleStore.setSound(context, sound)
                }
            }
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    spin?.cancel()
                    val g = geo(cube)
                    val s = size.width.toFloat()
                    var speed = Offset.Zero
                    val hit = g.cells.indices.firstOrNull { i ->
                        cube[i] >= 0 && visible(view, g.cells[i].normal) && inside(down.position, g.cells[i].corners.map { project(view, it, s) })
                    }
                    var total = Offset.Zero
                    drag(down.id) {
                        val d = it.position - it.previousPosition
                        total += d
                        // палец начал не на плитке: вращаем куб
                        if (hit == null) {
                            view = turn(view, d.y / s * 4f, d.x / s * 4f)
                            val ms = (it.uptimeMillis - it.previousUptimeMillis).coerceAtLeast(1L)
                            speed = d * (4000f / s / ms)
                        }
                        it.consume()
                    }
                    // после броска куб докручивается и плавно останавливается
                    if (hit == null && !isSolved(cube)) spin = scope.launch {
                        var last = withFrameNanos { it }
                        while (speed.getDistance() > 0.15f) {
                            val now = withFrameNanos { it }
                            val dt = (now - last) / 1_000_000_000f
                            last = now
                            view = turn(view, speed.y * dt, speed.x * dt)
                            speed *= exp(-4f * dt)
                        }
                    }
                    if (hit != null && !isSolved(cube)) {
                        val free = g.near[hit].filter { cube[it] < 0 }
                        val start = project(view, g.cells[hit].center, s)
                        // свайп выбирает пустую клетку по направлению, тап берёт видимую
                        val target = if (total.getDistance() > 24.dp.toPx()) free.maxByOrNull {
                            val way = project(view, g.cells[it].center, s) - start
                            (way.x * total.x + way.y * total.y) / way.getDistance().coerceAtLeast(1f)
                        } else free.firstOrNull { visible(view, g.cells[it].normal) } ?: free.firstOrNull()
                        if (target != null) move(hit, target)
                    }
                }
            }) {
                val g = geo(cube)
                val m = view
                val out = open.value
                val s = size.width
                fun flat(p: V) = project(m, p, s)
                if (out > 0f) {
                    for (i in 6 downTo 1) drawCircle(lerp(Color.White, Color(0xFF8A5CF6), i / 6f).copy(alpha = out * (0.7f - i * 0.09f)), s * 0.045f * i)
                }
                for (face in 0 until 6) {
                    val n = g.cells[face * g.per].normal
                    if (!visible(m, n)) continue
                    val light = 0.35f + 0.65f * rotate(m, n).z
                    val shift = n * (out * 0.5f)
                    val outline = g.outlines[face].map { flat(it + shift) }
                    quad(path, outline, lerp(Color(0xFF05040E), Color(0xFF2A2060), light))
                    quad(path, outline, Color(0xAA8CF6FF), 1.5.dp.toPx())
                    for (i in face * g.per until (face + 1) * g.per) {
                        val q = g.cells[i].corners.map { flat(it + shift) }
                        if (cube[i] < 0 || (i == to && slide.value < 1f)) {
                            quad(path, q, Color.Black.copy(alpha = 0.35f))
                        } else {
                            quad(path, q, lerp(Color.Black, FACE_COLORS[cube[i]], light))
                            quad(path, q, Color.White.copy(alpha = if (won) 0.9f else 0.35f), 2.dp.toPx())
                            sign(path, q, cube[i])
                        }
                    }
                }
                if (to >= 0 && to < cube.size && from < cube.size && slide.value < 1f &&
                    (visible(m, g.cells[from].normal) || visible(m, g.cells[to].normal))) {
                    val q = flying(g.cells[from], g.cells[to], slide.value).map { flat(it) }
                    quad(path, q, FACE_COLORS[cube[to]])
                    quad(path, q, Color.White, 2.dp.toPx())
                    sign(path, q, cube[to])
                }
            }
            Text(
                if (won) "Куб собран ✨" else "Соберите на каждой грани один цвет. Тап или свайп по плитке — ход, по фону — вращение",
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.75f))
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RelaxChip("↶ отменить", false, Color(0xFF00E5FF)) {
                    if (history.isNotEmpty() && !won) {
                        val h = history.last()
                        history = history.dropLast(1)
                        move(h % 100, h / 100, undo = true)
                    }
                }
                RelaxChip("⟳ перемешать", false, Color(0xFFFF4FD8)) { restart(level) }
            }
        }
        if (help) PuzzleHint("Свайп по плитке или тап делает ход, палец по фону вращает куб. Соберите на каждой грани один цвет.", Color(0xFFFFC93C)) { help = false; PuzzleStore.markSeen(context, "cube") }
    }
}
