package com.invisible.app.ui.screens

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import android.graphics.Paint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.invisible.app.ui.components.frameSeconds
import kotlin.math.*

private val CHROME = listOf(Color(0xFFF5F5F5), Color(0xFF8A8A8A), Color(0xFFE0E0E0), Color(0xFF4A4A4A))

/** Корпус из тёмного шлифованного металла с объёмной кромкой. */
internal fun Modifier.woodCabinet(shown: () -> Float = { 1f }): Modifier = drawWithCache {
    val metal = Brush.linearGradient(listOf(Color(0xFF39414D), Color(0xFF12161D), Color(0xFF2A313C), Color(0xFF07090D)))
    val edge = Brush.verticalGradient(listOf(Color(0xFFDDE8F5), Color(0xFF39414D), Color(0xFFB87333)))
    val corner = CornerRadius(34.dp.toPx())
    val bevel = Stroke(4.dp.toPx())
    onDrawBehind {
        val a = shown()
        if (a <= 0f) return@onDrawBehind
        drawRoundRect(metal, cornerRadius = corner, alpha = a)
        var y = 8f
        while (y < size.height) { drawLine(Color(0x0DFFFFFF), Offset(14f, y), Offset(size.width - 14f, y), 1f, alpha = a); y += 5f }
        drawRoundRect(edge, cornerRadius = corner, style = bevel, alpha = a)
    }
}

/** Объёмная сфера-динамик с орбитами и две радиолампы. Растягивается на свободное место. */
@Composable
internal fun RadioTop(onAir: Boolean, scanning: Boolean, modifier: Modifier = Modifier) {
    val time = frameSeconds()
    Spacer(modifier.fillMaxWidth().drawWithCache {
        val c = Offset(size.width / 2, size.height / 2)
        val r = minOf(size.width * 0.23f, size.height * 0.4f)
        val ball = Brush.radialGradient(listOf(Color(0xFF8AA0B8), Color(0xFF1B222D), Color(0xFF030406)), c - Offset(r * 0.35f, r * 0.4f), r * 1.5f)
        val halo = Brush.radialGradient(listOf(Color(0x66FF8A1E), Color.Transparent), c, r * 1.6f)
        val tubeW = size.width * 0.13f
        val tubeH = minOf(size.height * 0.75f, tubeW * 2.4f)
        val glass = Brush.horizontalGradient(listOf(Color(0x66CFE6FF), Color(0x11FFFFFF), Color(0x44CFE6FF)), 0f, tubeW)
        val ring = Stroke(3.dp.toPx())
        onDrawBehind {
            val t = time.value
            val power = when { scanning -> 0.6f + 0.4f * sin(t * 12f); onAir -> 0.75f + 0.25f * abs(sin(t * 7f) * sin(t * 2.3f)); else -> 0.15f }
            drawCircle(halo, r * 1.6f, c, alpha = power)
            drawCircle(ball, r, c)
            for (i in 1..5) {   // решётка: параллели и меридианы дают объём
                val k = sin((i / 6f - 0.5f) * PI.toFloat())
                val half = r * sqrt(1f - k * k)
                drawOval(Color(0x44FFC46B), Offset(c.x - half, c.y + k * r - half * 0.12f), Size(half * 2, half * 0.24f), style = Stroke(1.5f))
                val w = r * abs(cos(t * (if (onAir) 0.8f else 0.15f) + i * 0.63f))
                drawOval(Color(0x33FFC46B), Offset(c.x - w, c.y - r), Size(w * 2, r * 2), style = Stroke(1.5f))
            }
            for (i in 0..2) rotate(t * 25f * (i + 1) * (if (i == 1) -1 else 1), c) {
                val w = r * (1.2f + i * 0.14f)
                drawArc(Color(0xFFFF9D2E).copy(alpha = power), i * 110f, 80f, false, c - Offset(w, w), Size(w * 2, w * 2), style = ring)
            }
            for (side in 0..1) {
                val x = if (side == 0) size.width * 0.02f else size.width * 0.98f - tubeW
                val y = c.y - tubeH / 2
                translate(x, y) {
                    drawRoundRect(Color(0xFFFF7A00).copy(alpha = power * 0.35f), Offset.Zero, Size(tubeW, tubeH), CornerRadius(tubeW / 2))
                    drawRoundRect(glass, Offset.Zero, Size(tubeW, tubeH), CornerRadius(tubeW / 2))
                    for (i in 0..2) {
                        val fx = tubeW * (0.3f + i * 0.2f)
                        drawLine(Color(0xFFFFB347).copy(alpha = power), Offset(fx, tubeH * 0.28f), Offset(fx, tubeH * 0.72f), 3f, StrokeCap.Round)
                    }
                    drawRect(Color(0xFFB87333), Offset(0f, tubeH * 0.84f), Size(tubeW, tubeH * 0.16f))
                }
            }
        }
    })
}

