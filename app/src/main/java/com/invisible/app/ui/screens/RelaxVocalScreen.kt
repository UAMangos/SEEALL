package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.neonColor
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun RelaxVocalScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    var hint by remember { mutableStateOf(false) }
    val time = rememberRelaxTime()
    val violet = Color(0xFFB66CFF)
    if (hint) SongDialog("Голос", violet, { hint = false }) {
        Text("Узнайте, насколько вокален ваш голос.\n\n1. Найдите тихое место.\n2. Держите телефон в 20 см от лица.\n" +
            "3. Нажмите «Проверить вокальность».\n4. Тяните «а-а-а» ровно, затем поднимитесь выше и спуститесь.",
            style = BodyStyle.copy(color = Color.White, fontSize = 16.sp))
        RelaxButton("Начать", violet) { hint = false; onOpen("relax_voice") }
    }
    RelaxFrame(title = "Вокал", onBack = onBack, accent = violet) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 90.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            VocalCard("Голос", "проверьте свой голос на вокальность", violet, false, { time.value }, Modifier.weight(1f)) { hint = true }
        }
    }
}

@Composable
private fun VocalCard(title: String, about: String, accent: Color, notes: Boolean, time: () -> Float, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier.fillMaxWidth().clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(Color(0xFF0B1120), accent, 0.26f), Color(0xFF050810))))
            .border(1.2.dp, accent.copy(alpha = 0.6f), shape).clickable(onClick = onClick)
    ) {
        Canvas(Modifier.matchParentSize()) {
            val t = time()
            val mid = size.height * 0.42f
            for (i in 0..36) {
                val x = size.width * (i + 0.5f) / 37f
                val v = abs(sin(t * 2.4f + i * 0.45f) * sin(t * 0.9f + i * 0.17f))
                val color = neonColor((i / 37f + t * 0.06f) % 1f)
                if (notes) {
                    // ноты всплывают по волне
                    val y = mid + sin(t * 1.6f + i * 0.5f) * size.height * 0.18f
                    drawCircle(color.copy(alpha = 0.25f), (4f + 7f * v).dp.toPx(), Offset(x, y))
                    drawCircle(color, (2f + 2f * v).dp.toPx(), Offset(x, y))
                    drawLine(color, Offset(x + 3.dp.toPx(), y), Offset(x + 3.dp.toPx(), y - 14.dp.toPx()), 1.5.dp.toPx())
                } else {
                    val h = size.height * (0.03f + 0.25f * v)
                    drawLine(color, Offset(x, mid - h), Offset(x, mid + h), 4.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            if (!notes) for (r in 0..2) {
                val life = (t * 0.5f + r / 3f) % 1f
                drawCircle(accent.copy(alpha = 0.5f * (1f - life)), size.height * 0.5f * life, Offset(size.width / 2f, mid), style = Stroke(2.dp.toPx()))
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
            Text(title, style = BodyStyle.copy(color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold))
            Text(about, style = BodyStyle.copy(color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp))
        }
    }
}

/** Окно в стиле настроек «Планеты». */
@Composable
internal fun SongDialog(title: String, accent: Color, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xFF101B33), Color(0xFF060A14))))
                .border(1.2.dp, accent.copy(alpha = 0.6f), shape)
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = BodyStyle.copy(color = accent, fontSize = 20.sp), modifier = Modifier.weight(1f))
                Text("✕", style = BodyStyle.copy(color = Color.White, fontSize = 20.sp), modifier = Modifier.clickable(onClick = onClose).padding(10.dp))
            }
            content()
        }
    }
}
