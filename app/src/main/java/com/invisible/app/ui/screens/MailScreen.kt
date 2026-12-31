package com.invisible.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.NeonBackground
import com.invisible.app.ui.components.NeonButton
import com.invisible.app.ui.components.NeonCard
import com.invisible.app.ui.components.NeonText
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

private enum class MailPhase { Writing, Sending }

/** Адрес не показывается на экране и собирается из частей. */
private fun targetAddress(): String = listOf("dinamitius", "gmail.com").joinToString("@")

private fun openMail(context: Context, body: String) {
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(targetAddress()))
        putExtra(Intent.EXTRA_SUBJECT, "Письмо из INVISIBLE")
        putExtra(Intent.EXTRA_TEXT, body)
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "Не нашёл почтовое приложение", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun MailScreen(onBack: () -> Unit, onSent: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current

    var text by remember { mutableStateOf("") }
    var phase by remember { mutableStateOf(MailPhase.Writing) }
    var typing by remember { mutableStateOf(false) }
    var cardPos by remember { mutableStateOf(Offset.Zero) }
    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    val time = remember { mutableFloatStateOf(0f) }
    val grab = remember { Animatable(0f) }
    var show by remember { mutableStateOf(false) }

    // общее время для живых движений голубя
    LaunchedEffect(Unit) {
        var start = 0L
        while (true) {
            withFrameNanos { n ->
                if (start == 0L) start = n
                time.floatValue = (n - start) / 1_000_000_000f
            }
        }
    }

    // пока человек печатает, голубь «читает» вместе с ним
    LaunchedEffect(text) {
        if (text.isNotEmpty()) {
            typing = true
            delay(900)
            typing = false
        }
    }

    // отправка: звук, голубь берёт письмо, дальше мультфильм
    LaunchedEffect(phase) {
        if (phase == MailPhase.Sending) {
            AudioEngine.icq()
            grab.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
            show = true
        }
    }

    fun send() {
        if (phase != MailPhase.Writing) return
        if (text.isBlank()) {
            Toast.makeText(context, "Сначала напишите пару слов", Toast.LENGTH_SHORT).show()
            return
        }
        focus.clearFocus()
        phase = MailPhase.Sending
    }

    Box(Modifier.fillMaxSize()) {
        NeonBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NeonButton(text = "← Назад", color = NeonCyan) {
                    if (phase == MailPhase.Writing) {
                        AudioEngine.back()
                        onBack()
                    }
                }
                Spacer(Modifier.width(34.dp))
                NeonText(text = "Письмо", color = NeonCyan, fontSize = 24.sp)
            }
            // место, где сидит голубь
            Spacer(Modifier.height(104.dp))

            NeonCard(
                color = NeonCyan,
                modifier = Modifier
                    .weight(1f)
                    .onGloballyPositioned {
                        cardPos = it.positionInRoot()
                        cardSize = it.size
                    }
                    .graphicsLayer {
                        val g = grab.value
                        scaleX = 1f - 0.4f * g
                        scaleY = 1f - 0.4f * g
                        alpha = 1f - g
                    }
            ) {
                SectionTitle("Напишите мне", NeonCyan)
                HintText("Голубь всё донесёт.")
                BasicTextField(
                    value = text,
                    onValueChange = { if (phase == MailPhase.Writing) text = it.take(3000) },
                    enabled = phase == MailPhase.Writing,
                    textStyle = TextStyle(color = Color.White, fontSize = 17.sp, lineHeight = 24.sp),
                    cursorBrush = SolidColor(NeonCyan),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize()) {
                            if (text.isEmpty()) {
                                Text(
                                    text = "Напишите письмо…",
                                    style = BodyStyle.copy(
                                        color = Color.White.copy(alpha = 0.4f),
                                        fontSize = 17.sp
                                    )
                                )
                            }
                            inner()
                        }
                    }
                )
                NeonButton("Отправить", NeonGreen) { send() }
            }
        }

        // голубь рисуется поверх всего экрана, чтобы он мог вылететь за край
        Canvas(Modifier.fillMaxSize()) {
            if (cardSize.width == 0) return@Canvas
            val t = time.floatValue
            val ph = (t % 8f) / 8f
            val irid = neonColor(ph)
            val irid2 = neonColor(ph + 0.35f)
            val u0 = 32.dp.toPx()
            // голубь сидит слева на карточке и смотрит вправо: улетать он будет слева направо
            val perch = Offset(cardPos.x + 3.1f * u0, cardPos.y + 3.dp.toPx())
            val sitting = Offset(perch.x, perch.y - 1.15f * u0)

            val g = grab.value

            // моргание раз в несколько секунд
            val bt = t % 3.4f
            val blink = if (bt > 3.22f) sin((bt - 3.22f) / 0.18f * PI.toFloat()) else 0f

            // взгляд: следит за текстом, а когда человек печатает, кивает ему
            val lookX = -1f + 0.3f * sin(t * 0.8f)
            val lookY = if (typing) 0.8f else 0.3f * sin(t * 0.5f)
            val tilt = when {
                phase == MailPhase.Sending -> -8f * g
                typing -> 6f + 3f * sin(t * 9f)
                else -> 10f * sin(t * 0.7f)
            }
            val bob = when {
                phase == MailPhase.Sending -> 0.28f * g
                typing -> 0.05f * sin(t * 9f)
                else -> 0f
            }

            // тень под лапками
            drawOval(
                Color.Black.copy(alpha = 0.35f),
                Offset(perch.x - 1.3f * u0, perch.y - 0.12f * u0),
                Size(2.6f * u0, 0.35f * u0)
            )

            // письмо летит от карточки к клюву (клюв смотрит вправо)
            if (g > 0f && g < 1f) {
                val beak = Offset(sitting.x + 1.98f * u0, sitting.y + (-0.81f + bob) * u0)
                val cardCenter = Offset(cardPos.x + cardSize.width / 2f, cardPos.y + cardSize.height / 2f)
                val pos = Offset(
                    cardCenter.x + (beak.x - cardCenter.x) * g,
                    cardCenter.y + (beak.y - cardCenter.y) * g - sin(g * PI.toFloat()) * 40.dp.toPx()
                )
                drawEnvelope(pos, u0 * (3.2f - 2.2f * g), 14f * g)
            }

            // рисуем голубя в зеркале: исходный рисунок смотрит влево, нам нужно вправо
            fun mirrored(at: Offset, block: DrawScope.() -> Unit) {
                scale(-1f, 1f, pivot = at) { block() }
            }

            mirrored(sitting) {
                drawPigeon(
                    sitting, u0, lookX, lookY, tilt, bob, blink,
                    0f, false, 0f, irid, irid2, g >= 1f
                )
            }
        }

        if (show) MailShow {
            openMail(context, text)
            onSent()
        }
    }
}

