package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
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
    var styled by remember { mutableStateOf<Pair<Int, Bitmap>?>(null) }
    var amount by remember { mutableFloatStateOf(1f) }
    var applied by remember { mutableFloatStateOf(1f) }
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
        faces = findFaces(context, src)
        faceNote = if (faces.isEmpty()) "Лицо не найдено: нужно фото анфас при хорошем свете" else "Найдено лиц: ${faces.size}"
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
        styled = null
        busy = true
        styled = style to withContext(Dispatchers.Default) { stylize(context, src, style) }
        busy = false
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
    if (menu == 0 && style > 0) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("сила стиля", style = BodyStyle.copy(color = Color.White))
        Slider(
            value = amount, onValueChange = { amount = it }, onValueChangeFinished = { applied = amount },
            valueRange = 0.2f..1f, modifier = Modifier.weight(1f).padding(start = 8.dp)
        )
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
        RelaxChip("сбросить", false, INKS[1]) { style = 0; amount = 1f; applied = 1f; alive = 0; power = 1f; glasses = 0; hat = 0; scarf = 0 }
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
