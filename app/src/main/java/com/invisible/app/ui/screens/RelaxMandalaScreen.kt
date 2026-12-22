package com.invisible.app.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.lerp
import jp.co.cyberagent.android.gpuimage.GPUImage
import jp.co.cyberagent.android.gpuimage.filter.GPUImageKuwaharaFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageSmoothToonFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageSketchFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageEmbossFilter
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
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

private class Ink(val color: Color) { val pts = ArrayList<Offset>() }

private val MODES = listOf("Живой", "Фото")
private val MOTIONS = listOf("волна", "искры", "огонь", "комета", "радуга", "пульс", "стоит")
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
                if (mode == 0) Board() else PhotoNeon()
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

/** Кнопка сверху сбоку, как в «Планете»: открывает колонку настроек поверх рисунка. */
@Composable
private fun BoxScope.SidePanel(content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RelaxChip(if (open) "✕" else "⚙", open, INKS[0]) { open = !open }
        if (open) Column(
            Modifier.background(Color(0xE60A1122), RoundedCornerShape(16.dp)).heightIn(max = 380.dp)
                .verticalScroll(rememberScrollState()).padding(8.dp),
            horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp), content = content
        )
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
    var effect by remember { mutableIntStateOf(0) }
    val path = remember { Path() }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val ink = Ink(color).also { it.pts.add(down.position); lines.add(it) }
                version++
                drag(down.id) { ink.pts.add(it.position); it.consume(); version++ }
            }
        }) {
            version
            val t = if (effect == 6) 0f else time.value
            val beat = if (effect == 5) 1f + 0.08f * sin(t * 4f) else 1f
            lines.forEachIndexed { n, ink ->
                path.reset()
                ink.pts.forEachIndexed { i, p ->
                    var x = center.x + (p.x - center.x) * beat
                    var y = center.y + (p.y - center.y) * beat
                    if (effect == 0) {
                        x += sin(t * 2f + y * 0.015f + n) * 7.dp.toPx()
                        y += sin(t * 3f + p.x * 0.012f + n) * 5.dp.toPx()
                    }
                    if (i == 0) { path.moveTo(x, y); path.lineTo(x + 0.1f, y) } else path.lineTo(x, y)
                }
                neon(path, if (effect == 4) neonColor(n * 0.17f + t * 0.25f) else ink.color)
                if (effect == 1 || effect == 2) for (i in ink.pts.indices step 4) {
                    val p = ink.pts[i]
                    val life = (t * 0.9f + i * 0.137f) % 1f
                    val away = life * 40.dp.toPx()
                    val at = if (effect == 2) Offset(p.x + sin(i + t * 6f) * 6.dp.toPx(), p.y - away)
                        else Offset(p.x + kotlin.math.cos(i * 2.4f) * away, p.y + sin(i * 2.4f) * away)
                    val spark = if (effect == 2) lerp(Color(0xFFFFE14A), Color(0xFFFF3B1F), life) else Color.White
                    drawCircle(spark.copy(alpha = 1f - life), (1f - life) * 4.dp.toPx() + 1f, at)
                }
                if (effect == 3 && ink.pts.size > 1) {
                    val head = (t * 40f).toInt() % ink.pts.size
                    for (k in 0 until minOf(12, head + 1)) drawCircle(Color.White.copy(alpha = 1f - k / 12f), (7f - k * 0.45f).dp.toPx(), ink.pts[head - k])
                }
            }
        }
        SidePanel {
            Drop("цвет", listOf("голубой", "розовый", "зелёный", "жёлтый", "белый"), INKS.indexOf(color), color) { color = INKS[it] }
            Drop("эффект", MOTIONS, effect, INKS[2]) { effect = it }
            RelaxChip("отменить", false, INKS[0]) { lines.removeLastOrNull(); version++ }
            RelaxChip("очистить", false, INKS[1]) { lines.clear(); version++ }
        }
    }
    Text("Рисуйте пальцем. Настройки под кнопкой ⚙.", style = BodyStyle.copy(color = Color.White), modifier = Modifier.padding(16.dp))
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
                faceNote = if (it.isEmpty()) "Лицо не найдено: нужно фото анфас при хорошем свете" else "Найдено лиц: ${it.size}" + if (it.any { f -> f.points.isEmpty() }) " (часть примерно)" else ""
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
                        .let { b -> if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false) }
                }.getOrNull()
            }
        }
    }
    LaunchedEffect(source, style) {
        val src = source ?: return@LaunchedEffect
        result = withContext(Dispatchers.Default) { filtered(context, src, style) }
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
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
        SidePanel {
            RelaxChip("выбрать фото", false, INKS[1]) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            Drop("стиль", STYLES, style, INKS[0]) { style = it }
            Drop("движение", listOf("стоп", "дышит", "волны", "танец"), motion, INKS[2]) { motion = it }
        if (faces.isNotEmpty()) {
            Drop("характер", CHARACTERS, character, INKS[1]) { character = it; dots = false }
            Drop("эффекты", FACE_FX, 0, INKS[3], fx) { fx[it] = !fx[it]; dots = false }
            RelaxChip("точки", dots, INKS[2]) { dots = !dots; if (dots) { motion = 0; character = 0; for (i in fx.indices) fx[i] = false } }
        }
        }
    }
    if (faceNote.isNotEmpty()) Text(faceNote, style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))
    if (faces.isNotEmpty() && character > 0) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("чуть-чуть", style = BodyStyle.copy(color = Color.White))
        Slider(value = power, onValueChange = { power = it }, valueRange = 0.2f..2f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        Text("беспощадно", style = BodyStyle.copy(color = INKS[1]))
    }
}

private val STYLES = listOf("оригинал", "неон", "акварель", "карандаш", "поп-арт", "мозаика", "сепия", "ч/б", "негатив", "мульт", "масло", "комикс", "эскиз", "рельеф")

private fun filtered(context: Context, src: Bitmap, style: Int): Bitmap {
    // готовые шейдеры библиотеки GPUImage
    if (style >= 10) return runCatching {
        GPUImage(context).apply {
            setFilter(when (style) {
                10 -> GPUImageKuwaharaFilter(5)
                11 -> GPUImageSmoothToonFilter()
                12 -> GPUImageSketchFilter()
                else -> GPUImageEmbossFilter()
            })
        }.getBitmapWithFilterApplied(src)
    }.getOrDefault(src)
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
