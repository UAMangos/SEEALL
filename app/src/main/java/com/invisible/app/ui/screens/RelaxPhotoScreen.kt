package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import android.graphics.Bitmap
import androidx.compose.ui.draw.clip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.ContentValues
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
                "Выберите фото, а затем под кнопкой ⚙ — стиль, оживление и вещи для примерки.",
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
    var alive by remember { mutableIntStateOf(5) }
    var power by remember { mutableFloatStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    var making by remember { mutableStateOf(false) }
    var faces by remember { mutableStateOf<List<FaceMap>>(emptyList()) }
    var faceNote by remember { mutableStateOf("") }
    var glasses by remember { mutableIntStateOf(0) }
    var hat by remember { mutableIntStateOf(0) }
    var scarf by remember { mutableIntStateOf(0) }
    var wear by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(source) {
        val src = source ?: return@LaunchedEffect
        faces = emptyList()
        faceNote = "Ищу лицо…"
        faces = findFaces(context, src)
        faceNote = if (faces.isEmpty()) "Лицо не найдено: нужно фото анфас при хорошем свете" else "Найдено лиц: ${faces.size}"
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val picked = withContext(Dispatchers.IO) {
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val k = minOf(1f, 1280f / maxOf(info.size.width, info.size.height))
                        d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
                    }
                        .let { b -> if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false) }
                }.getOrNull()
            }
            if (picked != null) {
                faces = emptyList()
                styled = null
                result = picked
                source = picked
            }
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
    LaunchedEffect(styled, faces, applied) {
        val src = source ?: return@LaunchedEffect
        val ready = styled
        if (ready == null) {
            if (result == null || result?.width != src.width || result?.height != src.height) result = src
        } else result = withContext(Dispatchers.Default) { blendStyle(src, ready.second, ready.first, applied, faces) }
    }
    LaunchedEffect(source, faces, glasses, hat, scarf) {
        val src = source
        wear = if (src == null) null
        else withContext(Dispatchers.Default) { renderWear(src.width, src.height, faces, glasses, hat, scarf) }
    }
    var full by remember { mutableStateOf(false) }
    val panel: @Composable BoxScope.() -> Unit = {
        SidePanel {
            Drop("стиль", STYLES, style, INKS[2]) { style = it }
            Drop("оживить", ALIVE, alive, INKS[0]) { alive = it }
            Drop("очки", GLASSES_NAMES, glasses, INKS[3]) { glasses = it }
            Drop("шапка", HAT_NAMES, hat, INKS[1]) { hat = it }
            Drop("шарф", SCARF_NAMES, scarf, INKS[2]) { scarf = it }
        }
    }
    val resetAll: () -> Unit = { style = 0; amount = 1f; applied = 1f; alive = 0; power = 1f; glasses = 0; hat = 0; scarf = 0 }
    val shot = result
    val original = source
    if (full && shot != null && original != null) FullPhoto(original, { full = false }, resetAll, panel) { modifier ->
        PhotoStage(shot, faces, alive, power, busy, wear, modifier)
    }
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val bmp = result
        if (bmp == null) Text("Выберите фото", style = BodyStyle.copy(color = Color.White))
        else if (!full) PhotoStage(bmp, faces, alive, power, busy, wear, Modifier.fillMaxSize().padding(12.dp).clickable { full = true })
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
    MenuRow {
        RelaxChip("выбрать фото", false, INKS[1]) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        if (result != null) RelaxChip("⛶ весь экран", false, INKS[0]) { full = true }
        val ready = result
        if (ready != null) Box {
            var choose by remember { mutableStateOf(false) }
            RelaxChip(if (making) "GIF…" else "сохранить ▾", choose || making, INKS[2]) { if (!busy && !making) choose = true }
            DropdownMenu(expanded = choose, onDismissRequest = { choose = false }) {
                DropdownMenuItem(text = { Text("Фото (JPG)") }, onClick = {
                    choose = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { savePhoto(context, ready, wear) }
                        Toast.makeText(context, if (ok) "Сохранено в Галерею, альбом SEEALL" else "Не удалось сохранить", Toast.LENGTH_SHORT).show()
                    }
                })
                DropdownMenuItem(
                    text = { Text(if (alive > 0) "GIF (анимация)" else "GIF — сначала включите «оживить»") },
                    enabled = alive > 0,
                    onClick = {
                        choose = false
                        making = true
                        scope.launch {
                            val ok = withContext(Dispatchers.Default) { saveGif(context, ready, faces, alive, power, wear) }
                            making = false
                            Toast.makeText(context, if (ok) "GIF сохранён в Галерею, альбом SEEALL" else "Не удалось создать GIF", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
        RelaxChip("сбросить", false, INKS[1], resetAll)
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
private fun saveGif(context: Context, photo: Bitmap, faces: List<FaceMap>, alive: Int, power: Float, wear: Bitmap?): Boolean =
    runCatching {
        val loop = 45
        val fade = 8
        val frames = ArrayList<Bitmap>()
        renderFrames(photo, faces, alive, power, wear, 480, loop + fade, 12.5f) { i, frame ->
            if (i < loop) frames.add(frame.copy(Bitmap.Config.ARGB_8888, true))
            else Canvas(frames[i - loop]).drawBitmap(frame, 0f, 0f, Paint().apply { alpha = 255 - 255 * (i - loop) / fade })
        }
        saveMedia(context, "gif", "image/gif") { writeGif(it, frames, 8) }
    }.getOrDefault(false)

/** Пишет фото вместе с примеркой в Pictures/SEEALL; на Android 10+ разрешения не нужны. */
private fun savePhoto(context: Context, photo: Bitmap, wear: Bitmap?): Boolean {
    val out = photo.copy(Bitmap.Config.ARGB_8888, true)
    if (wear != null) Canvas(out).drawBitmap(wear, null, Rect(0, 0, out.width, out.height), Paint(Paint.FILTER_BITMAP_FLAG))
    return saveMedia(context, "jpg", "image/jpeg") { check(out.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
}

private fun saveMedia(context: Context, ext: String, mime: String, write: (OutputStream) -> Unit): Boolean {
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
    }.onFailure { uri?.let { resolver.delete(it, null, null) } }.isSuccess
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
