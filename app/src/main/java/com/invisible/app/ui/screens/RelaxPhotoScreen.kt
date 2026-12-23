package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import android.content.Context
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.invisible.app.ui.theme.BodyStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
fun RelaxPhotoScreen(onBack: () -> Unit) {
    RelaxFrame(title = "", onBack = onBack, accent = INKS[1]) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 80.dp)) {
            Text(
                "Выберите фото, а затем внизу — стиль, оживление и вещи для примерки.",
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.8f)),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            PhotoNeon()
        }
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
    var menu by remember { mutableIntStateOf(-1) }
    var glasses by remember { mutableIntStateOf(0) }
    var hat by remember { mutableIntStateOf(0) }
    var scarf by remember { mutableIntStateOf(0) }
    var wear by remember { mutableStateOf<Bitmap?>(null) }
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
    LaunchedEffect(source, faces, glasses, hat, scarf) {
        val src = source
        wear = if (src == null) null
        else withContext(Dispatchers.Default) { renderWear(src.width, src.height, faces, glasses, hat, scarf) }
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val bmp = result
        if (bmp == null) Text("Выберите фото", style = BodyStyle.copy(color = Color.White))
        else PhotoStage(bmp, faces, alive, power, busy, wear, Modifier.fillMaxSize().padding(12.dp))
    }
    if (faceNote.isNotEmpty()) Text(faceNote, style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))

    // меню эффектов внизу: ряд вариантов открывается над рядом разделов
    val menus = listOf("стиль" to STYLES, "оживить" to ALIVE, "очки" to GLASSES_NAMES, "шапка" to HAT_NAMES, "шарф" to SCARF_NAMES)
    val chosen = listOf(style, alive, glasses, hat, scarf)
    if (menu >= 0) {
        MenuRow {
            menus[menu].second.forEachIndexed { i, name ->
                RelaxChip(name, i == chosen[menu], INKS[2]) {
                    when (menu) {
                        0 -> style = i
                        1 -> alive = i
                        2 -> glasses = i
                        3 -> hat = i
                        else -> scarf = i
                    }
                    Unit
                }
            }
        }
    }
    if (menu == 1 && alive > 0) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("мягко", style = BodyStyle.copy(color = Color.White))
        Slider(value = power, onValueChange = { power = it }, valueRange = 0.3f..1.8f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        Text("сильно", style = BodyStyle.copy(color = INKS[1]))
    }
    MenuRow {
        RelaxChip("выбрать фото", false, INKS[1]) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        menus.forEachIndexed { i, entry ->
            RelaxChip(entry.first, menu == i, INKS[0]) { menu = if (menu == i) -1 else i }
        }
        RelaxChip("сбросить", false, INKS[1]) { style = 0; alive = 0; power = 1f; glasses = 0; hat = 0; scarf = 0 }
    }
}

@Composable
private fun MenuRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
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
