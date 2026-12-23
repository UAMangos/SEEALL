package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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
                "relax_wisdom" -> bulb(c, r, accent)
                "relax_mandala" -> brushes(c, r)
                "relax_photo" -> camera(c, r, accent)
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

/** Лучи вокруг точки. */
private fun DrawScope.rays(c: Offset, from: Float, to: Float, count: Int, turn: Float, color: Color) {
    for (i in 0 until count) {
        val a = turn + i * 6.2832f / count
        drawLine(color, Offset(c.x + cos(a) * from, c.y + sin(a) * from), Offset(c.x + cos(a) * to, c.y + sin(a) * to),
            2.dp.toPx(), cap = StrokeCap.Round)
    }
}

/** Мудрость: неподвижная лампочка-идея. */
private fun DrawScope.bulb(c: Offset, r: Float, accent: Color) {
    val head = Offset(c.x, c.y - r * 0.25f)
    drawCircle(accent.copy(alpha = 0.22f), r * 1.2f, head)
    drawCircle(accent, r * 0.7f, head)
    rays(head, r * 0.95f, r * 1.22f, 8, 0f, accent)
    for (i in 0..2) drawRoundRect(Color(0xFFB8C4D8), Offset(c.x - r * 0.35f, c.y + r * (0.55f + i * 0.22f)),
        Size(r * 0.7f, r * 0.14f), CornerRadius(r * 0.07f))
}

/** Рисуем: три неподвижные кисти с разными красками. */
private fun DrawScope.brushes(c: Offset, r: Float) {
    val pivot = Offset(c.x, c.y + r * 1.1f)
    for (i in -1..1) {
        rotate(i * 28f, pivot) {
            val ferrule = Offset(c.x, c.y - r * 0.35f)
            drawLine(Color(0xFFC98B4E), pivot, ferrule, 5.dp.toPx(), cap = StrokeCap.Round)
            drawLine(Color(0xFFD7DEEA), ferrule, Offset(c.x, c.y - r * 0.65f), 7.dp.toPx())
            drawOval(neonColor((i + 1) / 3f), Offset(c.x - r * 0.18f, c.y - r * 1.3f), Size(r * 0.36f, r * 0.7f))
        }
    }
}

/** Фото: неподвижный фотоаппарат. */
private fun DrawScope.camera(c: Offset, r: Float, accent: Color) {
    drawRoundRect(accent, Offset(c.x - r * 0.55f, c.y - r), Size(r * 1.1f, r * 0.5f), CornerRadius(r * 0.14f))
    drawRoundRect(accent, Offset(c.x - r * 1.35f, c.y - r * 0.7f), Size(r * 2.7f, r * 1.75f), CornerRadius(r * 0.3f))
    val lens = Offset(c.x, c.y + r * 0.18f)
    drawCircle(Color(0xFF07101F), r * 0.65f, lens)
    drawCircle(Color.White, r * 0.65f, lens, style = Stroke(2.dp.toPx()))
    drawCircle(neonColor(0.55f), r * 0.32f, lens)
    drawCircle(Color.White, r * 0.1f, Offset(lens.x - r * 0.12f, lens.y - r * 0.12f))
    drawCircle(Color.White, r * 0.11f, Offset(c.x + r * 0.95f, c.y - r * 0.35f))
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
