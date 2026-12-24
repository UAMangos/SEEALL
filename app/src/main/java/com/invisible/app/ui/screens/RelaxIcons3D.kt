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

// Объёмные значки разделов Relax. Свет везде падает сверху слева.

private fun DrawScope.shadow(c: Offset, rx: Float, ry: Float) =
    drawOval(Color.Black.copy(alpha = 0.4f), Offset(c.x - rx, c.y - ry), Size(rx * 2f, ry * 2f))

/** Шар с бликом. */
private fun DrawScope.ball(c: Offset, rad: Float, color: Color) {
    drawCircle(
        Brush.radialGradient(
            listOf(lerp(color, Color.White, 0.65f), color, lerp(color, Color.Black, 0.55f)),
            center = Offset(c.x - rad * 0.35f, c.y - rad * 0.35f), radius = rad * 1.5f
        ), rad, c
    )
    drawCircle(Color.White.copy(alpha = 0.85f), rad * 0.16f, Offset(c.x - rad * 0.38f, c.y - rad * 0.4f))
}

private fun poly(vararg p: Offset) = Path().apply {
    moveTo(p[0].x, p[0].y)
    for (i in 1 until p.size) lineTo(p[i].x, p[i].y)
    close()
}

/** Мудрость: сова в академической шапочке на толстой книге. */
internal fun DrawScope.owlIcon(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    shadow(at(0f, 1.38f), r * 1.4f, r * 0.16f)
    // книга: обложка, срез страниц, боковая грань
    drawPath(poly(at(-1.25f, 0.8f), at(1.0f, 0.8f), at(1.35f, 0.62f), at(-0.9f, 0.62f)), Color(0xFF5AA2F0))
    drawRect(Brush.verticalGradient(listOf(Color(0xFFFFF8E2), Color(0xFFCDBF98)), c.y + r * 0.8f, c.y + r * 1.3f), at(-1.25f, 0.8f), Size(r * 2.25f, r * 0.5f))
    drawPath(poly(at(1.0f, 0.8f), at(1.35f, 0.62f), at(1.35f, 1.1f), at(1.0f, 1.3f)), Color(0xFF1B4F8F))
    drawLine(Color(0xFF2E7BD6), at(-1.25f, 1.3f), at(1.0f, 1.3f), r * 0.14f, cap = StrokeCap.Round)
    // ушки и тело
    val brown = Color(0xFF9A6A45)
    drawPath(poly(at(-0.78f, -0.35f), at(-0.72f, -1.05f), at(-0.25f, -0.7f)), brown)
    drawPath(poly(at(0.78f, -0.35f), at(0.72f, -1.05f), at(0.25f, -0.7f)), brown)
    drawOval(
        Brush.radialGradient(listOf(Color(0xFFD9A875), brown, Color(0xFF3F2616)), at(-0.35f, -0.4f), r * 1.7f),
        at(-0.85f, -0.85f), Size(r * 1.7f, r * 1.68f)
    )
    drawOval(Color(0xFFF2D9B4), at(-0.45f, 0.05f), Size(r * 0.9f, r * 0.68f))
    for (x in listOf(-0.36f, 0.36f)) {
        drawCircle(Color(0xFFFFF3DC), r * 0.36f, at(x, -0.3f))
        ball(at(x, -0.3f), r * 0.22f, Color(0xFFFFB300))
        drawCircle(Color(0xFF120A04), r * 0.11f, at(x, -0.3f))
        drawCircle(Color.White, r * 0.045f, at(x - 0.05f, -0.36f))
    }
    drawPath(poly(at(-0.13f, -0.06f), at(0.13f, -0.06f), at(0f, 0.22f)), Color(0xFFFF9D2E))
    // шапочка с кисточкой
    drawPath(poly(at(-1.0f, -1.02f), at(0.05f, -1.45f), at(1.05f, -1.05f), at(0f, -0.68f)), Color(0xFF232B45))
    drawPath(poly(at(-1.0f, -1.02f), at(0f, -0.68f), at(1.05f, -1.05f), at(0f, -0.58f)), Color(0xFF10162A))
    drawLine(accent, at(0.03f, -1.07f), at(0.85f, -0.9f), r * 0.07f, cap = StrokeCap.Round)
    drawLine(accent, at(0.85f, -0.9f), at(0.88f, -0.38f), r * 0.07f, cap = StrokeCap.Round)
    ball(at(0.88f, -0.34f), r * 0.11f, accent)
}

/** Рисуем: толстая палитра с выпуклыми каплями краски и кисть. */
internal fun DrawScope.paletteIcon(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    shadow(at(0f, 1.3f), r * 1.35f, r * 0.17f)
    val oval = Size(r * 3f, r * 2.15f)
    for (i in 5 downTo 1) drawOval(Color(0xFF6E4523), at(-1.5f, -1.1f + i * 0.035f), oval)
    drawOval(Brush.linearGradient(listOf(Color(0xFFF4D3A0), Color(0xFFB9824B)), at(-1.5f, -1.1f), at(1.5f, 1.05f)), at(-1.5f, -1.1f), oval)
    drawOval(Color(0xFF4A2E17), at(0.35f, 0.25f), Size(r * 0.55f, r * 0.42f))
    ball(at(-0.95f, 0.05f), r * 0.27f, Color(0xFF00C8FF))
    ball(at(-0.62f, -0.6f), r * 0.27f, Color(0xFFFF3B8A))
    ball(at(0.1f, -0.75f), r * 0.27f, Color(0xFFFFD033))
    ball(at(0.8f, -0.48f), r * 0.27f, Color(0xFF52E06A))
    ball(at(-0.45f, 0.55f), r * 0.27f, accent)
    // кисть по диагонали: ручка, металл, ворс
    drawLine(Color(0xFF7A1F2B), at(1.55f, -1.4f), at(0.35f, 0.05f), r * 0.24f, cap = StrokeCap.Round)
    drawLine(Color(0xFFE0535F), at(1.5f, -1.43f), at(0.31f, 0.01f), r * 0.07f, cap = StrokeCap.Round)
    drawLine(Color(0xFFD9E1EE), at(0.38f, 0.02f), at(0.14f, 0.31f), r * 0.28f)
    drawPath(Path().apply {
        moveTo(c.x + r * 0.01f, c.y + r * 0.2f)
        quadraticTo(c.x - r * 0.35f, c.y + r * 0.45f, c.x - r * 0.3f, c.y + r * 0.85f)
        quadraticTo(c.x + r * 0.2f, c.y + r * 0.75f, c.x + r * 0.27f, c.y + r * 0.42f)
        close()
    }, accent)
}