/** Объёмная клавиша: медный торец, тень, выпуклый верх с бликом; при нажатии утапливается. */
@Composable
internal fun PianoKey(text: String, selected: Boolean, modifier: Modifier = Modifier, waves: Boolean = false, green: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier.height(50.dp).clickable(source, null, onClick = onClick).drawWithCache {
            val depth = 9.dp.toPx()
            val top = if (pressed) depth * 0.8f else if (selected) depth * 0.35f else 0f
            val corner = CornerRadius(16.dp.toPx())
            val body = Size(size.width, size.height - depth)
            val face = Brush.verticalGradient(
                if (green) listOf(Color(0xFFDCFFE9), Color(0xFF45E58A), Color(0xFF12A152))
                else if (selected) listOf(Color(0xFFFFF0C2), Color(0xFFFFB637), Color(0xFFE07B12))
                else listOf(Color(0xFFFFFFFF), Color(0xFFF0DFB8), Color(0xFFC39F66)),
                top, top + body.height
            )
            // торец светлый, чтобы объём читался на тёмном корпусе
            val side = Brush.verticalGradient(listOf(Color(0xFFE39A48), Color(0xFF7A3C10)), body.height * 0.5f, size.height)
            val gloss = Brush.verticalGradient(listOf(Color(0xCCFFFFFF), Color(0x11FFFFFF)), top, top + body.height * 0.5f)
            val rim = Stroke(1.5.dp.toPx())
            val lip = 3.dp.toPx()
            onDrawBehind {
                drawRoundRect(Color(0xB0000000), Offset(0f, depth + lip), body, corner)
                drawRoundRect(side, Offset(0f, depth), body, corner)
                drawRoundRect(Color(0xFF2A1204), Offset(0f, depth), body, corner, style = rim)
                drawRoundRect(face, Offset(0f, top), body, corner)
                drawRoundRect(gloss, Offset(lip * 2, top + lip * 0.7f), Size(size.width - lip * 4, body.height * 0.42f), corner)
                drawRoundRect(Color(0xFFFFF6DC), Offset(1f, top + 1f), Size(size.width - 2f, body.height - 2f), corner, style = rim)
            }
        }.padding(
            start = 6.dp, end = 6.dp,
            top = if (pressed) 7.dp else if (selected) 3.dp else 0.dp,
            bottom = if (pressed) 2.dp else if (selected) 6.dp else 9.dp
        ),
        contentAlignment = Alignment.Center
    ) {
        if (waves) KeyWaves(Modifier.matchParentSize())
        Text(text, color = Color(0xFF2A1408), fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center)
    }
}

private const val HEART_SCALE = 0.55f

/** Маленькая объёмная кнопка-сердечко. */
@Composable
internal fun HeartKey(liked: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Spacer(
        modifier.size(40.dp).clickable(source, null, onClick = onClick).drawWithCache {
            // сам значок маленький, а зона нажатия остаётся прежней, чтобы попадать пальцем
            val w = size.width * HEART_SCALE
            val h = size.height * HEART_SCALE
            val left = (size.width - w) / 2
            val top = (size.height - h) / 2
            val depth = 2.dp.toPx()
            val heart = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.5f, h * 0.88f)
                cubicTo(w * 0.12f, h * 0.62f, 0f, h * 0.42f, w * 0.06f, h * 0.24f)
                cubicTo(w * 0.14f, h * 0.02f, w * 0.42f, h * 0.02f, w * 0.5f, h * 0.24f)
                cubicTo(w * 0.58f, h * 0.02f, w * 0.86f, h * 0.02f, w * 0.94f, h * 0.24f)
                cubicTo(w, h * 0.42f, w * 0.88f, h * 0.62f, w * 0.5f, h * 0.88f)
                close()
            }
            val face = Brush.verticalGradient(
                if (liked) listOf(Color(0xFFFF8FA3), Color(0xFFFF2D55), Color(0xFFB0002A))
                else listOf(Color(0xFFFFFFFF), Color(0xFFF0DFB8), Color(0xFFC39F66)),
                0f, h
            )
            val rim = Stroke(1.5.dp.toPx())
            onDrawBehind {
                val dy = if (pressed) depth * 0.8f else 0f
                drawContext.transform.translate(left, top + depth)
                drawPath(heart, Color(0xFF7A1C20))
                drawContext.transform.translate(0f, dy - depth)
                drawPath(heart, face)
                drawPath(heart, Color(0xFFFFF6DC), style = rim)
                drawContext.transform.translate(-left, -top - dy)
            }
        }
    )
}

