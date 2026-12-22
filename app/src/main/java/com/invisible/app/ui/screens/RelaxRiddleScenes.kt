package com.invisible.app.ui.screens

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import kotlin.math.sin

private val SCENES = listOf("Сколько месяцев", "У фермера", "Сколько раз можно вычесть", "У отца Мэри",
    "Петух снёс", "Горело семь", "В тёмной комнате", "Что тяжелее",
    "Продолжите ряд", "Кирпич весит", "Улитка днём", "Сколько раз цифра", "Бутылка с пробкой", "Три кошки", "Половина от половины", "В комнате четыре",
    "Что тает", "Где друзей тысяча", "Клавиш много", "Какое облако", "Кто знает все дороги", "Робот просит", "Что остаётся в сети", "Что гости спрашивают")
private val WORD_COLORS = arrayOf(Color(0xFFFFFFFF), Color(0xFFBDF4FF), Color(0xFFFFD9F0), Color(0xFFFFF0B8))

/** Текст загадки: слова всплывают по очереди и мягко покачиваются. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RiddleText(text: String, time: () -> Float) {
    val words = remember(text) { text.split(' ') }
    val enter = remember(text) { Animatable(0f) }
    LaunchedEffect(text) { enter.animateTo(1f, tween(words.size * 110 + 500)) }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        words.forEachIndexed { i, word ->
            Text(
                "$word ",
                style = BodyStyle.copy(color = WORD_COLORS[i % WORD_COLORS.size], fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.graphicsLayer {
                    val p = (enter.value * (words.size + 4) - i).div(4f).coerceIn(0f, 1f)
                    alpha = p
                    translationY = (1f - p) * 18.dp.toPx() + sin(time() * 2f + i * 0.6f) * 1.5.dp.toPx()
                }
            )
        }
    }
}

/** Мини-мультфильм по сюжету. Возвращает false, если сцены для загадки пока нет. */
@Composable
internal fun RiddleScene(question: String, revealed: Boolean, time: () -> Float): Boolean {
    val scene = SCENES.indexOfFirst { question.startsWith(it) }
    if (scene < 0) return false
    val open by animateFloatAsState(if (revealed) 1f else 0f, tween(1800), label = "scene")
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val t = time()
        val r = open
        /** Значок или подпись; x, y — доли сцены, s — размер в dp. */
        fun put(text: String, x: Float, y: Float, s: Float, color: Color = Color.White, alpha: Float = 1f) {
            paint.textSize = s.dp.toPx()
            paint.color = android.graphics.Color.WHITE
            paint.color = android.graphics.Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(),
                (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt())
            drawContext.canvas.nativeCanvas.drawText(text, size.width * x, size.height * y, paint)
        }
        val green = Color(0xFF7CFF6B)
        val gold = Color(0xFFFFD54A)
        when (scene) {
            0 -> {
                for (i in 0 until 12) {
                    val x = (i % 6 + 0.5f) / 6f
                    val y = 0.34f + (i / 6) * 0.36f + sin(t * 3f - i * 0.5f) * 0.04f
                    put("📅", x, y, 28f)
                    put("28", x, y + 0.14f, 14f, green, r * 12f - i)
                }
            }
            1 -> {
                for (i in 0 until 17) {
                    val runs = i % 2 == 1
                    val x = (i % 6 + 0.6f) / 6.2f + if (runs) r * 1.2f else 0f
                    val hop = if (runs && r > 0f && r < 1f) -abs(sin(t * 12f + i)) * 0.08f else sin(t * 2f + i) * 0.015f
                    put("🐑", x, 0.3f + (i / 6) * 0.3f + hop, 26f)
                }
                put("9", 0.93f, 0.9f, 32f, gold, r)
            }
            2 -> {
                val fly = (t * 0.6f) % 1f
                put(if (r > 0.5f) "20" else "25", 0.5f, 0.66f, 58f + 3f * sin(t * 3f), gold)
                put("−5", 0.1f + 0.3f * fly, 0.4f + 0.2f * fly, 30f, Color(0xFFFF6B8A), (1f - fly) * (1f - r))
                put("только 1 раз!", 0.5f, 0.95f, 18f, green, r)
            }
            3 -> {
                for (i in 0 until 5) {
                    val x = (i + 0.5f) / 5f
                    val y = 0.55f + sin(t * 3f + i) * 0.05f
                    val hidden = i == 4
                    if (hidden) put("❓", x, y, 34f, alpha = 1f - r)
                    put("👧", x, y, 34f, alpha = if (hidden) r else 1f)
                    if (hidden) put("Мэри", x, 0.85f, 18f, green, r)
                    else put(listOf("Чача", "Чече", "Чичи", "Чочо")[i], x, 0.85f, 15f)
                }
            }
            4 -> {
                val top = Offset(size.width * 0.5f, size.height * 0.45f)
                drawLine(Color(0xFFFF7A45), top, Offset(size.width * 0.15f, size.height), 8.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color(0xFFFF7A45), top, Offset(size.width * 0.85f, size.height), 8.dp.toPx(), cap = StrokeCap.Round)
                put("🐓", 0.5f, 0.38f + sin(t * 4f) * 0.02f, 40f)
                val roll = sin(t * 2f)
                put("🥚", 0.5f + roll * 0.08f, 0.62f + abs(roll) * 0.08f, 24f, alpha = 1f - r)
                put("❓", 0.8f, 0.4f, 28f + 3f * sin(t * 5f), alpha = 1f - r)
                put("яиц нет!", 0.5f, 0.85f, 24f, green, r)
            }
            5 -> {
                val blow = ((t % 5f) / 1.5f).coerceAtMost(1f)
                put("💨", -0.1f + blow * 0.5f, 0.35f, 30f, alpha = 1f - blow)
                for (i in 0 until 7) {
                    val x = size.width * (i + 0.5f) / 7f
                    val out = i < 3
                    val tall = size.height * (if (out) 0.45f else 0.45f - 0.38f * r)
                    drawLine(Color(0xFFFFE3B0), Offset(x, size.height * 0.95f), Offset(x, size.height * 0.95f - tall), 12.dp.toPx(), cap = StrokeCap.Round)
                    val tip = Offset(x + sin(t * 9f + i) * 1.5.dp.toPx(), size.height * 0.95f - tall - 14.dp.toPx())
                    val fire = if (out) 1f - blow else 1f - r
                    drawCircle(Color(0xFFFF8A2D).copy(alpha = 0.3f * fire), 14.dp.toPx(), tip)
                    drawOval(Color(0xFFFFD54A).copy(alpha = fire), Offset(tip.x - 4.dp.toPx(), tip.y - 8.dp.toPx()),
                        androidx.compose.ui.geometry.Size(8.dp.toPx(), 16.dp.toPx()))
                }
            }
            6 -> {
                val glow = ((r - 0.4f) / 0.6f).coerceIn(0f, 1f)
                listOf("🕯️", "🏮", "♨️").forEachIndexed { i, item ->
                    val x = 0.2f + i * 0.3f
                    drawCircle(gold.copy(alpha = 0.3f * glow), 34.dp.toPx(), Offset(size.width * x, size.height * 0.3f))
                    put(item, x, 0.4f + sin(t * 2f + i) * 0.02f, 40f, alpha = 0.35f + 0.65f * glow)
                }
                put("🥢", 0.5f, 0.88f, 34f)
                put("🔥", 0.55f, 0.72f + sin(t * 10f) * 0.01f, 26f, alpha = r * 3f)
            }
            7 -> {
                val tilt = sin(t * 2f) * 0.12f * (1f - r)
                val mid = Offset(size.width * 0.5f, size.height * 0.35f)
                val left = Offset(size.width * 0.2f, size.height * (0.35f + tilt))
                val right = Offset(size.width * 0.8f, size.height * (0.35f - tilt))
                drawLine(gold, mid, Offset(mid.x, size.height * 0.95f), 6.dp.toPx(), cap = StrokeCap.Round)
                drawLine(gold, left, right, 6.dp.toPx(), cap = StrokeCap.Round)
                put("☁️", 0.2f, 0.62f + tilt, 40f)
                put("🔩", 0.8f, 0.62f - tilt, 40f)
                put("1 кг = 1 кг", 0.5f, 0.2f, 22f, green, r)
            }
            8 -> {
                listOf("2", "6", "12", "20", "30", "?").forEachIndexed { i, n ->
                    val y = 0.85f - i * 0.12f + sin(t * 3f - i * 0.7f) * 0.03f
                    if (i < 5) put(n, (i + 0.5f) / 6f, y, 28f, gold)
                    else {
                        put("?", 0.92f, y, 34f, alpha = 1f - r)
                        put("42", 0.91f, y, 34f, green, r)
                    }
                }
            }
            9 -> {
                put("🧱", 0.2f, 0.55f + sin(t * 2f) * 0.03f, 46f)
                put("=", 0.42f, 0.55f, 34f, gold)
                put("1 кг + ½ 🧱", 0.72f, 0.55f, 24f)
                put("кирпич = 2 кг", 0.5f, 0.92f, 22f, green, r)
            }
            10 -> {
                drawLine(Color(0xFFB98A5A), Offset(size.width * 0.5f, 0f), Offset(size.width * 0.5f, size.height), 10.dp.toPx(), cap = StrokeCap.Round)
                // сутки: три метра вверх, два вниз
                val phase = (t * 0.8f) % 8f
                val day = phase.toInt()
                val part = phase - day
                val climb = day + if (part < 0.6f) part * 5f else 3f - (part - 0.6f) * 5f
                val height = climb + (10f - climb) * r
                put("🐌", 0.56f, 0.97f - height / 10f * 0.85f, 30f)
                put(if (part < 0.6f) "☀️" else "🌙", 0.18f, 0.4f, 34f, alpha = 1f - r)
                put("8-й день", 0.8f, 0.3f, 24f, green, r)
            }
            11 -> {
                for (i in 0 until 20) {
                    val x = (i % 10 + 0.5f) / 10f
                    val y = 0.3f + (i / 10) * 0.3f + sin(t * 4f - i * 0.4f) * 0.04f
                    put("9", x, y, 26f, gold, 0.3f + 0.7f * (r * 20f - i).coerceIn(0f, 1f))
                }
                put("20 раз", 0.5f, 0.95f, 24f, green, r)
            }
            12 -> {
                val lift = sin(t * 2.5f) * 0.03f
                put("🍾", 0.35f, 0.7f, 60f)
                put("🟤", 0.35f + 0.3f * r, 0.22f + lift + 0.45f * r, 24f)
                put("вместе 11", 0.75f, 0.3f, 20f, gold)
                put("пробка ½", 0.7f, 0.92f, 20f, green, r)
            }
            13 -> {
                for (i in 0 until 3) {
                    val run = (t * 0.35f + i * 0.33f) % 1f
                    val y = 0.3f + i * 0.3f
                    put("🐁", 1.05f - run * 1.1f, y, 24f)
                    put("🐈", 1.25f - run * 1.1f, y, 30f)
                }
                put("3 кошки", 0.5f, 0.55f, 36f, green, r)
            }
            14 -> {
                val whole = androidx.compose.ui.geometry.Size(100.dp.toPx(), 100.dp.toPx())
                val corner = Offset(center.x - whole.width / 2f, center.y - whole.height / 2f)
                val turn = t * 25f
                drawArc(Color.White.copy(alpha = 0.15f), turn, 360f, true, corner, whole)
                drawArc(Color(0xFF4DD8FF).copy(alpha = 0.6f), turn, 180f, true, corner, whole)
                drawArc(gold, turn, 90f, true, corner, whole)
                put("четверть = 5", 0.17f, 0.2f, 18f, gold)
                put("целое = 20", 0.82f, 0.92f, 20f, green, r)
            }
            15 -> {
                for (i in 0 until 4) {
                    val x = if (i % 2 == 0) 0.2f else 0.8f
                    val y = if (i < 2) 0.3f else 0.9f
                    drawLine(Color(0xFF4DD8FF).copy(alpha = 0.3f + 0.2f * sin(t * 3f + i)),
                        Offset(size.width * x, size.height * (y - 0.08f)), center, 2.dp.toPx())
                    put("🐈", x, y + sin(t * 2.5f + i * 1.5f) * 0.03f, 34f)
                }
                put("👀", 0.5f, 0.55f, 26f, alpha = 1f - r)
                put("4", 0.5f, 0.65f, 52f, green, r)
            }
            16 -> {
                val charge = 1f - (t * 0.15f) % 1f
                val color = if (charge > 0.5f) green else if (charge > 0.2f) gold else Color(0xFFFF4060)
                val body = androidx.compose.ui.geometry.Size(130.dp.toPx(), 56.dp.toPx())
                val corner = Offset(center.x - body.width / 2f, center.y - body.height / 2f)
                drawRect(color.copy(alpha = 0.85f), corner, androidx.compose.ui.geometry.Size(body.width * charge, body.height))
                drawRect(Color.White, corner, body, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                put("👀", 0.5f, 0.2f + sin(t * 2f) * 0.03f, 34f)
                put("заряд телефона", 0.5f, 0.95f, 20f, green, r)
            }
            17 -> {
                for (i in 0 until 12) {
                    val pop = (t * 0.7f + i * 0.19f) % 1f
                    put(if (i % 2 == 0) "👤" else "👍", (i + 0.5f) / 12f, 0.75f - pop * 0.55f, 24f, alpha = (1f - pop) * (1f - r * 0.7f))
                }
                put("📦", 0.5f, 0.85f + sin(t * 5f) * 0.02f, 38f)
                put("соцсети", 0.5f, 0.4f, 28f, green, r)
            }
            18 -> {
                val active = (t * 6f).toInt() % 18
                for (i in 0 until 18) {
                    val x = size.width * (0.14f + (i % 6) * 0.128f)
                    val press = if (i == active) 4.dp.toPx() else 0f
                    val y = size.height * (0.12f + (i / 6) * 0.22f) + press
                    drawRoundRect(if (i == active) gold else Color.White.copy(alpha = 0.25f), Offset(x, y),
                        androidx.compose.ui.geometry.Size(30.dp.toPx(), 26.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()))
                }
                put("🔒", 0.5f, 0.97f, 28f, alpha = 1f - r)
                put("клавиатура", 0.5f, 0.95f, 22f, green, r)
            }
            19 -> {
                put("☁️", 0.5f + sin(t * 0.8f) * 0.05f, 0.45f, 74f)
                for (i in 0 until 4) {
                    val up = (t * 0.4f + i * 0.25f) % 1f
                    put("🖼️", 0.2f + i * 0.2f, 1f - up * 0.65f, 26f, alpha = 1f - up)
                }
                put("облачное хранилище", 0.5f, 0.97f, 20f, green, r)
            }
            20 -> {
                var from = Offset(size.width * 0.1f, size.height * 0.8f)
                for (i in 1..40) {
                    val to = Offset(size.width * (0.1f + i * 0.02f), size.height * (0.8f - i * 0.015f + 0.14f * sin(i * 0.35f)))
                    drawLine(if (i / 40f < r) green else Color.White.copy(alpha = 0.3f), from, to, 5.dp.toPx(), cap = StrokeCap.Round)
                    from = to
                }
                val go = (t * 0.25f) % 1f
                put("🚗", 0.1f + go * 0.8f, 0.8f - go * 0.6f + 0.14f * sin(go * 14f), 28f)
                put("📍", 0.9f, 0.28f + sin(t * 4f) * 0.04f, 30f)
                put("навигатор", 0.3f, 0.22f, 22f, green, r)
            }
            21 -> {
                put("🤖", 0.25f, 0.6f + sin(t * 3f) * 0.04f, 56f)
                val box = androidx.compose.ui.geometry.Size(34.dp.toPx(), 34.dp.toPx())
                val at = Offset(size.width * 0.6f, size.height * 0.35f)
                drawRect(Color.White, at, box, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                put("✅", 0.6f + box.width / size.width / 2f, 0.35f + box.height / size.height * 0.85f, 30f, alpha = (t % 3f) - 1f)
                put("я не робот?", 0.68f, 0.75f, 18f)
                put("капча", 0.68f, 0.95f, 24f, green, r)
            }
            22 -> {
                for (i in 0 until 8) {
                    val age = (t * 0.6f + i * 0.125f) % 1f
                    put("👣", 0.08f + i * 0.12f, 0.55f + (if (i % 2 == 0) -0.1f else 0.1f), 30f, alpha = maxOf(r, 1f - age))
                }
                put("цифровой след", 0.5f, 0.95f, 22f, green, r)
            }
            23 -> {
                val wifi = Offset(size.width * 0.5f, size.height * 0.55f)
                for (i in 1..3) {
                    val radius = (i * 18).dp.toPx()
                    drawArc(Color(0xFF4DD8FF).copy(alpha = 0.35f + 0.65f * maxOf(0f, sin(t * 4f - i))), 225f, 90f, false,
                        Offset(wifi.x - radius, wifi.y - radius), androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                }
                drawCircle(Color(0xFF4DD8FF), 6.dp.toPx(), wifi)
                put("🙋", 0.15f, 0.8f + sin(t * 3f) * 0.04f, 38f)
                put("🎂", 0.85f, 0.8f, 38f)
                put("пароль от Wi-Fi", 0.5f, 0.92f, 20f, green, r)
            }
        }
    }
    return true
}

private fun abs(value: Float) = kotlin.math.abs(value)
