package com.invisible.app.ui.screens

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import java.util.Locale

private val GLOW = Color(0xFFFFC46B)

@Composable
internal fun ColumnScope.HamBand(vm: RetroRadioViewModel, open: (String) -> Unit, fade: Modifier, slide: Modifier, grow: Modifier, onAdd: () -> Unit) {
    val ham = vm.ham
    var keypad by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf(false) }

    var help by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            ham.refreshLive()
            kotlinx.coroutines.delay(120_000)
        }
    }
    Box(Modifier.weight(1f)) {
    EtherSphere(
            linked = ham.live,
            busy = ham.scanning || (ham.on && !ham.live),
            station = ham.server?.name,
            level = { ham.waterfall.levels.let { l -> l[(it * (l.size - 1)).toInt()] } },
            modifier = Modifier.fillMaxSize().then(grow),
            scanning = ham.scanning,
            equalizer = false,
            target = ham.dx?.let { Offset(it.x, it.y) },
            marks = ham.heard.map { Offset(it.x, it.y) to it.flag },
            // позывной найден — флаг его страны, иначе страна приёмника
            flag = ham.dx?.flag ?: ham.server?.takeIf { !ham.voiceFound }?.let { COUNTRY_FLAGS[it.country] },
            link = if (ham.voiceFound) ham.server?.let { flagPoint(COUNTRY_FLAGS[it.country]) } else null
        )
        Column(Modifier.align(Alignment.TopCenter).then(fade), horizontalAlignment = Alignment.CenterHorizontally) {
            // кто говорит и через чью антенну слышим
            ham.server?.takeIf { ham.on }?.let { k ->
                if (ham.voiceFound) Text(
                    ham.dx?.let { "Говорит: вероятно, ${it.country} ${it.flag}" } ?: "Кто говорит: неизвестно",
                    color = Color.White, fontSize = 15.sp
                )
                Text("Слушаем через приёмник: ${k.country} ${COUNTRY_FLAGS[k.country].orEmpty()}", color = GLOW, fontSize = 13.sp)
                if (k.country != vm.country) Text("${vm.country}: свободного приёмника нет", color = GLOW, fontSize = 12.sp)
            }
        }
        if (ham.canLike) HeartKey(ham.liked, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp).size(44.dp).then(fade)) { ham.like() }
    }
    if (help) AlertDialog(
        onDismissRequest = { help = false },
        title = { Text("Как пользоваться") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(HELP) { (name, about) ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(name, fontSize = 18.sp, color = GLOW)
                        Text(about, fontSize = 15.sp)
                    }
                }
            }
        },
        confirmButton = { PianoKey("Закрыть", false, Modifier.widthIn(min = 120.dp)) { help = false } }
    )
    // размеры текста заданы в dp: крупный системный шрифт не выталкивает цифры из циферблата
    val density = LocalDensity.current
    val digits = with(density) { 27.dp.toSp() }
    val small = with(density) { 11.dp.toSp() }
    Column(
        slide.height(92.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF07131A))
            .clickable { keypad = ""; bad = false }.padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            String.format(Locale.US, "%.1f кГц %s", ham.khz, ham.mode.uppercase()),
            color = GLOW, fontSize = digits, lineHeight = digits, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false
        )
        Text(
            ham.dx?.let { "${it.flag} ${it.country} · ${ham.spot}" } ?: ham.spot.ifEmpty { "нажмите, чтобы ввести частоту" },
            color = Color(0xAAFFFFFF), fontSize = small, lineHeight = small, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.padding(vertical = 3.dp).fillMaxWidth().weight(1f).drawWithCache {
            val image = ham.waterfall.bitmap.asImageBitmap()
            val top = size.height * 0.45f
            val fall = IntSize(size.width.toInt(), (size.height - top).toInt())
            val bar = size.width / Spectrum.BINS
            onDrawBehind {
                ham.waterfall.tick.intValue // перерисовка на новую строку
                val levels = ham.waterfall.levels
                for (i in levels.indices) {
                    val x = (i + 0.5f) * bar
                    drawLine(GLOW, Offset(x, top), Offset(x, top - levels[i] * top), bar * 0.7f)
                }
                drawImage(image, dstOffset = androidx.compose.ui.unit.IntOffset(0, top.toInt()), dstSize = fall)
            }
        })
        Text(
            ham.status + if (ham.live) " · ${ham.dbm} дБм" else "",
            color = GLOW, fontSize = small, lineHeight = small, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
    Row(fade, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("lsb", "usb", "am").forEach { m ->
            val chosen = ham.mode == m
            // зелёная — выбранный режим и частота на его участке
            ModeKey(m.uppercase(), chosen, m in ham.liveModes, Modifier.height(44.dp).weight(1f)) { ham.force(m) }
        }
        PianoKey("HELP", help, Modifier.height(44.dp).weight(1f)) { help = true }
    }
    Row(Modifier.fillMaxWidth().then(fade), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PianoKey("SCAN", ham.scanning, Modifier.weight(1f), waves = ham.scanning) { ham.scan(vm.preferred) }
        PianoKey("Приёмники", false, Modifier.weight(1.3f)) { list = true }
        PianoKey(if (ham.on) "■ СТОП" else "▶ ПУСК", ham.on, Modifier.weight(1f)) { ham.toggle(vm.allReceivers) }
    }

    if (list) AlertDialog(
        onDismissRequest = { list = false },
        containerColor = Color(0xFF12161D),
        title = { Text("Приёмники · ${COUNTRY_FLAGS[vm.country].orEmpty()} ${vm.country}") },
        confirmButton = { PianoKey("Закрыть", false, Modifier.widthIn(min = 120.dp)) { list = false } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.receivers.isEmpty()) Text(
                    if (vm.country == MY_RECEIVERS) "Своих приёмников пока нет" else "В этой стране приёмников пока нет",
                    style = BodyStyle.copy(color = Color.White)
                )
                vm.receivers.forEach { k ->
                    val mark = if (ham.on && ham.server?.url == k.url) "● " else ""
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PianoKey("$mark${k.name}\n${vm.kiwi[k] ?: ""}", false, Modifier.height(66.dp).weight(1f)) { ham.connect(k, vm.allReceivers); list = false }
                        if (k.country == MY_RECEIVERS) PianoKey("✕", false, Modifier.width(52.dp)) { vm.removeReceiver(k) }
                    }
                }
                PianoKey(if (vm.updatingNodes) "Обновляем…" else "Обновить список узлов", vm.updatingNodes, Modifier.fillMaxWidth(), onClick = vm::updateNodes)
                if (vm.nodesInfo.isNotEmpty()) Text(vm.nodesInfo, color = GLOW, fontSize = 12.sp)
                Text("Каталог узлов: зеркало AetherSDR", color = Color(0x99FFFFFF), fontSize = 12.sp)
                Text("Споты: HamQTH.com", Modifier.clickable { open("https://www.hamqth.com") }, color = Color(0x99FFFFFF), fontSize = 12.sp)
            }
        }
    )

    keypad?.let { text ->
        AlertDialog(
            onDismissRequest = { keypad = null },
            title = { Text("Частота, кГц") },
            text = {
                Column {
                    OutlinedTextField(text, { keypad = it; bad = false }, singleLine = true, isError = bad,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        placeholder = { Text("7080.5") }, supportingText = { if (bad) Text("От 10 до 30000 кГц") })
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ham.saved.sortedBy { it.toDoubleOrNull() }.forEach { f ->
                            PianoKey("♥ $f", false, Modifier.height(46.dp).widthIn(min = 88.dp)) { ham.enter(f); keypad = null }
                        }
                    }
                }
            },
            confirmButton = { PianoKey("Настроить", false, Modifier.widthIn(min = 120.dp)) { if (ham.enter(text)) keypad = null else bad = true } }
        )
    }
}

