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
import androidx.compose.material3.Slider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.graphics.nativeCanvas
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

private val MODES = listOf("Шарж", "Живой", "Фото")
private val INKS = listOf(Color(0xFF00F3FF), Color(0xFFFF4FD8), Color(0xFF7CFF6B), Color(0xFFFFD54A), Color.White)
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
                    0 -> Caricature()
                    1 -> Board()
                    else -> PhotoNeon()
                }
            }
        }
    }
}

@Composable
private fun Drop(title: String, options: List<String>, selected: Int, color: Color, checked: List<Boolean>? = null, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        RelaxChip(if (checked == null) "$title: ${options[selected]} ▾" else "$title ▾", open, color) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, n ->
                val on = checked?.get(i) ?: (i == selected)
                DropdownMenuItem(text = { Text(if (on) "✓ $n" else n) }, onClick = { onPick(i); if (checked == null) open = false })
            }
        }
    }
}

@Composable
private fun Chips(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
private fun ColumnScope.Board() {
    val time = rememberRelaxTime()
    val lines = remember { ArrayList<Ink>() }
    var version by remember { mutableIntStateOf(0) }
    var color by remember { mutableStateOf(INKS[0]) }
    var alive by remember { mutableStateOf(true) }
    val path = remember { Path() }
    Canvas(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val ink = Ink(color).also { it.pts.add(down.position); lines.add(it) }
            version++
            drag(down.id) { ink.pts.add(it.position); it.consume(); version++ }
        }
    }) {
        version
        val t = if (alive) time.value else 0f
        lines.forEachIndexed { n, ink ->
            path.reset()
            ink.pts.forEachIndexed { i, p ->
                var x = p.x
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
    Text("Рисуйте пальцем — линии оживают.", style = BodyStyle.copy(color = Color.White), modifier = Modifier.padding(horizontal = 16.dp))
    Chips {
        Drop("цвет", listOf("голубой", "розовый", "зелёный", "жёлтый", "белый"), INKS.indexOf(color), color) { color = INKS[it] }
        Drop("движение", listOf("стоит", "живое"), if (alive) 1 else 0, INKS[2]) { alive = it == 1 }
        RelaxChip("отменить", false, INKS[0]) { lines.removeLastOrNull(); version++ }
        RelaxChip("очистить", false, INKS[1]) { lines.clear(); version++ }
    }
}

private val SKINS = listOf(Color(0xFFF2C6A0), Color(0xFFFFDCC2), Color(0xFFD99A6C), Color(0xFF9C6644))
private val HAIRS = listOf(Color(0xFF2B1B12), Color(0xFF7A4A21), Color(0xFFE3B04B), Color(0xFFB8452A), Color(0xFFC9CCD1))
private val PARTS = listOf("лицо", "кожа", "причёска", "цвет волос", "глаза", "брови", "нос", "рот", "уши", "очки", "усы/борода")
private val VARIANTS = listOf(
    "овальное,узкое,квадратное,острое", "светлая,бледная,загорелая,тёмная", "кок,длинная,ёжик,кудри,боб,лысина",
    "тёмный,каштан,блонд,рыжий,седой", "карие,большие,прищур,голубые", "дугой,ровные,хмурые",
    "обычный,картошка,тонкий,красный", "улыбка,грусть,ровный,хохот", "обычные,большие,маленькие",
    "нет,круглые,квадратные", "нет,усы,борода,всё сразу"
).map { it.split(",") }
private val COUNTS = listOf(4, 4, 6, 5, 4, 3, 4, 4, 3, 3, 4)
// что растягивается пальцем: глаза, нос, рот, уши, подбородок
private val DRAG = listOf(4 to Offset(0.4f, -0.2f), 4 to Offset(-0.4f, -0.2f), 6 to Offset(0f, 0.2f), 7 to Offset(0f, 0.65f), 8 to Offset(1.1f, 0f), 8 to Offset(-1.1f, 0f), 0 to Offset(0f, 1.25f))

@Composable
private fun ColumnScope.Caricature() {
    val grow = remember { mutableStateListOf(*Array(11) { 1f }) }
    val kind = remember { mutableStateListOf(*Array(11) { 0 }) }
    val path = remember { Path() }
    Text("Тяни глаза, нос, рот, уши или подбородок. Кнопки меняют детали.",
        style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))
    Canvas(Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val r = minOf(size.width * 0.3f, size.height * 0.3f)
            val c = Offset(size.width / 2f, size.height / 2f)
            val part = DRAG.minBy { (c + it.second * r - down.position).getDistance() }.first
            drag(down.id) {
                val d = it.positionChange()
                grow[part] = (grow[part] + (d.x + abs(d.y) * if (d.y > 0) 1f else -1f) / r).coerceIn(0.5f, 2.8f)
                it.consume()
            }
        }
    }) {
        val r = minOf(size.width * 0.3f, size.height * 0.3f)
        fun at(x: Float, y: Float) = Offset(center.x + x * r, center.y + y * r)
        val skin = SKINS[kind[1]]
        val dark = androidx.compose.ui.graphics.lerp(skin, Color.Black, 0.3f)
        val hair = HAIRS[kind[3]]
        fun oval(x: Float, y: Float, w: Float, h: Float, color: Color) =
            drawOval(color, at(x - w, y - h), Size(2 * w * r, 2 * h * r))
        fun curve(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, color: Color, width: Float) {
            path.reset()
            val a = at(x0, y0); val b = at(cx, cy); val e = at(x1, y1)
            path.moveTo(a.x, a.y); path.quadraticTo(b.x, b.y, e.x, e.y)
            drawPath(path, color, style = Stroke(width * r, cap = StrokeCap.Round))
        }
        val st = kind[2]
        if (st == 1) oval(0f, 0.1f, 1.3f, 1.55f, hair)
        if (st == 4) oval(0f, -0.7f, 1.35f, 0.9f, hair)
        for (s in listOf(-1f, 1f)) {
            val g = grow[8]
            val h = listOf(0.25f, 0.34f, 0.18f)[kind[8]] * g
            oval(s * (0.95f + 0.1f * g), 0f, 0.18f * g, h, skin)
            oval(s * (0.95f + 0.1f * g), 0f, 0.08f * g, h * 0.55f, dark)
        }
        drawRect(dark, at(-0.35f, 0.8f), Size(0.7f * r, 0.8f * r))
        val wide = listOf(1f, 0.85f, 1.05f, 1.15f)[kind[0]]
        val chin = 1.15f * grow[0] * if (kind[0] == 1) 1.15f else 1f
        val jaw = listOf(0.8f, 0.6f, 1f, 0.35f)[kind[0]]
        path.reset()
        path.moveTo(at(-wide, -0.3f).x, at(-wide, -0.3f).y)
        fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            val a = at(x1, y1); val b = at(x2, y2); val e = at(x3, y3)
            path.cubicTo(a.x, a.y, b.x, b.y, e.x, e.y)
        }
        cubic(-wide, -1.35f, wide, -1.35f, wide, -0.3f)
        cubic(wide, 0.6f, wide * jaw, chin, 0f, chin)
        cubic(-wide * jaw, chin, -wide, 0.6f, -wide, -0.3f)
        drawPath(path, androidx.compose.ui.graphics.Brush.radialGradient(
            listOf(androidx.compose.ui.graphics.lerp(skin, Color.White, 0.25f), skin, dark), at(-0.25f, -0.3f), r * 1.9f))
        for (s in listOf(-1f, 1f)) {
            oval(s * 0.62f, 0.3f, 0.2f, 0.12f, Color(0x33FF4060))
            val g = grow[4]
            val eh = listOf(0.12f, 0.19f, 0.06f, 0.14f)[kind[4]] * g
            oval(s * 0.4f, -0.2f, 0.21f * g, eh, Color.White)
            oval(s * 0.4f, -0.2f, 0.09f * g, minOf(0.09f * g, eh), if (kind[4] == 3) Color(0xFF3A7BD5) else Color(0xFF5B3A1E))
            oval(s * 0.4f, -0.2f, 0.045f * g, minOf(0.045f * g, eh), Color.Black)
            oval(s * 0.4f - 0.03f, -0.23f, 0.018f * g, 0.018f * g, Color.White)
            curve(s * 0.18f, -0.2f - eh - 0.08f, s * 0.4f, -0.2f - eh - listOf(0.22f, 0.1f, 0.02f)[kind[5]],
                s * 0.66f, -0.2f - eh - listOf(0.06f, 0.1f, 0.22f)[kind[5]], hair, listOf(0.06f, 0.11f, 0.08f)[kind[5]])
        }
        val n = grow[6]
        val nw = listOf(0.15f, 0.24f, 0.1f, 0.2f)[kind[6]] * n
        curve(-0.05f, -0.15f, -0.1f - nw * 0.4f, 0.15f * n, -nw * 0.6f, 0.22f * n, dark, 0.035f)
        oval(0f, 0.22f * n, nw, listOf(0.13f, 0.16f, 0.1f, 0.22f)[kind[6]] * n, androidx.compose.ui.graphics.lerp(skin, Color(0xFFE05A50), if (kind[6] == 3) 0.45f else 0.15f))
        for (s in listOf(-1f, 1f)) oval(s * nw * 0.45f, 0.27f * n, 0.035f * n, 0.022f * n, dark)
        val m = grow[7]
        val bend = listOf(0.3f, -0.2f, 0.02f, 0.55f)[kind[7]] * m
        val lips = Color(0xFFB0353F)
        if (kind[7] == 3) {
            curve(-0.4f * m, 0.62f, 0f, 0.62f + bend, 0.4f * m, 0.62f, Color(0xFF4A0E14), 0.14f)
            curve(-0.3f * m, 0.64f, 0f, 0.68f, 0.3f * m, 0.64f, Color.White, 0.08f)
        } else curve(-0.4f * m, 0.65f, 0f, 0.65f + bend, 0.4f * m, 0.65f, lips, 0.08f)
        if (kind[10] == 2 || kind[10] == 3) curve(-wide * 0.6f, 0.75f, 0f, chin + 0.7f, wide * 0.6f, 0.75f, hair, 0.28f)
        if (kind[10] == 1 || kind[10] == 3) for (s in listOf(-1f, 1f)) curve(0f, 0.47f, s * 0.3f, 0.38f, s * 0.55f, 0.58f, hair, 0.11f)
        if (kind[9] > 0) {
            for (s in listOf(-1f, 1f)) {
                if (kind[9] == 1) drawCircle(Color(0xFF1B1F2A), 0.31f * r, at(s * 0.4f, -0.2f), style = Stroke(0.045f * r))
                else drawRect(Color(0xFF1B1F2A), at(s * 0.4f - 0.3f, -0.42f), Size(0.6f * r, 0.44f * r), style = Stroke(0.055f * r))
            }
            curve(-0.1f, -0.24f, 0f, -0.3f, 0.1f, -0.24f, Color(0xFF1B1F2A), 0.045f)
        }
        when (st) {
            0, 1 -> curve(-wide * 0.95f, -0.45f, 0.1f, -1.65f, wide * 0.95f, -0.45f, hair, 0.34f)
            2 -> { for (i in 0..8) { path.reset(); val x = -0.9f + i * 0.225f; curve(x, -0.8f, x * 1.2f, -1.2f, x * 1.35f, -1.45f - (i % 2) * 0.2f, hair, 0.14f) } }
            3 -> { for (i in 0..10) oval(-0.95f + i * 0.19f, -0.85f - 0.35f * sin(i * 0.314f), 0.22f, 0.22f, hair) }
            4 -> curve(-wide * 0.9f, -0.55f, 0f, -1.3f, wide * 0.9f, -0.55f, hair, 0.22f)
            else -> curve(-0.5f, -0.95f, 0.1f, -1.3f, 0.3f, -0.95f, hair, 0.03f)
        }
    }
    Chips {
        RelaxChip("Случайная", false, INKS[1]) {
            for (i in 0..10) { kind[i] = Random.nextInt(COUNTS[i]); grow[i] = 0.75f + Random.nextFloat() * 0.8f }
        }
        RelaxChip("сброс", false, INKS[0]) { for (i in 0..10) { grow[i] = 1f; kind[i] = 0 } }
    }
    Chips { for (i in 0..5) Drop(PARTS[i], VARIANTS[i], kind[i], INKS[2]) { kind[i] = it } }
    Chips { for (i in 6..10) Drop(PARTS[i], VARIANTS[i], kind[i], INKS[0]) { kind[i] = it } }
}

