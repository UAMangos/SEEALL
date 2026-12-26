package com.invisible.app.ui.screens

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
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
import com.invisible.app.audio.MusicPulse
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
    var lands by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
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
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 76.dp)
                .padding(8.dp).woodCabinet().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PianoKey("${vm.land.flag} ${vm.land.title} ▾", vm.band == 0, Modifier.weight(1f)) {
                    if (vm.band == 0) lands = true else vm.switchBand(0)
                }
                PianoKey("Радиолюбители", vm.band == 1, Modifier.weight(1f)) { vm.switchBand(1) }
            }
            if (vm.band == 0) {
                val station = vm.current
                val linked = vm.linked && !vm.scanning
                RadioPulse(linked, vm.audioSession)
                EtherSphere(
                    linked = linked,
                    busy = vm.scanning || (vm.playing && !vm.linked),
                    station = station?.name,
                    level = { MusicPulse.bands[(it * (MusicPulse.BAND_COUNT - 1)).toInt()] },
                    modifier = Modifier.weight(1f)
                )
                val title = if (vm.playing && vm.song.isNotEmpty()) "♪ ${vm.song} · ${station?.name}" else station?.name
                DigitalDial(station?.freq, vm.message.ifEmpty { title ?: "${vm.land.title}: нажмите ▶" }) { input = "" }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PianoKey("SCAN", vm.scanning, Modifier.weight(1f), vm::scan)
                    Box(Modifier.weight(1.3f)) {
                        PianoKey("☰ Станции ▾", menu, Modifier.fillMaxWidth()) { menu = true }
                        DropdownMenu(menu, { menu = false }, Modifier.heightIn(max = 380.dp).widthIn(min = 260.dp)) {
                            if (vm.stations.isEmpty()) DropdownMenuItem({ Text(vm.message.ifEmpty { "Пока пусто" }) }, { menu = false })
                            vm.ordered.forEach { s ->
                                val mark = if (s.url in vm.dead) "✕ " else if (s == station) "▶ " else if (s.url in vm.favorites) "♥ " else ""
                                DropdownMenuItem(
                                    { Text(mark + s.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    { vm.select(s); menu = false }
                                )
                            }
                        }
                    }
                    PianoKey(if (vm.playing) "■ СТОП" else "▶ ПУСК", vm.playing, Modifier.weight(1f), vm::toggle)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val liked = station != null && station.url in vm.favorites
                    PianoKey(if (liked) "♥ в избранном" else "♡ в избранное", liked, Modifier.weight(1f)) { station?.let(vm::favorite) }
                    PianoKey("Поиск", false, Modifier.weight(1f)) { onlyFav = false; search = "" }
                }
            } else {
                HamBand(vm, AMBER, ::open) { receiver = ""; badUrl = false }
            }
        }
    }

    if (lands) AlertDialog(
        onDismissRequest = { lands = false },
        title = { Text("Страна эфира") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(LANDS) { l ->
                    Text(
                        "${l.flag}  ${l.title}" + if (l == vm.land) "  ✓" else "",
                        Modifier.fillMaxWidth().clickable { vm.chooseLand(l); lands = false }
                            .padding(vertical = 12.dp),
                        fontSize = 18.sp
                    )
                }
            }
        },
        confirmButton = { TextButton({ lands = false }) { Text("Закрыть") } }
    )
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
        val list = vm.ordered.filter { it.name.contains(query, true) && (!onlyFav || it.url in vm.favorites) }
        AlertDialog(
            onDismissRequest = { search = null },
            title = { Text("Станции · ${vm.land.title}") },
            text = {
                Column {
                    OutlinedTextField(query, { search = it }, singleLine = true)
                    FilterChip(onlyFav, { onlyFav = !onlyFav }, { Text("Только избранное") })
                    if (list.isEmpty()) Text(vm.message.ifEmpty { "Пока пусто" })
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(list) { s ->
                            Text((if (s.url in vm.dead) "✕ " else "") + s.name, Modifier.fillMaxWidth().clickable { vm.select(s); search = null }.padding(vertical = 10.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton({ search = null }) { Text("Закрыть") } }
        )
    }
}
