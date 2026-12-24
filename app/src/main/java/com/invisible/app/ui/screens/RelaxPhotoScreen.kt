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
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.components.Back3DButton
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
    var zone by remember { mutableIntStateOf(0) }
    var mask by remember { mutableStateOf<Pair<Bitmap, FloatArray?>?>(null) }
    var portrait by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf<Uri?>(null) }
    var turns by remember { mutableIntStateOf(0) }
    var crop by remember { mutableIntStateOf(0) }
    var tone by remember { mutableStateOf(Tone()) }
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
    val menu = remember { RelaxMenu() }
    fun choosePhoto(picker: androidx.activity.result.ActivityResultLauncher<PickVisualMediaRequest>) =
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun gif() {
        val ready = result ?: return
        making = true
        val lines = strokes.map { BrushStroke(it.color, ArrayList(it.points)) }
        scope.launch {
            val ok = withContext(Dispatchers.Default) { saveGif(context, ready, faces, alive, power, edge, lines) }
            making = false
            toast(if (ok) "GIF сохранён в Галерею, альбом SEEALL" else "Не удалось создать GIF")
        }
    }
    val panel: @Composable BoxScope.() -> Unit = {
        if (result != null) RightMenu(menu) {
            Group("стиль", if (style > 0) STYLES[style] else "нет", INKS[2]) {
                STYLES.forEachIndexed { i, name -> Item(if (i == 0) "нет" else name, style == i, INKS[2]) { style = i } }
                if (style > 0) {
                    Level("сила стиля", amount, 0.2f..1f) { amount = it; applied = it }
                    listOf("весь кадр", "только фон", "только человек").forEachIndexed { i, name ->
                        Item(name, zone == i, INKS[3]) { zone = i }
                    }
                }
            }
            // «всё вместе» (5) не показываем: оно повторяет остальные
            val moves = if (faces.isEmpty()) listOf(4) else listOf(1, 2, 3, 6, 4)
            Group("движение", if (alive > 0) ALIVE[alive] else "нет", INKS[0]) {
                Item("нет", alive == 0, INKS[0]) { alive = 0 }
                moves.forEach { Item(ALIVE[it], alive == it, INKS[0]) { alive = it } }
                if (alive > 0) Level("сила движения", power, 0.3f..1.8f) { power = it }
            }
            Group("фон", if (portrait) "размытый" else BACKDROPS[backdrop], INKS[3]) {
                BACKDROPS.forEachIndexed { i, name ->
                    Item(name, !portrait && backdrop == i, INKS[3]) {
                        portrait = false
                        if (i == 1) choosePhoto(ownPicker) else backdrop = i
                    }
                }
                Item("размытый (портрет)", portrait, INKS[3]) { portrait = true; backdrop = 0 }
            }
            Group("цвет", "", INKS[1]) {
                Level("яркость", tone.bright, -0.3f..0.3f) { tone = tone.copy(bright = it) }
                Level("контраст", tone.contrast, 0.7f..1.4f) { tone = tone.copy(contrast = it) }
                Level("тепло", tone.warm, -1f..1f) { tone = tone.copy(warm = it) }
                Item("авто", false, INKS[0]) { source?.let { tone = autoTone(it) } }
                Item("как в оригинале", false, INKS[3]) { tone = Tone() }
            }
            Group("кадр", CROPS[crop], INKS[0]) {
                Item("повернуть ⟳", false, INKS[0]) { turns = (turns + 1) % 4 }
                CROPS.forEachIndexed { i, name -> Item(name, crop == i, INKS[0]) { crop = i } }
            }
            Group("кисть и контур", if (brush) "кисть включена" else "", INKS[2]) {
                INK_NAMES.forEachIndexed { i, name ->
                    // рисование доступно на обычном экране, из полного возвращаемся
                    Item(name, brush && ink == INKS[i], INKS[i], dot = true) { ink = INKS[i]; brush = true; full = false }
                }
                if (brush) Item("выключить кисть", false, INKS[3]) { brush = false }
                if (hasLines) {
                    Item("отменить штрих", false, INKS[0]) { strokes.removeLastOrNull(); drawn++ }
                    Item("стереть всё", false, INKS[1]) { strokes.clear(); drawn++ }
                }
                Item("неон-контур", rim, INKS[0]) { rim = !rim }
            }
            Group("сохранить", if (making) "сохраняю…" else "", INKS[1]) {
                Item("сохранить JPG", false, INKS[2]) {
                    if (!busy && !making) export { toast(if (it != null) "Сохранено в Галерею, альбом SEEALL" else "Не удалось сохранить") }
                }
                if (alive > 0 || edge != null || hasLines) Item("сохранить GIF", false, INKS[2]) { if (!busy && !making) gif() }
                Item("поделиться", false, INKS[1]) {
                    if (!busy && !making) export { if (it != null) sharePhoto(context, it) else toast("Не удалось подготовить фото") }
                }
            }
        }
    }
    val shot = result
    val original = source
    if (full && shot != null && original != null) FullPhoto(original, { full = false }, resetAll, panel) { modifier ->
        PhotoStage(shot, faces, alive, power, busy, modifier)
        if (edge != null) NeonRim(edge, modifier)
        if (hasLines) BrushLayer(shot, strokes, drawn, modifier)
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val bmp = result
        if (bmp == null) Text("Выберите фото", style = BodyStyle.copy(color = Color.White))
        else if (!full) {
            PhotoStage(bmp, faces, alive, power, busy, Modifier.fillMaxSize().padding(12.dp))
            if (edge != null) NeonRim(edge, Modifier.fillMaxSize().padding(12.dp))
            // касание по фото открывает весь экран; в режиме кисти касания достаются рисованию
            if (!brush) Box(Modifier.fillMaxSize().padding(12.dp).pointerInput(Unit) { detectTapGestures { full = true } })
            BrushLayer(
                bmp, strokes, drawn, Modifier.fillMaxSize().padding(12.dp),
                onStart = if (brush) { p: Offset -> strokes.add(BrushStroke(ink.toArgb()).also { it.points.add(p) }); drawn++ } else null,
                onPoint = { p -> strokes.lastOrNull()?.points?.add(p); drawn++ }
            )
        }
        panel()
    }
    if (faceNote.isNotEmpty()) Text(faceNote, style = BodyStyle.copy(color = INKS[3]), modifier = Modifier.padding(horizontal = 16.dp))

    // все три кнопки помещаются по ширине экрана, без прокрутки
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BarButton("выбрать фото", INKS[1]) { choosePhoto(picker) }
        if (result != null) {
            BarButton("без эффектов", INKS[3], resetAll)
            BarButton("⛶ весь экран", INKS[0]) { full = true }
        }
    }
}

