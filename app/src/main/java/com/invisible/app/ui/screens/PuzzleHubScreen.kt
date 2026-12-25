package com.invisible.app.ui.screens

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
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
private fun PuzzleCard(title: String, note: String, accent: Color, onClick: () -> Unit, art: DrawScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val sink = if (pressed) 6.dp else 0.dp
    Box(Modifier.fillMaxWidth().height(132.dp).clickable(touch, indication = null, onClick = onClick)) {
        // нижняя «ступенька» даёт объём, при нажатии карточка проседает
        Box(Modifier.fillMaxWidth().height(124.dp).offset(y = 8.dp).clip(shape).background(lerp(accent, Color.Black, 0.6f)))
        Row(
            Modifier.fillMaxWidth().height(124.dp).offset(y = sink).clip(shape)
                .background(Brush.linearGradient(listOf(lerp(Color(0xFF151038), accent, 0.38f), Color(0xFF0D0A28))))
                .border(2.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.6f), accent, accent.copy(alpha = 0.3f))), shape)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(Modifier.size(92.dp), art)
            Column(Modifier.padding(start = 16.dp)) {
                Text(title, style = BodyStyle.copy(color = Color.White, fontSize = 20.sp))
                Text(note, style = BodyStyle.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp))
            }
        }
    }
}

@Composable
fun PuzzleHubScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val time = rememberRelaxTime()
    val path = remember { Path() }
    var sound by remember { mutableStateOf(PuzzleStore.sound(context)) }
    val marathon = remember { context.getSharedPreferences("puzzles", Context.MODE_PRIVATE).getInt("marathon", 0) }
    RelaxFrame(title = "15шки", onBack = onBack, accent = Color(0xFFFF4FD8), background = Color(0xFF070519)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 88.dp)
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PuzzleCard("Световые трубки", "проведите ток к лампе", Color(0xFF00E5FF), { onOpen("games_pipes") }) {
                val w = size.width
                val t = time.value
                val a = Offset(w * 0.08f, w * 0.3f)
                val c = Offset(w * 0.6f, w * 0.3f)
                val e = Offset(w * 0.6f, w * 0.82f)
                for ((width, alpha) in listOf(0.24f to 0.22f, 0.12f to 1f, 0.03f to 0f)) {
                    val color = if (alpha == 0f) Color.White else Color(0xFF00E5FF).copy(alpha = alpha)
                    drawLine(color, a, c, w * width, StrokeCap.Round)
                    drawLine(color, c, e, w * width, StrokeCap.Round)
                }
                val p = t * 0.8f % 1f
                drawCircle(Color.White, w * 0.06f, if (p < 0.5f) a + (c - a) * (p * 2f) else c + (e - c) * (p * 2f - 1f))
                drawCircle(Color(0xFFFFD54A).copy(alpha = 0.25f + 0.2f * sin(t * 5f)), w * 0.2f, e)
                drawCircle(Color(0xFFFFE89A), w * 0.09f, e)
            }
            PuzzleCard("Живая картина", "космос · аквариум · огонь", Color(0xFFB66CFF), { onOpen("games_picture") }) {
                val w = size.width
                val t = time.value
                for (i in 0 until 14) drawCircle(
                    Color.White.copy(alpha = 0.2f + 0.8f * (0.5f + 0.5f * sin(t * 2f + i * 1.9f))), w * 0.018f,
                    Offset(w * (i * 0.37f % 1f), w * (i * 0.61f % 1f))
                )
                drawCircle(Color(0x44FF7A59), w * (0.33f + 0.02f * sin(t * 2f)), center)
                drawCircle(Color(0xFFFF7A59), w * 0.23f, center)
                drawCircle(Color(0x88FFD54A), w * 0.12f, center - Offset(w * 0.06f, w * 0.07f))
                drawOval(Color(0xFFFFE3A0), Offset(w * 0.08f, w * 0.41f), Size(w * 0.84f, w * 0.18f), style = Stroke(w * 0.025f))
                drawCircle(Color(0xFF00E5FF), w * 0.06f, center + Offset(w * 0.42f * kotlin.math.cos(t * 1.4f), w * 0.09f * sin(t * 1.4f)))
            }
            PuzzleCard("Неоновый кубик", "пятнашки на гранях куба", Color(0xFFFFC93C), { onOpen("games_cube") }) {
                val h = size.width * 0.2f
                val c = center + Offset(0f, sin(time.value * 1.8f) * h * 0.25f)
                val step = (time.value * 1.5f).toInt()
                val colors = listOf(Color(0xFF00E5FF), Color(0xFFFF3D9A), Color(0xFFFFC93C), Color(0xFF7CFF6B))
                val u = Offset(h * 0.87f, h * 0.5f)
                val v = Offset(-h * 0.87f, h * 0.5f)
                val down = Offset(0f, h)
                fun face(origin: Offset, x: Offset, y: Offset, shade: Float, shift: Int) {
                    for (i in 0 until 4) {
                        val o = origin + x * (i % 2 + 0.06f) + y * (i / 2 + 0.06f)
                        path.reset()
                        path.moveTo(o.x, o.y)
                        for (q in listOf(o + x * 0.88f, o + x * 0.88f + y * 0.88f, o + y * 0.88f)) path.lineTo(q.x, q.y)
                        path.close()
                        drawPath(path, lerp(colors[(i + shift + step) % 4], Color.Black, shade))
                    }
                }
                face(c - Offset(0f, h * 2f), u, v, 0f, 0)
                face(c - Offset(h * 1.74f, h), u, down, 0.3f, 1)
                face(c, Offset(u.x, -u.y), down, 0.55f, 2)
            }
            PuzzleCard(
                "Марафон", if (marathon > 0) "лучшее время %d:%02d".format(marathon / 60, marathon % 60) else "три режима подряд на время",
                Color(0xFFFF4FD8), { onOpen("games_marathon") }
            ) {
                val colors = listOf(Color(0xFF00E5FF), Color(0xFFB66CFF), Color(0xFFFFC93C))
                colors.forEachIndexed { i, color ->
                    val r = size.width * (0.44f - i * 0.12f)
                    drawArc(color, time.value * (60f + i * 45f), 260f, false, center - Offset(r, r), Size(r * 2, r * 2),
                        style = Stroke(size.width * 0.07f, cap = StrokeCap.Round))
                }
            }
            RelaxChip(if (sound) "🔊 звук головоломок" else "🔇 звук выключен", sound, Color(0xFF7CFF6B)) {
                sound = !sound
                PuzzleStore.setSound(context, sound)
            }
        }
    }
}
