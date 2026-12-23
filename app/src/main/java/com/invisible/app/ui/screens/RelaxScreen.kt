package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.components.Back3DButton
import com.invisible.app.ui.components.NeonBackground
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.neonColor
import kotlin.math.cos
import kotlin.math.sin

private class RelaxSection(val title: String, val subtitle: String, val route: String, val accent: Color)

private val RELAX_SECTIONS = listOf(
    RelaxSection("Мудрость", "цитаты · факты · загадки · смешное", "relax_wisdom", NeonAmber),
    RelaxSection("Рисуем", "ведите пальцем — линии оживают", "relax_mandala", neonColor(0.83f)),
    RelaxSection("Фото", "выберите снимок, стиль и оживите его", "relax_photo", Color(0xFF00C2FF)),
    RelaxSection("Морзянка", "текст в точки и тире · фонарик", "relax_morse", Color(0xFF7CFF6B)),
    RelaxSection("Вокал", "проверка голоса · ваша песня", "relax_vocal", Color(0xFFB66CFF))
)

@Composable
fun RelaxScreen(onBack: () -> Unit, onOpen: (String) -> Unit = {}) {
    val time = rememberRelaxTime()
    Box(Modifier.fillMaxSize()) {
        NeonBackground()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Back3DButton(onClick = onBack, color = NeonCyan)
            // все разделы помещаются на одном экране: на низких экранах карточки сжимаются
            RELAX_SECTIONS.forEach { s ->
                RelaxCard(s, Modifier.weight(1f, fill = false), time = { time.value }) { onOpen(s.route) }
            }
        }
    }
}

/** Компактная карточка раздела со своим живым значком. Время читается только в draw-фазе. */
@Composable
private fun RelaxCard(section: RelaxSection, modifier: Modifier, time: () -> Float, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val accent = section.accent
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(Color(0xFF0B1120), accent, 0.24f), Color(0xFF050810))))
            .border(1.2.dp, accent.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
    ) {
        Canvas(Modifier.matchParentSize()) {
            val c = Offset(size.width * 0.85f, size.height * 0.5f)
            val r = size.height * 0.3f
            when (section.route) {
                // неподвижные значки не читают время и не перерисовываются каждый кадр
                "relax_wisdom" -> owl(c, r, accent)
                "relax_mandala" -> palette(c, r, accent)
                "relax_photo" -> lens(c, r, accent)
                "relax_morse" -> morse(c, r, accent, time())
                else -> {
                    val t = time()
                    for (i in 0..28) {
                        val x = size.width * (0.64f + i * 0.0115f)
                        val h = size.height * (0.06f + 0.2f * kotlin.math.abs(sin(t * 2.5f + i * 0.45f) * sin(i * 0.21f)))
                        drawLine(neonColor(i / 29f), Offset(x, c.y - h), Offset(x, c.y + h), 3.dp.toPx(), cap = StrokeCap.Round)
                    }
                }
            }
        }
        Column(
            Modifier.align(Alignment.CenterStart).fillMaxWidth(0.72f).padding(start = 14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(section.title, style = BodyStyle.copy(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold))
            Text(section.subtitle, style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp))
        }
    }
}

/** Четырёхлучевая искра. */
private fun DrawScope.spark(c: Offset, s: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - s)
        quadraticTo(c.x, c.y, c.x + s, c.y)
        quadraticTo(c.x, c.y, c.x, c.y + s)
        quadraticTo(c.x, c.y, c.x - s, c.y)
        quadraticTo(c.x, c.y, c.x, c.y - s)
        close()
    }
    drawPath(p, color)
}

