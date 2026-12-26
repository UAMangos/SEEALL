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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import java.util.Locale

private val GLOW = Color(0xFFFFC46B)

@Composable
internal fun ColumnScope.HamBand(vm: RetroRadioViewModel, accent: Color, open: (String) -> Unit, onAdd: () -> Unit) {
    val ham = vm.ham
    var keypad by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf(false) }

    EtherSphere(
        linked = ham.live,
        busy = ham.scanning || (ham.on && !ham.live),
        station = ham.server?.name,
        level = { ham.waterfall.levels.let { l -> l[(it * (l.size - 1)).toInt()] } },
        modifier = Modifier.weight(2.4f),
        target = ham.dx?.let { Offset(it.x, it.y) },
        marks = ham.heard.map { Offset(it.x, it.y) to it.flag }
    )
    Column(
        Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF07131A))
            .clickable { keypad = ""; bad = false }.padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(String.format(Locale.US, "%.1f кГц  %s", ham.khz, ham.mode.uppercase()), color = GLOW, fontSize = 30.sp, fontFamily = FontFamily.Monospace)
        Text(ham.dx?.let { "${it.flag} ${it.country} · ${ham.spot}" } ?: ham.spot.ifEmpty { "нажмите, чтобы ввести частоту" }, color = Color(0xAAFFFFFF), fontSize = 12.sp)
        Spacer(Modifier.padding(top = 8.dp).fillMaxWidth().weight(1f).drawWithCache {
            val image = ham.waterfall.bitmap.asImageBitmap()
            val top = size.height * 0.35f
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
        Text("звук 0–3 кГц" + if (ham.live) " · сигнал ${ham.dbm} дБм" else "", color = Color(0x88FFFFFF), fontSize = 11.sp)
    }
    Text(ham.status, color = GLOW, fontSize = 13.sp, textAlign = TextAlign.Center)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(null, "lsb", "usb", "am").forEach { m -> PianoKey(m?.uppercase() ?: "Авто", ham.forced == m, Modifier.height(42.dp).weight(1f)) { ham.force(m) } }
        if (ham.canLike) PianoKey(if (ham.liked) "♥" else "♡", ham.liked, Modifier.height(42.dp).weight(1f)) { ham.like() }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PianoKey("SCAN", ham.scanning, Modifier.weight(1f)) { ham.scan(vm.allReceivers) }
        TuningKnob(ham::knob, {})
        PianoKey(if (ham.on) "■ СТОП" else "▶ ПУСК", ham.on, Modifier.weight(1f)) { ham.toggle(vm.allReceivers) }
    }
    PianoKey("Приёмники", false, Modifier.fillMaxWidth()) { list = true }

    if (list) AlertDialog(
        onDismissRequest = { list = false },
        containerColor = Color(0xFF12161D),
        title = { Text("Приёмники") },
        confirmButton = { TextButton({ list = false }) { Text("Закрыть") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    COUNTRIES.forEach { c -> RelaxChip(c, vm.country == c, accent) { vm.chooseCountry(c) } }
                }
                if (vm.receivers.isEmpty()) Text("Своих приёмников пока нет", style = BodyStyle.copy(color = Color.White))
                vm.receivers.forEach { k ->
                    val mark = if (ham.on && ham.server?.url == k.url) "● " else ""
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RelaxButton("$mark${k.name}\n${vm.kiwi[k] ?: ""}", accent, Modifier.weight(1f)) { ham.connect(k, vm.allReceivers); list = false }
                        if (k.country == MY_RECEIVERS) RelaxChip("✕", false, accent) { vm.removeReceiver(k) }
                    }
                }
                RelaxButton(if (vm.updatingNodes) "Обновляем…" else "Обновить список узлов", accent, onClick = vm::updateNodes)
                if (vm.nodesInfo.isNotEmpty()) Text(vm.nodesInfo, color = GLOW, fontSize = 12.sp)
                RelaxButton("Добавить свой приемник (URL)", accent, onClick = onAdd)
                RelaxChip("Все приёмники KiwiSDR", false, accent) { open("http://rx.kiwisdr.com") }
                RelaxChip("Каталог WebSDR в браузере", false, accent) { open("http://websdr.org") }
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
                            TextButton({ ham.enter(f); keypad = null }) { Text("♥ $f") }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ if (ham.enter(text)) keypad = null else bad = true }) { Text("Настроить") } }
        )
    }
}