// ---------------------------------------------------------------- рисование

private fun Path.mt(u: Float, x: Float, y: Float) = moveTo(x * u, y * u)
private fun Path.lt(u: Float, x: Float, y: Float) = lineTo(x * u, y * u)
private fun Path.cb(u: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
    cubicTo(x1 * u, y1 * u, x2 * u, y2 * u, x3 * u, y3 * u)

/** Конверт: бумага, клапан и красная печать. */
internal fun DrawScope.drawEnvelope(center: Offset, w: Float, deg: Float) {
    rotate(deg, center) {
        val tl = Offset(center.x - w / 2f, center.y - w * 0.35f)
        drawRoundRect(Color(0xFFFFF6E0), tl, Size(w, w * 0.7f), CornerRadius(w * 0.06f))
        val flap = Path().apply {
            moveTo(tl.x, tl.y)
            lineTo(center.x, center.y + w * 0.05f)
            lineTo(tl.x + w, tl.y)
        }
        drawPath(flap, Color(0xFFC79A5B), style = Stroke(w * 0.04f, cap = StrokeCap.Round))
        drawCircle(Color(0xFFE53950), w * 0.08f, Offset(center.x, center.y + w * 0.05f))
    }
}

/**
 * Крыло в полёте из отдельных маховых перьев, веером от плеча.
 * deg: взмах, от поднятого вверх (около -15) до опущенного (около 100).
 */
private fun DrawScope.drawFlyWing(shoulder: Offset, u: Float, deg: Float, far: Boolean) {
    val inner = if (far) Color(0xFF5E6B80) else Color(0xFF8E9CB3)
    val outer = if (far) Color(0xFF38414F) else Color(0xFF4A566B)
    val tip = if (far) Color(0xFF232A35) else Color(0xFF2D3544)
    rotate(deg, shoulder) {
        val count = 9
        // от крайних длинных перьев к коротким, чтобы ближние ложились сверху
        for (k in 0 until count) {
            val i = count - 1 - k
            val a = Math.toRadians((-118.0 + i * 11.0)).toFloat()
            val len = u * (1.55f + 0.19f * i)
            val root = Offset(shoulder.x + kotlin.math.cos(a) * 0.25f * u, shoulder.y + kotlin.math.sin(a) * 0.25f * u)
            val end = Offset(shoulder.x + kotlin.math.cos(a) * len, shoulder.y + kotlin.math.sin(a) * len)
            val col = androidx.compose.ui.graphics.lerp(inner, outer, i / (count - 1).toFloat())
            drawLine(col, root, end, 0.46f * u, cap = StrokeCap.Round)
            val mid = Offset(root.x + (end.x - root.x) * 0.80f, root.y + (end.y - root.y) * 0.80f)
            drawLine(tip, mid, end, 0.46f * u, cap = StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.10f), root, mid, 0.08f * u, cap = StrokeCap.Round)
        }
        // кроющие перья у плеча
        drawOval(inner, Offset(shoulder.x - 0.55f * u, shoulder.y - 1.05f * u), Size(1.5f * u, 1.25f * u))
    }
}

