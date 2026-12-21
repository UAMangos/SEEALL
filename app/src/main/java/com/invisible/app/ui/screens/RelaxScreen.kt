package com.invisible.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.neonColor

private class RelaxSection(val title: String, val subtitle: String, val route: String? = null)

/** Разделы Relax. Если route задан, карточка открывает экран, иначе показывает «скоро». */
private val RELAX_SECTIONS = listOf(
    RelaxSection("Дыхание", "неоновый шар · 4-7-8 · фокус", "relax_breath"),
    RelaxSection("Звуки", "дождь · океан · ветер · огонь · ночь", "relax_sounds"),
    RelaxSection("Мудрость", "цитаты · факты · загадки · смешное", "relax_wisdom"),
    RelaxSection("Небо", "Луна · восход и закат · схема неба", "relax_sky"),
    RelaxSection("Пузыри", "антистресс · лопай пальцем", "relax_bubbles"),
    RelaxSection("Мандала", "рисуй лучами · калейдоскоп", "relax_mandala"),
    RelaxSection("Сон", "тёмный экран · затухающий шум", "relax_sleep"),
    RelaxSection("Кроссворды", "слова · логика"),
    RelaxSection("Гороскоп", "знаки · прогноз на день"),
    RelaxSection("И ещё", "идеи будут добавляться")
)

@Composable
fun RelaxScreen(onBack: () -> Unit, onOpen: (String) -> Unit = {}) {
    ScreenScaffold(title = "Relax", onBack = onBack, accent = NeonCyan) {
        HintText("Отдых и развлечения. Открывай разделы и выбирай, что по душе.")
        RELAX_SECTIONS.forEachIndexed { i, s ->
            RelaxCard(s, neonColor(i * 0.13f)) { s.route?.let(onOpen) }
        }
    }
}

@Composable
private fun RelaxCard(section: RelaxSection, accent: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(lerp(Color(0xFF0B1120), accent, 0.22f), Color(0xFF070C18))
                )
            )
            .border(1.dp, accent.copy(alpha = 0.55f), shape)
            .clickable(enabled = section.route != null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = section.title,
                style = BodyStyle.copy(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            )
            Text(
                text = section.subtitle,
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            )
        }
        Text(
            text = if (section.route != null) "открыть" else "скоро",
            style = CaptionStyle.copy(color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
