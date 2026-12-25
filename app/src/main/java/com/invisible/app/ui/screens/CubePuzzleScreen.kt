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
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private class V(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V) = V(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = V(x * k, y * k, z * k)
    infix fun dot(o: V) = x * o.x + y * o.y + z * o.z
}

/** Клетка на поверхности куба: нормаль грани, центр и четыре угла по кругу. */
private class Cell(val normal: V, val center: V, val corners: List<V>)

// 6 граней × 4 клетки; клетка i принадлежит грани i / 4
private val CELLS: List<Cell> = buildList {
    val x = V(1f, 0f, 0f)
    val y = V(0f, 1f, 0f)
    val z = V(0f, 0f, 1f)
    val faces = listOf(Triple(z, x, y), Triple(x, z * -1f, y), Triple(z * -1f, x * -1f, y),
        Triple(x * -1f, z, y), Triple(y, x, z * -1f), Triple(y * -1f, x, z))
    for ((n, u, v) in faces) for ((a, b) in listOf(-1f to 1f, 1f to 1f, -1f to -1f, 1f to -1f)) {
        val c = n + u * (a * 0.5f) + v * (b * 0.5f)
        val h = 0.45f
        add(Cell(n, c, listOf(c - u * h + v * h, c + u * h + v * h, c + u * h - v * h, c - u * h - v * h)))
    }
}

// соседи на грани отстоят на 1, через ребро на 0,7: всех ровно четыре
private val NEAR: List<List<Int>> = CELLS.map { a ->
    CELLS.indices.filter { val d = CELLS[it].center - a.center; CELLS[it] !== a && (d dot d) < 1.1f }
}

private val FACE_COLORS = listOf(Color(0xFF00C8E8), Color(0xFFE83E8C), Color(0xFFF2B227),
    Color(0xFF3FCB6B), Color(0xFF8A5CF6), Color(0xFFF26A3D))

private fun solvedCube() = IntArray(24) { if (it % 4 == 3) -1 else it / 4 }

private fun isSolved(c: IntArray) = (0 until 6).all { f ->
    val colors = (0 until 4).map { c[f * 4 + it] }.filter { it >= 0 }
    colors.size == 3 && colors.distinct().size == 1
}

