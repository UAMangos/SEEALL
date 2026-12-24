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

/** Мудрость: стопка объёмных книг, верхняя раскрыта и перелистывает страницы. */
internal fun DrawScope.bookIcon(c: Offset, r: Float, accent: Color, t: Float) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    drawOval(Color.Black.copy(alpha = 0.4f), at(-1.55f, 1.15f), Size(r * 3.1f, r * 0.4f))
    // закрытая книга: крышка, торец со страницами и корешок
    fun closed(y: Float, shift: Float, color: Color) {
        val l = -1.35f + shift
        val rt = 1.25f + shift
        drawPath(poly(at(l, y), at(l + 0.3f, y - 0.22f), at(rt + 0.3f, y - 0.22f), at(rt, y)), lerp(color, Color.White, 0.25f))
        drawPath(poly(at(rt, y), at(rt + 0.3f, y - 0.22f), at(rt + 0.3f, y + 0.18f), at(rt, y + 0.4f)), Color(0xFFCDBF9C))
        drawRoundRect(Brush.verticalGradient(listOf(color, lerp(color, Color.Black, 0.55f)), c.y + y * r, c.y + (y + 0.4f) * r),
            at(l, y), Size((rt - l) * r, r * 0.4f), CornerRadius(r * 0.08f))
        drawLine(Color(0xFFFFE3A0), at(l + 0.22f, y + 0.03f), at(l + 0.22f, y + 0.37f), r * 0.07f)
        drawLine(Color(0xFFFFE3A0), at(l + 0.36f, y + 0.03f), at(l + 0.36f, y + 0.37f), r * 0.04f)
    }
    closed(0.9f, 0f, Color(0xFF2F6BD8))
    closed(0.5f, -0.1f, Color(0xFFB8364F))
    // раскрытая книга сверху
    drawPath(poly(at(-1.55f, -0.1f), at(0f, 0.3f), at(0f, 0.55f), at(-1.55f, 0.15f)), lerp(accent, Color.Black, 0.45f))
    drawPath(poly(at(1.55f, -0.1f), at(0f, 0.3f), at(0f, 0.55f), at(1.55f, 0.15f)), lerp(accent, Color.Black, 0.65f))
    fun page(tipX: Float, lift: Float) = Path().apply {
        val a = at(0f, 0.3f)
        val m1 = at(tipX * 0.5f, -0.3f - lift)
        val e = at(tipX, -0.22f - lift)
        val f = at(tipX, -1.0f - lift)
        val m2 = at(tipX * 0.5f, -1.1f - lift)
        val g = at(0f, -0.5f)
        moveTo(a.x, a.y)
        quadraticTo(m1.x, m1.y, e.x, e.y)
        lineTo(f.x, f.y)
        quadraticTo(m2.x, m2.y, g.x, g.y)
        close()
    }
    drawPath(page(-1.45f, 0f), Brush.horizontalGradient(listOf(Color(0xFFFFF8E7), Color(0xFFA8987A)), c.x - r * 1.45f, c.x))
    drawPath(page(1.45f, 0f), Brush.horizontalGradient(listOf(Color(0xFF9C8D70), Color(0xFFF4E9CF)), c.x, c.x + r * 1.45f))
    for (i in 0..2) {
        val y = -0.72f + i * 0.24f
        drawLine(Color(0x664A3B20), at(-1.2f, y - 0.05f), at(-0.3f, y + 0.1f), r * 0.05f, StrokeCap.Round)
        drawLine(Color(0x664A3B20), at(1.2f, y - 0.05f), at(0.3f, y + 0.1f), r * 0.05f, StrokeCap.Round)
    }
    // летящая страница: справа налево с паузой между перелистываниями
    val p = ((t * 0.7f) % 1f / 0.75f).coerceAtMost(1f)
    if (p < 1f) {
        val angle = p * p * (3f - 2f * p) * 3.14159f
        val flying = page(1.45f * cos(angle), 0.55f * sin(angle))
        drawPath(flying, lerp(Color(0xFFFFFBF0), Color(0xFFC9B994), sin(angle)))
        drawPath(flying, Color(0x884A3B20), style = Stroke(r * 0.03f))
    }
    drawLine(Color(0xFF6B5A3A), at(0f, -0.5f), at(0f, 0.3f), r * 0.05f, StrokeCap.Round)
}

