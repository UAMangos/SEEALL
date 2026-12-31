package com.invisible.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.invisible.app.ui.theme.BodyStyle
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val DATE = DateTimeFormatter.ofPattern("EE, d MMMM", Locale("ru"))

/** Цифровые часы с датой; 5 секунд стоят, затем 3 секунды плавно переворачиваются: время ↔ сколько осталось до Нового года. */
@Composable
internal fun HomeClock() {
    val owner = LocalLifecycleOwner.current
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    // сторона зависит от самого времени: цикл 8 секунд (3 переворот + 5 покой)
    val flipped = (now.toEpochSecond() / 8) % 2 == 1L
    val angle by animateFloatAsState(if (flipped) 180f else 0f, tween(3000, easing = EaseInOutSine), label = "flip")
    // тикаем только на видимом экране, ровно на границе секунды
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = ZonedDateTime.now()
                delay(1000L - now.nano / 1_000_000)
            }
        }
    }
    val back = angle > 90f
    val accent = if (back) Color(0xFFFF7A18) else Color(0xFFFFA726)
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.widthIn(max = 200.dp).fillMaxWidth().height(96.dp)
            .graphicsLayer {
                rotationY = if (angle > 90f) angle - 180f else angle
                cameraDistance = 14f * density
            }
            .clip(shape)
            .drawWithContent {
                drawContent()
                // другая сторона собирается из мелких пикселей
                val ready = kotlin.math.abs(angle - 90f) / 90f
                if (ready < 0.995f) {
                    val cell = 4.dp.toPx()
                    var row = 0
                    while (row * cell < size.height) {
                        var col = 0
                        while (col * cell < size.width) {
                            val n = ((col * 73856093) xor (row * 19349663)) and 1023
                            if (n / 1023f > ready) {
                                drawRect(if (n % 7 == 0) accent else Color(0xFF0D0A2A), Offset(col * cell, row * cell), Size(cell, cell))
                            }
                            col++
                        }
                        row++
                    }
                }
            }
            .background(Brush.verticalGradient(listOf(Color(0xFF1B1650), Color(0xFF070519))))
            .border(1.5.dp, Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.25f))), shape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val small = BodyStyle.copy(color = accent, fontSize = 12.sp)
        if (!back) {
            SegmentText("%02d:%02d:%02d".format(now.hour, now.minute, now.second), 32.dp)
            Spacer(Modifier.height(8.dp))
            Text(now.format(DATE), style = small, maxLines = 1)
        } else {
            val newYear = ZonedDateTime.of(now.year + 1, 1, 1, 0, 0, 0, 0, now.zone)
            val left = Duration.between(now, newYear)
            Text("До ${now.year + 1} года", style = small)
            Row(verticalAlignment = Alignment.Bottom) {
                SegmentText("${left.toDays()}", 28.dp)
                Text(" дн.", style = small)
            }
            Spacer(Modifier.height(6.dp))
            SegmentText("%02d:%02d:%02d".format(left.toHoursPart(), left.toMinutesPart(), left.toSecondsPart()), 20.dp)
        }
    }
}

// сегменты цифр битами: верх, правый верх, правый низ, низ, левый низ, левый верх, середина
private val SEGMENTS = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)

/** Табло из светящихся сегментов: золото сверху, оранжевый снизу, погасшие сегменты едва видны. */
@Composable
private fun SegmentText(text: String, height: androidx.compose.ui.unit.Dp) {
    val digit = height * 0.52f
    val colon = height * 0.22f
    val space = height * 0.1f
    val width = text.fold(0.dp) { sum, c -> sum + (if (c == ':') colon else digit) + space }
    Canvas(Modifier.size(width, height)) {
        val h = size.height
        val w = digit.toPx()
        val th = h * 0.11f
        val glow = Brush.verticalGradient(listOf(Color(0xFFFFF176), Color(0xFFFFB300), Color(0xFFFF6D00)), 0f, h)
        fun bar(x: Float, y: Float, bw: Float, bh: Float, on: Boolean) {
            val round = CornerRadius(th / 2)
            if (on) {
                drawRoundRect(Color(0x40FF8F00), Offset(x - th / 2, y - th / 2), Size(bw + th, bh + th), CornerRadius(th))
                drawRoundRect(glow, Offset(x, y), Size(bw, bh), round)
            } else drawRoundRect(Color(0x14FFA726), Offset(x, y), Size(bw, bh), round)
        }
        var x = 0f
        for (c in text) {
            if (c == ':') {
                for (y in listOf(0.3f, 0.7f)) drawCircle(glow, th * 0.65f, Offset(x + colon.toPx() / 2, h * y))
                x += colon.toPx() + space.toPx()
                continue
            }
            val m = SEGMENTS[c.digitToInt()]
            val half = h / 2
            bar(x + th * 0.6f, 0f, w - th * 1.2f, th, m and 1 != 0)
            bar(x + w - th, th * 0.6f, th, half - th, m and 2 != 0)
            bar(x + w - th, half + th * 0.4f, th, half - th, m and 4 != 0)
            bar(x + th * 0.6f, h - th, w - th * 1.2f, th, m and 8 != 0)
            bar(x, half + th * 0.4f, th, half - th, m and 16 != 0)
            bar(x, th * 0.6f, th, half - th, m and 32 != 0)
            bar(x + th * 0.6f, half - th / 2, w - th * 1.2f, th, m and 64 != 0)
            x += w + space.toPx()
        }
    }
}
