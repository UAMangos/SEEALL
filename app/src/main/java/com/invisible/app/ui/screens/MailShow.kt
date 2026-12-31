package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Расписание мультфильма, секунды
private const val DROP = 2.6f
private const val CATCH = 3.9f
private const val RUN = 4.4f
private const val HIT = 6.2f
private const val UP = 8.4f
private const val GO = 9.0f
private const val GONE = 11.0f
private const val END = 14.0f

private val Ink = Color(0xFF1B1622)
private val Fur = Color(0xFF8D8A96)
private val FurDark = Color(0xFF4A4654)
private val Cream = Color(0xFFF3E9D8)
private val CapBlue = Color(0xFF2F63C8)

private fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
private fun ease(x: Float) = x * x * (3f - 2f * x)
private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k

/** Мультфильм доставки: голубь роняет письмо, енот-почтальон несёт его дальше. Тап пропускает. */
@Composable
internal fun MailShow(onFinish: () -> Unit) {
    val time = remember { mutableFloatStateOf(0f) }
    val finish by rememberUpdatedState(onFinish)
    val haptic = LocalHapticFeedback.current
    var skip by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        var bumped = false
        while (time.floatValue < END && !skip) {
            withFrameNanos { time.floatValue = (it - start) / 1_000_000_000f }
            if (!bumped && time.floatValue >= HIT) {
                bumped = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
        finish()
    }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { skip = true } }) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = part(time.floatValue, 0f, 0.4f) }) {
            mailScene(time.floatValue)
        }
        Text(
            "ВАШЕ ПИСЬМО\nБУДЕТ ДОСТАВЛЕНО\n«НАВЕРНОЕ»",
            style = BodyStyle.copy(
                color = Color(0xFFFFE066), fontSize = 28.sp, lineHeight = 40.sp,
                fontWeight = FontWeight.Black, textAlign = TextAlign.Center
            ),
            modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(20.dp).graphicsLayer {
                val k = part(time.floatValue, GONE + 0.3f, GONE + 1.1f)
                alpha = k
                // выпрыгивает с перелётом и чуть покачивается
                val pop = mix(0.3f, 1f, ease(k)) + 0.18f * sin(k * PI.toFloat())
                scaleX = pop
                scaleY = pop
                rotationZ = 3f * sin(time.floatValue * 4f) * k
            }
        )
    }
}

