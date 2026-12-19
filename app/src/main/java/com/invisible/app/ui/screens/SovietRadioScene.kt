package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.invisible.app.audio.MusicPulse
import kotlin.math.cos
import kotlin.math.sin

/*
 * Режим 1 «СССР Неон-Эфир»: ламповый приёмник с двумя разведёнными антеннами.
 * Между кончиками антенн бежит двухсторонняя неоновая волна (амплитуда = MusicPulse).
 * Рисование без аллокаций: пути и кисти создаются один раз, кадры считает withFrameNanos.
 */

private val Amber = Color(0xFFFFB347)
private val Cream = Color(0xFFFFE9C9)
private val Coral = Color(0xFFFF6B4A)
private val Metal = Color(0xFFC9B79A)
private val Cabinet = Color(0xFF1B1410)
private val Glass = Color(0xFF0E0A07)
private val Dark = Color(0xFF0B0907)
private val EyeGreen = Color(0xFFA8FF4D)

private const val F_MIN = 88f
private const val F_SPAN = 20f
private const val PI_F = 3.1415927f
private const val DEG = 0.017453292f
private const val WAVE_N = 56

// Геометрия сцены в долях экрана
private const val BX0 = 0.08f
private const val BX1 = 0.92f
private const val BY0 = 0.38f
private const val BY1 = 0.62f

