package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.neonColor
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private class BreathPhase(val name: String, val sec: Float, val from: Float, val to: Float)

private class BreathPattern(val title: String, val hint: String, val phases: List<BreathPhase>) {
    val cycle: Float = phases.sumOf { it.sec.toDouble() }.toFloat()
}

private class BreathPos(val idx: Int, val remain: Float, val scale: Float)

private const val SMALL = 0.45f

private val PATTERNS = listOf(
    BreathPattern(
        "4-7-8", "для засыпания",
        listOf(
            BreathPhase("Вдох", 4f, SMALL, 1f),
            BreathPhase("Задержка", 7f, 1f, 1f),
            BreathPhase("Выдох", 8f, 1f, SMALL)
        )
    ),
    BreathPattern(
        "Квадрат", "для фокуса",
        listOf(
            BreathPhase("Вдох", 4f, SMALL, 1f),
            BreathPhase("Задержка", 4f, 1f, 1f),
            BreathPhase("Выдох", 4f, 1f, SMALL),
            BreathPhase("Пауза", 4f, SMALL, SMALL)
        )
    ),
    BreathPattern(
        "Спокойное", "5 на 5",
        listOf(
            BreathPhase("Вдох", 5f, SMALL, 1f),
            BreathPhase("Выдох", 5f, 1f, SMALL)
        )
    )
)

private fun smooth(f: Float) = f * f * (3f - 2f * f)

private fun locate(p: BreathPattern, elapsed: Float): BreathPos {
    var t = elapsed.coerceAtLeast(0f) % p.cycle
    for ((i, ph) in p.phases.withIndex()) {
        if (t < ph.sec) {
            val s = smooth(t / ph.sec)
            return BreathPos(i, ph.sec - t, ph.from + (ph.to - ph.from) * s)
        }
        t -= ph.sec
    }
    return BreathPos(0, 0f, SMALL)
}

@Composable
fun RelaxBreathScreen(onBack: () -> Unit) {
    val time = rememberRelaxTime()
    var patternIdx by remember { mutableIntStateOf(0) }
    var minutes by remember { mutableIntStateOf(3) }
    var running by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var startT by remember { mutableFloatStateOf(0f) }
    val pattern = PATTERNS[patternIdx]
    val haptic = LocalHapticFeedback.current
    val accent = NeonCyan

    val phaseIdx by remember { derivedStateOf { if (running) locate(pattern, time.value - startT).idx else -1 } }
    val remainSec by remember {
        derivedStateOf { if (running) ceil(locate(pattern, time.value - startT).remain).toInt() else 0 }
    }
    val over by remember { derivedStateOf { running && time.value - startT >= minutes * 60f } }

    LaunchedEffect(phaseIdx) {
        if (phaseIdx >= 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    LaunchedEffect(over) {
        if (over) {
            running = false
            finished = true
        }
    }

    RelaxFrame(title = "Дыхание", onBack = onBack, accent = accent) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            val s = if (running) locate(pattern, t - startT).scale else 0.7f + 0.04f * sin(t * 0.8f)
            val c = Offset(size.width / 2f, size.height * 0.40f)
            val base = min(size.width, size.height) * 0.34f
            val r = base * s
            val c1 = neonColor(t * 0.02f)
            val c2 = neonColor(t * 0.02f + 0.4f)
            for (i in 5 downTo 1) {
                drawCircle(c1.copy(alpha = 0.045f), radius = r * (1f + 0.14f * i), center = c)
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.85f), c1, c2.copy(alpha = 0.55f), Color.Transparent),
                    center = c,
                    radius = r * 1.05f
                ),
                radius = r,
                center = c
            )
            val twoPi = (2.0 * PI).toFloat()
            for (k in 0 until 18) {
                val a = t * 0.3f + k * twoPi / 18f
                val rr = r * 1.38f + 8f * sin(t * 1.3f + k)
                drawCircle(c2.copy(alpha = 0.7f), 3.5f, Offset(c.x + cos(a) * rr, c.y + sin(a) * rr))
            }
        }

        Column(
            Modifier.align(BiasAlignment(0f, -0.2f)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val main = when {
                running -> pattern.phases[phaseIdx.coerceAtLeast(0)].name
                finished -> "Готово"
                else -> "Готов?"
            }
            Text(
                main,
                style = BodyStyle.copy(color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            )
            if (running) {
                Text(
                    "$remainSec",
                    style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.8f), fontSize = 20.sp)
                )
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                pattern.hint,
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                textAlign = TextAlign.Center
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PATTERNS.forEachIndexed { i, p ->
                    RelaxChip(p.title, i == patternIdx, accent) {
                        patternIdx = i
                        running = false
                        finished = false
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 3, 5).forEach { m ->
                    RelaxChip("$m мин", m == minutes, accent) { minutes = m }
                }
            }
            RelaxButton(if (running) "Стоп" else "Начать", accent) {
                if (running) {
                    running = false
                } else {
                    finished = false
                    startT = time.value
                    running = true
                }
            }
        }
    }
}