@Composable
private fun ColumnScope.PhotoNeon() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val time = rememberRelaxTime()
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var style by remember { mutableIntStateOf(0) }
    var motion by remember { mutableIntStateOf(0) }
    var character by remember { mutableIntStateOf(1) }
    var power by remember { mutableFloatStateOf(1f) }
    val verts = remember { FloatArray(61 * 61 * 2) }
    val point = remember { FloatArray(2) }
    val fx = remember { mutableStateListOf(*Array(FACE_FX.size) { false }) }
    var faces by remember { mutableStateOf<List<FaceMap>>(emptyList()) }
    var dots by remember { mutableStateOf(false) }
    var faceNote by remember { mutableStateOf("") }
    LaunchedEffect(source) {
        val src = source ?: return@LaunchedEffect
        faces = emptyList()
        faceNote = "Ищу лицо…"
        findFaces(src) {
            if (source === src) {
                faces = it.toList()
                faceNote = if (it.isEmpty()) "Лицо не найдено: нужно фото анфас при хорошем свете" else "Найдено лиц: ${it.size}"
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            source = withContext(Dispatchers.IO) {
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val k = minOf(1f, 1280f / maxOf(info.size.width, info.size.height))
                        d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
                    }
                }.getOrNull()
            }
        }
    }
    LaunchedEffect(source, style) {
        val src = source ?: return@LaunchedEffect
        result = withContext(Dispatchers.Default) { filtered(src, style) }
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val bmp = result
        if (bmp == null) Text("Выберите фото", style = BodyStyle.copy(color = Color.White))
        else Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            val t = if (motion > 0 || fx[4] || fx[5]) time.value else 0f
            val found = faces
            val shapes = found.map { it.traits(character) }
            val k = minOf(size.width / bmp.width, size.height / bmp.height)
            val w = bmp.width * k
            val h = bmp.height * k
            val zoom = if (motion == 1) 1f + 0.025f * sin(t * 1.6f) else 1f
            var i = 0
            for (gy in 0..60) for (gx in 0..60) {
                val u = gx / 60f
                val v = gy / 60f
                point[0] = u * bmp.width
                point[1] = v * bmp.height
                for (n in found.indices) found[n].warp(point, fx, t, shapes[n], power)
                val edge = sin(u * 3.1416f) * sin(v * 3.1416f)
                var x = center.x + (point[0] / bmp.width - 0.5f) * w * zoom
                var y = center.y + (point[1] / bmp.height - 0.5f) * h * zoom
                if (motion == 1) x += sin(t * 1.1f + v * 3f) * w * 0.012f * edge
                if (motion == 2) { x += sin(t * 3f + v * 14f) * w * 0.02f * edge; y += sin(t * 2.4f + u * 12f) * h * 0.015f * edge }
                if (motion == 3) { x += sin(t * 9f + v * 5f) * w * 0.035f * edge; y -= abs(sin(t * 4f)) * h * 0.04f * edge }
                verts[i++] = x
                verts[i++] = y
            }
            drawContext.canvas.nativeCanvas.drawBitmapMesh(bmp, 60, 60, verts, 0, null, 0, null)
            // точки показываются на неискажённом фото, поэтому только при выключенных эффектах
            if (dots && motion == 0 && character == 0 && fx.none { it }) for (f in found) for (p in f.points)
                drawCircle(INKS[2], 2.dp.toPx(), Offset(center.x + (p.x / bmp.width - 0.5f) * w, center.y + (p.y / bmp.height - 0.5f) * h))
        }
    }
    if (faceNote.isNotEmpty()) Text(faceNote, style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))
    if (faces.isNotEmpty() && character > 0) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("чуть-чуть", style = BodyStyle.copy(color = Color.White))
        Slider(value = power, onValueChange = { power = it }, valueRange = 0.2f..2f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        Text("беспощадно", style = BodyStyle.copy(color = INKS[1]))
    }
    Chips {
        RelaxChip("выбрать фото", false, INKS[1]) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        Drop("стиль", STYLES, style, INKS[0]) { style = it }
        Drop("движение", listOf("стоп", "дышит", "волны", "танец"), motion, INKS[2]) { motion = it }
    }
    if (faces.isNotEmpty()) Chips {
        Drop("шарж", CHARACTERS, character, INKS[1]) { character = it; dots = false }
        Drop("эффекты", FACE_FX, 0, INKS[3], fx) { fx[it] = !fx[it]; dots = false }
        RelaxChip("точки", dots, INKS[2]) { dots = !dots; if (dots) { motion = 0; character = 0; for (i in fx.indices) fx[i] = false } }
    }
}

