package com.invisible.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

private const val SECONDS = 4.5f
private val PARTY = arrayOf(Color(0xFFFFD54A), Color(0xFF00E5FF), Color(0xFFFF4FD8), Color(0xFF7CFF6B), Color(0xFFFF7A3D), Color(0xFFB98CFF))

/** Победа в любой игре раздела: вспышка, салют, конфетти и надпись. Касания проходят насквозь. */
@Composable
internal fun PuzzleVictory(won: Boolean) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(won) {
        progress.snapTo(0f)
        if (won) progress.animateTo(1f, tween((SECONDS * 1000).toInt(), easing = LinearEasing))
    }
    if (!won) return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val p = progress.value
            if (p > 0f && p < 1f) victory(p * SECONDS)
        }
        Text(
            "Уровень пройден!",
            Modifier.graphicsLayer {
                val t = progress.value * SECONDS
                // пружинящее появление и мягкое угасание
                val scale = (1f - exp(-t * 6f) * cos(t * 11f)).coerceAtLeast(0f)
                scaleX = scale
                scaleY = scale
                alpha = ((SECONDS - t) / 0.8f).coerceIn(0f, 1f)
            },
            style = TextStyle(color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, shadow = Shadow(Color(0xFFFF4FD8), Offset.Zero, 30f))
        )
    }
}

private fun partyRandom(k: Int): Float {
    val v = sin(k * 78.233f) * 43758.547f
    return v - floor(v)
}

internal fun DrawScope.victory(t: Float) {
    val w = size.width
    val h = size.height
    val fade = ((SECONDS - t) / 0.8f).coerceIn(0f, 1f)
    if (t < 0.4f) drawRect(Color.White.copy(alpha = 0.55f * (1f - t / 0.4f)), size = size)
    for (i in 0 until 3) {
        val a = (t - i * 0.18f) / 1.1f
        if (a in 0f..1f) drawCircle(PARTY[i].copy(alpha = 1f - a), w * 0.9f * a, Offset(w / 2, h / 2), style = Stroke(w * 0.03f * (1f - a) + 1f))
    }
    // салют: ракета взлетает, разрывается, искры тормозят и падают
    for (b in 0 until 8) {
        val age = t - 0.1f - b * 0.36f
        if (age < 0f) continue
        val color = PARTY[b % PARTY.size]
        val top = Offset(w * (0.15f + 0.7f * partyRandom(b + 3)), h * (0.14f + 0.36f * partyRandom(b + 11)))
        if (age < 0.35f) {
            fun rocket(a: Float) = Offset(top.x, h - (h - top.y) * (1f - (1f - a / 0.35f) * (1f - a / 0.35f)))
            drawLine(color, rocket((age - 0.08f).coerceAtLeast(0f)), rocket(age), w * 0.01f, StrokeCap.Round)
            continue
        }
        val life = age - 0.35f
        if (life > 1.6f) continue
        val dim = (1f - life / 1.6f) * fade
        if (life < 0.2f) drawCircle(Color.White.copy(alpha = 1f - life / 0.2f), w * 0.09f, top, blendMode = BlendMode.Plus)
        for (i in 0 until 44) {
            val angle = i * 2f * PI.toFloat() / 44f + partyRandom(b * 50 + i) * 0.2f
            val speed = w * (if (i % 2 == 0) 0.34f else 0.22f) * (0.8f + 0.4f * partyRandom(b * 97 + i))
            fun at(a: Float): Offset {
                val r = speed * (1f - exp(-a * 3f))
                return Offset(top.x + cos(angle) * r, top.y + sin(angle) * r + h * 0.07f * a * a)
            }
            val head = at(life)
            val twinkle = 0.65f + 0.35f * sin(life * 40f + i)
            drawLine(color.copy(alpha = dim * twinkle), at((life - 0.09f).coerceAtLeast(0f)), head, w * 0.008f, StrokeCap.Round, blendMode = BlendMode.Plus)
            drawCircle(Color.White.copy(alpha = dim * twinkle), w * 0.004f, head)
        }
    }
    // конфетти переворачивается на лету
    for (i in 0 until 90) {
        val age = t - 0.5f - partyRandom(i + 200) * 0.9f
        if (age < 0f) continue
        val x = w * partyRandom(i) + sin(age * 3f + i) * w * 0.04f
        val y = -h * 0.04f + h * (0.22f + 0.2f * partyRandom(i + 70)) * age
        val pw = w * 0.024f * abs(cos(age * 7f + i)) + 1f
        val ph = w * 0.014f
        rotate(i * 37f + age * 130f, Offset(x, y)) {
            drawRect(PARTY[i % PARTY.size].copy(alpha = fade), Offset(x - pw / 2, y - ph / 2), Size(pw, ph))
        }
    }
}
