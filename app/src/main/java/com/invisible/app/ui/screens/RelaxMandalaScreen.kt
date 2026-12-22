package com.invisible.app.ui.screens

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.invisible.app.ui.theme.BodyStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

private class Ink(val color: Color) { val pts = ArrayList<Offset>() }

private val MODES = listOf("Зеркало", "Шарж", "Живой", "Каракуля", "Фото")
private val INKS = listOf(Color(0xFF00F3FF), Color(0xFFFF4FD8), Color(0xFF7CFF6B), Color(0xFFFFD54A), Color.White)
private val TASKS = listOf("начальника", "тёщу в хорошем настроении", "кота, который всё понял", "свою зарплату",
    "понедельник", "инопланетянина на даче", "рыбу с амбициями", "соседа с перфоратором", "мечту об отпуске", "бывшую ипотеку")

private fun DrawScope.neon(path: Path, color: Color) {
    fun line(w: Float, a: Float) = drawPath(path, color.copy(alpha = a), style = Stroke(w.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    line(14f, 0.12f); line(7f, 0.3f); line(2.5f, 1f)
}

@Composable
fun RelaxMandalaScreen(onBack: () -> Unit) {
    var mode by remember { mutableIntStateOf(0) }
    RelaxFrame(title = "Рисуем", onBack = onBack, accent = INKS[1]) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 80.dp)) {
            Chips { MODES.forEachIndexed { i, n -> RelaxChip(n, i == mode, INKS[0]) { mode = i } } }
            key(mode) {
                when (mode) {
                    1 -> Caricature()
                    4 -> PhotoNeon()
                    else -> Board(mode)
                }
            }
        }
    }
}

@Composable
private fun Chips(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

/** mode 0 = зеркало, 2 = живой рисунок, 3 = дорисуй каракулю. */
@Composable
private fun ColumnScope.Board(mode: Int) {
    val time = rememberRelaxTime()
    val lines = remember { ArrayList<Ink>() }
    var version by remember { mutableIntStateOf(0) }
    var color by remember { mutableStateOf(INKS[0]) }
    var alive by remember { mutableStateOf(mode == 2) }
    var round by remember { mutableIntStateOf(0) }
    var left by remember { mutableIntStateOf(60) }
    val task = remember(round) { TASKS.random() }
    val doodle = remember(round) { List(5) { Offset(0.25f + Random.nextFloat() * 0.5f, 0.25f + Random.nextFloat() * 0.5f) } }
    val path = remember { Path() }
    if (mode == 3) {
        LaunchedEffect(round) { left = 60; while (left > 0) { delay(1000); left-- } }
        Text(if (left > 0) "Сделай из этого: $task · $left с" else "Время! Это точно $task?",
            style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))
    }
    Canvas(Modifier.weight(1f).fillMaxWidth().pointerInput(round) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (mode == 3 && left == 0) return@awaitEachGesture
            val ink = Ink(color).also { it.pts.add(down.position); lines.add(it) }
            version++
            drag(down.id) { ink.pts.add(it.position); it.consume(); version++ }
        }
    }) {
        version
        val t = if (alive) time.value else 0f
        if (mode == 0) drawLine(Color.White.copy(alpha = 0.25f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx())
        if (mode == 3) {
            path.reset()
            doodle.forEachIndexed { i, p ->
                val x = p.x * size.width
                val y = p.y * size.height
                if (i == 0) path.moveTo(x, y) else path.quadraticTo(size.width - y * 0.4f, x, x, y)
            }
            neon(path, Color.White)
        }
        lines.forEachIndexed { n, ink ->
            for (side in 0..(if (mode == 0) 1 else 0)) {
                path.reset()
                ink.pts.forEachIndexed { i, p ->
                    var x = if (side == 1) size.width - p.x else p.x
                    var y = p.y
                    if (alive) {
                        x += sin(t * 2f + y * 0.015f + n) * 7.dp.toPx()
                        y += sin(t * 3f + p.x * 0.012f + n) * 5.dp.toPx()
                    }
                    if (i == 0) { path.moveTo(x, y); path.lineTo(x + 0.1f, y) } else path.lineTo(x, y)
                }
                neon(path, ink.color)
            }
        }
    }
    Chips {
        INKS.forEach { c -> RelaxChip("●●", c == color, c) { color = c } }
        RelaxChip("оживить", alive, INKS[2]) { alive = !alive }
        RelaxChip("отменить", false, INKS[0]) { lines.removeLastOrNull(); version++ }
        RelaxChip("очистить", false, INKS[1]) { lines.clear(); version++ }
        if (mode == 3) RelaxChip("ещё", false, INKS[3]) { lines.clear(); round++ }
    }
}

// части: 0 голова, 1 причёска, 2 глаза, 3 нос, 4 рот, 5 уши
private val SPOTS = listOf(Offset(0f, 0.8f), Offset(0f, -1f), Offset(-0.4f, -0.25f), Offset(0f, 0.1f), Offset(0f, 0.55f), Offset(1f, 0f))

