package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.displayCutoutPadding
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.delay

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
private fun PuzzleCard(title: String, note: String, accent: Color, order: Int, time: State<Float>, onClick: () -> Unit, art: DrawScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val sink by animateDpAsState(if (pressed) 6.dp else 0.dp, spring(dampingRatio = 0.4f, stiffness = 600f), label = "sink")
    val squash by animateFloatAsState(if (pressed) 0.965f else 1f, spring(dampingRatio = 0.35f, stiffness = 400f), label = "squash")
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(order * 120L)
        enter.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 110f))
    }
    Box(Modifier.fillMaxWidth().height(132.dp).graphicsLayer {
        val t = time.value + order * 2.3f
        alpha = enter.value.coerceIn(0f, 1f)
        translationX = (1f - enter.value) * size.width * 0.4f
        // две несовпадающие волны — покачивание не выглядит механическим
        translationY = (sin(t * 1.1f) + 0.4f * sin(t * 2.7f)) * 2.5.dp.toPx()
        rotationZ = sin(t * 0.7f) * 0.6f
        rotationX = sin(t * 0.9f + 1f) * 3f
        scaleX = squash
        scaleY = squash
    }.clickable(touch, indication = null, onClick = onClick)) {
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
    PuzzleFullScreen()
    RelaxFrame(title = "15шки", onBack = onBack, accent = Color(0xFFFF4FD8), background = Color(0xFF070519)) {
        Column(
            Modifier.fillMaxSize().displayCutoutPadding().padding(top = 96.dp)
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            PuzzleCard("Световые трубки", "проведите ток к лампе", Color(0xFF00E5FF), 0, time, { onOpen("games_pipes") }) {
                val w = size.width
                val t = time.value
                val a = Offset(w * 0.08f, w * 0.3f)
                val c = Offset(w * 0.6f, w * 0.3f)
                val e = Offset(w * 0.6f, w * 0.82f)
                for (k in 8 downTo 1) {
                    val low = Offset(0f, w * 0.014f * k)
                    drawLine(Color(0xFF00505E), a + low, c + low, w * 0.19f, StrokeCap.Round)
                    drawLine(Color(0xFF00505E), c + low, e + low, w * 0.19f, StrokeCap.Round)
                }
                for ((width, alpha) in listOf(0.24f to 0.22f, 0.12f to 1f, 0.03f to 0f)) {
                    val color = if (alpha == 0f) Color.White else Color(0xFF00E5FF).copy(alpha = alpha)
                    drawLine(color, a, c, w * width, StrokeCap.Round)
                    drawLine(color, c, e, w * width, StrokeCap.Round)
                }
                val cycle = t * 0.55f % 1f
                val run = (cycle / 0.65f).coerceAtMost(1f)
                val head = run * run * (3f - 2f * run)
                if (run < 1f) for (i in 7 downTo 0) {
                    val p = head - i * 0.035f
                    if (p < 0f) continue
                    val at = if (p < 0.5f) a + (c - a) * (p * 2f) else c + (e - c) * (p * 2f - 1f)
                    drawCircle(Color.White.copy(alpha = 1f - i / 8f), w * (0.065f - i * 0.006f), at)
                }
                val flash = if (cycle > 0.65f) exp(-(cycle - 0.65f) * 9f) else 0f
                drawCircle(Color(0xFFFFD54A).copy(alpha = 0.15f + 0.45f * flash), w * (0.18f + 0.14f * flash), e)
                drawCircle(lerp(Color(0xFF8A7440), Color(0xFFFFF3C0), 0.25f + 0.75f * flash), w * 0.09f, e)
            }
            PuzzleCard("Живая картина", "космос · аквариум · огонь", Color(0xFFB66CFF), 1, time, { onOpen("games_picture") }) {
                val w = size.width
                val t = time.value
                for (i in 0 until 14) {
                    val glint = 0.5f + 0.3f * sin(t * (1.3f + i % 4 * 0.6f) + i * 1.9f) + 0.2f * sin(t * 4.1f + i * 5f)
                    drawCircle(Color.White.copy(alpha = glint.coerceIn(0f, 1f)), w * 0.018f, Offset(w * (i * 0.37f % 1f), w * (i * 0.61f % 1f)))
                }
                val breath = 1f + 0.04f * sin(t * 1.6f)
                val mid = center + Offset(0f, w * 0.025f * sin(t * 1.1f))
                val angle = t * 1.3f
                val depth = sin(angle)
                val moon = mid + Offset(w * 0.42f * cos(angle), w * 0.13f * depth)
                fun satellite() {
                    val r = w * (0.065f + 0.018f * depth)
                    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFF00E5FF), Color(0xFF053A70)), moon - Offset(r * 0.4f, r * 0.4f), r * 1.5f), r, moon)
                }
                if (depth < 0f) satellite()
                drawCircle(Color(0x44FF7A59), w * 0.33f * breath, mid)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE3B0), Color(0xFFFF7A59), Color(0xFF5A1248)),
                    mid - Offset(w * 0.09f, w * 0.1f), w * 0.36f), w * 0.25f * breath, mid)
                drawArc(Color(0xFFFFE3A0), 0f, 180f, false, mid - Offset(w * 0.4f, w * 0.09f), Size(w * 0.8f, w * 0.18f), style = Stroke(w * 0.035f))
                if (depth >= 0f) satellite()
                val comet = t * 0.3f % 1f
                if (comet < 0.25f) {
                    val p = comet * 4f
                    val tip = Offset(w * p, w * (0.05f + 0.3f * p))
                    drawLine(Color.White.copy(alpha = 1f - p), tip - Offset(w * 0.18f, w * 0.054f), tip, w * 0.02f, StrokeCap.Round)
                }
            }
        }
    }
}