/** Мудрость: сова на раскрытой книге. */
private fun DrawScope.owl(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    fun shape(vararg v: Float) = Path().apply {
        val start = at(v[0], v[1])
        moveTo(start.x, start.y)
        for (i in 2 until v.size step 4) {
            val k = at(v[i], v[i + 1])
            val e = at(v[i + 2], v[i + 3])
            quadraticTo(k.x, k.y, e.x, e.y)
        }
        close()
    }
    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.35f), Color.Transparent), c, r * 1.7f), r * 1.7f, c)
    // туловище с ушками
    val body = shape(-0.85f, -1.35f, -0.4f, -1.0f, 0f, -1.0f, 0.4f, -1.0f, 0.85f, -1.35f,
        1.05f, -0.3f, 0.82f, 0.45f, 0.55f, 0.95f, 0f, 0.95f, -0.55f, 0.95f, -0.82f, 0.45f, -1.05f, -0.3f, -0.85f, -1.35f)
    drawPath(body, Brush.verticalGradient(listOf(lerp(accent, Color.White, 0.25f), lerp(accent, Color(0xFF5A2E00), 0.6f)),
        c.y - r * 1.3f, c.y + r))
    drawPath(shape(0f, -0.1f, 0.6f, 0.05f, 0.45f, 0.55f, 0.3f, 0.9f, 0f, 0.9f, -0.3f, 0.9f, -0.45f, 0.55f, -0.6f, 0.05f, 0f, -0.1f),
        Color(0xFFFFE7B8).copy(alpha = 0.85f))
    // глаза в круглых очках
    for (side in listOf(-1f, 1f)) {
        val eye = at(side * 0.38f, -0.48f)
        drawCircle(Color.White, r * 0.34f, eye)
        drawCircle(NeonCyan, r * 0.21f, eye)
        drawCircle(Color(0xFF07101F), r * 0.13f, eye)
        drawCircle(Color.White, r * 0.05f, at(side * 0.38f - 0.06f, -0.54f))
        drawCircle(Color(0xFFD7DEEA), r * 0.38f, eye, style = Stroke(1.5.dp.toPx()))
    }
    drawPath(shape(-0.13f, -0.2f, 0f, -0.26f, 0.13f, -0.2f, 0.08f, 0f, 0f, 0.1f, -0.08f, 0f, -0.13f, -0.2f), Color(0xFFFF8A2D))
    // раскрытая книга
    for (side in listOf(-1f, 1f)) {
        val page = shape(0f, 1.02f, side * 0.65f, 0.72f, side * 1.4f, 0.92f, side * 1.4f, 1.12f, side * 1.4f, 1.32f,
            side * 0.65f, 1.12f, 0f, 1.42f)
        drawPath(page, Color(0xFFF2F5FF))
        drawPath(page, accent, style = Stroke(1.5.dp.toPx()))
    }
    spark(at(-1.45f, -0.75f), r * 0.22f, Color.White)
    spark(at(1.4f, -0.3f), r * 0.16f, accent)
}

/** Рисуем: палитра с красками, неоновый мазок и кисть. */
private fun DrawScope.palette(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    val board = Path().apply {
        fun curve(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) =
            cubicTo(c.x + x1 * r, c.y + y1 * r, c.x + x2 * r, c.y + y2 * r, c.x + x * r, c.y + y * r)
        moveTo(c.x, c.y - r * 1.1f)
        curve(-0.8f, -1.15f, -1.45f, -0.6f, -1.4f, 0.1f)
        curve(-1.35f, 0.85f, -0.6f, 1.3f, 0.2f, 1.2f)
        curve(0.65f, 1.15f, 0.45f, 0.7f, 0.65f, 0.45f)
        curve(0.9f, 0.2f, 1.4f, 0.45f, 1.4f, -0.15f)
        curve(1.4f, -0.75f, 0.7f, -1.1f, 0f, -1.1f)
        close()
    }
    drawPath(board, Brush.linearGradient(listOf(Color(0xFF3A2F63), Color(0xFF141830)), at(-1.4f, -1.1f), at(1.4f, 1.2f)))
    drawPath(board, accent, style = Stroke(2.dp.toPx()))
    // отверстие для пальца
    drawCircle(Color(0xFF07101F), r * 0.2f, at(0.1f, 0.65f))
    val paints = listOf(
        at(-0.95f, 0.15f) to Color(0xFFFF3B5C), at(-0.75f, -0.5f) to Color(0xFFFFD54A),
        at(-0.1f, -0.7f) to Color(0xFF7CFF6B), at(0.6f, -0.55f) to Color(0xFF00F3FF), at(-0.55f, 0.7f) to Color(0xFFB66CFF)
    )
    paints.forEach { (p, color) ->
        drawCircle(color.copy(alpha = 0.3f), r * 0.33f, p)
        drawCircle(color, r * 0.22f, p)
        drawCircle(Color.White.copy(alpha = 0.7f), r * 0.06f, Offset(p.x - r * 0.07f, p.y - r * 0.07f))
    }
    // кисть по диагонали: ручка, обойма, кончик с краской
    drawLine(Color(0xFFC98B4E), at(1.55f, -1.45f), at(0.55f, -0.3f), 4.dp.toPx(), cap = StrokeCap.Round)
    drawLine(Color(0xFFD7DEEA), at(0.6f, -0.36f), at(0.32f, -0.04f), 7.dp.toPx())
    val tip = Path().apply {
        moveTo(c.x + r * 0.45f, c.y - r * 0.02f)
        quadraticTo(c.x + r * 0.3f, c.y + r * 0.4f, c.x - r * 0.2f, c.y + r * 0.35f)
        quadraticTo(c.x + r * 0.15f, c.y + r * 0.2f, c.x + r * 0.2f, c.y - r * 0.16f)
        close()
    }
    drawPath(tip, neonColor(0.83f))
}

