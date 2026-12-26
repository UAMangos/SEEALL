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
import androidx.compose.ui.graphics.drawscope.inset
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
    RelaxSection("Морзянка", "текст в точки и тире · фонарик", "relax_morse", Color(0xFF7CFF6B)),
    RelaxSection("Вокал", "проверка голоса · ваша песня", "relax_vocal", Color(0xFFB66CFF)),
    RelaxSection("15шки", "соберите числа по порядку", "games_puzzles", Color(0xFFFFD54A))
)

@Composable
fun RelaxScreen(onBack: () -> Unit, onOpen: (String) -> Unit = {}) {
    val time = rememberRelaxTime()
    val path = remember { Path() }
    Box(Modifier.fillMaxSize()) {
        NeonBackground()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Back3DButton(onClick = onBack, color = NeonCyan)
            // все разделы помещаются на одном экране: на низких экранах карточки сжимаются
            RELAX_SECTIONS.forEach { s ->
                RelaxCard(s, Modifier.weight(1f, fill = false), path, time = { time.value }) { onOpen(s.route) }
            }
        }
    }
}

/** Компактная карточка раздела со своим живым значком. Время читается только в draw-фазе. */
@Composable
private fun RelaxCard(section: RelaxSection, modifier: Modifier, path: Path, time: () -> Float, onClick: () -> Unit) {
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
                "relax_wisdom" -> bookIcon(c, r, accent, time())
                "relax_mandala" -> paletteIcon(c, r, accent, time())
                "relax_morse" -> telegraphIcon(c, r, accent, time())
                "games_puzzles" -> inset(size.width * 0.85f - size.height / 2, 0f, size.width * 0.15f - size.height / 2, 0f) {
                    fifteenIcon(time(), path)
                }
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