private fun DrawScope.mailScene(t: Float) {
    val w = size.width
    val h = size.height
    val u = minOf(w / 11f, h / 20f)
    val ground = h * 0.70f
    val poleX = w * 0.58f
    val tunnelX = w * 0.87f

    // небо, солнце, облака, холмы
    drawRect(Brush.verticalGradient(listOf(Color(0xFF5BB8F5), Color(0xFFBDE7FF), Color(0xFFFFE9C2))))
    drawCircle(Color(0x55FFD54A), 1.9f * u, Offset(w * 0.18f, h * 0.14f))
    drawCircle(Color(0xFFFFD54A), 1.2f * u, Offset(w * 0.18f, h * 0.14f))
    for (i in 0..2) {
        val x = (w * (0.15f + 0.38f * i) + t * u * (0.25f + 0.1f * i)) % (w + 4f * u) - 2f * u
        val y = h * (0.20f + 0.07f * (i % 2))
        for ((dx, r) in listOf(-0.9f to 0.6f, 0f to 0.95f, 1f to 0.65f)) {
            drawCircle(Color.White.copy(alpha = 0.92f), r * u, Offset(x + dx * u, y))
        }
    }
    drawOval(Color(0xFF8FD16B), Offset(-w * 0.3f, ground - 3.2f * u), Size(w, 7f * u))
    drawOval(Color(0xFF6FBF5A), Offset(w * 0.35f, ground - 2.4f * u), Size(w * 0.9f, 6f * u))
    // трава и дорога
    drawRect(Color(0xFF57A845), Offset(0f, ground), Size(w, h - ground))
    drawRect(Color(0xFF6B6673), Offset(0f, ground + 0.5f * u), Size(w, 2.2f * u))
    var mark = 0.4f * u
    while (mark < w) {
        drawRoundRect(Cream, Offset(mark, ground + 1.5f * u), Size(u, 0.18f * u), CornerRadius(0.09f * u))
        mark += 2f * u
    }

    // гора с тоннелем
    drawOval(Color(0xFF9A7B5F), Offset(tunnelX - 3.4f * u, ground - 5.2f * u), Size(7.4f * u, 8f * u))
    drawRect(Color(0xFF9A7B5F), Offset(tunnelX - 2.2f * u, ground - 1.5f * u), Size(w - tunnelX + 2.2f * u, 2.9f * u))
    val arch = Path().apply {
        moveTo(tunnelX - 1.7f * u, ground + 1.4f * u)
        lineTo(tunnelX - 1.7f * u, ground - 1.4f * u)
        arcTo(Rect(tunnelX - 1.7f * u, ground - 3.1f * u, tunnelX + 1.7f * u, ground + 0.3f * u), 180f, 180f, false)
        lineTo(tunnelX + 1.7f * u, ground + 1.4f * u)
        close()
    }
    drawPath(arch, Color(0xFF0B0810))
    drawPath(arch, Color(0xFFCBB59A), style = Stroke(0.35f * u))

    // столб: после удара дрожит
    val since = (t - HIT).coerceAtLeast(0f)
    val shake = if (t >= HIT) 7f * sin(since * 28f) * (1f - part(since, 0f, 1.2f)) else 0f
    rotate(shake, Offset(poleX, ground + 0.8f * u)) {
        drawRoundRect(Color(0xFF7A4E2B), Offset(poleX - 0.22f * u, ground - 5f * u), Size(0.44f * u, 5.8f * u), CornerRadius(0.15f * u))
        drawRoundRect(Color(0xFF5B3920), Offset(poleX - 1f * u, ground - 4.7f * u), Size(2f * u, 0.25f * u), CornerRadius(0.1f * u))
        for (dx in listOf(-0.8f, 0.8f)) drawCircle(Color(0xFFD9F2FF), 0.17f * u, Offset(poleX + dx * u, ground - 4.85f * u))
    }

    val feet = ground + 1.1f * u
    val hitX = poleX - 1.15f * u
    val catchX = w * 0.27f

    // енот
    if (t >= DROP + 0.3f && t < GONE) {
        val enter = ease(part(t, DROP + 0.3f, CATCH))
        var x = mix(-2f * u, catchX, enter)
        var y = feet
        var lean = 0f
        var squash = 1f
        var k = 1f
        var run = if (t < CATCH) 1f else 0f
        var dazed = false
        var hold = t >= CATCH
        if (t in CATCH..RUN) y -= sin(part(t, CATCH, RUN) * PI.toFloat()) * 1.4f * u
        if (t >= RUN) {
            val r = part(t, RUN, HIT)
            x = mix(catchX, hitX, r * r)
            run = 1f
            lean = 10f * r
        }
        if (t >= HIT) {
            val bounce = part(t, HIT, HIT + 0.55f)
            x = hitX - 1.5f * u * ease(bounce)
            y = feet - sin(bounce * PI.toFloat()) * 1.3f * u
            run = 0f
            lean = -24f * ease(bounce) * (1f - ease(part(t, UP, GO)))
            squash = if (since < 0.14f) 0.65f else mix(0.82f, 1f, ease(part(t, UP, GO)))
            dazed = t < UP
        }
        if (t >= GO) {
            val r = part(t, GO, GONE)
            x = mix(hitX - 1.5f * u, tunnelX, ease(r))
            y = feet - 0.5f * u * r
            run = 1f
            lean = 10f
            k = mix(1f, 0.55f, part(t, GO + 1f, GONE))
        }
        drawRaccoon(Offset(x, y), u * k, t, run, lean, squash, dazed, hold)
        // пыль из-под лап
        if (run > 0f && t >= RUN) for (i in 0..3) {
            val p = (t * 3f + i * 0.25f) % 1f
            drawCircle(Color.White.copy(alpha = 0.55f * (1f - p)), (0.15f + 0.35f * p) * u * k, Offset(x - (1f + 2f * p) * u * k, y - 0.1f * u))
        }
        if (t >= HIT && since < 0.3f) star(Offset(poleX - 0.4f * u, ground - 1.8f * u), (0.8f + 2f * since) * u, since * 200f, Color.White)
        if (dazed) for (i in 0..4) {
            val a = t * 4.5f + i * 2f * PI.toFloat() / 5f
            star(Offset(x - 0.3f * u + cos(a) * 1.3f * u, y - 3.9f * u + sin(a) * 0.4f * u), 0.28f * u, t * 120f, Color(0xFFFFE066))
        }
        // темнота тоннеля поглощает бегуна
        val dark = part(t, GONE - 0.8f, GONE)
        if (dark > 0f) clipPath(arch) { drawRect(Color(0xFF0B0810).copy(alpha = dark)) }
    }

    // голубь: прилетает с письмом, роняет, растерянно улетает
    val fx = part(t, 0.2f, 4.6f)
    val pigeon = Offset(mix(-3f * u, w + 4f * u, fx), h * 0.34f + 0.35f * u * sin(t * 6f) - 2.5f * u * ease(part(t, DROP, 4.6f)))
    if (fx < 1f) {
        scale(-1f, 1f, pivot = pigeon) {
            drawPigeon(
                pigeon, 0.85f * u, -1f, 0f, 0f, 0f, 0f, -8f + 78f * (0.5f + 0.5f * sin(t * 12f)),
                true, 0f, Color(0xFF39E6B0), Color(0xFF9B6BFF), t < DROP
            )
        }
    }
    // письмо падает, покачиваясь, прямо в лапы
    if (t in DROP..CATCH) {
        val f = part(t, DROP, CATCH)
        val from = Offset(mix(-3f * u, w + 4f * u, part(DROP, 0.2f, 4.6f)) + 1.5f * u, h * 0.34f)
        val to = Offset(catchX + 1.25f * u, feet - 2.1f * u - 1.4f * u * sin(part(CATCH, CATCH, RUN) * PI.toFloat()))
        val pos = Offset(mix(from.x, to.x, ease(f)) + 1.3f * u * sin(f * 3f * PI.toFloat()) * (1f - f), mix(from.y, to.y, f * f))
        drawEnvelope(pos, 1.5f * u, 35f * sin(f * 4f * PI.toFloat()))
    }

    // затемнение перед надписью
    drawRect(Color(0xFF0B0820).copy(alpha = 0.93f * part(t, GONE, GONE + 0.6f)))
}

