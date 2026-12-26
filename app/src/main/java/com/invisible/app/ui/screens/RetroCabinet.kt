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
import com.invisible.app.ui.components.frameSeconds
import kotlin.math.*

private val CHROME = listOf(Color(0xFFF5F5F5), Color(0xFF8A8A8A), Color(0xFFE0E0E0), Color(0xFF4A4A4A))

/** Корпус из тёмного шлифованного металла с объёмной кромкой. */
internal fun Modifier.woodCabinet(): Modifier = drawWithCache {
    val metal = Brush.linearGradient(listOf(Color(0xFF39414D), Color(0xFF12161D), Color(0xFF2A313C), Color(0xFF07090D)))
    val edge = Brush.verticalGradient(listOf(Color(0xFFDDE8F5), Color(0xFF39414D), Color(0xFFB87333)))
    val corner = CornerRadius(34.dp.toPx())
    val bevel = Stroke(4.dp.toPx())
    onDrawBehind {
        drawRoundRect(metal, cornerRadius = corner)
        var y = 8f
        while (y < size.height) { drawLine(Color(0x0DFFFFFF), Offset(14f, y), Offset(size.width - 14f, y), 1f); y += 5f }
        drawRoundRect(edge, cornerRadius = corner, style = bevel)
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

/** Крутящаяся ручка настройки: каждые 24° — одна станция. */
@Composable
internal fun TuningKnob(onStep: (Int) -> Unit, onDone: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    var angle by remember { mutableFloatStateOf(0f) }
    val step by rememberUpdatedState(onStep)
    val done by rememberUpdatedState(onDone)
    Spacer(Modifier.size(132.dp).pointerInput(Unit) {
        var last = 0f
        var acc = 0f
        var moved = false
        fun angleOf(p: Offset) = Math.toDegrees(atan2(p.y - size.height / 2f, p.x - size.width / 2f).toDouble()).toFloat()
        detectDragGestures(
            onDragStart = { last = angleOf(it); acc = 0f; moved = false },
            onDragEnd = { if (moved) done() },
            onDragCancel = { if (moved) done() }
        ) { change, _ ->
            change.consume()
            val now = angleOf(change.position)
            val delta = (now - last + 540f) % 360f - 180f
            last = now
            angle += delta
            acc += delta
            while (abs(acc) >= 24f) {
                val s = if (acc > 0) 1 else -1
                acc -= s * 24f
                moved = true
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                step(s)
            }
        }
    }.drawWithCache {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.minDimension * 0.46f
        val side = Brush.sweepGradient(CHROME + CHROME + CHROME.first(), c)
        val face = Brush.radialGradient(listOf(Color(0xFF6A5A50), Color(0xFF1A100B)), c - Offset(r * 0.3f, r * 0.35f), r * 1.2f)
        onDrawBehind {
            drawCircle(Color(0x99000000), r, c + Offset(6f, 11f))
            drawCircle(side, r, c)
            rotate(angle, c) {
                for (i in 0 until 36) rotate(i * 10f, c) { drawLine(Color(0x99000000), c - Offset(0f, r), c - Offset(0f, r * 0.86f), 4f) }
            }
            drawCircle(face, r * 0.76f, c)
            rotate(angle, c) { drawCircle(Color(0xFFFFB74D), r * 0.08f, c - Offset(0f, r * 0.54f)) }
        }
    })
}

/** Объёмная клавиша: боковая грань, тень, блик; утапливается при нажатии и когда выбрана. */
@Composable
internal fun PianoKey(text: String, selected: Boolean, modifier: Modifier = Modifier, waves: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val down = pressed || selected
    Box(
        modifier.height(58.dp).clickable(source, null, onClick = onClick).drawWithCache {
            val depth = 9.dp.toPx()
            val top = if (down) depth * 0.75f else 0f
            val corner = CornerRadius(14.dp.toPx())
            val body = Size(size.width, size.height - depth)
            val face = Brush.verticalGradient(
                if (selected) listOf(Color(0xFFFFE0A3), Color(0xFFFFB74D), Color(0xFFD9822B))
                else listOf(Color(0xFFFFF8E8), Color(0xFFE8D9B8), Color(0xFFBFA77E)),
                top, top + body.height
            )
            val side = Brush.verticalGradient(listOf(Color(0xFF8A6A42), Color(0xFF2A1408)), body.height * 0.6f, size.height)
            val rim = Stroke(1.5.dp.toPx())
            onDrawBehind {
                drawRoundRect(Color(0x80000000), Offset(2f, depth + 4f), body, corner)
                drawRoundRect(side, Offset(0f, depth), body, corner)
                drawRoundRect(face, Offset(0f, top), body, corner)
                drawRoundRect(Color(0x70FFFFFF), Offset(8f, top + 4f), Size(size.width - 16f, body.height * 0.28f), corner)
                drawRoundRect(Color(0x99FFFFFF), Offset(1f, top + 1f), Size(size.width - 2f, body.height - 2f), corner, style = rim)
            }
        }.padding(start = 6.dp, end = 6.dp, top = if (down) 5.dp else 0.dp, bottom = if (down) 3.dp else 8.dp),
        contentAlignment = Alignment.Center
    ) {
        if (waves) KeyWaves(Modifier.matchParentSize())
        Text(text, color = Color(0xFF2A1408), fontSize = 13.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)
    }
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

/** Компактное цифровое табло: частота и название в одну строку. */
@Composable
internal fun DigitalDial(freq: Float?, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF06140F))
            .border(2.dp, Brush.verticalGradient(listOf(Color(0xFF05070A), Color(0xFFB87333))), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            freq?.let { String.format(java.util.Locale.US, "%5.1f", it) } ?: "---.-",
            color = Color(0xFF50FFAA), fontSize = 26.sp, fontFamily = FontFamily.Monospace
        )
        Text(label, Modifier.weight(1f).basicMarquee(iterations = Int.MAX_VALUE), color = Color(0xFFFFC46B), fontSize = 13.sp,
            maxLines = 1, textAlign = TextAlign.End)
    }
}