/** Рисуем: объёмная палитра, глянцевые краски и кисть над неоновым мазком. */
internal fun DrawScope.paletteIcon(c: Offset, r: Float, accent: Color, t: Float) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    val oval = Size(r * 2.7f, r * 2.1f)
    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.45f), Color.Transparent), c, r * 1.7f), r * 1.7f, c)
    // толщина палитры набрана слоями
    for (i in 5 downTo 1) drawOval(lerp(Color(0xFF8A5426), Color.Black, i * 0.1f), at(-1.45f, -1.15f + i * 0.055f), oval)
    drawOval(Brush.linearGradient(listOf(Color(0xFFFFF0D2), Color(0xFFD39A5B), Color(0xFF9A6030)), at(-1.2f, -1.1f), at(1.1f, 1.0f)), at(-1.45f, -1.15f), oval)
    drawCircle(Color(0xFF6E431D), r * 0.27f, at(0.45f, 0.4f))
    drawCircle(Color(0xFF12081C), r * 0.23f, at(0.47f, 0.43f))
    val paints = longArrayOf(0xFFFF3B5C, 0xFFFF9F2D, 0xFFFFE14A, 0xFF4DEEA0, 0xFF3AB8FF, 0xFFB66CFF)
    val xs = floatArrayOf(-0.35f, -0.9f, -1.02f, -0.6f, 0.3f, 0.82f)
    val ys = floatArrayOf(0.52f, 0.25f, -0.28f, -0.72f, -0.78f, -0.38f)
    paints.forEachIndexed { i, v ->
        val color = Color(v)
        val p = at(xs[i], ys[i])
        drawCircle(Color.Black.copy(alpha = 0.3f), r * 0.24f, Offset(p.x + r * 0.04f, p.y + r * 0.08f))
        drawCircle(Brush.radialGradient(listOf(lerp(color, Color.White, 0.6f), color, lerp(color, Color.Black, 0.45f)),
            Offset(p.x - r * 0.08f, p.y - r * 0.09f), r * 0.36f), r * 0.23f, p)
    }
    // кисть плавно покачивается и оставляет радужный мазок
    val sway = sin(t * 1.8f)
    val trail = Path().apply {
        val from = at(-1.5f, 1.25f)
        val m = at(-0.6f, 0.75f)
        val to = at(0.05f + 0.12f * sway, 1.05f)
        moveTo(from.x, from.y)
        quadraticTo(m.x, m.y, to.x, to.y)
    }
    val rainbow = Brush.linearGradient(listOf(Color(0xFF00F3FF), Color(0xFFB66CFF), Color(0xFFFF4FD8)), at(-1.5f, 1f), at(0.2f, 1f))
    drawPath(trail, rainbow, alpha = 0.3f, style = Stroke(r * 0.42f, cap = StrokeCap.Round))
    drawPath(trail, rainbow, style = Stroke(r * 0.18f, cap = StrokeCap.Round))
    rotate(sway * 4f, at(0.05f, 1.05f)) {
        drawLine(Color(0xFF7A1F5C), at(0.5f, 0.45f), at(1.55f, -1.35f), r * 0.26f, StrokeCap.Round)
        drawLine(accent, at(0.47f, 0.42f), at(1.52f, -1.38f), r * 0.12f, StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.7f), at(0.6f, 0.17f), at(1.45f, -1.3f), r * 0.035f, StrokeCap.Round)
        drawLine(Color(0xFF8E99B5), at(0.33f, 0.73f), at(0.55f, 0.36f), r * 0.32f)
        drawLine(Color(0xFFEFF3FF), at(0.29f, 0.71f), at(0.51f, 0.34f), r * 0.09f)
        drawPath(poly(at(0.2f, 0.66f), at(0.47f, 0.81f), at(0.05f, 1.12f)), Color(0xFFFF4FD8))
    }
}

