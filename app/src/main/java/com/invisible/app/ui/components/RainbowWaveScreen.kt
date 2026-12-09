package com.invisible.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Радужная синусоидальная волна (из wave_widget.py, режим "idle").
 *
 * Время берётся из общего frameSeconds() (GraphicsKit.kt). Рисуется чистым Canvas, без bitmap-буфера: шлейф - это "призраки" волны с прошлой фазой,
 * свечение - широкие полупрозрачные обводки с BlendMode.Plus. Вся анимация читается только
 * в фазе draw, поэтому recomposition на каждом кадре не происходит. Частота кадров = частота экрана.
 *
 * [heightScale] - во сколько раз увеличить высоту волны относительно оригинала (на телефоне в портрете ~2).
 * [pulse] - необязательная "пульсация" 0..1 (например, уровень музыки); 0 = спокойная волна.
 * Рассчитано на тёмный фон.
 */
@Composable
fun RainbowWaveScreen(
    modifier: Modifier = Modifier,
    heightScale: Float = 1f,
    pulse: () -> Float = { 0f },
) {
    val clock = frameSeconds()          // общий кадровый таймер из GraphicsKit.kt
    val path = remember { Path() }
    val smooth = remember { floatArrayOf(0f) }      // сглаженная пульсация: быстрый рост, плавный спад

    Canvas(modifier) {
        val timeSec = clock.value       // читается только в draw: без рекомпозиции
        val w = size.width
        val phase = timeSec * 0.45f
        val shift = ((timeSec * 0.024f) % 1f) * w
        val target = pulse().coerceIn(0f, 1f)
        smooth[0] += (target - smooth[0]) * (if (target > smooth[0]) 0.35f else 0.06f)
        val amp = 1f + smooth[0] * 0.3f

        val brush1 = Brush.horizontalGradient(
            colors = RAINBOW, startX = shift, endX = shift + w, tileMode = TileMode.Repeated
        )
        val brush2 = Brush.horizontalGradient(
            colors = RAINBOW, startX = shift + w * 0.5f, endX = shift + w * 1.5f, tileMode = TileMode.Repeated
        )

        // шлейф: волна с прошлой фазой, всё слабее
        for (i in TRAIL downTo 1) {
            buildWave(path, phase - i * 0.10f, true, amp, heightScale)
            drawWave(path, brush1, 3f, 0.16f * (1f - i / (TRAIL + 1f)))
        }

        // основная волна: свечение + тело + яркая сердцевина
        buildWave(path, phase, true, amp, heightScale)
        drawWave(path, brush1, 12f, 0.10f)
        drawWave(path, brush1, 5f, 0.28f)
        drawWave(path, brush1, 2.2f, 0.95f)

        // вторая, тонкая волна с противоположным оттенком
        buildWave(path, phase, false, amp, heightScale)
        drawWave(path, brush2, 8f, 0.08f)
        drawWave(path, brush2, 1.6f, 0.60f)
    }
}

private const val TRAIL = 5
private val RAINBOW: List<Color> = List(13) { i -> Color.hsv((i % 12) * 30f, 0.9f, 1f) }

private fun DrawScope.drawWave(path: Path, brush: Brush, widthDp: Float, alpha: Float) {
    drawPath(
        path = path,
        brush = brush,
        alpha = alpha,
        style = Stroke(width = widthDp.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        blendMode = BlendMode.Plus,
    )
}

private fun DrawScope.buildWave(path: Path, phase: Float, main: Boolean, amp: Float, heightScale: Float) {
    path.reset()
    val w = size.width
    val h = min(size.height, w * 0.34f * heightScale)          // форма как в оригинале (1000x340), по центру
    val cy = size.height / 2f
    val twoPi = (2.0 * PI).toFloat()
    val cyc = 2f + 0.3f * sin(phase * 0.06f)
    val breathe = (1f + 0.08f * sin(phase * 0.18f)) * amp
    val step = max(6f, w / 140f)
    val n = (w / step).toInt() + 1
    for (i in 0..n) {
        val x = min(i * step, w)
        val t = x / w
        val env = sin(PI.toFloat() * t).coerceAtLeast(0f).pow(0.6f)
        val y = if (main) {
            (sin(twoPi * cyc * t + phase) + 0.25f * sin(twoPi * cyc * 2.3f * t - phase * 1.4f)) / 1.35f * 0.20f
        } else {
            sin(twoPi * cyc * t - phase * 0.5f + 1.2f) * 0.13f
        }
        val py = cy + y * env * h * breathe
        if (i == 0) path.moveTo(x, py) else path.lineTo(x, py)
    }
}
