package com.invisible.app.ui.screens

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import kotlin.math.PI
import kotlin.math.sin

// замкнутый обход поля 4×4: по нему пустая клетка ходит только допустимыми ходами
private val LOOP = intArrayOf(0, 1, 2, 3, 7, 6, 5, 9, 10, 11, 15, 14, 13, 12, 8, 4)
private val GEMS = listOf(Color(0xFF00E5FF), Color(0xFFFF3D9A), Color(0xFFFFC93C))

/** Значок «15шек»: парящее изометрическое поле, 15 кристальных плиток по очереди прыгают в пустое место, сверху неоновое «15». */
internal fun DrawScope.fifteenIcon(t: Float, path: Path) {
    val hw = minOf(size.width / 8.6f, size.height / 8.2f)
    val hh = hw * 0.55f
    val deep = hw * 0.45f
    val cx = size.width / 2
    val top = size.height / 2 - hh * 2.4f + sin(t * 1.3f) * hh * 0.25f
    val step = (t * 2.2f).toInt()
    val raw = t * 2.2f - step
    val f = raw * raw * (3f - 2f * raw)
    val moving = 14 - step % 15

    fun face(color: Color, ax: Float, ay: Float, bx: Float, by: Float, c: Float, d: Float, e: Float, g: Float) {
        path.reset()
        path.moveTo(ax, ay)
        path.lineTo(bx, by)
        path.lineTo(c, d)
        path.lineTo(e, g)
        path.close()
        drawPath(path, color)
    }
    // от дальних рядов к ближним, чтобы объём перекрывался правильно
    for (depth in 0..6) for (k in 0 until 15) {
        val pos = (k + 1 + (step + k) / 15) % 16
        val from = LOOP[pos]
        val to = if (k == moving) LOOP[(pos + 1) % 16] else from
        if (maxOf(from % 4 + from / 4, to % 4 + to / 4) != depth) continue
        val move = if (k == moving) f else 0f
        val col = from % 4 + (to % 4 - from % 4) * move
        val row = from / 4 + (to / 4 - from / 4) * move
        val x = cx + (col - row) * hw
        val y = top + (col + row - 1f) * hh - sin(move * PI.toFloat()) * hw * 0.8f
        val color = GEMS[k % 3]
        val w = hw * 0.92f
        val h = hh * 0.92f
        face(lerp(color, Color.Black, 0.45f), x - w, y, x, y + h, x, y + h + deep, x - w, y + deep)
        face(lerp(color, Color.Black, 0.68f), x, y + h, x + w, y, x + w, y + deep, x, y + h + deep)
        face(color, x, y - h, x + w, y, x, y + h, x - w, y)
        face(Color.White.copy(alpha = 0.35f), x, y - h * 0.75f, x + w * 0.4f, y - h * 0.3f, x - w * 0.15f, y + h * 0.1f, x - w * 0.6f, y - h * 0.15f)
    }
    // неоновое «15» над полем
    val s = hw * 0.75f
    val y = top - hh * 2f - s * 2f
    fun neon(x1: Float, y1: Float, x2: Float, y2: Float) {
        val a = Offset(cx + x1 * s, y + y1 * s)
        val b = Offset(cx + x2 * s, y + y2 * s)
        val glow = lerp(Color(0xFFFFD54A), Color(0xFFFF4FD8), 0.5f + 0.5f * sin(t * 1.7f + x1))
        drawLine(glow.copy(alpha = 0.25f), a, b, s * 0.55f, StrokeCap.Round)
        drawLine(glow, a, b, s * 0.24f, StrokeCap.Round)
        drawLine(Color.White, a, b, s * 0.07f, StrokeCap.Round)
    }
    neon(-1.1f, 0.4f, -0.6f, 0f); neon(-0.6f, 0f, -0.6f, 2f)
    neon(1.2f, 0f, 0.2f, 0f); neon(0.2f, 0f, 0.2f, 0.9f); neon(0.2f, 0.9f, 1.1f, 0.9f)
    neon(1.1f, 0.9f, 1.3f, 1.5f); neon(1.3f, 1.5f, 0.9f, 2f); neon(0.9f, 2f, 0.1f, 2f)
}

@Composable
private fun PuzzleCard(title: String, note: String, accent: Color, onClick: (() -> Unit)?, art: DrawScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().alpha(if (onClick == null) 0.5f else 1f).clip(shape)
            .background(accent.copy(alpha = 0.12f)).border(1.dp, accent.copy(alpha = 0.7f), shape)
            .clickable(enabled = onClick != null) { onClick?.invoke() }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(64.dp), art)
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, style = BodyStyle.copy(color = Color.White, fontSize = 17.sp))
            Text(note, style = BodyStyle.copy(color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp))
        }
    }
}

@Composable
fun PuzzleHubScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val time = rememberRelaxTime()
    val prefs = remember { context.getSharedPreferences("pipes", Context.MODE_PRIVATE) }
    val records = listOf("3×3", "4×4", "сгоревшие").mapIndexedNotNull { i, name ->
        prefs.getInt("best$i", 0).takeIf { it > 0 }?.let { "$name: $it" }
    }.joinToString(" · ")
    RelaxFrame(title = "15шки", onBack = onBack, accent = Color(0xFFFF4FD8), background = Color(0xFF070519)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PuzzleCard("Световые трубки", records.ifEmpty { "проведите ток к лампе" }, Color(0xFF00E5FF), { onOpen("games_pipes") }) {
                val y = size.height / 2
                drawLine(Color(0xFF00E5FF), Offset(0f, y), Offset(size.width, y), size.height * 0.18f, StrokeCap.Round)
                drawCircle(Color.White, size.height * 0.09f, Offset(size.width * (time.value * 0.7f % 1f), y))
            }
            PuzzleCard("Живая картина", "космос · аквариум · огонь", Color(0xFFB66CFF), { onOpen("games_picture") }) {
                for (i in 0 until 9) drawCircle(
                    Color.White.copy(alpha = 0.3f + 0.7f * (0.5f + 0.5f * sin(time.value * 2f + i * 1.9f))), 3.dp.toPx(),
                    Offset(size.width * (i * 0.37f % 1f), size.height * (i * 0.61f % 1f))
                )
            }
            PuzzleCard("Неоновый кубик", "пятнашки на гранях куба", Color(0xFFFFC93C), { onOpen("games_cube") }) {
                rotate(time.value * 40f) {
                    drawRect(Color(0xFFFFC93C), center * 0.45f, size * 0.55f, style = Stroke(3.dp.toPx()))
                }
            }
        }
    }
}
