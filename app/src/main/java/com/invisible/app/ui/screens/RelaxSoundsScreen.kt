package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

private val TIMER_OPTIONS = listOf(0, 15, 30, 60)

@Composable
fun RelaxSoundsScreen(onBack: () -> Unit) {
    val time = rememberRelaxTime()
    val engine = remember { RelaxNoiseEngine() }
    val vols: SnapshotStateList<Float> = remember { mutableStateListOf(0.55f, 0f, 0f, 0f, 0f) }
    var playing by remember { mutableStateOf(false) }
    var timerMin by remember { mutableIntStateOf(0) }
    var timerEndT by remember { mutableFloatStateOf(0f) }
    val accent = NeonCyan

    DisposableEffect(Unit) {
        onDispose { engine.stop() }
    }
    // громкости из UI -> движок
    LaunchedEffect(Unit) {
        while (true) {
            for (i in vols.indices) engine.vols[i] = vols[i]
            delay(50)
        }
    }
    // таймер сна: плавное затухание последние 20 секунд
    LaunchedEffect(playing, timerMin, timerEndT) {
        if (!playing || timerMin == 0) {
            engine.master = 1f
            return@LaunchedEffect
        }
        while (true) {
            val left = timerEndT - time.value
            if (left <= 0f) {
                engine.stop()
                playing = false
                engine.master = 1f
                break
            }
            engine.master = if (left < 20f) left / 20f else 1f
            delay(200)
        }
    }

    RelaxFrame(title = "Звуки", onBack = onBack, accent = accent) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            val lvl = engine.level
            for (i in vols.indices) {
                val v = vols[i]
                if (v <= 0.01f || !playing) continue
                val path = Path()
                val amp = size.height * 0.05f * v * (0.6f + lvl * 6f)
                val baseY = size.height * (0.30f + 0.09f * i)
                val steps = 40
                for (k in 0..steps) {
                    val x = size.width * k / steps
                    val y = baseY + amp * sin(2.0 * PI * (k / steps.toFloat() * (1.2 + i * 0.3) + t * (0.08 + i * 0.03))).toFloat()
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val col = neonColor(i * 0.2f + t * 0.02f)
                drawPath(path, col.copy(alpha = 0.18f), style = Stroke(width = 12f, cap = StrokeCap.Round))
                drawPath(path, col.copy(alpha = 0.8f), style = Stroke(width = 3f, cap = StrokeCap.Round))
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 100.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Смешай свой звук: подвигай ползунки",
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
            )
            RelaxNoiseEngine.NAMES.forEachIndexed { i, name ->
                val col = neonColor(i * 0.2f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        name,
                        style = BodyStyle.copy(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.width(86.dp)
                    )
                    Slider(
                        value = vols[i],
                        onValueChange = { vols[i] = it },
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = col,
                            activeTrackColor = col,
                            inactiveTrackColor = col.copy(alpha = 0.2f)
                        )
                    )
                }
            }
            Text(
                "Таймер сна",
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp),
                modifier = Modifier.padding(top = 6.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TIMER_OPTIONS.forEach { m ->
                    RelaxChip(if (m == 0) "выкл" else "$m мин", m == timerMin, accent) {
                        timerMin = m
                        timerEndT = time.value + m * 60f
                    }
                }
            }
            RelaxButton(
                text = if (playing) "Стоп" else "Играть",
                accent = accent,
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                if (playing) {
                    engine.stop()
                    playing = false
                } else {
                    engine.master = 1f
                    timerEndT = time.value + timerMin * 60f
                    for (i in vols.indices) engine.vols[i] = vols[i]
                    engine.start()
                    playing = true
                }
            }
        }
    }
}
