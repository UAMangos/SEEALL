package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import kotlin.math.cos
import kotlin.math.sin

// Объёмные значки разделов Relax: стекло, металл, свет сверху слева.

// Offset — value-класс, vararg для него запрещён, поэтому две перегрузки.
private fun poly(a: Offset, b: Offset, c: Offset) = Path().apply {
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    close()
}

private fun poly(a: Offset, b: Offset, c: Offset, d: Offset) = Path().apply {
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    lineTo(d.x, d.y)
    close()
}

/** Мудрость: стеклянная призма раскладывает белый луч в спектр. */
internal fun DrawScope.prismIcon(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    drawLine(Color.White.copy(alpha = 0.9f), at(-1.6f, 0.35f), at(-0.45f, 0.05f), r * 0.07f, StrokeCap.Round)
    val rays = longArrayOf(0xFFFF4D6D, 0xFFFF9F1C, 0xFFFFE45E, 0xFF4DEEA0, 0xFF3AB8FF, 0xFFA66BFF)
    rays.forEachIndexed { i, v ->
        val end = at(1.6f, -0.35f + i * 0.2f)
        drawLine(Color(v).copy(alpha = 0.25f), at(0.35f, 0f), end, r * 0.22f, StrokeCap.Round)
        drawLine(Color(v), at(0.35f, 0f), end, r * 0.07f, StrokeCap.Round)
    }
    val top = at(-0.2f, -1.2f); val left = at(-1.05f, 0.75f); val right = at(0.6f, 0.75f)
    val top2 = at(0.22f, -1.38f); val right2 = at(1.0f, 0.52f)
    drawPath(poly(top, top2, right2, right), Brush.linearGradient(listOf(accent.copy(alpha = 0.75f), Color(0xCC101A3A)), top2, right))
    drawPath(poly(top, right, left), Brush.linearGradient(listOf(Color(0xB0FFFFFF), accent.copy(alpha = 0.35f), Color(0x90142050)), top, right))
    val edge = Color.White.copy(alpha = 0.85f)
    for ((a, b) in listOf(top to left, left to right, right to top, top to top2, top2 to right2, right2 to right))
        drawLine(edge, a, b, r * 0.045f, StrokeCap.Round)
}

/** Рисуем: металлический стилус ведёт световую линию. */
internal fun DrawScope.stylusIcon(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    val line = Path().apply {
        moveTo(c.x - 1.5f * r, c.y + 0.7f * r)
        cubicTo(c.x - 0.9f * r, c.y - 1.3f * r, c.x - 0.5f * r, c.y + 1.7f * r, c.x + 0.35f * r, c.y + 0.45f * r)
    }
    val ink = Brush.linearGradient(listOf(Color(0xFF3AF0FF), accent, Color(0xFFFF4FA3)), at(-1.5f, 0f), at(0.4f, 0f))
    drawPath(line, ink, alpha = 0.25f, style = Stroke(r * 0.5f, cap = StrokeCap.Round))
    drawPath(line, ink, style = Stroke(r * 0.17f, cap = StrokeCap.Round))
    val tip = at(0.35f, 0.45f)
    rotate(40f, tip) {
        val w = r * 0.42f
        val body = Brush.horizontalGradient(listOf(Color(0xFFF4F7FF), Color(0xFF8C97B0), Color(0xFF2A3147)), tip.x - w / 2, tip.x + w / 2)
        drawPath(poly(tip, Offset(tip.x + w / 2, tip.y - r * 0.55f), Offset(tip.x - w / 2, tip.y - r * 0.55f)), body)
        drawRect(body, Offset(tip.x - w / 2, tip.y - r * 1.9f), Size(w, r * 1.35f))
        drawOval(Color(0xFFDCE3F2), Offset(tip.x - w / 2, tip.y - r * 2.0f), Size(w, r * 0.2f))
        drawRect(accent, Offset(tip.x - w / 2, tip.y - r * 0.75f), Size(w, r * 0.12f))
    }
    drawCircle(Color.White, r * 0.09f, tip)
}

