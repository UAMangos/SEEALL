package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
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

/** Мудрость: раскрытая книга, над ней загорается мысль. */
internal fun DrawScope.bookIcon(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    drawPath(poly(at(-1.55f, 0.15f), at(0f, 0.55f), at(0f, 1.3f), at(-1.55f, 0.85f)), lerp(accent, Color.Black, 0.55f))
    drawPath(poly(at(1.55f, 0.15f), at(0f, 0.55f), at(0f, 1.3f), at(1.55f, 0.85f)), lerp(accent, Color.Black, 0.7f))
    drawPath(poly(at(-1.4f, -0.1f), at(0f, 0.35f), at(0f, 1.1f), at(-1.4f, 0.65f)),
        Brush.linearGradient(listOf(Color(0xFFFFF8E7), Color(0xFFB9A988)), at(-1.4f, 0f), at(0f, 1f)))
    drawPath(poly(at(1.4f, -0.1f), at(0f, 0.35f), at(0f, 1.1f), at(1.4f, 0.65f)),
        Brush.linearGradient(listOf(Color(0xFFF4E9CF), Color(0xFF8F8268)), at(1.4f, 0f), at(0f, 1f)))
    for (i in 0..2) {
        val y = 0.2f + i * 0.2f
        drawLine(Color(0x664A3B20), at(-1.15f, y), at(-0.25f, y + 0.29f), r * 0.045f, StrokeCap.Round)
        drawLine(Color(0x664A3B20), at(1.15f, y), at(0.25f, y + 0.29f), r * 0.045f, StrokeCap.Round)
    }
    val bulb = at(0f, -0.65f)
    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.7f), Color.Transparent), bulb, r), r, bulb)
    drawCircle(Brush.radialGradient(listOf(Color.White, accent), at(-0.12f, -0.8f), r * 0.55f), r * 0.42f, bulb)
    for (i in -2..2) rotate(i * 45f, bulb) {
        drawLine(accent, at(0f, -1.2f), at(0f, -1.45f), r * 0.08f, StrokeCap.Round)
    }
}

/** Рисуем: объёмная палитра с каплями краски и кисть. */
internal fun DrawScope.paletteIcon(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    val size = Size(r * 2.7f, r * 2.1f)
    drawOval(lerp(accent, Color.Black, 0.65f), at(-1.45f, -0.85f), size)
    drawOval(Brush.linearGradient(listOf(Color(0xFFFFE2B8), Color(0xFFB9793F)), at(-1.3f, -1f), at(1.2f, 1.2f)), at(-1.45f, -1.05f), size)
    drawCircle(Color(0xFF1A1020), r * 0.24f, at(-0.1f, 0.5f))
    val paints = longArrayOf(0xFFFF3B5C, 0xFFFFD54A, 0xFF4DEEA0, 0xFF3AB8FF, 0xFFB66CFF)
    paints.forEachIndexed { i, v ->
        val p = at(-1.0f + i * 0.38f, if (i == 0) 0.2f else -0.45f - (if (i == 2) 0.2f else 0f))
        drawCircle(lerp(Color(v), Color.Black, 0.4f), r * 0.21f, Offset(p.x, p.y + r * 0.06f))
        drawCircle(Color(v), r * 0.2f, p)
        drawCircle(Color.White.copy(alpha = 0.8f), r * 0.055f, Offset(p.x - r * 0.06f, p.y - r * 0.07f))
    }
    drawLine(Color(0xFF5A2E12), at(0.25f, 0.55f), at(1.55f, -1.2f), r * 0.24f, StrokeCap.Round)
    drawLine(Color(0xFFD88A45), at(0.22f, 0.51f), at(1.52f, -1.24f), r * 0.08f, StrokeCap.Round)
    drawLine(Color(0xFFDCE3F2), at(0.2f, 0.62f), at(0.45f, 0.28f), r * 0.28f)
    drawLine(accent, at(0.2f, 0.62f), at(-0.05f, 0.98f), r * 0.22f, StrokeCap.Round)
}

/** Фото: объёмная камера с объективом и вспышкой. */
internal fun DrawScope.cameraIcon(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    val round = CornerRadius(r * 0.3f)
    drawRoundRect(lerp(accent, Color.Black, 0.7f), at(-1.4f, -0.65f), Size(r * 2.9f, r * 1.95f), round)
    drawRoundRect(Color(0xFF8792AC), at(-0.65f, -1.15f), Size(r * 1.2f, r * 0.7f), round)
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFFE9EEFA), Color(0xFF4A5472)), at(-1.5f, -0.8f), at(1.4f, 1.1f)),
        at(-1.5f, -0.8f), Size(r * 2.9f, r * 1.95f), round)
    drawRoundRect(accent, at(-1.5f, -0.45f), Size(r * 2.9f, r * 0.16f))
    val o = at(-0.1f, 0.2f)
    drawCircle(Color(0xFF0B0F1C), r * 0.85f, o)
    drawCircle(accent, r * 0.72f, o, style = Stroke(r * 0.09f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFF8CF6FF), Color(0xFF3346C8), Color(0xFF0B0624)), at(-0.3f, 0f), r * 0.8f), r * 0.55f, o)
    drawCircle(Color.White.copy(alpha = 0.9f), r * 0.13f, at(-0.3f, 0f))
    drawCircle(Color(0xFFFFF1A8), r * 0.17f, at(1.0f, -0.62f))
}

/** Морзянка: телеграфный ключ и волны в такт SOS. Только примитивы, без выделений в кадре. */
internal fun DrawScope.telegraphIcon(c: Offset, r: Float, accent: Color, t: Float) {
    val on = "1010100111011101110010101000000"[(t * 6f).toInt() % 31] == '1'
    val press = if (on) r * 0.2f else 0f
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    drawRoundRect(Color(0xFF17231A), at(-1.4f, 0.75f), Size(r * 2.6f, r * 0.5f), CornerRadius(r * 0.15f))
    drawRoundRect(Color(0xFF3F5B47), at(-1.4f, 0.65f), Size(r * 2.6f, r * 0.45f), CornerRadius(r * 0.15f))
    drawLine(Color(0xFF8C97B0), at(-0.2f, 0.65f), at(-0.2f, 0.2f), r * 0.28f)
    val knob = Offset(c.x - r * 1.1f, c.y - r * 0.15f + press)
    val tail = at(0.8f, 0.3f)
    drawLine(Color(0xFFB98B35), knob, tail, r * 0.22f, StrokeCap.Round)
    drawLine(Color(0xFFFFE3A0), Offset(knob.x, knob.y - r * 0.05f), Offset(tail.x, tail.y - r * 0.05f), r * 0.06f)
    drawCircle(Color(0xFF10141F), r * 0.36f, Offset(knob.x, knob.y - r * 0.12f))
    drawCircle(accent, r * 0.28f, Offset(knob.x, knob.y - r * 0.2f))
    drawCircle(Color.White.copy(alpha = 0.75f), r * 0.08f, Offset(knob.x - r * 0.09f, knob.y - r * 0.28f))
    val spark = at(0.55f, -0.55f)
    drawCircle(if (on) accent else Color(0xFF3B4A66), r * 0.17f, spark)
    for (i in 1..3) {
        val k = r * 0.3f * i
        drawArc(accent.copy(alpha = if (on) 1f - i * 0.22f else 0.18f), -45f, 90f, false,
            Offset(spark.x - k, spark.y - k), Size(k * 2, k * 2), style = Stroke(r * 0.09f, cap = StrokeCap.Round))
    }
}