@Composable
private fun ColumnScope.Caricature() {
    val scale = remember { mutableStateListOf(1f, 1f, 1f, 1f, 1f, 1f) }
    val kind = remember { mutableStateListOf(0, 0, 0, 0, 0, 0) }
    val path = remember { Path() }
    Text("Тяни часть лица вправо или вверх — растёт. Коснись — сменится.",
        style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))
    Canvas(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val r = size.width * 0.28f
            val c = Offset(size.width / 2f, size.height / 2f)
            val part = SPOTS.indices.minBy { (c + SPOTS[it] * r - down.position).getDistance() }
            var moved = 0f
            drag(down.id) {
                val d = it.positionChange()
                moved += abs(d.x) + abs(d.y)
                scale[part] = (scale[part] + (d.x - d.y) / r).coerceIn(0.4f, 3f)
                it.consume()
            }
            if (moved < 12f) kind[part] = (kind[part] + 1) % 3
        }
    }) {
        val r = size.width * 0.28f
        val c = center
        fun oval(x: Float, y: Float, w: Float, h: Float, color: Color) {
            path.reset()
            path.addOval(androidx.compose.ui.geometry.Rect(Offset(c.x + x * r - w * r, c.y + y * r - h * r), Size(2 * w * r, 2 * h * r)))
            neon(path, color)
        }
        val head = scale[0]
        oval(0f, 0f, listOf(1f, 0.8f, 1.15f)[kind[0]] * head.coerceAtMost(1.4f), 1.15f, INKS[4])
        for (s in listOf(-1f, 1f)) {
            val e = scale[5]
            oval(s * 1.15f, 0f, 0.18f * e, listOf(0.25f, 0.4f, 0.14f)[kind[5]] * e, INKS[4])
            val eye = scale[2]
            oval(s * 0.4f, -0.25f, 0.18f * eye, listOf(0.12f, 0.2f, 0.04f)[kind[2]] * eye, INKS[0])
            oval(s * 0.4f, -0.25f, 0.04f * eye, 0.04f * eye, INKS[0])
        }
        val n = scale[3]
        oval(0f, 0.1f * n, listOf(0.14f, 0.24f, 0.08f)[kind[3]] * n, listOf(0.25f, 0.18f, 0.34f)[kind[3]] * n, INKS[3])
        val m = scale[4]
        path.reset()
        path.moveTo(c.x - 0.4f * r * m, c.y + 0.6f * r)
        path.quadraticTo(c.x, c.y + r * (0.6f + listOf(0.35f, -0.25f, 0f)[kind[4]] * m), c.x + 0.4f * r * m, c.y + 0.6f * r)
        neon(path, INKS[1])
        val h = scale[1]
        path.reset()
        val teeth = listOf(7, 13, 3)[kind[1]]
        path.moveTo(c.x - r, c.y - 0.6f * r)
        for (i in 0 until teeth) {
            path.lineTo(c.x - r + 2 * r * (i + 0.5f) / teeth, c.y - r * (1.1f + 0.4f * h))
            path.lineTo(c.x - r + 2 * r * (i + 1f) / teeth, c.y - r * if (i == teeth - 1) 0.6f else 1f)
        }
        neon(path, INKS[2])
    }
    Chips {
        RelaxChip("Случайная физиономия", false, INKS[1]) {
            for (i in 0..5) { scale[i] = 0.5f + Random.nextFloat() * 1.6f; kind[i] = Random.nextInt(3) }
        }
        RelaxChip("сброс", false, INKS[0]) { for (i in 0..5) { scale[i] = 1f; kind[i] = 0 } }
    }
}

@Composable
private fun ColumnScope.PhotoNeon() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<ImageBitmap?>(null) }
    var water by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            source = withContext(Dispatchers.IO) {
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val k = minOf(1f, 720f / maxOf(info.size.width, info.size.height))
                        d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
                    }
                }.getOrNull()
            }
        }
    }
    LaunchedEffect(source, water) {
        val src = source ?: return@LaunchedEffect
        result = withContext(Dispatchers.Default) { if (water) watercolor(src) else edges(src) }.asImageBitmap()
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        result?.let { Image(it, null, Modifier.fillMaxSize()) }
            ?: Text("Выберите фото", style = BodyStyle.copy(color = Color.White))
    }
    Chips {
        RelaxChip("выбрать фото", false, INKS[1]) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        RelaxChip("неон", !water, INKS[0]) { water = false }
        RelaxChip("акварель", water, INKS[2]) { water = true }
    }
}

private fun edges(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    val p = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
    val g = IntArray(w * h) { val c = p[it]; ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10 }
    val out = IntArray(w * h) { 0xFF05070D.toInt() }
    for (y in 1 until h - 1) for (x in 1 until w - 1) {
        val i = y * w + x
        val k = ((abs(g[i + 1] - g[i - 1]) + abs(g[i + w] - g[i - w]) - 14) * 4).coerceIn(0, 255)
        val mix = x * 255 / w
        out[i] = android.graphics.Color.rgb(maxOf(5, k * mix / 255), maxOf(7, k * (255 - mix) / 255), maxOf(13, k))
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

private fun watercolor(src: Bitmap): Bitmap {
    val small = Bitmap.createScaledBitmap(src, (src.width / 5).coerceAtLeast(1), (src.height / 5).coerceAtLeast(1), true)
    val w = small.width
    val h = small.height
    val p = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
    fun step(v: Int) = (v / 48 * 48 + 40).coerceAtMost(255)
    for (i in p.indices) p[i] = android.graphics.Color.rgb(step(p[i] shr 16 and 255), step(p[i] shr 8 and 255), step(p[i] and 255))
    return Bitmap.createScaledBitmap(Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888), src.width, src.height, true)
}
