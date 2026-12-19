package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.audio.MusicPulse
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Режим 3 «HYPERION 2099»: парящий многослойный энергетический реактор.
 * Кольцо-шкала частот, круговой спектр (64 луча), лазерные дуги от баса,
 * волны от удара бита и перспективная голографическая сетка внизу.
 * Рисование без аллокаций: кисти и массивы создаются один раз.
 */

private val HCyan = Color(0xFF22E6FF)
private val HMagenta = Color(0xFFFF2BD6)
private val HViolet = Color(0xFF8B5CFF)

private const val H_F_MIN = 88f
private const val H_F_SPAN = 20f
private const val H_PI = 3.1415927f
private const val H_DEG = 0.017453292f
private const val RAYS = 64
private const val PULSES = 4

// Геометрия: центр реактора и радиус в долях ширины/высоты
private const val CY = 0.40f
private const val RAD = 0.27f

private class HyperDraw(density: Float) {
    val glow = Stroke(width = 7f * density, cap = StrokeCap.Round)
    val core = Stroke(width = 2.4f * density, cap = StrokeCap.Round)
    val thin = Stroke(width = 1f * density)
    val pulseAge = FloatArray(PULSES) { 2f }
    var prevBeat = 0f
    var lastT = 0f
}

@Composable
fun HyperionScene(
    state: RadioSceneState,
    beatFlash: Float,
    onFreqSeek: (Float) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val seek by rememberUpdatedState(onFreqSeek)
    val tap by rememberUpdatedState(onTap)
    val freqNow by rememberUpdatedState(state.freqMhz)
    val beat by rememberUpdatedState(beatFlash)
    val playing by rememberUpdatedState(state.isPlaying)

    val density = LocalDensity.current.density
    val sd = remember(density) { HyperDraw(density) }

    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { n ->
                if (last != 0L) time.floatValue += ((n - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = n
            }
        }
    }

    Box(
        modifier = modifier
            .background(Color(0xFF05070D))
            .pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }
            .pointerInput(Unit) {
                // 1 — «джог-колесо»: ведём палец по кругу вокруг реактора (270° = весь диапазон);
                // 2 — горизонтальный жест по сетке внизу
                var mode = 0
                var startF = 0f
                var acc = 0f
                var prev = 0f
                var cx = 0f
                var cy = 0f
                detectDragGestures(
                    onDragStart = { o ->
                        cx = size.width * 0.5f
                        cy = size.height * CY
                        val r = size.width * RAD
                        val dx = o.x - cx
                        val dy = o.y - cy
                        val dist = sqrt(dx * dx + dy * dy)
                        startF = freqNow
                        acc = 0f
                        prev = atan2(dy, dx)
                        mode = when {
                            dist >= 0.3f * r && dist <= 1.75f * r -> 1
                            o.y > size.height * 0.56f && o.y < size.height * 0.70f -> 2
                            else -> 0
                        }
                    },
                    onDrag = { change, amount ->
                        if (mode == 1) {
                            change.consume()
                            val a = atan2(change.position.y - cy, change.position.x - cx)
                            var d = a - prev
                            if (d > H_PI) d -= 2f * H_PI
                            if (d < -H_PI) d += 2f * H_PI
                            prev = a
                            acc += d
                            seek((startF + acc / (1.5f * H_PI) * H_F_SPAN).coerceIn(H_F_MIN, H_F_MIN + H_F_SPAN))
                        } else if (mode == 2) {
                            change.consume()
                            acc += amount.x
                            seek((startF + acc / (size.width * 0.84f) * H_F_SPAN).coerceIn(H_F_MIN, H_F_MIN + H_F_SPAN))
                        }
                    },
                    onDragEnd = { mode = 0 },
                    onDragCancel = { mode = 0 },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.floatValue
            val b = beat.coerceIn(0f, 1f)
            val bands = MusicPulse.bands
            val k = if (playing) 1f else 0.5f
            val frac = ((freqNow - H_F_MIN) / H_F_SPAN).coerceIn(0f, 1f)

            // удар бита рождает расходящуюся волну
            val dt = (t - sd.lastT).coerceIn(0f, 0.05f)
            sd.lastT = t
            if (b >= 0.6f && sd.prevBeat < 0.6f) {
                for (i in 0 until PULSES) {
                    if (sd.pulseAge[i] >= 1f) {
                        sd.pulseAge[i] = 0f
                        break
                    }
                }
            }
            sd.prevBeat = b
            for (i in 0 until PULSES) if (sd.pulseAge[i] < 1f) sd.pulseAge[i] += dt / 0.9f

            drawFloor(sd, t, k)
            drawReactor(sd, t, bands, b, k, frac)
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val mh = maxHeight
            val freqText = remember((state.freqMhz * 10f + 0.5f).toInt()) {
                String.format(java.util.Locale.US, "%.1f", state.freqMhz)
            }
            Column(
                modifier = Modifier.fillMaxWidth().offset(y = mh * CY - 34.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(freqText, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("MHz", color = HCyan, fontSize = 11.sp)
                Text("${state.index + 1} / ${state.count}", color = HMagenta, fontSize = 11.sp)
            }
        }
    }
}

private fun DrawScope.drawFloor(sd: HyperDraw, t: Float, k: Float) {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f
    val y0 = h * 0.575f
    val y1 = h * 0.665f
    for (i in 0..12) {
        val xb = cx + (i - 6) * w * 0.10f
        drawLine(HCyan.copy(alpha = 0.16f * k), Offset(cx + (xb - cx) * 0.18f, y0), Offset(xb, y1), strokeWidth = 1f * density)
    }
    val shift = (t * 0.5f) % 1f
    for (i in 0..5) {
        val p = (i + shift) / 6f
        val y = y0 + (y1 - y0) * p * p
        drawLine(HViolet.copy(alpha = (0.10f + 0.35f * p) * k), Offset(w * 0.04f, y), Offset(w * 0.96f, y), strokeWidth = 1.2f * density)
    }
}

private fun DrawScope.drawReactor(sd: HyperDraw, t: Float, bands: FloatArray, beat: Float, k: Float, frac: Float) {
    val w = size.width
    val h = size.height
    val d = density
    val c = Offset(w * 0.5f, h * CY)
    val r = w * RAD
    val bass = bands[0].coerceIn(0f, 1f)

    // ядро: пульсирующее свечение и вращающийся шестиугольник
    val pulse = 1f + 0.12f * beat
    drawCircle(HViolet.copy(alpha = 0.10f * k), radius = r * 0.62f * pulse, center = c)
    drawCircle(HCyan.copy(alpha = 0.10f * k), radius = r * 0.46f * pulse, center = c)
    drawCircle(HMagenta.copy(alpha = (0.06f + 0.12f * beat) * k), radius = r * 0.30f * pulse, center = c)
    val hexR = r * 0.40f
    val hexA = t * 0.6f
    for (i in 0..5) {
        val a0 = hexA + i * (H_PI / 3f)
        val a1 = a0 + H_PI / 3f
        drawLine(
            HCyan.copy(alpha = 0.55f * k),
            Offset(c.x + cos(a0) * hexR, c.y + sin(a0) * hexR),
            Offset(c.x + cos(a1) * hexR, c.y + sin(a1) * hexR),
            strokeWidth = 1.6f * d,
        )
    }

    // лазерные дуги: длина зависит от баса
    for (i in 0..2) {
        val start = t * 55f + i * 120f
        val sweep = 36f + 70f * bass + 20f * beat
        val rr = r * 0.62f
        val tl = Offset(c.x - rr, c.y - rr)
        val sz = Size(2f * rr, 2f * rr)
        val col = if (i == 1) HMagenta else HCyan
        drawArc(col.copy(alpha = 0.22f * k), startAngle = start, sweepAngle = sweep, useCenter = false, topLeft = tl, size = sz, style = sd.glow)
        drawArc(col.copy(alpha = 0.95f * k), startAngle = start, sweepAngle = sweep, useCenter = false, topLeft = tl, size = sz, style = sd.core)
    }

    // шкала частот по кругу: 41 деление на 270°, пройденная часть ярче
    for (i in 0..40) {
        val u = i / 40f
        val a = (135f + 270f * u) * H_DEG
        val r0 = r * 0.76f
        val r1 = r0 + r * (if (i % 5 == 0) 0.09f else 0.05f)
        val on = u <= frac
        val col = if (on) HCyan else HViolet
        drawLine(
            col.copy(alpha = (if (on) 0.95f else 0.35f) * k),
            Offset(c.x + cos(a) * r0, c.y + sin(a) * r0),
            Offset(c.x + cos(a) * r1, c.y + sin(a) * r1),
            strokeWidth = 1.5f * d,
        )
    }
    // стрелка на текущей частоте
    val na = (135f + 270f * frac) * H_DEG
    drawLine(
        HMagenta, Offset(c.x + cos(na) * r * 0.68f, c.y + sin(na) * r * 0.68f),
        Offset(c.x + cos(na) * r * 0.99f, c.y + sin(na) * r * 0.99f), strokeWidth = 3f * d, cap = StrokeCap.Round,
    )
    drawCircle(HMagenta.copy(alpha = 0.45f), radius = 6f * d, center = Offset(c.x + cos(na) * r, c.y + sin(na) * r))

    // кольцо B (контр-вращение, тонкие штрихи) и кольцо A (толстые сегменты)
    val rb = r * 0.90f
    for (i in 0 until 24) {
        val s = -t * 25f + i * 15f
        drawArc(
            HViolet.copy(alpha = 0.6f * k), startAngle = s, sweepAngle = 8f, useCenter = false,
            topLeft = Offset(c.x - rb, c.y - rb), size = Size(2f * rb, 2f * rb), style = sd.thin,
        )
    }
    for (i in 0 until 12) {
        val s = t * 20f + i * 30f
        drawArc(
            HCyan.copy(alpha = 0.9f * k), startAngle = s, sweepAngle = 22f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(2f * r, 2f * r), style = sd.core,
        )
    }

    // круговой спектр: 64 луча, зеркально по 8 полосам MusicPulse
    val idle = 0.10f + 0.06f * sin(t * 1.6f)
    for (i in 0 until RAYS) {
        val u = i / RAYS.toFloat()
        val m = if (u < 0.5f) u * 2f else (1f - u) * 2f
        val pos = m * (bands.size - 1)
        val i0 = pos.toInt().coerceIn(0, bands.size - 2)
        val f = pos - i0
        var lvl = bands[i0] * (1f - f) + bands[i0 + 1] * f
        if (lvl < idle) lvl = idle
        val len = r * (0.06f + 0.50f * lvl.coerceAtMost(1f)) * (1f + 0.25f * beat)
        val a = (u * 2f * H_PI) + t * 0.15f
        val r0 = r * 1.08f
        val col = Color.hsv(190f + 110f * m, 0.85f, 1f)
        drawLine(
            col.copy(alpha = 0.9f * k),
            Offset(c.x + cos(a) * r0, c.y + sin(a) * r0),
            Offset(c.x + cos(a) * (r0 + len), c.y + sin(a) * (r0 + len)),
            strokeWidth = 2.6f * d, cap = StrokeCap.Round,
        )
    }

    // волны от бита
    for (i in 0 until PULSES) {
        val age = sd.pulseAge[i]
        if (age < 1f) {
            drawCircle(
                HMagenta.copy(alpha = (1f - age) * 0.7f * k), radius = r * (1f + 0.75f * age),
                center = c, style = sd.core,
            )
        }
    }
}