private class SovietDraw(density: Float) {
    val pathA = Path()
    val pathB = Path()
    val glow = Stroke(width = 9f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val core = Stroke(width = 3f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val thin = Stroke(width = 1.2f * density)
    var eye = 0f
}

@Composable
fun SovietRadioScene(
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
    val sd = remember(density) { SovietDraw(density) }

    // Время сцены: секунды, обновляется каждый кадр; читается только в блоке рисования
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
            .background(Color(0xFF080706))
            .pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }
            .pointerInput(Unit) {
                // Ручка настройки: горизонтальный жест по корпусу крутит частоту (станции из списка)
                var active = false
                var startF = 0f
                var acc = 0f
                detectDragGestures(
                    onDragStart = { o ->
                        active = o.y > size.height * 0.24f && o.y < size.height * 0.70f
                        startF = freqNow
                        acc = 0f
                    },
                    onDrag = { change, amount ->
                        if (active) {
                            change.consume()
                            acc += amount.x
                            val span = size.width * (BX1 - BX0)
                            seek((startF + acc / span * F_SPAN).coerceIn(F_MIN, F_MIN + F_SPAN))
                        }
                    },
                    onDragEnd = { active = false },
                    onDragCancel = { active = false },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.floatValue
            val b = beat.coerceIn(0f, 1f)
            val bands = MusicPulse.bands
            val alphaMul = if (playing) 1f else 0.55f
            val frac = ((freqNow - F_MIN) / F_SPAN).coerceIn(0f, 1f)

            // сглаженный уровень для «магического глаза»
            val target = ((bands[0] + bands[1] + bands[2]) / 3f * 1.4f + b * 0.5f).coerceIn(0f, 1f)
            sd.eye += (target - sd.eye) * 0.25f

            drawCabinet(sd, b)
            drawGrille(t, bands[0].coerceIn(0f, 1f))
            drawDial(sd, frac)
            drawEyeAndKnob(sd, frac)
            drawAntennas(b)
            drawWaves(sd, t, bands, b, alphaMul)
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val mw = maxWidth
            val mh = maxHeight
            val freqText = remember((state.freqMhz * 10f + 0.5f).toInt()) {
                String.format(java.util.Locale.US, "%.1f", state.freqMhz)
            }
            Text("НЕОН-ЭФИР", color = Amber.copy(alpha = 0.6f), fontSize = 9.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.offset(mw * 0.12f, mh * 0.386f))
            Text("УКВ", color = Amber, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.offset(mw * 0.45f, mh * 0.408f))
            Text("КВ", color = Amber.copy(alpha = 0.35f), fontSize = 10.sp,
                modifier = Modifier.offset(mw * 0.62f, mh * 0.408f))
            Text("СВ", color = Amber.copy(alpha = 0.35f), fontSize = 10.sp,
                modifier = Modifier.offset(mw * 0.76f, mh * 0.408f))
            Text(freqText, color = Cream, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.offset(mw * 0.46f, mh * 0.424f))
            Text("MHz", color = Coral, fontSize = 10.sp,
                modifier = Modifier.offset(mw * 0.68f, mh * 0.441f))
        }
    }
}

/** Мгновенная высота волны в точке u (0..1) для прямой (слева направо) или обратной волны. */
private fun waveY(
    u: Float, fwd: Boolean, t: Float, y0: Float, sag: Float, ampPx: Float,
    bands: FloatArray, beat: Float,
): Float {
    val env = sin(PI_F * u)
    val pos = u * (bands.size - 1)
    val i0 = pos.toInt().coerceIn(0, bands.size - 2)
    val f = pos - i0
    var lvl = bands[i0] * (1f - f) + bands[i0 + 1] * f
    val idle = 0.14f + 0.08f * sin(t * 1.7f)
    if (lvl < idle) lvl = idle
    val a = ampPx * (0.35f + 0.65f * lvl.coerceAtMost(1f) + 0.35f * beat) * env
    val s = if (fwd) sin(u * 14f - t * 5.2f) else sin(u * 11f + t * 4.4f + 1.3f)
    return y0 + sag * env + a * s
}

private fun DrawScope.drawWaves(sd: SovietDraw, t: Float, bands: FloatArray, beat: Float, alphaMul: Float) {
    val w = size.width
    val h = size.height
    val xl = w * 0.08f
    val xr = w * 0.92f
    val y0 = h * 0.265f
    val sag = h * 0.018f
    val amp = h * 0.045f
    val hueA = (t * 38f) % 360f
    val hueB = (hueA + 150f) % 360f
    val colA = Color.hsv(hueA, 0.7f, 1f)
    val colB = Color.hsv(hueB, 0.7f, 1f)

    for (pass in 0..1) {
        val fwd = pass == 0
        val p = if (fwd) sd.pathA else sd.pathB
        p.rewind()
        for (i in 0..WAVE_N) {
            val u = i / WAVE_N.toFloat()
            val x = xl + (xr - xl) * u
            val y = waveY(u, fwd, t, y0, sag, amp, bands, beat)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        val c = if (fwd) colA else colB
        drawPath(p, c.copy(alpha = 0.22f * alphaMul), style = sd.glow)
        drawPath(p, c.copy(alpha = 0.95f * alphaMul), style = sd.core)
    }

    // импульсы: один бежит слева направо, другой справа налево
    for (k in 0..1) {
        val fwd = k == 0
        val u = if (fwd) (t * 0.42f) % 1f else 1f - ((t * 0.35f + 0.5f) % 1f)
        val x = xl + (xr - xl) * u
        val y = waveY(u, fwd, t, y0, sag, amp, bands, beat)
        val c = if (fwd) colA else colB
        drawCircle(c.copy(alpha = 0.35f * alphaMul), radius = (9f + 5f * beat) * density, center = Offset(x, y))
        drawCircle(Color.White.copy(alpha = 0.95f * alphaMul), radius = 3.2f * density, center = Offset(x, y))
    }
}

private fun DrawScope.drawAntenna(bx: Float, by: Float, tx: Float, ty: Float, pulse: Float) {
    val d = density
    val x1 = bx + (tx - bx) * 0.38f
    val y1 = by + (ty - by) * 0.38f
    val x2 = bx + (tx - bx) * 0.70f
    val y2 = by + (ty - by) * 0.70f
    drawLine(Metal, Offset(bx, by), Offset(x1, y1), strokeWidth = 5f * d, cap = StrokeCap.Round)
    drawLine(Metal, Offset(x1, y1), Offset(x2, y2), strokeWidth = 3.6f * d, cap = StrokeCap.Round)
    drawLine(Metal, Offset(x2, y2), Offset(tx, ty), strokeWidth = 2.2f * d, cap = StrokeCap.Round)
    drawCircle(Metal.copy(alpha = 0.6f), radius = 7f * d, center = Offset(bx, by))
    drawCircle(Metal, radius = 3.4f * d, center = Offset(x1, y1))
    drawCircle(Metal, radius = 2.6f * d, center = Offset(x2, y2))
    drawCircle(Amber.copy(alpha = 0.25f), radius = (9f + 6f * pulse) * d, center = Offset(tx, ty))
    drawCircle(Cream, radius = 3.2f * d, center = Offset(tx, ty))
}

private fun DrawScope.drawAntennas(beat: Float) {
    val w = size.width
    val h = size.height
    drawAntenna(w * 0.26f, h * BY0, w * 0.08f, h * 0.265f, beat)
    drawAntenna(w * 0.74f, h * BY0, w * 0.92f, h * 0.265f, beat)
}

private fun DrawScope.drawCabinet(sd: SovietDraw, beat: Float) {
    val w = size.width
    val h = size.height
    val d = density
    val tl = Offset(w * BX0, h * BY0)
    val sz = Size(w * (BX1 - BX0), h * (BY1 - BY0))
    drawRoundRect(Cabinet, topLeft = tl, size = sz, cornerRadius = CornerRadius(34f * d, 34f * d))
    drawRoundRect(
        Amber.copy(alpha = 0.35f + 0.3f * beat), topLeft = tl, size = sz,
        cornerRadius = CornerRadius(34f * d, 34f * d), style = sd.core,
    )
    drawRoundRect(
        Amber.copy(alpha = 0.12f), topLeft = Offset(tl.x + 6f * d, tl.y + 6f * d),
        size = Size(sz.width - 12f * d, sz.height - 12f * d),
        cornerRadius = CornerRadius(28f * d, 28f * d), style = sd.thin,
    )
}

private fun DrawScope.drawGrille(t: Float, bass: Float) {
    val w = size.width
    val h = size.height
    val d = density
    val gx0 = w * 0.12f
    val gx1 = w * 0.38f
    val gy0 = h * 0.42f
    val gy1 = h * 0.60f
    drawRoundRect(
        Glass, topLeft = Offset(gx0 - 8f * d, gy0 - 8f * d),
        size = Size(gx1 - gx0 + 16f * d, gy1 - gy0 + 16f * d), cornerRadius = CornerRadius(14f * d, 14f * d),
    )
    for (i in 0..8) {
        val y = gy0 + (gy1 - gy0) * i / 8f + bass * 2.2f * d * sin(t * 40f + i)
        drawLine(Amber.copy(alpha = 0.45f), Offset(gx0, y), Offset(gx1, y), strokeWidth = 2.2f * d, cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawDial(sd: SovietDraw, frac: Float) {
    val w = size.width
    val h = size.height
    val d = density
    val wx0 = w * 0.42f
    val wx1 = w * 0.88f
    val wy0 = h * 0.405f
    val wy1 = h * 0.52f
    drawRoundRect(Glass, Offset(wx0, wy0), Size(wx1 - wx0, wy1 - wy0), CornerRadius(10f * d, 10f * d))
    drawRoundRect(
        Amber.copy(alpha = 0.5f), Offset(wx0, wy0), Size(wx1 - wx0, wy1 - wy0),
        CornerRadius(10f * d, 10f * d), style = sd.thin,
    )
    val tx0 = w * 0.44f
    val tx1 = w * 0.86f
    val yb = h * 0.512f
    for (i in 0..40) {
        val x = tx0 + (tx1 - tx0) * i / 40f
        val len = if (i % 5 == 0) 12f * d else 6f * d
        drawLine(Amber.copy(alpha = 0.6f), Offset(x, yb - len), Offset(x, yb), strokeWidth = 1.5f * d)
    }
    val nx = tx0 + (tx1 - tx0) * frac
    drawLine(Coral, Offset(nx, h * 0.468f), Offset(nx, h * 0.518f), strokeWidth = 3f * d, cap = StrokeCap.Round)
    drawCircle(Coral.copy(alpha = 0.3f), radius = 6f * d, center = Offset(nx, h * 0.468f))
}

private fun DrawScope.drawEyeAndKnob(sd: SovietDraw, frac: Float) {
    val w = size.width
    val h = size.height
    val d = density

    // «магический глаз» 6Е5С: тёмный сектор сужается на громких местах
    val ec = Offset(w * 0.80f, h * 0.572f)
    val er = w * 0.045f
    drawCircle(Dark, radius = er * 1.35f, center = ec)
    drawCircle(Amber.copy(alpha = 0.35f), radius = er * 1.35f, center = ec, style = sd.thin)
    drawCircle(EyeGreen.copy(alpha = 0.18f + 0.15f * sd.eye), radius = er * 1.9f, center = ec)
    drawCircle(EyeGreen.copy(alpha = 0.85f), radius = er, center = ec)
    val shadow = 110f * (1f - sd.eye) + 6f
    drawArc(
        Dark, startAngle = -90f - shadow / 2f, sweepAngle = shadow, useCenter = true,
        topLeft = Offset(ec.x - er, ec.y - er), size = Size(2f * er, 2f * er),
    )
    drawCircle(Dark, radius = er * 0.22f, center = ec)

    // ручка настройки: поворот по частоте (270°)
    val kc = Offset(w * 0.56f, h * 0.572f)
    val kr = w * 0.05f
    drawCircle(Color(0xFF241A13), radius = kr, center = kc)
    drawCircle(Metal.copy(alpha = 0.6f), radius = kr, center = kc, style = sd.thin)
    val ang = (135f + 270f * frac) * DEG
    val dx = cos(ang)
    val dy = sin(ang)
    drawLine(
        Coral, Offset(kc.x + dx * kr * 0.35f, kc.y + dy * kr * 0.35f),
        Offset(kc.x + dx * kr * 0.9f, kc.y + dy * kr * 0.9f), strokeWidth = 3f * d, cap = StrokeCap.Round,
    )
}
