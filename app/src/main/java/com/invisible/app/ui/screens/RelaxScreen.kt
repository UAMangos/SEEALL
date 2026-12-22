package com.invisible.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.neonColor

private class RelaxSection(val title: String, val subtitle: String, val route: String, val accent: Color)

private val RELAX_SECTIONS = listOf(
    RelaxSection("Сердце-солнце", "пульс пальцем · звезда остывает", "relax_heart", Color(0xFFFF2D55)),
    RelaxSection("Мудрость", "цитаты · факты · загадки · смешное", "relax_wisdom", NeonAmber),
    RelaxSection("Рисуем", "живой рисунок · эффекты на фото", "relax_mandala", neonColor(0.83f)),
    RelaxSection("Морзянка", "текст в точки и тире · фонарик", "relax_morse", Color(0xFF7CFF6B)),
    RelaxSection("Голос", "ноты и тональность вживую", "relax_voice", Color(0xFFB66CFF)),
    RelaxSection("Мой голос — песня", "надиктуй · поправь слова · рэп или соло", "relax_song", Color(0xFFFF8A2D))
)

@Composable
fun RelaxScreen(onBack: () -> Unit, onOpen: (String) -> Unit = {}) {
    val time = rememberRelaxTime()
    ScreenScaffold(title = "Relax", onBack = onBack, accent = NeonCyan) {
        HintText("Выбирай, что по душе.")
        RELAX_SECTIONS.forEach { s ->
            RelaxCard(s, time = { time.value }) { onOpen(s.route) }
        }
    }
}

/** Крупная карточка раздела с живым неоновым рисунком. Время читается только в draw-фазе. */
@Composable
private fun RelaxCard(section: RelaxSection, time: () -> Float, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    val accent = section.accent
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(Color(0xFF0B1120), accent, 0.24f), Color(0xFF050810))))
            .border(1.2.dp, accent.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
    ) {
        Canvas(Modifier.matchParentSize()) {
            when (section.route) {
                "relax_wisdom" -> drawDeck(accent, time())
                "relax_heart" -> {
                    val beat = kotlin.math.exp(-(time() % 1f) * 5f)
                    val c = Offset(size.width * 0.72f, size.height * 0.4f)
                    drawCircle(accent.copy(alpha = 0.25f), size.height * (0.3f + 0.08f * beat), c)
                    drawCircle(accent, size.height * (0.16f + 0.04f * beat), c)
                }
                "relax_voice", "relax_song" -> for (i in 0..28) {
                    val x = size.width * (0.45f + i * 0.018f)
                    val h = size.height * (0.06f + 0.2f * kotlin.math.abs(kotlin.math.sin(time() * 2.5f + i * 0.45f) * kotlin.math.sin(i * 0.21f)))
                    drawLine(neonColor(i / 29f), Offset(x, size.height * 0.42f - h), Offset(x, size.height * 0.42f + h), 4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
                else -> drawFlower(accent, time())
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(section.title, style = BodyStyle.copy(color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold))
            Text(section.subtitle, style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp))
        }
    }
}

/** Мандала: два встречно вращающихся венца лепестков. */
private fun DrawScope.drawFlower(accent: Color, t: Float) {
    val c = Offset(size.width * 0.72f, size.height * 0.45f)
    val r = size.height * 0.38f
    val line = Stroke(width = 1.6.dp.toPx())
    for (ring in 0..1) {
        val color = if (ring == 0) accent else NeonCyan
        val len = r * (1f - ring * 0.42f)
        val turn = t * (if (ring == 0) 7f else -11f)
        for (i in 0 until 12) {
            rotate(turn + i * 30f, c) {
                drawOval(
                    color.copy(alpha = 0.55f), Offset(c.x - len * 0.17f, c.y - len), Size(len * 0.34f, len),
                    style = line, blendMode = BlendMode.Plus
                )
            }
        }
    }
    drawCircle(accent.copy(alpha = 0.8f), r * 0.07f, c)
}

/** Мудрость: веер карточек, который медленно «дышит». */
private fun DrawScope.drawDeck(accent: Color, t: Float) {
    val w = size.height * 0.34f
    val h = size.height * 0.52f
    val pivot = Offset(size.width * 0.72f, size.height * 0.82f)
    val spread = 17f + 4f * kotlin.math.sin(t * 0.9f)
    val corner = CornerRadius(10.dp.toPx())
    for (i in -2..2) {
        rotate(i * spread, pivot) {
            val top = Offset(pivot.x - w / 2f, pivot.y - h * 1.2f)
            drawRoundRect(lerp(Color(0xFF0B1120), accent, 0.12f + (i + 2) * 0.05f), top, Size(w, h), corner)
            drawRoundRect(accent.copy(alpha = 0.75f), top, Size(w, h), corner, style = Stroke(1.4.dp.toPx()))
            for (k in 0..2) {
                val y = top.y + h * (0.22f + k * 0.13f)
                drawLine(
                    Color.White.copy(alpha = 0.28f), Offset(top.x + w * 0.18f, y),
                    Offset(top.x + w * (0.82f - k * 0.12f), y), 1.5.dp.toPx()
                )
            }
        }
    }
}
