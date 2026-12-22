package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import kotlin.math.sin

private fun glow(inner: Color) = Brush.radialGradient(
    0f to inner, 0.45f to inner.copy(alpha = 0.55f), 1f to inner.copy(alpha = 0f),
    center = Offset.Zero, radius = 1f
)

private val CORE = glow(Color(0xFFFFF4C2))
private val YELLOW = glow(Color(0xFFFFB627))
private val ORANGE = glow(Color(0xFFFF6A00))
private val RED = glow(Color(0xFFC91F0A))
private const val TONGUES = 9
private const val MAX_SOURCES = 80f

private fun rand(i: Int): Float {
    var x = i * 374761393 + 668265263
    x = (x xor (x ushr 13)) * 1274126177
    return ((x xor (x ushr 16)) and 0xFFFF) / 65535f
}

private fun DrawScope.blob(brush: Brush, x: Float, y: Float, rx: Float, ry: Float, alpha: Float) {
    withTransform({
        translate(x, y)
        scale(rx, ry, Offset.Zero)
    }) {
        drawCircle(brush, 1f, Offset.Zero, alpha = alpha.coerceIn(0f, 1f), blendMode = BlendMode.Plus)
    }
}

/** Живое пламя вдоль штриха: раскалённое основание, языки и искры. */
internal fun DrawScope.fire(pts: List<Offset>, width: Float, n: Int, t: Float) {
    if (pts.isEmpty()) return
    val d = 1.dp.toPx()
    var total = 0f
    for (i in 1 until pts.size) total += (pts[i] - pts[i - 1]).getDistance()
    val step = maxOf(7f * d, total / MAX_SOURCES)
    val size = (7f + width * 2.2f) * d

    var walked = 0f
    var next = 0f
    var source = 0
    var i = 0
    while (i < pts.size) {
        val a = pts[maxOf(0, i - 1)]
        val b = pts[i]
        val len = (b - a).getDistance()
        while (next <= walked + len) {
            val k = if (len > 0f) (next - walked) / len else 0f
            flame(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k, size, source * 101 + n * 7919, t, d)
            source++
            next += step
        }
        walked += len
        i++
    }
}

private fun DrawScope.flame(x: Float, y: Float, size: Float, seed: Int, t: Float, d: Float) {
    // мерцающее раскалённое основание
    val flicker = 0.8f + 0.2f * sin(t * 13f + seed) * sin(t * 7.3f + seed * 0.7f)
    blob(RED, x, y, size * 2.2f * flicker, size * 1.7f * flicker, 0.22f)
    blob(YELLOW, x, y, size * 0.9f, size * 0.7f, 0.55f * flicker)

    for (j in 0 until TONGUES) {
        val speed = 1.1f + 0.9f * rand(seed + j)
        val life = (t * speed + rand(seed + j * 31 + 5)) % 1f
        val rise = life * size * (3.2f + 2.6f * rand(seed + j * 17))
        val turbulence = (sin(t * 5.1f + life * 7f + seed + j) + 0.5f * sin(t * 11f + life * 13f + j * 2f)) * size * 0.45f * life
        val px = x + (rand(seed + j * 3) - 0.5f) * size * (1f - life) + turbulence
        val radius = size * (1f - 0.75f * life)
        val brush = when {
            life < 0.18f -> CORE
            life < 0.42f -> YELLOW
            life < 0.7f -> ORANGE
            else -> RED
        }
        val fade = sin(3.1416f * (0.08f + 0.92f * life))
        blob(brush, px, y - rise, radius * 0.75f, radius * 1.6f, 0.5f * fade)
    }

    // редкие искры, улетающие выше пламени
    if (seed % 3 == 0) {
        val life = (t * 0.7f + rand(seed + 77)) % 1f
        val px = x + sin(t * 3f + seed + life * 9f) * size * 1.6f * life
        val py = y - life * size * 10f
        drawCircle(Color(0xFFFFD27A), 1.6f * d * (1f - life * 0.6f), Offset(px, py), alpha = 1f - life, blendMode = BlendMode.Plus)
    }
}
