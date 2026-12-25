package com.invisible.app.ui.screens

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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.components.frameSeconds
import kotlin.math.*

private val CHROME = listOf(Color(0xFFF5F5F5), Color(0xFF8A8A8A), Color(0xFFE0E0E0), Color(0xFF4A4A4A))

/** Деревянный корпус: волокна и двойная фаска, всё кэшируется. */
internal fun Modifier.woodCabinet(): Modifier = drawWithCache {
    val wood = Brush.horizontalGradient(listOf(Color(0xFF2A1208), Color(0xFF7A4526), Color(0xFF5A2F18), Color(0xFF8A522D), Color(0xFF2A1208)))
    val light = Brush.verticalGradient(listOf(Color(0x99FFE0B0), Color.Transparent, Color(0xCC000000)))
    val corner = CornerRadius(30.dp.toPx())
    val bevel = Stroke(7.dp.toPx())
    val grain = Path()
    var y = 12f
    while (y < size.height) {
        grain.moveTo(0f, y)
        grain.cubicTo(size.width * 0.3f, y - 14f, size.width * 0.65f, y + 18f, size.width, y - 4f)
        y += 9f + (y % 23f)
    }
    val thin = Stroke(1.5f)
    val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, corner)) }
    onDrawBehind {
        drawRoundRect(wood, cornerRadius = corner)
        clipPath(clip) { drawPath(grain, Color(0x33100500), style = thin) }
        drawRoundRect(light, cornerRadius = corner, style = bevel)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.clipPath(path: Path, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    drawContext.canvas.save()
    drawContext.canvas.clipPath(path)
    block()
    drawContext.canvas.restore()
}

/** Антенна, динамик с «дышащим» диффузором и лампа «магический глаз». */
@Composable
internal fun RadioTop(onAir: Boolean, scanning: Boolean) {
    val time = frameSeconds()
    val antenna by animateFloatAsState(if (onAir || scanning) 1f else 0.25f, spring(0.55f, 60f), label = "antenna")
    Spacer(Modifier.fillMaxWidth().height(190.dp).drawWithCache {
        val r = size.height * 0.36f
        val speaker = Offset(size.width * 0.34f, size.height * 0.6f)
        val eye = Offset(size.width * 0.8f, size.height * 0.64f)
        val er = size.height * 0.2f
        val rim = Brush.linearGradient(CHROME, speaker - Offset(r, r), speaker + Offset(r, r))
        val cone = Brush.radialGradient(listOf(Color(0xFF4A362A), Color(0xFF0C0705), Color(0xFF2B1D14)), speaker, r)
        val cap = Brush.radialGradient(listOf(Color(0xFF9A8476), Color(0xFF120A06)), speaker - Offset(r * 0.08f, r * 0.08f), r * 0.3f)
        val green = Brush.radialGradient(listOf(Color(0xFFB9FFC4), Color(0xFF12C94A), Color(0xFF033D14)), eye, er)
        val halo = Brush.radialGradient(listOf(Color(0x5533FF77), Color.Transparent), eye, er * 1.9f)
        val ring = Stroke(9.dp.toPx())
        val groove = Stroke(2f)
        val eyeRim = Stroke(5.dp.toPx())
        val step = 10.dp.toPx()
        onDrawBehind {
            val t = time.value
            // телескопическая антенна из трёх колен
            val base = Offset(size.width * 0.66f, size.height * 0.36f)
            val tip = base + Offset(size.width * 0.3f, -size.height * 0.34f) * antenna
            for (i in 0..2) drawLine(Color(0xFFCFD3D6), base + (tip - base) * (i / 3f), base + (tip - base) * ((i + 1) / 3f), 9f - i * 2.5f, StrokeCap.Round)
            drawCircle(Color.White, 7f, tip)
            // динамик: движение анимационное, не по реальному звуку
            val beat = if (onAir) abs(sin(t * 7.3f)) * abs(sin(t * 2.1f)) else 0f
            drawCircle(Color(0x88000000), r * 1.08f, speaker + Offset(5f, 9f))
            drawCircle(cone, r, speaker)
            for (i in 2..5) drawCircle(Color(0x33FFD9A0), r * (i / 6f + beat * 0.025f), speaker, style = groove)
            drawCircle(cap, r * (0.24f + beat * 0.04f), speaker)
            var y = -r
            while (y <= r) {
                val half = sqrt(max(0f, r * r - y * y))
                drawLine(Color(0x55C49A5A), speaker + Offset(-half, y), speaker + Offset(half, y), 2.5f)
                y += step
            }
            drawCircle(rim, r, speaker, style = ring)
            // магический глаз: чем сильнее сигнал, тем уже тёмный сектор
            val level = when { scanning -> 0.45f + 0.4f * sin(t * 11f); onAir -> 0.88f + 0.08f * sin(t * 5f); else -> 0.05f }
            if (onAir || scanning) drawCircle(halo, er * 1.9f, eye)
            drawCircle(green, er, eye)
            val shadow = 100f - 94f * level
            drawArc(Color(0xEE02140A), 90f - shadow / 2f, shadow, true, eye - Offset(er, er), Size(er * 2, er * 2))
            drawCircle(Color(0xFF101010), er * 0.32f, eye)
            drawCircle(Color(0x88FFFFFF), er * 0.12f, eye - Offset(er * 0.4f, er * 0.45f))
            drawCircle(rim, er, eye, style = eyeRim)
        }
    })
}

/** Стеклянная шкала с подсветкой, стрелкой и бликом. */
@Composable
internal fun GlassDial(freq: Float?, label: String, onClick: () -> Unit) {
    val position by animateFloatAsState(((freq ?: 87.5f) - 87.5f) / 20.5f, spring(0.6f, 120f), label = "needle")
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = 0xFF3B1F08.toInt() } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.fillMaxWidth().height(96.dp).clickable(onClick = onClick).drawWithCache {
            val glass = Brush.verticalGradient(listOf(Color(0xFFB86B22), Color(0xFFFFE3A8), Color(0xFFD9822F)))
            val glare = Brush.linearGradient(listOf(Color(0x66FFFFFF), Color.Transparent, Color.Transparent), Offset.Zero, Offset(size.width * 0.5f, size.height))
            val corner = CornerRadius(14.dp.toPx())
            val frame = Stroke(5.dp.toPx())
            val brass = Brush.verticalGradient(listOf(Color(0xFFFFE9A8), Color(0xFF8A6428), Color(0xFFE5C27A)))
            paint.textSize = 12.sp.toPx()
            val numbers = arrayOf("88", "92", "96", "100", "104", "108")
            val marks = floatArrayOf(88f, 92f, 96f, 100f, 104f, 108f)
            onDrawBehind {
                drawRoundRect(glass, cornerRadius = corner)
                for (i in 0..41) {
                    val x = size.width * (0.05f + 0.9f * i / 41f)
                    drawLine(Color(0xAA4A2A10), Offset(x, size.height * 0.48f), Offset(x, size.height * if (i % 5 == 0) 0.76f else 0.64f), 2.5f)
                }
                for (i in numbers.indices) drawContext.canvas.nativeCanvas.drawText(numbers[i], size.width * (0.05f + 0.9f * (marks[i] - 87.5f) / 20.5f), size.height * 0.34f, paint)
                val x = size.width * (0.05f + 0.9f * position.coerceIn(0f, 1f))
                drawLine(Color(0x55000000), Offset(x + 7f, 8f), Offset(x + 7f, size.height - 8f), 6f)
                drawLine(Color(0xFFD50000), Offset(x, 6f), Offset(x, size.height - 6f), 5f, StrokeCap.Round)
                drawRoundRect(glare, cornerRadius = corner)
                drawRoundRect(brass, cornerRadius = corner, style = frame)
            }
        })
        Text(label, Modifier.padding(top = 6.dp), color = Color(0xFFFFC46B), fontSize = 15.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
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

/** Клавиша-«пианино»: утапливается при нажатии и когда выбрана. */
@Composable
internal fun PianoKey(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val down = pressed || selected
    Box(
        modifier.height(58.dp).clickable(source, null, onClick = onClick).drawBehind {
            val depth = 6.dp.toPx()
            val top = if (down) depth * 0.75f else 0f
            val corner = CornerRadius(10.dp.toPx())
            val body = Size(size.width, size.height - depth)
            drawRoundRect(Color(0xFF120804), Offset(0f, depth), body, corner)
            drawRoundRect(if (selected) Color(0xFFFFB74D) else Color(0xFFEFE3C8), Offset(0f, top), body, corner)
            drawRoundRect(Color(0x66FFFFFF), Offset(6f, top + 4f), Size(size.width - 12f, body.height * 0.3f), corner)
        }.padding(top = if (down) 4.dp else 0.dp, bottom = if (down) 2.dp else 6.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Color(0xFF2A1408), fontSize = 13.sp, lineHeight = 15.sp, textAlign = TextAlign.Center) }
}
