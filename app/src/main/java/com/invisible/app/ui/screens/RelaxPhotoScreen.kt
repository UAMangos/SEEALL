package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import android.graphics.Bitmap
import androidx.compose.ui.draw.clip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import java.io.OutputStream
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

@Composable
fun RelaxPhotoScreen(onBack: () -> Unit) {
    RelaxFrame(title = "", onBack = onBack, accent = INKS[1]) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 80.dp)) {
            Text(
                "Выберите фото, затем нажмите «настройки».",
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
    var styled by remember { mutableStateOf<Pair<Int, Bitmap>?>(null) }
    var amount by remember { mutableFloatStateOf(1f) }
    var applied by remember { mutableFloatStateOf(1f) }
    var style by remember { mutableIntStateOf(0) }
    var alive by remember { mutableIntStateOf(0) }
    var power by remember { mutableFloatStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var making by remember { mutableStateOf(false) }
    var faces by remember { mutableStateOf<List<FaceMap>>(emptyList()) }
    var faceNote by remember { mutableStateOf("") }
    var off by remember { mutableStateOf(emptySet<Int>()) }
    var zone by remember { mutableIntStateOf(0) }
    var mask by remember { mutableStateOf<Pair<Bitmap, FloatArray?>?>(null) }
    var portrait by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf<Uri?>(null) }
    var turns by remember { mutableIntStateOf(0) }
    var crop by remember { mutableIntStateOf(0) }
    var tone by remember { mutableStateOf(Tone()) }
    var colors by remember { mutableStateOf(false) }
    var backdrop by remember { mutableIntStateOf(0) }
    var ownUri by remember { mutableStateOf<Uri?>(null) }
    var own by remember { mutableStateOf<Bitmap?>(null) }
    var rim by remember { mutableStateOf(false) }
    var glow by remember { mutableStateOf<Pair<Bitmap, Bitmap>?>(null) }
    val ownPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { ownUri = uri; backdrop = 1; portrait = false }
    }
    LaunchedEffect(ownUri) {
        val uri = ownUri ?: return@LaunchedEffect
        own = withContext(Dispatchers.IO) { runCatching { decodePhoto(context, uri, 1280) }.getOrNull() }
        if (own == null) faceNote = "Не удалось открыть фон"
    }
    LaunchedEffect(mask, rim) {
        val m = mask ?: return@LaunchedEffect
        val values = m.second ?: return@LaunchedEffect
        if (rim && glow?.first !== m.first) {
            glow = m.first to withContext(Dispatchers.Default) { neonRim(values, m.first.width, m.first.height) }
        }
    }
    val edge = if (rim) glow?.takeIf { it.first === source }?.second else null
    val strokes = remember { ArrayList<BrushStroke>() }
    var drawn by remember { mutableIntStateOf(0) }
    var brush by remember { mutableStateOf(false) }
    var ink by remember { mutableStateOf(INKS[0]) }
    // другой снимок, поворот или обрезка: старые линии уже не на своих местах
    LaunchedEffect(origin, turns, crop) { strokes.clear(); drawn++ }
    val hasLines = drawn >= 0 && strokes.isNotEmpty()
    LaunchedEffect(source) {
        val src = source ?: return@LaunchedEffect
        faces = emptyList()
        faceNote = "Ищу лицо…"
        alive = 0
        off = emptySet()
        val seen = lookAtFaces(context, src)
        faces = seen.first
        faceNote = seen.second

    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            turns = 0
            crop = 0
            origin = uri
        }
    }
    LaunchedEffect(origin, turns, crop) {
        val uri = origin ?: return@LaunchedEffect
        val picked = withContext(Dispatchers.IO) {
            runCatching { decodePhoto(context, uri, 1280, turns, crop) }.getOrNull()
        }
        if (picked == null) faceNote = "Не удалось открыть фото"
        else {
            faces = emptyList()
            styled = null
            result = picked
            source = picked
        }
    }
    LaunchedEffect(source, style) {
        val src = source ?: return@LaunchedEffect
        styled = null
        busy = true
        styled = style to withContext(Dispatchers.Default) { stylize(context, src, style) }
        busy = false
        if (style > 0 && styled?.second === src) faceNote = "Стиль не применился, попробуйте другое фото"
    }
    LaunchedEffect(source, zone, portrait, backdrop, rim) {
        val src = source ?: return@LaunchedEffect
        if ((zone > 0 || portrait || backdrop > 0 || rim) && mask?.first !== src) {
            val values = personMask(src)
            mask = src to values
            if (values == null) faceNote = "Не удалось отделить человека от фона"
        }
    }
    LaunchedEffect(styled, faces, applied, zone, mask, portrait, tone, backdrop, own) {
        val src = source ?: return@LaunchedEffect
        val ready = styled
        if (ready == null) {
            if (result == null || result?.width != src.width || result?.height != src.height) result = src
        } else {
            val person = mask?.takeIf { it.first === src }?.second
            result = withContext(Dispatchers.Default) {
                composePhoto(src, src, ready.second, ready.first, applied, faces, zone, person, portrait, tone, backdrop, own)
            }
        }
    }
    var full by remember { mutableStateOf(false) }
    var frames by remember { mutableStateOf(true) }
    val chosen = remember(faces, off) { faces.filterIndexed { i, _ -> i !in off } }
    val panel: @Composable BoxScope.() -> Unit = {
        SidePanel {
            Section("стиль", STYLES.drop(1), style - 1, INKS[2]) { style = if (style == it + 1) 0 else it + 1 }
            if (style > 0) Section("где стиль", listOf("весь кадр", "только фон", "только человек"), zone, INKS[3]) { zone = it }
            // номера движений; «всё вместе» (5) убрано, оно повторяло остальные
            val moves = if (faces.isEmpty()) listOf(4) else listOf(1, 2, 3, 6, 4)
            Section("движение", moves.map { ALIVE[it] }, moves.indexOf(alive), INKS[0]) { alive = if (alive == moves[it]) 0 else moves[it] }
        }
    }
    val resetAll: () -> Unit = { style = 0; amount = 1f; applied = 1f; alive = 0; power = 1f; zone = 0; portrait = false; tone = Tone(); backdrop = 0; rim = false; brush = false; strokes.clear(); drawn++ }
    // крупный снимок для «сохранить» и «поделиться»
    fun export(then: (Uri?) -> Unit) {
        val uri = origin ?: return
        val src = source ?: return
        val shown = result ?: return
        val layer = styled
        val person = mask?.takeIf { it.first === src }?.second
        val line = edge
        val lines = strokes.map { BrushStroke(it.color, ArrayList(it.points)) }
        making = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                // если памяти на крупную копию не хватит, берём то, что на экране
                val big = runCatching {
                    val wall = if (backdrop == 1) ownUri?.let { decodePhoto(context, it, 4096) } else null
                    composePhoto(
                        decodePhoto(context, uri, 4096, turns, crop), src, layer?.second, layer?.first ?: 0,
                        applied, faces, zone, person, portrait, tone, backdrop, wall
                    )
                }.getOrNull()
                var ready = big ?: shown
                if (line != null) {
                    ready = ready.copy(Bitmap.Config.ARGB_8888, true)
                    stampRim(ready, line, 1f)
                }
                if (lines.isNotEmpty()) {
                    if (!ready.isMutable) ready = ready.copy(Bitmap.Config.ARGB_8888, true)
                    stampStrokes(ready, lines)
                }
                savePhoto(context, ready)
            }
            making = false
            then(saved)
        }
    }
    val shot = result
    val original = source
    if (full && shot != null && original != null) FullPhoto(original, { full = false }, resetAll, panel) { modifier ->
        PhotoStage(shot, chosen, alive, power, busy, modifier)
        if (edge != null) NeonRim(edge, modifier)
        if (hasLines) BrushLayer(shot, strokes, drawn, modifier)
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val bmp = result
        if (bmp == null) Text("Выберите фото", style = BodyStyle.copy(color = Color.White))
        else if (!full) {
            PhotoStage(bmp, chosen, alive, power, busy, Modifier.fillMaxSize().padding(12.dp))
            if (edge != null) NeonRim(edge, Modifier.fillMaxSize().padding(12.dp))
            // в режиме кисти касания достаются рисованию, а не рамкам лиц
            if (!brush) FaceFrames(bmp, faces, off, frames, { off = if (it in off) off - it else off + it }, { full = true }, Modifier.fillMaxSize().padding(12.dp))
            BrushLayer(
                bmp, strokes, drawn, Modifier.fillMaxSize().padding(12.dp),
                onStart = if (brush) { p: Offset -> strokes.add(BrushStroke(ink.toArgb()).also { it.points.add(p) }); drawn++ } else null,
                onPoint = { p -> strokes.lastOrNull()?.points?.add(p); drawn++ }
            )
        }
        panel()
    }
    if (faceNote.isNotEmpty()) Text(faceNote, style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))

    if (style > 0) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("сила стиля", style = BodyStyle.copy(color = Color.White))
        Slider(
            value = amount, onValueChange = { amount = it }, onValueChangeFinished = { applied = amount },
            valueRange = 0.2f..1f, modifier = Modifier.weight(1f).padding(start = 8.dp)
        )
    }
    if (alive > 0) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("мягко", style = BodyStyle.copy(color = Color.White))
        Slider(value = power, onValueChange = { power = it }, valueRange = 0.3f..1.8f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        Text("сильно", style = BodyStyle.copy(color = INKS[1]))
    }
    if (colors && result != null) Column(Modifier.padding(horizontal = 16.dp)) {
        ToneSlider("яркость", tone.bright, -0.3f..0.3f) { tone = tone.copy(bright = it) }
        ToneSlider("контраст", tone.contrast, 0.7f..1.4f) { tone = tone.copy(contrast = it) }
        ToneSlider("тепло", tone.warm, -1f..1f) { tone = tone.copy(warm = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RelaxChip("авто", false, INKS[0]) { source?.let { tone = autoTone(it) } }
            RelaxChip("сброс цвета", false, INKS[3]) { tone = Tone() }
        }
    }
    if (brush && result != null) MenuRow {
        INKS.forEach { c -> RelaxChip(if (c == ink) "◉" else "●", c == ink, c) { ink = c } }
        RelaxChip("отменить", false, INKS[0]) { strokes.removeLastOrNull(); drawn++ }
        RelaxChip("стереть", false, INKS[1]) { strokes.clear(); drawn++ }
    }
    MenuRow {
        RelaxChip("выбрать фото", false, INKS[1]) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (result != null) RelaxChip("⛶ весь экран", false, INKS[0]) { full = true }
        val ready = result
        if (ready != null) Box {
            var choose by remember { mutableStateOf(false) }
            RelaxChip(if (making) "сохраняю…" else "сохранить ▾", choose || making, INKS[2]) { if (!busy && !making) choose = true }
            DropdownMenu(expanded = choose, onDismissRequest = { choose = false }) {
                DropdownMenuItem(text = { Text("Фото (JPG)") }, onClick = {
                    choose = false
                    export { uri ->
                        Toast.makeText(context, if (uri != null) "Сохранено в Галерею, альбом SEEALL" else "Не удалось сохранить", Toast.LENGTH_SHORT).show()
                    }
                })
                DropdownMenuItem(
                    text = { Text(if (alive > 0 || edge != null || hasLines) "GIF (анимация)" else "GIF — включите движение, контур или кисть") },
                    enabled = alive > 0 || edge != null || hasLines,
                    onClick = {
                        choose = false
                        making = true
                        val lines = strokes.map { BrushStroke(it.color, ArrayList(it.points)) }
                        scope.launch {
                            val ok = withContext(Dispatchers.Default) { saveGif(context, ready, chosen, alive, power, edge, lines) }
                            making = false
                            Toast.makeText(context, if (ok) "GIF сохранён в Галерею, альбом SEEALL" else "Не удалось создать GIF", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
        if (result != null) {
            RelaxChip("поделиться", false, INKS[1]) {
                if (!busy && !making) export { uri ->
                    if (uri != null) sharePhoto(context, uri)
                    else Toast.makeText(context, "Не удалось подготовить фото", Toast.LENGTH_SHORT).show()
                }
            }
            RelaxChip("⟳ поворот", false, INKS[0]) { turns = (turns + 1) % 4 }
            RelaxChip("обрезка: " + CROPS[crop], crop > 0, INKS[3]) { crop = (crop + 1) % CROPS.size }
            RelaxChip("цвет", colors, INKS[1]) { colors = !colors }
        }
        if (result != null) RelaxChip("портрет", portrait, INKS[2]) { portrait = !portrait; if (portrait) backdrop = 0 }
        if (result != null) Box {
            var choose by remember { mutableStateOf(false) }
            RelaxChip("фон: " + BACKDROPS[backdrop] + " ▾", choose || backdrop > 0, INKS[3]) { choose = true }
            DropdownMenu(expanded = choose, onDismissRequest = { choose = false }) {
                BACKDROPS.forEachIndexed { i, name ->
                    DropdownMenuItem(text = { Text(name) }, onClick = {
                        choose = false
                        if (i == 1) ownPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        else { backdrop = i; if (i > 0) portrait = false }
                    })
                }
            }
        }
        if (result != null) RelaxChip("неон-контур", rim, INKS[0]) { rim = !rim }
        if (result != null) RelaxChip("✎ кисть", brush, INKS[1]) { brush = !brush }
        if (faces.isNotEmpty()) RelaxChip("рамки", frames, INKS[0]) { frames = !frames }
        RelaxChip("выкл. эффекты", false, INKS[3], resetAll)
    }
}

/** Фото на весь экран: щипок — масштаб, касание — скрыть кнопки, долгое нажатие — оригинал. */
@Composable
private fun FullPhoto(
    original: Bitmap, onClose: () -> Unit, onReset: () -> Unit, panel: @Composable BoxScope.() -> Unit,
    photo: @Composable (Modifier) -> Unit
) = Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    var scale by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var controls by remember { mutableStateOf(true) }
    var compare by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        val mx = size.width * (scale - 1f) / 2f
                        val my = size.height * (scale - 1f) / 2f
                        val next = shift + pan
                        shift = Offset(next.x.coerceIn(-mx, mx), next.y.coerceIn(-my, my))
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { controls = !controls },
                        onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; shift = Offset.Zero },
                        onLongPress = { compare = true },
                        onPress = { tryAwaitRelease(); compare = false }
                    )
                }
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = shift.x; translationY = shift.y }
        ) {
            photo(Modifier.fillMaxSize())
            if (compare) Image(
                original.asImageBitmap(), "оригинал",
                Modifier.fillMaxSize().background(Color.Black), contentScale = ContentScale.Fit
            )
        }
        if (controls) Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { RelaxChip("← Назад", false, INKS[1], onClose) }
            panel()
            Text(
                "выкл. эффекты", color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).clip(RoundedCornerShape(50))
                    .background(Color(0xFFE91E8C)).clickable(onClick = onReset).padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

/** 3,6 с при 12,5 к/с; начало плавно смешано с продолжением, чтобы петля не дёргалась. */
private fun saveGif(context: Context, photo: Bitmap, faces: List<FaceMap>, alive: Int, power: Float, rim: Bitmap?, lines: List<BrushStroke>): Boolean =
    runCatching {
        val loop = 45
        val fade = 8
        val frames = ArrayList<Bitmap>()
        renderFrames(photo, faces, alive, power, 480, loop + fade, 12.5f) { i, frame ->
            if (i < loop) frames.add(frame.copy(Bitmap.Config.ARGB_8888, true))
            else Canvas(frames[i - loop]).drawBitmap(frame, 0f, 0f, Paint().apply { alpha = 255 - 255 * (i - loop) / fade })
        }
        // контур кладём после склейки петли, 4 удара на 3,6 с
        if (rim != null) frames.forEachIndexed { i, frame ->
            stampRim(frame, rim, 0.45f + 0.55f * (1f - (i * 4f / loop) % 1f))
        }
        // линии «рисуются» первые 60% петли, потом держатся целиком
        if (lines.isNotEmpty()) frames.forEachIndexed { i, frame -> stampStrokes(frame, lines, minOf(1f, (i + 1) / (loop * 0.6f))) }
        saveMedia(context, "gif", "image/gif") { writeGif(it, frames, 8) } != null
    }.getOrDefault(false)

/** Пишет фото в Pictures/SEEALL; на Android 10+ разрешения не нужны. */
private fun savePhoto(context: Context, photo: Bitmap): Uri? {
    val out = photo.copy(Bitmap.Config.ARGB_8888, true)
    return saveMedia(context, "jpg", "image/jpeg") { check(out.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
}

private fun saveMedia(context: Context, ext: String, mime: String, write: (OutputStream) -> Unit): Uri? {
    val resolver = context.contentResolver
    var uri: Uri? = null
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "SEEALL_${System.currentTimeMillis()}.$ext")
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SEEALL")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        uri = target
        resolver.openOutputStream(target)!!.buffered().use(write)
        resolver.update(target, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        target
    }.onFailure { uri?.let { resolver.delete(it, null, null) } }.getOrNull()
}

private fun sharePhoto(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Поделиться фото"))
}

@Composable
private fun ToneSlider(name: String, value: Float, range: ClosedFloatingPointRange<Float>, onDone: (Float) -> Unit) {
    var live by remember(value) { mutableFloatStateOf(value) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = BodyStyle.copy(color = Color.White), modifier = Modifier.width(96.dp))
        Slider(value = live, onValueChange = { live = it }, onValueChangeFinished = { onDone(live) },
            valueRange = range, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun MenuRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

private val STYLES = listOf("оригинал", "мульт", "масло", "карандаш", "неон")
