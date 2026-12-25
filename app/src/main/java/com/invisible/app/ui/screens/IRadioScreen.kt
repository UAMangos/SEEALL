package com.invisible.app.ui.screens

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.invisible.app.ui.theme.BodyStyle
import kotlin.math.sin

private val AMBER = Color(0xFFFFA726)
private val WOOD = listOf(Color(0xFF6B3E22), Color(0xFF2E1A0E))

@Composable
fun IRadioScreen(onBackPress: () -> Unit, lifecycleOwner: LifecycleOwner) {
    val vm: RetroRadioViewModel = viewModel()
    val context = LocalContext.current
    var input by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf<String?>(null) }
    var onlyFav by remember { mutableStateOf(false) }
    var receiver by remember { mutableStateOf<String?>(null) }
    var badUrl by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.pause() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); vm.pause() }
    }
    fun open(url: String) {
        runCatching { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url)) }
    }

    RelaxFrame(title = "IRadio", onBack = onBackPress, accent = AMBER, background = Color(0xFF120A06)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 84.dp)
                .verticalScroll(rememberScrollState()).padding(12.dp)
                .clip(RoundedCornerShape(28.dp)).background(Brush.verticalGradient(WOOD))
                .border(3.dp, Color(0xFFC49A5A), RoundedCornerShape(28.dp)).padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // решётка динамика
            Canvas(Modifier.fillMaxWidth().height(70.dp)) {
                val step = 11.dp.toPx()
                var y = step / 2
                while (y < size.height) {
                    var x = step / 2
                    while (x < size.width) {
                        drawCircle(Color(0xFF150B05), step * 0.32f, Offset(x, y))
                        drawCircle(Color(0x33FFD9A0), step * 0.1f, Offset(x, y + step * 0.3f))
                        x += step
                    }
                    y += step
                }
            }
            Indicators(vm.playing || vm.scene >= 0, vm.scanning)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Украина\nОнлайн", "Радио-\nлюбители", "Атмосфера\nэфира").forEachIndexed { i, name ->
                    RelaxChip(name, vm.band == i, AMBER) { vm.switchBand(i) }
                }
            }
            when (vm.band) {
                0 -> {
                    val station = vm.current
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF0E0604))
                            .clickable { input = "" }.padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val glow = BodyStyle.copy(color = Color(0xFFFFB74D), fontFamily = FontFamily.Monospace,
                            shadow = Shadow(Color(0xFFFF6D00), Offset.Zero, 22f))
                        Text(station?.let { "%.1f".format(it.freq) } ?: "--.-", style = glow.copy(fontSize = 38.sp))
                        Text(vm.message.ifEmpty { station?.name ?: "Нажмите SCAN" }, style = glow.copy(fontSize = 14.sp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AnimatedVisibility(station != null && !vm.scanning) {
                        val liked = station != null && station.url in vm.favorites
                        Text(if (liked) "♥" else "♡", color = if (liked) Color(0xFFFF4D6D) else Color.White, fontSize = 34.sp,
                            modifier = Modifier.clickable { station?.let(vm::favorite) })
                    }
                    Dial(station?.freq ?: 87.5f)
                    Wheel(vm::tune, vm::tuned)
                    RelaxButton(if (vm.scanning) "Поиск…" else "SCAN", AMBER, onClick = vm::scan)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RelaxChip("⏮", false, AMBER) { vm.step(-1) }
                        RelaxChip(if (vm.playing) "⏸" else "⏯", vm.playing, AMBER, vm::toggle)
                        RelaxChip("⏭", false, AMBER) { vm.step(1) }
                        RelaxChip("Поиск", false, AMBER) { onlyFav = false; search = "" }
                        RelaxChip("♥", false, AMBER) { onlyFav = true; search = "" }
                    }
                }
                1 -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        COUNTRIES.forEach { c -> RelaxChip(c, vm.country == c, AMBER) { vm.chooseCountry(c) } }
                    }
                    if (vm.receivers.isEmpty()) Text("Своих приёмников пока нет", style = BodyStyle.copy(color = Color.White))
                    vm.receivers.forEach { k ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RelaxButton("${k.name}\n${vm.kiwi[k] ?: ""}", AMBER, Modifier.weight(1f)) { open(k.url) }
                            if (k.country == MY_RECEIVERS) RelaxChip("✕", false, AMBER) { vm.removeReceiver(k) }
                        }
                    }
                    RelaxButton("Добавить свой приемник (URL)", AMBER) { receiver = ""; badUrl = false }
                    RelaxChip("Проверить снова", false, AMBER, vm::refreshKiwi)
                    RelaxChip("Все приёмники KiwiSDR", false, AMBER) { open("http://rx.kiwisdr.com") }
                }
                else -> {
                    Text("Синтезированная имитация эфира", style = BodyStyle.copy(color = AMBER))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Шум", "Морзе", "Рация").forEachIndexed { i, name ->
                            RelaxChip(name, vm.scene == i, AMBER) { vm.atmosphere(i) }
                        }
                    }
                    RelaxChip("Каталог WebSDR в браузере", false, AMBER) { open("http://websdr.org") }
                }
            }
        }
    }

    input?.let { text ->
        AlertDialog(
            onDismissRequest = { input = null },
            title = { Text("Частота или ссылка") },
            text = { OutlinedTextField(text, { input = it }, singleLine = true, placeholder = { Text("101.5 или https://…") }) },
            confirmButton = { TextButton({ vm.enter(text); input = null }) { Text("Включить") } }
        )
    }
    receiver?.let { text ->
        AlertDialog(
            onDismissRequest = { receiver = null },
            title = { Text("Свой приёмник") },
            text = {
                OutlinedTextField(text, { receiver = it; badUrl = false }, singleLine = true, isError = badUrl,
                    placeholder = { Text("host:8073 или http://…") },
                    supportingText = { if (badUrl) Text("Проверьте адрес") })
            },
            confirmButton = { TextButton({ if (vm.addReceiver(text)) receiver = null else badUrl = true }) { Text("Сохранить") } }
        )
    }
    search?.let { query ->
        val list = vm.stations.filter { it.name.contains(query, true) && (!onlyFav || it.url in vm.favorites) }
        AlertDialog(
            onDismissRequest = { search = null },
            title = { Text(if (onlyFav) "Избранное" else "Поиск станции") },
            text = {
                Column {
                    OutlinedTextField(query, { search = it }, singleLine = true)
                    if (list.isEmpty()) Text("Пока пусто")
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(list) { s ->
                            Text(s.name, Modifier.fillMaxWidth().clickable { vm.select(s); search = null }.padding(vertical = 10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton({ search = null }) { Text("Закрыть") } }
        )
    }
}

/** Лампочка «В эфире» и стрелочный индикатор сигнала. */
@Composable
private fun Indicators(onAir: Boolean, scanning: Boolean) {
    val time = rememberRelaxTime()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("● В ЭФИРЕ", color = if (onAir) Color(0xFFFF3D2E) else Color(0x55FFFFFF), fontSize = 13.sp)
        Canvas(Modifier.size(120.dp, 56.dp)) {
            drawRoundRect(Color(0xFFF4E2B8), cornerRadius = CornerRadius(12f))
            val pivot = Offset(size.width / 2, size.height * 0.95f)
            val r = size.height * 0.8f
            drawArc(Color(0xFF5A4630), 210f, 120f, false, pivot - Offset(r, r), Size(r * 2, r * 2), style = Stroke(3f))
            val t = time.value
            val level = when {
                scanning -> 0.3f + 0.25f * sin(t * 17f)
                onAir -> 0.75f + 0.08f * sin(t * 6f) + 0.05f * sin(t * 13f)
                else -> 0.05f
            }
            rotate(-60f + 120f * level, pivot) {
                drawLine(Color(0xFFC62828), pivot, pivot - Offset(0f, r), 4f, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun Dial(freq: Float) {
    val position by animateFloatAsState((freq - 87.5f) / 20.5f, spring(dampingRatio = 0.6f, stiffness = 120f), label = "needle")
    Canvas(Modifier.fillMaxWidth().height(54.dp)) {
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFFFE0A3), Color(0xFFE8933A))), cornerRadius = CornerRadius(18f))
        for (i in 0..40) {
            val x = size.width * (0.04f + 0.92f * i / 40f)
            drawLine(Color(0xFF4A2A10), Offset(x, 8f), Offset(x, if (i % 5 == 0) size.height * 0.6f else size.height * 0.35f), 3f)
        }
        val x = size.width * (0.04f + 0.92f * position.coerceIn(0f, 1f))
        drawLine(Color(0xFFD50000), Offset(x, 2f), Offset(x, size.height - 2f), 7f, StrokeCap.Round)
    }
}

/** Рифлёное колесико: каждые 32 px — одна станция с вибрацией. */
@Composable
private fun Wheel(onStep: (Int) -> Unit, onDone: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    var offset by remember { mutableFloatStateOf(0f) }
    Canvas(
        Modifier.width(220.dp).height(40.dp).clip(RoundedCornerShape(10.dp)).pointerInput(Unit) {
            var acc = 0f
            detectHorizontalDragGestures(onDragEnd = { onDone() }, onDragCancel = { onDone() }) { change, dx ->
                change.consume()
                offset += dx
                acc += dx
                while (kotlin.math.abs(acc) >= 32f) {
                    val step = if (acc > 0) 1 else -1
                    acc -= step * 32f
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onStep(step)
                }
            }
        }
    ) {
        drawRect(Color(0xFF1B1B1B))
        val gap = 14.dp.toPx()
        var x = offset.mod(gap)
        while (x < size.width) {
            drawLine(Color(0xFF8D8D8D), Offset(x, 4f), Offset(x, size.height - 4f), 5f)
            x += gap
        }
        drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent, Color.Black)))
    }
}