private val STYLES = listOf("оригинал", "неон", "акварель", "карандаш", "поп-арт", "мозаика", "сепия", "ч/б", "негатив", "мульт")

private fun filtered(src: Bitmap, style: Int): Bitmap {
    if (style == 0) return src
    if (style == 1) return edges(src)
    if (style == 2) return watercolor(src)
    if (style == 9) return cartoon(src)
    val w = src.width
    val h = src.height
    val p = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
    val g = IntArray(w * h) { val c = p[it]; ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10 }
    val pop = intArrayOf(0xFF24115A.toInt(), 0xFFE0218A.toInt(), 0xFFFF9F1C.toInt(), 0xFFFFF275.toInt())
    val out = IntArray(w * h) { i ->
        val v = g[i]
        when (style) {
            3 -> {
                val e = if (i % w < w - 1 && i < w * (h - 1)) abs(v - g[i + 1]) + abs(v - g[i + w]) else 0
                val k = (255 - e * 7 - (255 - v) / 5).coerceIn(30, 255)
                android.graphics.Color.rgb(k, k, k)
            }
            4 -> pop[v / 64]
            5 -> p[(i / w / 12 * 12) * w + i % w / 12 * 12]
            6 -> android.graphics.Color.rgb(minOf(255, v + 40), minOf(255, v + 15), maxOf(0, v - 25))
            7 -> android.graphics.Color.rgb(v, v, v)
            else -> p[i] xor 0x00FFFFFF
        }
    }
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

/** Плоские цвета плюс тёмный контур. */
private fun cartoon(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    fun pixels(b: Bitmap) = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
    val soft = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(src, (w / 4).coerceAtLeast(1), (h / 4).coerceAtLeast(1), true), w, h, true)
    val p = pixels(soft)
    val g = pixels(src).let { o -> IntArray(w * h) { val c = o[it]; ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10 } }
    fun flat(v: Int) = (v / 56 * 56 + 36).coerceAtMost(255)
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        val line = x in 2 until w - 2 && y in 2 until h - 2 && abs(g[i + 2] - g[i - 2]) + abs(g[i + 2 * w] - g[i - 2 * w]) > 70
        p[i] = if (line) 0xFF1A1210.toInt()
        else android.graphics.Color.rgb(flat(p[i] shr 16 and 255), flat(p[i] shr 8 and 255), flat(p[i] and 255))
    }
    return Bitmap.createBitmap(p, w, h, Bitmap.Config.ARGB_8888)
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