@Composable
private fun RowScope.BarButton(text: String, accent: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.weight(1f).clip(shape).background(accent.copy(alpha = 0.15f))
            .border(1.dp, accent.copy(alpha = 0.7f), shape).clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, style = BodyStyle.copy(color = Color.White, fontSize = 13.sp), maxLines = 1) }
}

/** Фото на весь экран: щипок — масштаб, касание — скрыть кнопки, долгое нажатие — оригинал. */
@Composable
private fun FullPhoto(
    original: Bitmap, onClose: () -> Unit, onReset: () -> Unit, panel: @Composable BoxScope.() -> Unit,
    photo: @Composable (Modifier) -> Unit
) {
  val topInset = maxOf(WindowInsets.statusBars.asPaddingValues().calculateTopPadding(), 40.dp)
  Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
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
        if (controls) Box(Modifier.fillMaxSize().padding(top = topInset).navigationBarsPadding()) {
            Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { Back3DButton(onClick = onClose, color = INKS[1]) }
            panel()
            Text(
                "без эффектов", color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).clip(RoundedCornerShape(50))
                    .background(Color(0xFFE91E8C)).clickable(onClick = onReset).padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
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
internal fun MenuRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}

private val STYLES = listOf("оригинал", "мульт", "масло", "карандаш", "неон")