/** Радиоволны по бокам надписи, пока идёт поиск. */
@Composable
private fun KeyWaves(modifier: Modifier) {
    val time = frameSeconds()
    Spacer(modifier.drawWithCache {
        val line = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
        val near = 22.dp.toPx()
        val c = Offset(size.width / 2, size.height / 2)
        val far = maxOf(size.width / 2, near)
        onDrawBehind {
            for (i in 0..2) {
                val p = (time.value * 0.9f + i / 3f) % 1f
                val w = near + (far - near) * p
                val h = size.height * (0.3f + 0.3f * p)
                val box = Size(w * 2, h * 2)
                val at = Offset(c.x - w, c.y - h)
                val color = Color(0xFF8A2E00)
                drawArc(color, -40f, 80f, false, at, box, alpha = 1f - p, style = line)
                drawArc(color, 140f, 80f, false, at, box, alpha = 1f - p, style = line)
            }
        }
    })
}

// семь сегментов a..g для цифр 0–9, по биту на сегмент
private val SEGMENTS = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)
// концы сегментов на сетке 1×2: x1, y1, x2, y2
private val SEG_LINES = floatArrayOf(
    0f, 0f, 1f, 0f, 1f, 0f, 1f, 1f, 1f, 1f, 1f, 2f, 0f, 2f, 1f, 2f,
    0f, 1f, 0f, 2f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 1f
)
private val MARQUEE = listOf(Color(0xFFFFD36B), Color(0xFFFF6FA8), Color(0xFF9D8CFF), Color(0xFF45E0FF), Color(0xFF7CFFB0), Color(0xFFFFD36B))

/** Табло: светящиеся сегментные цифры и разноцветная бегущая строка. */
@Composable
internal fun DigitalDial(freq: Float?, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val text = freq?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: "---.-"
    val size = with(LocalDensity.current) { 16.dp.toSp() }
    Row(
        modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF02080D), Color(0xFF0B2030))))
            .border(2.dp, Brush.horizontalGradient(MARQUEE), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.width(if (text.length > 4) 92.dp else 72.dp).height(30.dp).drawBehind {
            val h = this.size.height / 2
            val w = h * 0.85f
            val gap = 7.dp.toPx()
            val dot = 7.dp.toPx()
            val thick = 3.dp.toPx()
            var x = 3.dp.toPx()
            for (n in text.indices) { // с начала строки
                val ch = text[n]
                if (ch == '.') {
                    drawCircle(Color(0xFF45E0FF), thick * 0.8f, Offset(x + dot * 0.3f, h * 2))
                    x += dot
                    continue
                }
                val mask = if (ch in '0'..'9') SEGMENTS[ch - '0'] else 0x40
                for (s in 0 until 7) {
                    val a = Offset(x + SEG_LINES[s * 4] * w, SEG_LINES[s * 4 + 1] * h)
                    val b = Offset(x + SEG_LINES[s * 4 + 2] * w, SEG_LINES[s * 4 + 3] * h)
                    if (mask and (1 shl s) == 0) drawLine(Color(0x1845E0FF), a, b, thick, StrokeCap.Round)
                    else {
                        drawLine(Color(0x4045E0FF), a, b, thick * 2.4f, StrokeCap.Round)
                        drawLine(Color(0xFF8CF3FF), a, b, thick, StrokeCap.Round)
                    }
                }
                x += w + gap
            }
        })
        Text(
            label, Modifier.weight(1f).basicMarquee(iterations = Int.MAX_VALUE), maxLines = 1,
            style = TextStyle(
                brush = Brush.horizontalGradient(MARQUEE), fontSize = size, fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Italic, letterSpacing = 1.sp, shadow = Shadow(Color(0xAAFF9D2E), blurRadius = 10f)
            )
        )
    }
}
