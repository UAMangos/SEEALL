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
    RelaxSection("Сердце-солнце", "пульс пальцем · звезда остывает", "relax_heart", Color(0xFFFF2D55)),
    RelaxSection("Мудрость", "цитаты · факты · загадки · смешное", "relax_wisdom", NeonAmber),
    RelaxSection("Рисуем", "живой рисунок · эффекты на фото", "relax_mandala", neonColor(0.83f)),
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
    val path = remember { Path() }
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
            val t = time()
            val c = Offset(size.width * 0.85f, size.height * 0.5f)
            val r = size.height * 0.3f
            when (section.route) {
                "relax_heart" -> heartSun(path, c, r, accent, t)
                "relax_wisdom" -> bulb(c, r, accent, t)
                "relax_mandala" -> brush(path, c, r, t)
                "relax_morse" -> morse(c, r, accent, t)
                else -> microphone(c, r, accent, t)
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

/** Сердце-солнце: бьющееся сердце в вращающихся лучах. */
private fun DrawScope.heartSun(path: Path, c: Offset, r: Float, accent: Color, t: Float) {
    val beat = 1f + 0.18f * kotlin.math.exp(-(t % 1f) * 5f)
    rays(c, r * 1.1f, r * 1.45f, 12, t * 0.4f, Color(0xFFFFB627))
    val s = r * 0.85f * beat
    path.reset()
    path.moveTo(c.x, c.y + s)
    path.cubicTo(c.x - s * 1.7f, c.y - s * 0.1f, c.x - s * 0.7f, c.y - s * 1.3f, c.x, c.y - s * 0.4f)
    path.cubicTo(c.x + s * 0.7f, c.y - s * 1.3f, c.x + s * 1.7f, c.y - s * 0.1f, c.x, c.y + s)
    drawPath(path, accent)
}

/** Мудрость: лампочка-идея. */
private fun DrawScope.bulb(c: Offset, r: Float, accent: Color, t: Float) {
    val glow = 0.5f + 0.5f * sin(t * 2.5f)
    val head = Offset(c.x, c.y - r * 0.25f)
    drawCircle(accent.copy(alpha = 0.12f + 0.2f * glow), r * 1.2f, head)
    drawCircle(accent, r * 0.7f, head)
    rays(head, r * 0.95f, r * (1.15f + 0.15f * glow), 8, 0f, accent)
    for (i in 0..2) drawRoundRect(Color(0xFFB8C4D8), Offset(c.x - r * 0.35f, c.y + r * (0.55f + i * 0.22f)),
        Size(r * 0.7f, r * 0.14f), CornerRadius(r * 0.07f))
}

/** Рисуем: кисть выводит радужную волну. */
private fun DrawScope.brush(path: Path, c: Offset, r: Float, t: Float) {
    val phase = (t * 0.5f) % 1f
    val start = c.x - r * 1.5f
    path.reset()
    var x = start
    var y = c.y
    for (i in 0..(phase * 30).toInt()) {
        x = start + r * 3f * i / 30f
        y = c.y + sin(i * 0.42f) * r * 0.55f
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, neonColor(t * 0.1f), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
    drawLine(Color(0xFFFFD9A0), Offset(x + r * 0.15f, y - r * 0.25f), Offset(x + r * 0.7f, y - r * 1.1f), 5.dp.toPx(), cap = StrokeCap.Round)
    drawCircle(Color.White, 4.dp.toPx(), Offset(x + r * 0.08f, y - r * 0.12f))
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

/** Вокал: микрофон и расходящиеся звуковые волны. */
private fun DrawScope.microphone(c: Offset, r: Float, accent: Color, t: Float) {
    val line = 3.dp.toPx()
    drawRoundRect(accent, Offset(c.x - r * 0.35f, c.y - r), Size(r * 0.7f, r * 1.3f), CornerRadius(r * 0.35f))
    drawArc(Color.White, 0f, 180f, false, Offset(c.x - r * 0.6f, c.y - r * 0.55f), Size(r * 1.2f, r * 1.2f), style = Stroke(line, cap = StrokeCap.Round))
    drawLine(Color.White, Offset(c.x, c.y + r * 0.65f), Offset(c.x, c.y + r), line, cap = StrokeCap.Round)
    for (i in 0..1) {
        val life = (t * 0.8f + i * 0.5f) % 1f
        val w = r * (0.8f + life * 0.8f)
        for (start in 0..1) drawArc(accent.copy(alpha = 1f - life), -40f + start * 180f, 80f, false,
            Offset(c.x - w, c.y - r * 0.35f - w), Size(w * 2, w * 2), style = Stroke(line, cap = StrokeCap.Round))
    }
}
