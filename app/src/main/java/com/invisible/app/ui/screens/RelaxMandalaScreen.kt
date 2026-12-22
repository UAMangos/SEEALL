package com.invisible.app.ui.screens

import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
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
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import kotlin.math.sin
import kotlin.random.Random

private class Ink(val color: Color, val width: Float, val effect: Int) { val pts = ArrayList<Offset>() }

private val MODES = listOf("Живой", "Фото")
private val MOTIONS = listOf("поток", "молния", "спираль", "огонь", "комета", "сияние", "звёздная пыль", "радуга", "пульс", "стоп", "выкл")
private val WIDTHS = listOf(1.2f, 2.5f, 5f, 9f)
private val WIDTH_NAMES = listOf("тонкая", "средняя", "толстая", "жирная")
private val INKS = listOf(Color(0xFF00F3FF), Color(0xFFFF4FD8), Color(0xFF7CFF6B), Color(0xFFFFD54A), Color.White,
    Color(0xFFFF8A2D), Color(0xFFFF3B5C), Color(0xFFB66CFF), Color(0xFF3D7BFF))
private val INK_NAMES = listOf("голубой", "розовый", "зелёный", "жёлтый", "белый", "оранжевый", "красный", "фиолетовый", "синий")
private fun DrawScope.neon(path: Path, color: Color, core: Float, glow: Float = 1f) {
    fun line(w: Float, c: Color) = drawPath(path, c, style = Stroke(w.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
    line(core * 7f, color.copy(alpha = 0.06f * glow))
    line(core * 4.2f, color.copy(alpha = 0.12f * glow))
    line(core * 2.3f, color.copy(alpha = 0.28f * glow))
    line(core, color.copy(alpha = minOf(1f, glow)))
    line(core * 0.35f, Color.White.copy(alpha = 0.6f * minOf(1f, glow)))
}

/** Псевдослучайное число 0..1 без создания объектов. */
private fun noise(i: Int): Float {
    var x = i * 374761393 + 668265263
    x = (x xor (x ushr 13)) * 1274126177
    return ((x xor (x ushr 16)) and 0xFFFF) / 65535f
}

/** Один штрих со своим эффектом; n — номер штриха, t — время в секундах. */
private fun DrawScope.stroke(ink: Ink, n: Int, t: Float, path: Path) {
    val pts = ink.pts
    val last = pts.size - 1
    val d = 1.dp.toPx()
    val w = ink.width
    val effect = ink.effect
    val color = ink.color
    /** Плавная кривая по точкам, сдвинутым поперёк линии на shift(i) пикселей. */
    fun build(shift: (Int) -> Float) {
        path.reset()
        var px = 0f
        var py = 0f
        for (i in 0..last) {
            val a = pts[maxOf(0, i - 1)]
            val b = pts[minOf(last, i + 1)]
            val len = (b - a).getDistance().coerceAtLeast(1f)
            val s = shift(i)
            val x = pts[i].x - (b.y - a.y) / len * s
            val y = pts[i].y + (b.x - a.x) / len * s
            if (i == 0) path.moveTo(x, y) else path.quadraticTo(px, py, (px + x) / 2f, (py + y) / 2f)
            px = x
            py = y
        }
        path.lineTo(px + 0.1f, py)
    }
    /** Точка на линии в дробной позиции: движение без рывков. */
    fun along(pos: Float): Offset {
        val p = pos.coerceIn(0f, last.toFloat())
        val i = p.toInt()
        val a = pts[i]
        return a + (pts[minOf(last, i + 1)] - a) * (p - i)
    }
    fun spot(at: Offset, r: Float, c: Color, a: Float) {
        drawCircle(c.copy(alpha = a * 0.12f), r * 4.5f, at, blendMode = BlendMode.Plus)
        drawCircle(c.copy(alpha = a * 0.3f), r * 2.2f, at, blendMode = BlendMode.Plus)
        drawCircle(c.copy(alpha = a), r, at, blendMode = BlendMode.Plus)
    }
    when (effect) {
        0 -> {
            build { sin(it * 0.22f - t * 3f + n) * 4f * d }
            neon(path, color, w, 0.75f)
            build { sin(it * 0.13f - t * 2f + n + 2f) * 9f * d }
            neon(path, color, w * 0.3f, 0.45f)
            for (k in 0 until 3) {
                val head = (t * 40f + (last + 1) * k / 3f) % (last + 1)
                for (j in 0 until 18) if (head - j >= 0f) spot(along(head - j), w * 1.3f * d * (1f - j / 19f), Color.White, 0.6f * (1f - j / 18f))
            }
        }
        1 -> {
            val time = t * 11f
            val frame = time.toInt()
            val f = (time - frame).let { it * it * (3f - 2f * it) }
            // разряд плавно перетекает из одной формы в другую
            fun jolt(i: Int, seed: Int): Float {
                val a = noise(i * 31 + frame * 7919 + seed)
                val b = noise(i * 31 + (frame + 1) * 7919 + seed)
                return (a + (b - a) * f - 0.5f) * 18f * d
            }
            val flash = 0.75f + 0.25f * sin(t * 23f + n) * sin(t * 7f)
            build { jolt(it, n) }
            neon(path, color, w, flash)
            for (k in 1..2) {
                build { jolt(it, n + 99 * k) * (1.4f + 0.5f * k) }
                drawPath(path, lerp(color, Color.White, 0.6f).copy(alpha = 0.45f / k), style = Stroke(maxOf(1f, w * 0.3f * d)), blendMode = BlendMode.Plus)
            }
            spot(pts[0], (w + 2f) * d, Color.White, 0.6f * flash)
            spot(pts[last], (w + 2f) * d, Color.White, 0.6f * flash)
        }
        2 -> {
            val amp = (9f + w * 1.5f) * d * (1f + 0.2f * sin(t * 1.7f))
            val second = neonColor(t * 0.08f + n * 0.2f)
            for (i in 0..last step 4) {
                val a = pts[maxOf(0, i - 1)]
                val b = pts[minOf(last, i + 1)]
                val len = (b - a).getDistance().coerceAtLeast(1f)
                val phase = i * 0.3f - t * 3.5f
                val off = Offset(-(b.y - a.y) / len, (b.x - a.x) / len) * (sin(phase) * amp)
                val depth = 0.5f + 0.5f * cos(phase)
                drawLine(Color.White.copy(alpha = 0.12f + 0.2f * depth), pts[i] + off, pts[i] - off, d, blendMode = BlendMode.Plus)
                spot(pts[i] + off, (1f + w * 0.5f * depth) * d, color, 0.4f + 0.6f * depth)
                spot(pts[i] - off, (1f + w * 0.5f * (1f - depth)) * d, second, 1f - 0.6f * depth)
            }
            for (side in 0..1) {
                build { sin(it * 0.3f - t * 3.5f + side * 3.1416f) * amp }
                neon(path, if (side == 0) color else second, w * 0.55f, 0.8f)
            }
        }
        3 -> {
            val hot = lerp(color, Color(0xFFFF6A1F), 0.7f)
            build { sin(it * 0.5f - t * 8f) * 1.5f * d }
            neon(path, hot, w, 0.8f + 0.2f * sin(t * 9f + n))
            for (i in 0..last step 2) for (j in 0 until 4) {
                val life = (t * (0.8f + 0.5f * noise(i + j * 57)) + noise(i * 13 + j)) % 1f
                val sway = sin(t * 3f + i * 0.4f + j * 2f) * 10f * d * life
                val at = pts[i] + Offset(sway, -life * life * 30f * d - life * (20f + w * 6f) * d)
                val c = if (life < 0.4f) lerp(Color(0xFFFFF3B0), Color(0xFFFF9A1F), life / 0.4f) else lerp(Color(0xFFFF9A1F), Color(0xFFE01E3C), (life - 0.4f) / 0.6f)
                drawCircle(c.copy(alpha = 0.4f * sin(3.1416f * (0.1f + 0.9f * life))), (w * 1.9f + 3f) * d * (1f - 0.8f * life), at, blendMode = BlendMode.Plus)
            }
        }
        4 -> {
            build { 0f }
            neon(path, color, w * 0.5f, 0.3f)
            val head = (t * 55f + n * 17) % (last + 40)
            for (j in 0 until 40) {
                val pos = head - j
                if (pos < 0f || pos > last) continue
                val k = 1f - j / 40f
                spot(along(pos), (w * 1.6f + 2f) * d * k, lerp(color, Color.White, k * k), k)
                if (j % 4 == 1) {
                    val off = Offset(sin(j * 2.4f + t * 6f), cos(j * 1.7f + t * 5f)) * (j * 0.5f * d)
                    spot(along(pos) + off, 1.3f * d * k, Color.White, k)
                }
            }
        }
        5 -> {
            build { sin(it * 0.1f + t * 1.2f) * 4f * d }
            neon(path, color, w, 0.8f)
            for (layer in 0..1) for (i in layer..last step 2) {
                val wave = 0.5f + 0.5f * sin(i * (0.12f - layer * 0.04f) - t * (1.6f - layer * 0.5f) + n)
                val top = pts[i] + Offset(sin(t * 0.8f + i * 0.08f + layer) * 18f * d, -(30f + (80f + layer * 40f) * wave) * d)
                val hue = lerp(color, neonColor(i * 0.006f + t * 0.06f + n * 0.3f + layer * 0.35f), 0.7f)
                drawLine(Brush.linearGradient(listOf(hue.copy(alpha = 0.26f), Color.Transparent), pts[i], top),
                    pts[i], top, (6f + w - layer * 2f) * d, cap = StrokeCap.Round, blendMode = BlendMode.Plus)
            }
        }
        6 -> {
            build { 0f }
            neon(path, color, w * 0.6f, 0.45f)
            for (i in 0..last step 2) {
                val life = (t * (0.3f + 0.25f * noise(i)) + noise(i * 7 + n)) % 1f
                val angle = noise(i * 3) * 6.28f + t * 0.6f
                val at = pts[i] + Offset(cos(angle), sin(angle)) * (life * (24f + w * 5f) * d)
                val glow = sin(3.1416f * life)
                val r = glow * (1.5f + w * 0.5f) * d
                val c = if (i % 6 == 0) Color.White else color
                spot(at, r * 0.6f, c, glow)
                val arm = r * (2f + 2f * abs(sin(t * 4f + i)))
                drawLine(c.copy(alpha = glow), at - Offset(arm, 0f), at + Offset(arm, 0f), d, cap = StrokeCap.Round, blendMode = BlendMode.Plus)
                drawLine(c.copy(alpha = glow), at - Offset(0f, arm), at + Offset(0f, arm), d, cap = StrokeCap.Round, blendMode = BlendMode.Plus)
            }
        }
        7 -> {
            // переливающийся градиент скользит вдоль рисунка
            val move = (t * 90f) % (320f * d)
            val brush = Brush.linearGradient(
                List(7) { neonColor(it / 6f + n * 0.17f) },
                Offset(move, move), Offset(move + 160f * d, move + 160f * d), androidx.compose.ui.graphics.TileMode.Repeated
            )
            fun band(width: Float, a: Float) = drawPath(path, brush, a, Stroke(width * d, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
            build { sin(it * 0.18f - t * 3.5f) * 6f * d }
            band(w * 5f, 0.14f)
            band(w * 2.4f, 0.3f)
            band(w, 1f)
            build { sin(it * 0.18f - t * 3.5f + 2f) * 13f * d }
            band(w * 0.5f, 0.8f)
        }
        8 -> {
            val beat = (0.5f + 0.5f * sin(t * 3f + n)).let { it * it * it }
            build { 0f }
            for (k in 0..2) {
                val ring = (t * 0.55f + k / 3f + n * 0.13f) % 1f
                drawPath(path, color.copy(alpha = 0.16f * (1f - ring)), style = Stroke((w * 2f + ring * 55f) * d, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
            }
            neon(path, color, w * (1f + 0.7f * beat), 0.6f + 0.4f * beat)
        }
        9 -> { build { 0f }; neon(path, color, w) }
        else -> {
            build { 0f }
            drawPath(path, color, style = Stroke((w * d).coerceAtLeast(d), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun RelaxMandalaScreen(onBack: () -> Unit) {
    var mode by remember { mutableIntStateOf(0) }
    RelaxFrame(title = "", onBack = onBack, accent = INKS[1]) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 80.dp)) {
            Chips { MODES.forEachIndexed { i, n -> RelaxChip(n, i == mode, INKS[0]) { mode = i } } }
            key(mode) {
                if (mode == 0) Board() else PhotoNeon()
            }
        }
    }
}

@Composable
private fun Drop(
    title: String, options: List<String>, selected: Int, color: Color,
    checked: List<Boolean>? = null, swatches: List<Color>? = null, onPick: (Int) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        RelaxChip(if (checked == null) "$title: ${options[selected]} ▾" else "$title ▾", open, color) { open = true }
        // компактное меню в две колонки рядом с кнопкой
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.background(Color(0xFF0B1120))) {
            options.indices.chunked(2).forEach { pair ->
                Row(Modifier.padding(horizontal = 4.dp)) {
                    pair.forEach { i ->
                        val on = checked?.get(i) ?: (i == selected)
                        Row(
                            Modifier.width(116.dp).padding(2.dp).clip(RoundedCornerShape(8.dp))
                                .background(if (on) color.copy(alpha = 0.22f) else Color.Transparent)
                                .clickable {
                                    onPick(i)
                                    if (checked == null) open = false
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (swatches != null) Box(Modifier.size(12.dp).clip(CircleShape).background(swatches[i]))
                            Text(options[i], color = if (on) color else Color.White, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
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
    var width by remember { mutableIntStateOf(1) }
    val path = remember { Path() }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val ink = Ink(color, WIDTHS[width], effect).also { it.pts.add(down.position); lines.add(it) }
                version++
                drag(down.id) {
                    // равный шаг между точками, чтобы эффекты не дрожали
                    if ((it.position - ink.pts.last()).getDistance() > 4.dp.toPx()) { ink.pts.add(it.position); version++ }
                    it.consume()
                }
            }
        }) {
            version
            val t = time.value
            lines.forEachIndexed { n, ink -> stroke(ink, n, t, path) }
        }
        SidePanel {
            Drop("цвет", INK_NAMES, INKS.indexOf(color), color, swatches = INKS.toList()) { color = INKS[it] }
            Drop("толщина", WIDTH_NAMES, width, INKS[3]) { width = it }
            Drop("эффект", MOTIONS, effect, INKS[2]) { effect = it }
            RelaxChip("отменить", false, INKS[0]) { lines.removeLastOrNull(); version++ }
        }
    }
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Рисуйте пальцем. Настройки под кнопкой ⚙.", style = BodyStyle.copy(color = Color.White), modifier = Modifier.weight(1f).padding(end = 12.dp))
        RelaxChip("очистить", false, INKS[1]) { lines.clear(); version++ }
    }
}

@Composable
private fun ColumnScope.PhotoNeon() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var style by remember { mutableIntStateOf(0) }
    var alive by remember { mutableIntStateOf(5) }
    var power by remember { mutableFloatStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var faces by remember { mutableStateOf<List<FaceMap>>(emptyList()) }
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
                        .let { b -> if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false) }
                }.getOrNull()
            }
        }
    }
    LaunchedEffect(source, style) {
        val src = source ?: return@LaunchedEffect
        busy = true
        result = withContext(Dispatchers.Default) { filtered(context, src, STYLE_IDS[style]) }
        busy = false
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val bmp = result
        if (bmp == null) Text("Выберите фото", style = BodyStyle.copy(color = Color.White))
        else PhotoStage(bmp, faces, alive, power, busy, Modifier.fillMaxSize().padding(12.dp))
        SidePanel {
            RelaxChip("выбрать фото", false, INKS[1]) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            Drop("стиль", STYLES, style, INKS[0]) { style = it }
            Drop("оживить", ALIVE, alive, INKS[2]) { alive = it }
        }
    }
    if (faceNote.isNotEmpty()) Text(faceNote, style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))
    if (result != null && alive > 0) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("мягко", style = BodyStyle.copy(color = Color.White))
        Slider(value = power, onValueChange = { power = it }, valueRange = 0.3f..1.8f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        Text("сильно", style = BodyStyle.copy(color = INKS[1]))
    }
    if (result != null && (style != 0 || alive != 0)) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            RelaxChip("отменить все эффекты", false, INKS[1]) { style = 0; alive = 0; power = 1f }
        }
    }
}

private val STYLES = listOf("оригинал", "мульт", "масло", "карандаш", "неон")
private val STYLE_IDS = listOf(0, 9, 10, 3, 1)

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
