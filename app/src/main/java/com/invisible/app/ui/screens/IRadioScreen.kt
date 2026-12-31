package com.invisible.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlinx.coroutines.delay
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IRadioScreen(onBackPress: () -> Unit, lifecycleOwner: LifecycleOwner) {
    val vm: RetroRadioViewModel = viewModel()
    val context = LocalContext.current
    var input by remember { mutableStateOf<String?>(null) }
    var lands by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var favMenu by remember { mutableStateOf(false) }
    var hamLands by remember { mutableStateOf(false) }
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

    // пока станция звучит, через 5 секунд покоя или по тапу кнопки гаснут; касание возвращает их
    var touches by remember { mutableIntStateOf(0) }
    var hidden by remember { mutableStateOf(false) }
    val listening = if (vm.band == 0) vm.playing && vm.linked && !vm.scanning else vm.ham.live
    // пока приёмник включён, вверху и в списке — страна, которая в эфире сейчас
    val airCountry = vm.ham.server?.country?.takeIf { vm.ham.on } ?: vm.country
    val airFlag = vm.ham.dx?.flag?.takeIf { vm.ham.on } ?: COUNTRY_FLAGS[airCountry].orEmpty()
    val dialog = lands || hamLands || menu || favMenu || input != null || receiver != null
    // пока станция играет (или подключается), экран не гаснет
    val view = LocalView.current
    val onAir = vm.playing || vm.ham.live
    DisposableEffect(view, onAir) {
        view.keepScreenOn = onAir
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(listening, touches, dialog) {
        hidden = false
        if (listening && !dialog) {
            delay(5_000)
            hidden = true
        }
    }
    val keys = animateFloatAsState(if (hidden) 0f else 1f, tween(700), label = "keys")
    val fade = Modifier.graphicsLayer { alpha = keys.value }
    // табло съезжает вниз на место погасших кнопок: у радио один ряд, у радиолюбителей два
    val drop = if (vm.band == 0) 68.dp else 120.dp
    val slide = Modifier.graphicsLayer { translationY = (1f - keys.value) * drop.toPx() }
    // вместе с уходом кнопок глобус плавно растёт (на 20%), касание возвращает прежний размер
    val grow = Modifier.graphicsLayer {
        scaleX = 1f + 0.2f * (1f - keys.value)
        scaleY = scaleX
        transformOrigin = TransformOrigin(0.5f, 0.3f)
    }

    // погасшая кнопка «Назад» при касании только возвращает кнопки, из радио не выходит
    RelaxFrame(
        title = "", onBack = { if (hidden) touches++ else onBackPress() },
        accent = AMBER, background = Color(0xFF120A06), barModifier = fade
    ) {
        Column(
            // отступы считаются как при видимых панелях, поэтому экран не прыгает
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val wake = hidden
                        // первое касание только возвращает кнопки и не нажимает невидимую
                        if (wake) {
                            touches++
                            down.consume()
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        } else {
                            // Final: кнопки уже забрали своё нажатие, остаётся тап по пустому месту
                            val up = waitForUpOrCancellation(PointerEventPass.Final)
                            val tap = up != null && (up.position - down.position).getDistance() < viewConfiguration.touchSlop
                            if (tap) hidden = true else touches++
                        }
                    }
                }
                .windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout))
                .padding(top = 76.dp)
                .padding(4.dp).woodCabinet { keys.value }.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(fade, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PianoKey("${vm.land.flag} ${vm.land.title} ▾", vm.band == 0, Modifier.weight(1f)) {
                    if (vm.band == 0) lands = true else vm.switchBand(0)
                }
                PianoKey("$airFlag Радиолюбители ▾", vm.band == 1, Modifier.weight(1f)) {
                    if (vm.band != 1) vm.switchBand(1)
                    hamLands = true
                }
            }
            if (vm.band == 0) {
                val station = vm.current
                val linked = vm.linked && !vm.scanning
                RadioPulse(linked, vm.audioSession)
                Box(Modifier.weight(1f)) {
                EtherSphere(
                    linked = linked,
                    busy = vm.scanning || (vm.playing && !vm.linked),
                    station = station?.name,
                    level = { MusicPulse.bands[(it * (MusicPulse.BAND_COUNT - 1)).toInt()] },
                    modifier = Modifier.fillMaxSize().then(grow),
                    scanning = vm.scanning,
                    flag = vm.land.flag,
                    crown = { 1f - keys.value }
                )
                    // «Избранное» — справа под «Радиолюбители», сердечко — справа над табло
                    Box(Modifier.align(Alignment.TopEnd).then(fade)) {
                        PianoKey("Избранное", favMenu, Modifier.width(88.dp).height(40.dp)) { favMenu = true }
                        DropdownMenu(favMenu, { favMenu = false }, Modifier.heightIn(max = 380.dp).widthIn(min = 240.dp)) {
                            val favs = vm.ordered.filter { it.url in vm.favorites }
                            if (favs.isEmpty()) DropdownMenuItem({ Text("Пока пусто: нажмите ♡ у станции") }, { favMenu = false })
                            favs.forEach { s ->
                                DropdownMenuItem(
                                    { Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    { vm.select(s); favMenu = false }
                                )
                            }
                        }
                    }
                    val liked = station != null && station.url in vm.favorites
                    if (station != null) HeartKey(liked, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp).size(44.dp).then(fade)) { vm.favorite(station) }
                }
                val title = if (vm.playing && vm.song.isNotEmpty()) "♪ ${vm.song} · ${station?.name}" else station?.name
                DigitalDial(station?.freq, vm.message.ifEmpty { title ?: "${vm.land.title}: нажмите ▶" }, slide) { input = "" }
                Row(Modifier.fillMaxWidth().then(fade), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PianoKey("SCAN", vm.scanning, Modifier.weight(1f), waves = vm.scanning, onClick = vm::scan)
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
                    PianoKey(if (vm.playing && !vm.scanning) "■ СТОП" else "▶ ПУСК", vm.playing && !vm.scanning, Modifier.weight(1f), onClick = vm::toggle)
                }
            } else {
                HamBand(vm, ::open, fade, slide, grow) { receiver = ""; badUrl = false }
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
        confirmButton = { PianoKey("Закрыть", false, Modifier.widthIn(min = 120.dp)) { lands = false } }
    )
    if (hamLands) AlertDialog(
        onDismissRequest = { hamLands = false },
        title = { Text("Страна приёмника") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(COUNTRIES) { c ->
                    Text(
                        "${COUNTRY_FLAGS[c].orEmpty()}  $c" + if (c == airCountry) "  ✓" else "",
                        Modifier.fillMaxWidth().clickable { vm.chooseCountry(c); hamLands = false }.padding(vertical = 12.dp),
                        fontSize = 18.sp
                    )
                }
            }
        },
        confirmButton = { PianoKey("Закрыть", false, Modifier.widthIn(min = 120.dp)) { hamLands = false } }
    )
    input?.let { text ->
        AlertDialog(
            onDismissRequest = { input = null },
            title = { Text("Частота или ссылка") },
            text = { OutlinedTextField(text, { input = it }, singleLine = true, placeholder = { Text("101.5 или https://…") }) },
            confirmButton = { PianoKey("Включить", false, Modifier.widthIn(min = 120.dp)) { vm.enter(text); input = null } }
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
            confirmButton = { PianoKey("Сохранить", false, Modifier.widthIn(min = 120.dp)) { if (vm.addReceiver(text)) receiver = null else badUrl = true } }
        )
    }
}