/** Фото: объёмная камера, над ней ножницы, кисть и лайк. */
internal fun DrawScope.cameraIcon(c: Offset, r: Float, accent: Color, t: Float) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    fun bob(i: Int) = 0.08f * sin(t * 2f + i * 2.1f)
    // камера
    val round = CornerRadius(r * 0.28f)
    drawOval(Color.Black.copy(alpha = 0.4f), at(-1.45f, 1.28f), Size(r * 2.9f, r * 0.3f))
    drawRoundRect(Color(0xFF5C6784), at(-0.6f, -0.42f), Size(r * 1.1f, r * 0.55f), round)
    drawRoundRect(lerp(accent, Color.Black, 0.65f), at(-1.2f, -0.05f), Size(r * 2.55f, r * 1.5f), round)
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFFF2F5FF), Color(0xFF7C88A8), Color(0xFF39425E)), at(-1.3f, -0.2f), at(1.2f, 1.4f)),
        at(-1.33f, -0.18f), Size(r * 2.55f, r * 1.5f), round)
    drawRoundRect(accent, at(-1.33f, 0.05f), Size(r * 2.55f, r * 0.13f))
    val o = at(-0.08f, 0.6f)
    drawCircle(Color(0xFF0B0F1C), r * 0.66f, o)
    drawCircle(Color(0xFFCBD3EA), r * 0.56f, o, style = Stroke(r * 0.08f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFF8CF6FF), Color(0xFF3346C8), Color(0xFF0B0624)), at(-0.22f, 0.46f), r * 0.6f), r * 0.44f, o)
    drawCircle(Color.White.copy(alpha = 0.9f), r * 0.1f, at(-0.24f, 0.44f))
    drawCircle(Color(0xFFFFF1A8), r * 0.12f, at(0.9f, 0.38f))
    // ножницы: тень даёт объём, лезвия чуть щёлкают
    val s = -0.82f + bob(0)
    val open = 0.08f + 0.07f * sin(t * 3f)
    fun blade(dir: Float) {
        val tip = at(-1.05f + dir * (0.28f + open), s - 0.6f)
        val ring = at(-1.05f - dir * 0.3f, s + 0.3f)
        val pivot = at(-1.05f, s - 0.05f)
        drawLine(Color(0xFF4A5472), Offset(tip.x + r * 0.04f, tip.y + r * 0.05f), pivot, r * 0.17f, StrokeCap.Round)
        drawLine(Color(0xFFEAF0FF), tip, pivot, r * 0.12f, StrokeCap.Round)
        drawLine(Color(0xFF9E1F4A), pivot, ring, r * 0.13f, StrokeCap.Round)
        drawCircle(Color(0xFF9E1F4A), r * 0.2f, Offset(ring.x + r * 0.03f, ring.y + r * 0.05f), style = Stroke(r * 0.13f))
        drawCircle(Color(0xFFFF5C8A), r * 0.2f, ring, style = Stroke(r * 0.11f))
    }
    blade(1f)
    blade(-1f)
    drawCircle(Color(0xFF2B3350), r * 0.07f, at(-1.05f, s - 0.05f))
    // кисть
    val b = -0.95f + bob(1)
    drawLine(Color(0xFF8A4A12), at(0.02f, b + 0.02f), at(0.42f, b - 0.58f), r * 0.2f, StrokeCap.Round)
    drawLine(Color(0xFFFFB347), at(-0.01f, b - 0.01f), at(0.39f, b - 0.61f), r * 0.09f, StrokeCap.Round)
    drawLine(Color(0xFFDCE3F2), at(-0.13f, b + 0.24f), at(0.04f, b - 0.02f), r * 0.24f)
    drawPath(poly(at(-0.24f, b + 0.18f), at(-0.03f, b + 0.32f), at(-0.36f, b + 0.58f)), Color(0xFF4DEEA0))
    // лайк в объёмном кружке
    val k = at(1.08f, -0.88f + bob(2))
    fun near(x: Float, y: Float) = Offset(k.x + x * r, k.y + y * r)
    drawCircle(Color(0xFF12307A), r * 0.55f, near(0.04f, 0.08f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFF9FD4FF), Color(0xFF2F7BFF), Color(0xFF1746B8)), near(-0.18f, -0.2f), r * 0.8f), r * 0.55f, k)
    drawRoundRect(Color.White, near(-0.34f, -0.04f), Size(r * 0.15f, r * 0.34f), CornerRadius(r * 0.04f))
    drawRoundRect(Color.White, near(-0.15f, -0.06f), Size(r * 0.46f, r * 0.37f), CornerRadius(r * 0.11f))
    drawLine(Color.White, near(-0.04f, 0f), near(0.08f, -0.3f), r * 0.17f, StrokeCap.Round)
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