/** Перемешиваем обычными ходами из собранного куба: решение есть всегда. */
private fun scrambled(steps: Int): IntArray {
    val c = solvedCube()
    var last = -1
    var done = 0
    while (done < steps || isSolved(c)) {
        val (from, to) = c.indices.filter { c[it] >= 0 && it != last }
            .flatMap { i -> NEAR[i].filter { c[it] < 0 }.map { i to it } }.random()
        c[to] = c[from]
        c[from] = -1
        last = to
        done++
    }
    return c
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
private fun flying(from: Int, to: Int, f: Float): List<V> {
    val a = CELLS[from]
    val b = CELLS[to]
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

private val LEVELS = listOf("легко" to 8, "средне" to 30, "сложно" to 200)

@Composable
fun CubePuzzleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val prefs = remember { context.getSharedPreferences("cube", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    val path = remember { Path() }

    var level by rememberSaveable { mutableIntStateOf(0) }
    var cube by rememberSaveable { mutableStateOf(scrambled(LEVELS[0].second)) }
    var view by rememberSaveable { mutableStateOf(turn(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), 0.5f, -0.6f)) }
    var moves by rememberSaveable { mutableIntStateOf(0) }
    var history by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var sound by remember { mutableStateOf(prefs.getBoolean("sound", true)) }
    var from by remember { mutableIntStateOf(0) }
    var to by remember { mutableIntStateOf(-1) }
    var note by remember { mutableIntStateOf(0) }
    val slide = remember { Animatable(1f) }
    val won = isSolved(cube)

    LaunchedEffect(won) {
        // финал: куб делает два оборота
        if (won) repeat(150) { androidx.compose.runtime.withFrameNanos { }; view = turn(view, 0f, (4 * Math.PI / 150).toFloat()) }
    }

    fun restart(newLevel: Int) {
        level = newLevel
        cube = scrambled(LEVELS[newLevel].second)
        moves = 0; history = emptyList(); to = -1
    }
    fun move(a: Int, b: Int, undo: Boolean = false) {
        // запись истории: откуда и куда ушла плитка
        if (!undo) history = history + (a * 24 + b)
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
        if (sound) scope.launch(Dispatchers.Default) { PipeSounds.play(if (done) PipeSounds.win else PipeSounds.moves[pick]) }
    }

    RelaxFrame(title = "Кубик", onBack = onBack, accent = Color(0xFFFFC93C), background = Color(0xFF060414)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 84.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LEVELS.forEachIndexed { i, l -> RelaxChip(l.first, level == i, Color(0xFFFFC93C)) { restart(i) } }
                RelaxChip(if (sound) "🔊" else "🔇", sound, Color(0xFF7CFF6B)) {
                    sound = !sound
                    prefs.edit().putBoolean("sound", sound).apply()
                }
            }
            val best = prefs.getInt("best$level", 0)
            Text("Ходы $moves" + if (best > 0) " · рекорд $best" else "", style = BodyStyle.copy(color = Color.White))
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val s = size.width.toFloat()
                    val hit = CELLS.indices.firstOrNull { i ->
                        cube[i] >= 0 && visible(view, CELLS[i].normal) && inside(down.position, CELLS[i].corners.map { project(view, it, s) })
                    }
                    var total = Offset.Zero
                    drag(down.id) {
                        val d = it.position - it.previousPosition
                        total += d
                        // палец начал не на плитке: вращаем куб
                        if (hit == null) view = turn(view, d.y / s * 4f, d.x / s * 4f)
                        it.consume()
                    }
                    if (hit != null && !isSolved(cube)) {
                        val free = NEAR[hit].filter { cube[it] < 0 }
                        val start = project(view, CELLS[hit].center, s)
                        // свайп выбирает пустую клетку по направлению, тап берёт видимую
                        val target = if (total.getDistance() > 24.dp.toPx()) free.maxByOrNull {
                            val way = project(view, CELLS[it].center, s) - start
                            (way.x * total.x + way.y * total.y) / way.getDistance().coerceAtLeast(1f)
                        } else free.firstOrNull { visible(view, CELLS[it].normal) } ?: free.firstOrNull()
                        if (target != null) move(hit, target)
                    }
                }
            }) {
                val s = size.width
                val m = view
                for (face in 0 until 6) {
                    val n = CELLS[face * 4].normal
                    if (!visible(m, n)) continue
                    val light = 0.35f + 0.65f * rotate(m, n).z
                    val whole = (0 until 4).map { CELLS[face * 4 + it].center }.fold(V(0f, 0f, 0f)) { a, b -> a + b } * 0.25f
                    val outline = listOf(0, 1, 3, 2).map { project(m, whole + (CELLS[face * 4 + it].center - whole) * 2f, s) }
                    quad(path, outline, lerp(Color(0xFF05040E), Color(0xFF2A2060), light))
                    quad(path, outline, Color(0xAA8CF6FF), 1.5.dp.toPx())
                    for (i in face * 4 until face * 4 + 4) {
                        val q = CELLS[i].corners.map { project(m, it, s) }
                        if (cube[i] < 0 || (i == to && slide.value < 1f)) {
                            quad(path, q, Color.Black.copy(alpha = 0.35f))
                        } else {
                            quad(path, q, lerp(Color.Black, FACE_COLORS[cube[i]], light))
                            quad(path, q, Color.White.copy(alpha = if (won) 0.9f else 0.35f), 2.dp.toPx())
                            sign(path, q, cube[i])
                        }
                    }
                }
                if (to >= 0 && slide.value < 1f && (visible(m, CELLS[from].normal) || visible(m, CELLS[to].normal))) {
                    val q = flying(from, to, slide.value).map { project(m, it, s) }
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
                        move(h % 24, h / 24, undo = true)
                    }
                }
                RelaxChip("⟳ перемешать", false, Color(0xFFFF4FD8)) { restart(level) }
            }
        }
    }
}
