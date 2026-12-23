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
                "relax_wisdom" -> books(c, r, accent)
                "relax_mandala" -> easel(c, r, accent)
                "relax_photo" -> photoCard(c, r, accent)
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

/** Мудрость: стопка книг. */
private fun DrawScope.books(c: Offset, r: Float, accent: Color) {
    val colors = listOf(Color(0xFF2E7BD6), Color(0xFFC0392B), Color(0xFF2E9E6B), accent)
    colors.forEachIndexed { i, col ->
        val w = r * (2.7f - i * 0.25f)
        val x = c.x - w / 2f + r * (if (i % 2 == 0) -0.12f else 0.14f)
        val y = c.y + r * (0.65f - i * 0.55f)
        drawRoundRect(col, Offset(x, y), Size(w, r * 0.5f), CornerRadius(r * 0.1f))
        drawRect(Color(0xFFF4EBD0), Offset(x + w * 0.8f, y + r * 0.08f), Size(w * 0.18f, r * 0.34f))
        for (k in listOf(0.12f, 0.2f)) drawLine(Color(0xFFFFE08A), Offset(x + w * k, y), Offset(x + w * k, y + r * 0.5f), 2.dp.toPx())
    }
}

/** Рисуем: полотно на подрамнике и одна кисть. */
private fun DrawScope.easel(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    val wood = Color(0xFFB07A45)
    drawLine(wood, at(-0.9f, 0.6f), at(-1.2f, 1.4f), 3.dp.toPx(), cap = StrokeCap.Round)
    drawLine(wood, at(0.4f, 0.6f), at(0.7f, 1.4f), 3.dp.toPx(), cap = StrokeCap.Round)
    drawRect(Color(0xFFF7F3E8), at(-1.35f, -1.25f), Size(r * 2.2f, r * 1.9f))
    drawRect(wood, at(-1.35f, -1.25f), Size(r * 2.2f, r * 1.9f), style = Stroke(3.dp.toPx()))
    val paint = Path().apply {
        moveTo(c.x - r * 1.05f, c.y + r * 0.2f)
        cubicTo(c.x - r * 0.6f, c.y - r * 1.1f, c.x - r * 0.1f, c.y + r * 0.5f, c.x + r * 0.45f, c.y - r * 0.5f)
    }
    drawPath(paint, accent, style = Stroke(r * 0.24f, cap = StrokeCap.Round))
    drawLine(Color(0xFF8A4B24), at(1.5f, 0.9f), at(0.82f, -0.05f), 5.dp.toPx(), cap = StrokeCap.Round)
    drawLine(Color(0xFFD7DEEA), at(0.84f, -0.02f), at(0.65f, -0.28f), 7.dp.toPx())
    drawLine(accent, at(0.66f, -0.27f), at(0.45f, -0.55f), 5.dp.toPx(), cap = StrokeCap.Round)
}

/** Фото: снимок с горами и солнцем. */
private fun DrawScope.photoCard(c: Offset, r: Float, accent: Color) {
    fun at(x: Float, y: Float) = Offset(c.x + x * r, c.y + y * r)
    drawRoundRect(Color.White, at(-1.45f, -1.2f), Size(r * 2.9f, r * 2.45f), CornerRadius(r * 0.14f))
    drawRect(Brush.verticalGradient(listOf(accent, Color(0xFFBFE9FF)), c.y - r, c.y + r * 0.7f), at(-1.27f, -1.02f), Size(r * 2.54f, r * 1.75f))
    drawCircle(Color(0xFFFFD54A), r * 0.27f, at(0.65f, -0.55f))
    fun hill(col: Color, x0: Float, top: Float, x1: Float, px: Float) = drawPath(Path().apply {
        moveTo(c.x + x0 * r, c.y + r * 0.73f)
        lineTo(c.x + px * r, c.y + top * r)
        lineTo(c.x + x1 * r, c.y + r * 0.73f)
        close()
    }, col)
    hill(Color(0xFF2F6B57), -1.27f, -0.45f, 0.55f, -0.45f)
    hill(Color(0xFF43A36F), -0.35f, -0.1f, 1.27f, 0.5f)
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
