package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonMagenta
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val LIFE_S = 18f

private class MStroke(val hue: Float, born: Float) {
    var xs = FloatArray(128)
    var ys = FloatArray(128)
    var n = 0
    var last = born

    fun add(x: Float, y: Float, now: Float) {
        if (n > 0) {
            val dx = x - xs[n - 1]
            val dy = y - ys[n - 1]
            if (dx * dx + dy * dy < 16f) return
        }
        if (n >= 700) return
        if (n == xs.size) {
            xs = xs.copyOf(n * 2)
            ys = ys.copyOf(n * 2)
        }
        xs[n] = x
        ys[n] = y
        n++
        last = now
    }
}

@Composable
fun RelaxMandalaScreen(onBack: () -> Unit) {
    val time = rememberRelaxTime()
    val strokes = remember { ArrayList<MStroke>() }
    var sym by remember { mutableIntStateOf(8) }
    var mirror by remember { mutableStateOf(true) }
    var dissolve by remember { mutableStateOf(true) }
    var drew by remember { mutableStateOf(false) }
    val path = remember { Path() }
    val accent = NeonMagenta

    LaunchedEffect(Unit) {
        while (true) {
            if (dissolve) {
                val now = time.value
                strokes.removeAll { now - it.last > LIFE_S }
            }
            delay(1000)
        }
    }

    RelaxFrame(title = "Мандала", onBack = onBack, accent = accent) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val st = MStroke(((time.value * 0.05f) % 1f), time.value)
                        strokes.add(st)
                        drew = true
                        st.add(down.position.x - cx, down.position.y - cy, time.value)
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull() ?: break
                            if (!ch.pressed) break
                            st.add(ch.position.x - cx, ch.position.y - cy, time.value)
                            ch.consume()
                        }
                    }
                }
        ) {
            val now = time.value
            val cx = size.width / 2f
            val cy = size.height / 2f
            // тонкие направляющие лучи
            val twoPi = (2.0 * PI).toFloat()
            for (k in 0 until sym) {
                val a = k * twoPi / sym
                drawLine(
                    Color.White.copy(alpha = 0.04f),
                    Offset(cx, cy),
                    Offset(cx + cos(a) * size.width, cy + sin(a) * size.width),
                    strokeWidth = 1f
                )
            }
            for (st in strokes) {
                if (st.n < 2) continue
                val alpha = if (dissolve) (1f - (now - st.last) / LIFE_S).coerceIn(0f, 1f) else 1f
                if (alpha <= 0.01f) continue
                val col = neonColor(st.hue + now * 0.02f)
                val passes = if (mirror) 2 else 1
                for (k in 0 until sym) {
                    val a = k * twoPi / sym
                    val ca = cos(a)
                    val sa = sin(a)
                    for (m in 0 until passes) {
                        path.reset()
                        for (i in 0 until st.n) {
                            val x = st.xs[i]
                            val y = if (m == 1) -st.ys[i] else st.ys[i]
                            val rx = x * ca - y * sa + cx
                            val ry = x * sa + y * ca + cy
                            if (i == 0) path.moveTo(rx, ry) else path.lineTo(rx, ry)
                        }
                        drawPath(path, col.copy(alpha = 0.16f * alpha), style = Stroke(width = 11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        drawPath(path, col.copy(alpha = 0.95f * alpha), style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!drew) {
                Text(
                    "Рисуй пальцем: линия повторяется лучами",
                    style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(6, 8, 12).forEach { n -> RelaxChip("$n", n == sym, accent) { sym = n } }
                RelaxChip("Зеркало", mirror, accent) { mirror = !mirror }
                RelaxChip("Растворять", dissolve, accent) { dissolve = !dissolve }
            }
            RelaxChip("Очистить", false, accent) {
                strokes.clear()
                drew = false
            }
        }
    }
}
