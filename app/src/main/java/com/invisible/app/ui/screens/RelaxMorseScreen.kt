package com.invisible.app.ui.screens

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.invisible.app.ui.theme.BodyStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val MORSE: Map<Char, String> = (
    "а .- б -... в .-- г --. д -.. е . ё . ж ...- з --.. и .. й .--- к -.- л .-.. м -- н -. о --- п .--. " +
    "р .-. с ... т - у ..- ф ..-. х .... ц -.-. ч ---. ш ---- щ --.- ъ --.-- ы -.-- ь -..- э ..-.. ю ..-- я .-.- " +
    "і .. ї .---. є ..-.. ґ --. " +
    "1 .---- 2 ..--- 3 ...-- 4 ....- 5 ..... 6 -.... 7 --... 8 ---.. 9 ----. 0 ----- " +
    ". ...... , .-.-.- ? ..--.. ! --..--"
    ).split(" ").chunked(2).associate { it[0][0] to it[1] }

private val SIGNALS = listOf("фонарик", "звук", "фонарик и звук")

private fun encode(text: String) = text.lowercase().trim().split(Regex("\\s+"))
    .joinToString("  /  ") { word -> word.mapNotNull { MORSE[it] }.joinToString("  ") }

@Composable
fun RelaxMorseScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = Color(0xFF7CFF6B)
    val camera = remember { context.getSystemService(Context.CAMERA_SERVICE) as CameraManager }
    val torchId = remember {
        runCatching {
            camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull()
    }
    var text by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var lit by remember { mutableStateOf(false) }
    var signal by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var dot by remember { mutableIntStateOf(200) }
    var letter by remember { mutableStateOf("") }

    fun light(on: Boolean) {
        lit = on
        if (torchId != null && (!on || signal != 1)) runCatching { camera.setTorchMode(torchId, on) }
    }

    fun stop() {
        job?.cancel()
        job = null
        letter = ""
        light(false)
    }

    fun send(message: String) {
        stop()
        job = scope.launch {
            try {
                for (word in message.lowercase().trim().split(Regex("\\s+"))) {
                    for (c in word) {
                        val code = MORSE[c] ?: continue
                        letter = "${c.uppercase()}  $code"
                        for (sign in code) {
                            val len = if (sign == '-') dot * 3 else dot
                            light(true)
                            if (signal != 0) beep(750f, 750f, len)
                            delay(len.toLong())
                            light(false)
                            delay(dot.toLong())
                        }
                        delay(dot * 2L) // между буквами всего 3 точки
                    }
                    delay(dot * 4L) // между словами 7 точек
                }
                letter = ""
                job = null
            } finally {
                light(false)
            }
        }
    }

    DisposableEffect(Unit) { onDispose { stop() } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { stop() }

    RelaxFrame(title = "Морзянка", onBack = onBack, accent = accent) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(start = 18.dp, end = 18.dp, top = 84.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val shape = RoundedCornerShape(16.dp)
            val box = Modifier.fillMaxWidth().clip(shape).border(1.dp, accent.copy(alpha = 0.6f), shape)
            Box(box.background(Color(0xCC0A1122)).heightIn(min = 90.dp, max = 140.dp).padding(14.dp)) {
                if (text.isEmpty()) Text("Напишите сообщение…", style = BodyStyle.copy(color = Color.White.copy(alpha = 0.4f), fontSize = 18.sp))
                BasicTextField(
                    value = text, onValueChange = { stop(); text = it.take(200) },
                    textStyle = BodyStyle.copy(color = Color.White, fontSize = 18.sp),
                    cursorBrush = SolidColor(accent), modifier = Modifier.fillMaxWidth()
                )
            }
            // пока идёт передача с выключенным фонариком, поле вспыхивает вместо него
            Box(box.weight(1f).background(if (lit) accent.copy(alpha = 0.25f) else Color(0xCC0A1122)).padding(14.dp)) {
                Text(encode(text), style = BodyStyle.copy(color = accent, fontSize = 26.sp, lineHeight = 36.sp),
                    modifier = Modifier.verticalScroll(rememberScrollState()))
            }
            Text(
                if (torchId == null && signal != 1) "Фонарик не найден, сигнал виден на экране" else letter,
                style = BodyStyle.copy(color = Color.White, fontSize = 20.sp), modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Box(Modifier.align(Alignment.CenterHorizontally)) {
                RelaxChip("сигнал: ${SIGNALS[signal]} ▾", menu, accent) { menu = true }
                DropdownMenu(
                    expanded = menu, onDismissRequest = { menu = false },
                    shape = RoundedCornerShape(18.dp), containerColor = Color(0xFF0B1426),
                    border = BorderStroke(1.2.dp, accent.copy(alpha = 0.6f))
                ) {
                    SIGNALS.forEachIndexed { i, name ->
                        DropdownMenuItem(
                            text = { Text((if (i == signal) "● " else "○ ") + name, style = BodyStyle.copy(color = if (i == signal) accent else Color.White, fontSize = 16.sp)) },
                            onClick = { stop(); signal = i; menu = false }
                        )
                    }
                }
            }
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("медленно" to 350, "средне" to 200, "быстро" to 120).forEach { (n, ms) ->
                    RelaxChip(n, dot == ms, accent) { dot = ms }
                }
            }
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (job == null) RelaxButton("Передать", accent) { if (text.isNotBlank()) send(text) }
                else RelaxButton("Стоп", Color(0xFFFF4060)) { stop() }
            }
        }
    }
}