/** Фото: объектив с лепестками диафрагмы. */
internal fun DrawScope.lensIcon(c: Offset, r: Float, accent: Color) {
    for (i in 6 downTo 1) drawCircle(Color(0xFF1B2134), r * 1.3f, Offset(c.x + i * r * 0.035f, c.y + i * r * 0.025f))
    drawCircle(Brush.linearGradient(listOf(Color(0xFFF1F4FC), Color(0xFF5B6680), Color(0xFFB9C2D8)),
        Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), r * 1.3f, c)
    drawCircle(Color(0xFF070A14), r * 1.08f, c)
    drawCircle(accent, r * 0.98f, c, style = Stroke(r * 0.05f))
    val glass = Brush.radialGradient(listOf(Color(0xFF7CF3FF), Color(0xFF3552D6), Color(0xFF12082E)),
        Offset(c.x - r * 0.3f, c.y - r * 0.3f), r * 1.3f)
    drawCircle(glass, r * 0.86f, c)
    val k = r * 0.86f
    for (i in 0 until 6) rotate(i * 60f, c) {
        drawPath(poly(Offset(c.x + k, c.y), Offset(c.x + k * 0.5f, c.y + k * 0.866f), Offset(c.x + k * 0.2f, c.y + k * 0.35f)),
            Color(0xE0141A2E))
        drawLine(Color(0x88B9C8F0), Offset(c.x + k, c.y), Offset(c.x + k * 0.2f, c.y + k * 0.35f), r * 0.03f)
    }
    drawArc(Color.White.copy(alpha = 0.8f), 200f, 70f, false, Offset(c.x - r * 0.65f, c.y - r * 0.65f),
        Size(r * 1.3f, r * 1.3f), style = Stroke(r * 0.1f, cap = StrokeCap.Round))
}

/** Морзянка: излучатель передаёт SOS. Только примитивы — без выделений памяти в кадре. */
internal fun DrawScope.signalIcon(c: Offset, r: Float, accent: Color, t: Float) {
    val src = Offset(c.x - r * 0.95f, c.y)
    val on = "1010100111011101110010101000000"[(t * 6f).toInt() % 31] == '1'
    // наклонная орбита из точек
    for (i in 0 until 24) {
        val a = i * 0.2618f + t * 0.8f
        drawCircle(accent.copy(alpha = 0.35f + 0.3f * sin(a)), r * 0.045f,
            Offset(src.x + cos(a) * r * 0.85f, src.y + sin(a) * r * 0.32f + cos(a) * r * 0.3f))
    }
    if (on) drawCircle(accent.copy(alpha = 0.25f), r * 0.8f, src)
    val core = if (on) accent else Color(0xFF3B4A66)
    drawCircle(lerp(core, Color.Black, 0.5f), r * 0.5f, src)
    drawCircle(core, r * 0.4f, Offset(src.x - r * 0.05f, src.y - r * 0.05f))
    drawCircle(lerp(core, Color.White, 0.6f), r * 0.2f, Offset(src.x - r * 0.14f, src.y - r * 0.14f))
    // бегущая лента ··· ——— ···
    var x = 0f
    for (i in 0 until 9) {
        val len = if (i in 3..5) 0.34f else 0f
        val p = (x + t * 0.6f) % 3.4f
        x += len + 0.3f
        if (p > 2f) continue
        val alpha = minOf(1f, p * 3f, (2f - p) * 2f).coerceAtLeast(0f)
        val a = Offset(c.x + (p - 0.35f) * r, c.y)
        val b = Offset(a.x + len * r, c.y)
        drawLine(accent.copy(alpha = alpha * 0.3f), a, b, r * 0.34f, StrokeCap.Round)
        drawLine(accent.copy(alpha = alpha), a, b, r * 0.17f, StrokeCap.Round)
        drawLine(Color.White.copy(alpha = alpha * 0.8f), a, b, r * 0.06f, StrokeCap.Round)
    }
}