/** Фото: объёмная камера с большим объективом. */
internal fun DrawScope.cameraIcon(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    shadow(at(0f, 1.22f), r * 1.5f, r * 0.17f)
    // верхняя и боковая грани дают глубину
    drawPath(poly(at(-1.5f, -0.7f), at(-1.18f, -0.98f), at(1.55f, -0.98f), at(1.23f, -0.7f)), lerp(accent, Color.White, 0.45f))
    drawPath(poly(at(1.23f, -0.7f), at(1.55f, -0.98f), at(1.55f, 0.74f), at(1.23f, 1.05f)), lerp(accent, Color.Black, 0.6f))
    drawPath(poly(at(-0.6f, -0.98f), at(-0.36f, -1.34f), at(0.5f, -1.34f), at(0.74f, -0.98f)), lerp(accent, Color.Black, 0.25f))
    drawRoundRect(
        Brush.verticalGradient(listOf(lerp(accent, Color.White, 0.2f), lerp(accent, Color.Black, 0.45f)), c.y - r * 0.7f, c.y + r * 1.05f),
        at(-1.5f, -0.7f), Size(r * 2.73f, r * 1.75f), CornerRadius(r * 0.16f)
    )
    drawRect(Color(0xFF141A2C), at(-1.5f, -0.3f), Size(r * 2.73f, r * 0.95f))
    val lens = at(-0.1f, 0.18f)
    ball(lens, r * 0.82f, Color(0xFFB8C4D8))
    drawCircle(Color(0xFF0A0E1A), r * 0.64f, lens)
    drawCircle(
        Brush.radialGradient(listOf(Color(0xFF6FE8FF), Color(0xFF2647C8), Color(0xFF1A0838)), at(-0.28f, 0f), r * 0.72f),
        r * 0.5f, lens
    )
    drawCircle(Color(0xFF050814), r * 0.2f, lens)
    drawArc(Color.White.copy(alpha = 0.8f), 195f, 75f, false, at(-0.48f, -0.2f), Size(r * 0.76f, r * 0.76f), style = Stroke(r * 0.08f, cap = StrokeCap.Round))
    ball(at(-1.05f, -0.98f), r * 0.17f, Color(0xFFFF4A5E))
    drawRoundRect(Color(0xFFFFF4C2), at(0.72f, -0.58f), Size(r * 0.38f, r * 0.2f), CornerRadius(r * 0.05f))
}

/** Морзянка: телеграфный ключ и лампа, которая передаёт SOS. */
internal fun DrawScope.telegraphIcon(c: Offset, r: Float, accent: Color, t: Float) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    // ... --- ... : по одной клетке на точку, по три на тире, затем пауза
    val on = "1010100111011101110010101000000"[(t * 6f).toInt() % 31] == '1'
    shadow(at(0f, 1.3f), r * 1.55f, r * 0.17f)
    drawPath(poly(at(-1.55f, 0.6f), at(-1.2f, 0.3f), at(1.6f, 0.3f), at(1.25f, 0.6f)), Color(0xFFA9713F))
    drawRect(Color(0xFF6B4222), at(-1.55f, 0.6f), Size(r * 2.8f, r * 0.55f))
    drawPath(poly(at(1.25f, 0.6f), at(1.6f, 0.3f), at(1.6f, 0.85f), at(1.25f, 1.15f)), Color(0xFF40260F))
    // стойка, рычаг и ручка
    drawRoundRect(Color(0xFFB8892E), at(-0.55f, -0.02f), Size(r * 0.26f, r * 0.55f), CornerRadius(r * 0.07f))
    val press = if (on) 0.16f else 0f
    drawLine(Color(0xFFC99A35), at(-1.2f, 0.02f + press), at(0.35f, 0.02f - press * 0.4f), r * 0.17f, cap = StrokeCap.Round)
    drawLine(Color(0xFFFFE7A3), at(-1.2f, -0.02f + press), at(0.35f, -0.02f - press * 0.4f), r * 0.05f, cap = StrokeCap.Round)
    ball(at(-1.15f, -0.2f + press), r * 0.28f, Color(0xFF2B3045))
    // лампа
    val lamp = at(0.85f, -0.6f)
    if (on) drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.7f), Color.Transparent), lamp, r * 1.15f), r * 1.15f, lamp)
    drawRoundRect(Color(0xFFAEB8C8), at(0.62f, -0.2f), Size(r * 0.46f, r * 0.55f), CornerRadius(r * 0.08f))
    ball(lamp, r * 0.48f, if (on) accent else Color(0xFF3B5563))
}