private fun DrawScope.star(c: Offset, r: Float, deg: Float, color: Color) {
    val path = Path()
    for (i in 0 until 10) {
        val a = (deg + i * 36f) * PI.toFloat() / 180f
        val d = if (i % 2 == 0) r else r * 0.45f
        if (i == 0) path.moveTo(c.x + cos(a) * d, c.y + sin(a) * d) else path.lineTo(c.x + cos(a) * d, c.y + sin(a) * d)
    }
    path.close()
    drawPath(path, color)
    drawPath(path, Ink, style = Stroke(r * 0.12f))
}

/** Енот-почтальон, смотрит вправо. feet — точка под лапами. */
private fun DrawScope.drawRaccoon(
    feet: Offset, u: Float, t: Float, run: Float, lean: Float, squash: Float, dazed: Boolean, hold: Boolean
) {
    fun p(x: Float, y: Float) = Offset(feet.x + x * u, feet.y + y * u)
    fun oval(color: Color, x: Float, y: Float, rx: Float, ry: Float) {
        val at = p(x - rx, y - ry)
        drawOval(color, at, Size(2f * rx * u, 2f * ry * u))
        drawOval(Ink, at, Size(2f * rx * u, 2f * ry * u), style = Stroke(0.08f * u))
    }
    fun limb(a: Offset, b: Offset, width: Float, color: Color) {
        drawLine(Ink, a, b, (width + 0.14f) * u, cap = StrokeCap.Round)
        drawLine(color, a, b, width * u, cap = StrokeCap.Round)
    }
    val phase = t * 15f
    val bob = run * 0.14f * kotlin.math.abs(sin(phase))

    scale(1f, squash, pivot = feet) {
        rotate(lean, feet) {
            // пушистый хвост кольцами
            for (i in 6 downTo 0) {
                val x = -0.8f - i * 0.28f
                val y = -1.35f - i * i * 0.04f - bob + 0.12f * sin(t * 6f + i * 0.6f) * i / 3f
                drawCircle(Ink, (0.5f - i * 0.025f) * u, p(x, y))
                drawCircle(if (i % 2 == 0) Fur else FurDark, (0.43f - i * 0.025f) * u, p(x, y))
            }
            // ноги: бег по кругу
            for ((side, color) in listOf(PI.toFloat() to FurDark, 0f to Fur)) {
                val s = sin(phase + side) * run
                val lift = maxOf(0f, cos(phase + side)) * run
                val foot = p(s * 0.9f, -0.12f - lift * 0.5f)
                limb(p(0f, -1.1f - bob), foot, 0.36f, color)
                oval(Ink, s * 0.9f + 0.18f, -0.12f - lift * 0.5f, 0.38f, 0.17f)
            }
            limb(p(0f, -2f - bob), p(if (hold) 1f else -0.6f, if (hold) -1.75f else -1.2f), 0.28f, FurDark)
            oval(Fur, 0f, -1.75f - bob, 0.85f, 1.05f)
            oval(Cream, 0.25f, -1.6f - bob, 0.45f, 0.7f)

            // голова
            val hy = -3.25f - bob
            for (ex in listOf(-0.45f, 0.55f)) {
                oval(FurDark, ex, hy - 0.62f, 0.27f, 0.36f)
                drawCircle(Color(0xFFE8B7AE), 0.11f * u, p(ex, hy - 0.62f))
            }
            oval(Fur, 0.1f, hy, 0.95f, 0.78f)
            oval(Cream, 0.72f, hy + 0.3f, 0.52f, 0.34f)
            oval(FurDark, 0.48f, hy - 0.08f, 0.56f, 0.28f)
            for (ex in listOf(0.28f, 0.72f)) {
                if (dazed) {
                    // глаза крестиками
                    val c = p(ex, hy - 0.1f)
                    val d = 0.11f * u
                    drawLine(Color.White, c + Offset(-d, -d), c + Offset(d, d), 0.07f * u, StrokeCap.Round)
                    drawLine(Color.White, c + Offset(d, -d), c + Offset(-d, d), 0.07f * u, StrokeCap.Round)
                } else {
                    drawCircle(Color.White, 0.17f * u, p(ex, hy - 0.1f))
                    drawCircle(Ink, 0.09f * u, p(ex + 0.05f, hy - 0.09f))
                }
            }
            oval(Ink, 1.18f, hy + 0.2f, 0.17f, 0.14f)
            drawArc(Ink, 20f, 120f, false, p(0.45f, hy + 0.1f), Size(0.65f * u, 0.42f * u), style = Stroke(0.08f * u, cap = StrokeCap.Round))
            // фуражка почтальона
            oval(CapBlue, 0f, hy - 0.82f, 0.62f, 0.3f)
            limb(p(0.15f, hy - 0.62f), p(0.85f, hy - 0.62f), 0.14f, CapBlue)
            drawCircle(Color(0xFFFFD54A), 0.12f * u, p(0.2f, hy - 0.82f))

            // передняя лапа с письмом
            val hand = if (hold) p(1.25f, -1.85f - bob) else p(0.5f + 0.7f * sin(phase) * run, -1.3f - bob)
            if (hold) drawEnvelope(hand + Offset(0.15f * u, -0.15f * u), 1.4f * u, -8f)
            limb(p(0.3f, -2.15f - bob), hand, 0.3f, Fur)
            drawCircle(Ink, 0.22f * u, hand)
        }
    }
}
