package com.invisible.app.ui.screens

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

    val receiverFlag = ham.server?.let { COUNTRY_FLAGS[it.country] }
    LaunchedEffect(Ether.on, receiverFlag) {
        while (Ether.on) {
            Ether.update(receiverFlag)
            kotlinx.coroutines.delay(15 * 60_000L)
        }
    }
    Box(Modifier.weight(1f)) {
    EtherSphere(
            linked = ham.live,
            busy = ham.scanning || (ham.on && !ham.live),
            station = ham.server?.name,
            level = { ham.waterfall.levels.let { l -> l[(it * (l.size - 1)).toInt()] } },
            modifier = Modifier.fillMaxSize().then(grow),
            rays = if (Ether.on) Ether.rays else emptyList(),
            scanning = ham.scanning,
            target = ham.dx?.let { Offset(it.x, it.y) },
            marks = ham.heard.map { Offset(it.x, it.y) to it.flag },
            // позывной найден — флаг его страны, иначе страна приёмника
            flag = ham.dx?.flag ?: ham.server?.let { COUNTRY_FLAGS[it.country] }
        )
        if (Ether.on) Text(Ether.status, Modifier.align(Alignment.TopCenter).then(fade), color = GLOW, fontSize = 12.sp)
        if (ham.canLike) HeartKey(ham.liked, Modifier.align(Alignment.BottomCenter).size(34.dp).then(fade)) { ham.like() }
    }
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
            PianoKey(m.uppercase(), chosen, Modifier.height(44.dp).weight(1f), green = chosen && inRange(m, ham.khz)) { ham.force(m) }
        }
        PianoKey("ЭФИР", Ether.on, Modifier.height(44.dp).weight(1f), green = Ether.on) { Ether.on = !Ether.on }
    }
    Row(Modifier.fillMaxWidth().then(fade), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PianoKey("SCAN", ham.scanning, Modifier.weight(1f), waves = ham.scanning) { ham.scan(vm.allReceivers) }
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
                PianoKey("Добавить свой приемник (URL)", false, Modifier.fillMaxWidth(), onClick = onAdd)
                PianoKey("Все приёмники KiwiSDR", false, Modifier.fillMaxWidth()) { open("http://rx.kiwisdr.com") }
                PianoKey("Каталог WebSDR в браузере", false, Modifier.fillMaxWidth()) { open("http://websdr.org") }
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
