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
                .woodCabinet().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RadioTop(vm.playing, vm.scanning)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Украина\nОнлайн", "Радио-\nлюбители").forEachIndexed { i, name ->
                    PianoKey(name, vm.band == i, Modifier.weight(1f)) { vm.switchBand(i) }
                }
            }
            when (vm.band) {
                0 -> {
                    val station = vm.current
                    GlassDial(station?.freq, vm.message.ifEmpty { station?.let { "%.1f · %s".format(it.freq, it.name) } ?: "Нажмите SCAN" }) { input = "" }
                    AnimatedVisibility(station != null && !vm.scanning) {
                        val liked = station != null && station.url in vm.favorites
                        Text(if (liked) "♥" else "♡", color = if (liked) Color(0xFFFF4D6D) else Color.White, fontSize = 34.sp,
                            modifier = Modifier.clickable { station?.let(vm::favorite) })
                    }
                    TuningKnob(vm::tune, vm::tuned)
                    RelaxButton(if (vm.scanning) "Поиск…" else "SCAN", AMBER, onClick = vm::scan)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PianoKey("⏮", false, Modifier.weight(1f)) { vm.step(-1) }
                        PianoKey(if (vm.playing) "⏸" else "▶", vm.playing, Modifier.weight(1f), vm::toggle)
                        PianoKey("⏭", false, Modifier.weight(1f)) { vm.step(1) }
                        PianoKey("Поиск", false, Modifier.weight(1.3f)) { onlyFav = false; search = "" }
                        PianoKey("♥", false, Modifier.weight(1f)) { onlyFav = true; search = "" }
                    }
                }
                else -> {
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