/**
 * Голубь, смотрит влево. u — условная единица размера.
 * lookX/lookY: куда смотрит зрачок, tilt: наклон головы, bob: кивок,
 * flapDeg: взмах крыла, letter: держит ли письмо в клюве.
 */
internal fun DrawScope.drawPigeon(
    c: Offset, u: Float, lookX: Float, lookY: Float, tilt: Float, bob: Float,
    blink: Float, flapDeg: Float, flying: Boolean, rotDeg: Float,
    irid: Color, irid2: Color, letter: Boolean
) {
    fun p(x: Float, y: Float) = Offset(x * u, y * u)

    val tailC = Color(0xFF58647A)
    val tailBand = Color(0xFF2B3342)
    val legC = Color(0xFFD9606C)

    translate(c.x, c.y) {
        rotate(rotDeg, Offset.Zero) {
            // дальнее крыло
            if (flying) drawFlyWing(p(-0.1f, -0.35f), u, flapDeg * 0.85f + 12f, true)

            // хвост: веер перьев с тёмной полосой на конце
            val tailBase = p(1.0f, 0.05f)
            val tips = arrayOf(p(2.45f, 0.10f), p(2.50f, 0.32f), p(2.45f, 0.54f), p(2.32f, 0.74f), p(2.12f, 0.90f))
            for (tp in tips) {
                drawLine(tailC, tailBase, tp, 0.34f * u, cap = StrokeCap.Round)
                val from = Offset(tailBase.x + (tp.x - tailBase.x) * 0.76f, tailBase.y + (tp.y - tailBase.y) * 0.76f)
                drawLine(tailBand, from, tp, 0.34f * u, cap = StrokeCap.Round)
            }

            // лапки
            if (!flying) {
                for (dx in floatArrayOf(-0.30f, 0.15f)) {
                    drawLine(legC, p(dx, 0.55f), p(dx - 0.03f, 1.15f), 0.10f * u, cap = StrokeCap.Round)
                    drawLine(legC, p(dx - 0.03f, 1.15f), p(dx - 0.36f, 1.19f), 0.08f * u, cap = StrokeCap.Round)
                    drawLine(legC, p(dx - 0.03f, 1.15f), p(dx - 0.22f, 1.22f), 0.08f * u, cap = StrokeCap.Round)
                    drawLine(legC, p(dx - 0.03f, 1.15f), p(dx + 0.14f, 1.19f), 0.08f * u, cap = StrokeCap.Round)
                }
            } else {
                drawLine(legC, p(0.1f, 0.55f), p(0.75f, 0.80f), 0.09f * u, cap = StrokeCap.Round)
                drawLine(legC, p(0.3f, 0.55f), p(0.90f, 0.74f), 0.09f * u, cap = StrokeCap.Round)
            }

            // тело: пухлая грудка, спинка уходит в хвост
            val body = Path().apply {
                mt(u, -0.55f, -0.72f)
                cb(u, 0.20f, -0.90f, 1.05f, -0.60f, 1.50f, -0.05f)
                cb(u, 1.35f, 0.38f, 0.95f, 0.66f, 0.20f, 0.76f)
                cb(u, -0.50f, 0.88f, -1.12f, 0.58f, -1.22f, 0.00f)
                cb(u, -1.30f, -0.42f, -1.00f, -0.64f, -0.55f, -0.72f)
                close()
            }
            drawPath(
                body,
                Brush.verticalGradient(
                    listOf(Color(0xFF76849D), Color(0xFF9AA7BB), Color(0xFFC3CCDA)),
                    startY = -0.9f * u,
                    endY = 0.9f * u
                )
            )
            // переливающаяся грудка
            drawCircle(
                Brush.radialGradient(
                    listOf(irid.copy(alpha = 0.80f), irid2.copy(alpha = 0.35f), Color.Transparent),
                    center = p(-0.85f, -0.15f),
                    radius = 0.75f * u
                ),
                0.75f * u,
                p(-0.85f, -0.15f)
            )

            // крыло
            if (flying) {
                drawFlyWing(p(-0.2f, -0.35f), u, flapDeg, false)
            } else {
                // длинные маховые перья ложатся поверх хвоста
                val prim = arrayOf(p(2.0f, 0.02f), p(1.95f, 0.20f), p(1.85f, 0.38f), p(1.65f, 0.52f))
                val pBase = p(0.5f, -0.15f)
                for (tp in prim) {
                    drawLine(Color(0xFF53607A), pBase, tp, 0.30f * u, cap = StrokeCap.Round)
                    val from = Offset(pBase.x + (tp.x - pBase.x) * 0.82f, pBase.y + (tp.y - pBase.y) * 0.82f)
                    drawLine(Color(0xFF2D3544), from, tp, 0.30f * u, cap = StrokeCap.Round)
                }
                val wing = Path().apply {
                    mt(u, -0.55f, -0.30f)
                    cb(u, 0.00f, -0.78f, 1.00f, -0.45f, 1.40f, 0.10f)
                    cb(u, 1.00f, 0.40f, 0.10f, 0.40f, -0.55f, -0.30f)
                    close()
                }
                drawPath(
                    wing,
                    Brush.linearGradient(
                        listOf(Color(0xFF9AA8BF), Color(0xFF6D7B93)),
                        start = p(-0.5f, -0.6f),
                        end = p(1.3f, 0.4f)
                    )
                )
                // два тёмных пера-полоски, как у сизого голубя
                val bar1 = Path().apply { mt(u, 0.05f, -0.50f); cb(u, 0.15f, -0.20f, 0.30f, 0.05f, 0.45f, 0.25f) }
                val bar2 = Path().apply { mt(u, 0.45f, -0.55f); cb(u, 0.60f, -0.25f, 0.78f, 0.00f, 0.95f, 0.20f) }
                drawPath(bar1, Color(0xFF2D3544), style = Stroke(0.10f * u, cap = StrokeCap.Round))
                drawPath(bar2, Color(0xFF2D3544), style = Stroke(0.10f * u, cap = StrokeCap.Round))
                drawPath(wing, Color(0xFF3B4558), style = Stroke(0.05f * u, cap = StrokeCap.Round))
            }

            // шея и голова: наклоняются вокруг основания шеи
            rotate(tilt, p(-0.55f, -0.40f)) {
                val hx = -1.20f
                val hy = -0.95f + bob
                val neckBrush = Brush.linearGradient(
                    listOf(irid, irid2),
                    start = p(-1.6f, -1.4f),
                    end = p(-0.3f, 0.0f)
                )
                drawLine(neckBrush, p(-0.55f, -0.40f), p(hx, hy + 0.12f), 0.92f * u, cap = StrokeCap.Round)
                // блик на шее
                drawLine(
                    Color.White.copy(alpha = 0.22f),
                    p(-0.68f, -0.52f), p(hx + 0.05f, hy + 0.02f), 0.22f * u, cap = StrokeCap.Round
                )
                // голова
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFFA3AFC2), Color(0xFF76849D)),
                        center = p(hx + 0.10f, hy - 0.15f),
                        radius = 0.45f * u
                    ),
                    0.37f * u,
                    p(hx, hy)
                )
                // клюв и белая восковица
                val beak = Path().apply {
                    mt(u, hx - 0.30f, hy - 0.10f)
                    lt(u, hx - 0.80f, hy + 0.05f)
                    lt(u, hx - 0.30f, hy + 0.13f)
                    close()
                }
                drawPath(beak, Color(0xFF59606E))
                drawCircle(Color(0xFFF1EEE8), 0.10f * u, p(hx - 0.34f, hy - 0.05f))

                // глаз: оранжевая радужка, зрачок смотрит на текст, веко при моргании
                val open = 1f - 0.92f * blink
                val ec = p(hx - 0.04f, hy - 0.07f)
                val rr = 0.13f * u
                drawOval(Color(0xFFE05A4F).copy(alpha = 0.7f), Offset(ec.x - rr * 1.25f, ec.y - rr * 1.25f * open), Size(rr * 2.5f, rr * 2.5f * open))
                drawOval(Color(0xFFFF8A00), Offset(ec.x - rr, ec.y - rr * open), Size(rr * 2f, rr * 2f * open))
                val pr = 0.075f * u
                val po = Offset(lookX * 0.03f * u, lookY * 0.03f * u)
                drawOval(
                    Color(0xFF0E0E10),
                    Offset(ec.x - pr + po.x, ec.y - pr * open + po.y),
                    Size(pr * 2f, pr * 2f * open)
                )
                if (open > 0.6f) {
                    drawCircle(Color.White, 0.022f * u, Offset(ec.x + po.x - 0.03f * u, ec.y + po.y - 0.03f * u))
                }

                // письмо в клюве
                if (letter) {
                    drawEnvelope(p(hx - 0.80f, hy + 0.15f), u * 1.1f, -10f)
                }
            }
        }
    }
}