private val HELP = listOf(
    "LSB — нижняя боковая полоса" to "Голос радиолюбителей на низких частотах, обычно ниже 10 МГц (диапазоны 80 и 40 метров).",
    "USB — верхняя боковая полоса" to "Голос выше 10 МГц (20, 17, 15 метров и выше). Это не компьютерный разъём USB.",
    "AM — амплитудная модуляция" to "Обычный радиоприём: вещательные станции. Звук полнее, но занимает больше места в эфире.",
    "Почему голос «крякает»" to "Выбрана не та полоса или частота чуть сбита. Переключите LSB или USB.",
    "Страна вверху" to "Где стоит антенна приёмника, а не откуда говорят. Через одну антенну слышны разные страны.",
    "SCAN" to "Ищет голос в выбранном режиме. Если там тихо, переходит дальше: LSB, USB, AM. Полный проход занимает несколько минут.",
    "Зелёная точка" to "Здесь недавно слышали радиолюбителей. Это подсказка, а не гарантия. Для AM таких данных нет.",
    "▶ ПУСК и ■ СТОП" to "Включить и выключить приёмник.",
    "Табло с частотой" to "Нажмите, чтобы ввести частоту вручную.",
    "Сердечко" to "Запомнить частоту."
)

/** Кнопка режима: выбранная оранжевая, остальные серые, зелёная точка — в участке есть активность. */
@Composable
private fun ModeKey(label: String, chosen: Boolean, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (chosen) Color(0xFFFF9A2E) else Color(0xFF4A4A4A))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (chosen) Color(0xFF2A1408) else Color(0xFFD0D0D0), fontSize = 16.sp)
        if (active) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(9.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF3DFF7A)))
    }
}