/** Фото: объектив с разноцветной диафрагмой и вспышкой. */
private fun DrawScope.lens(c: Offset, r: Float, accent: Color) {
    drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.35f), Color.Transparent), c, r * 1.7f), r * 1.7f, c)
    drawCircle(Color(0xFF1B2438), r * 1.3f, c)
    drawCircle(Color(0xFFD7DEEA), r * 1.3f, c, style = Stroke(2.dp.toPx()))
    drawCircle(accent, r * 1.12f, c, style = Stroke(1.5.dp.toPx()))
    // шесть лепестков диафрагмы
    val outer = r * 0.98f
    val box = Size(outer * 2f, outer * 2f)
    val corner = Offset(c.x - outer, c.y - outer)
    for (i in 0 until 6) {
        drawArc(neonColor(i / 6f), i * 60f - 90f, 60f, useCenter = true, topLeft = corner, size = box)
    }
    val inner = r * 0.45f
    for (i in 0 until 6) {
        val a = (i * 60f - 90f) * 0.0174533f
        val from = Offset(c.x + cos(a) * inner, c.y + sin(a) * inner)
        val to = Offset(c.x + cos(a + 1.0472f) * outer, c.y + sin(a + 1.0472f) * outer)
        drawLine(Color(0xFF07101F), from, to, 2.dp.toPx())
    }
    drawCircle(Color(0xFF07101F), inner, c)
    drawCircle(accent.copy(alpha = 0.55f), inner * 0.6f, c)
    drawCircle(Color.White, r * 0.13f, Offset(c.x - r * 0.18f, c.y - r * 0.18f))
    drawCircle(Color.White.copy(alpha = 0.7f), r * 0.06f, Offset(c.x + r * 0.17f, c.y + r * 0.15f))
    spark(Offset(c.x + r * 1.28f, c.y - r * 1.05f), r * 0.36f, Color.White)
}

/** Морзянка: точки и тире загораются по очереди. */
private fun DrawScope.morse(c: Offset, r: Float, accent: Color, t: Float) {
    val active = (t * 4f).toInt() % 9
    var i = 0
    for (row in 0..2) {
        var x = c.x - r * 1.3f
        for (k in 0..2) {
            val dash = row == 1
            val w = r * if (dash) 0.7f else 0.28f
            drawRoundRect(if (i == active) Color.White else accent.copy(alpha = 0.55f),
                Offset(x, c.y + (row - 1) * r * 0.65f - r * 0.14f), Size(w, r * 0.28f), CornerRadius(r * 0.14f))
            x += w + r * 0.25f
            i++
        }
    }
}
