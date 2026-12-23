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

internal enum class Matter { WATER, SMOKE, PLASMA, DUST }

private val GLOWS = HashMap<Color, Brush>()
private fun cached(c: Color) = GLOWS.getOrPut(c) { glow(c) }
private val WHITE = glow(Color.White)

/** Точки через равные промежутки вдоль штриха. */
private inline fun DrawScope.along(pts: List<Offset>, max: Float, emit: (Float, Float, Int) -> Unit) {
    var total = 0f
    for (i in 1 until pts.size) total += (pts[i] - pts[i - 1]).getDistance()
    val step = maxOf(8.dp.toPx(), total / max)
    var walked = 0f
    var next = 0f
    var source = 0
    for (i in pts.indices) {
        val a = pts[maxOf(0, i - 1)]
        val len = (pts[i] - a).getDistance()
        while (next <= walked + len) {
            val k = if (len > 0f) (next - walked) / len else 0f
            emit(a.x + (pts[i].x - a.x) * k, a.y + (pts[i].y - a.y) * k, source++)
            next += step
        }
        walked += len
    }
}

/** Вода, дым, плазма и звёздная пыль на тех же мягких частицах, что и огонь. */
internal fun DrawScope.particles(pts: List<Offset>, color: Color, width: Float, n: Int, t: Float, kind: Matter) {
    if (pts.isEmpty()) return
    val d = 1.dp.toPx()
    val size = (7f + width * 2.2f) * d
    val brush = cached(color)
    along(pts, 60f) { x, y, s ->
        val seed = s * 101 + n * 7919
        if (kind == Matter.WATER) blob(brush, x, y, size, size * 0.8f, 0.45f + 0.15f * sin(t * 4f - s * 0.6f))
        if (kind == Matter.PLASMA) blob(brush, x, y, size * 1.6f, size * 1.6f, 0.3f + 0.12f * sin(t * 6f + seed))
        for (j in 0 until 7) {
            val r1 = rand(seed + j)
            val r2 = rand(seed + j * 31 + 5)
            val life = (t * (0.35f + 0.6f * r1) + r2) % 1f
            val fade = sin(3.1416f * life)
            val side = r2 - 0.5f
            when (kind) {
                Matter.WATER -> {
                    val px = x + side * size * 3f * life
                    val py = y + life * life * size * 8f
                    blob(brush, px, py, size * 0.22f, size * 0.5f, 0.8f * (1f - life))
                    blob(WHITE, px, py - size * 0.15f, size * 0.08f, size * 0.12f, 0.8f * (1f - life))
                }
                Matter.SMOKE -> {
                    val px = x + sin(t * 1.3f + life * 5f + seed) * size * 1.8f * life
                    val radius = size * (0.5f + 2.2f * life)
                    blob(brush, px, y - life * size * 7f, radius, radius * 0.85f, 0.2f * fade)
                }
                Matter.PLASMA -> {
                    val angle = r1 * 6.28f + t * (2f + 3f * r2) * (if (j % 2 == 0) 1f else -1f)
                    val px = x + kotlin.math.cos(angle) * size * 1.5f * fade
                    val py = y + sin(angle * 1.3f) * size * 1.5f * fade
                    blob(brush, px, py, size * 0.45f, size * 0.45f, 0.7f * fade)
                    blob(WHITE, px, py, size * 0.12f, size * 0.12f, fade)
                }
                Matter.DUST -> {
                    val px = x + side * size * 5f * life + sin(t + seed + j) * size * 0.5f
                    val py = y + (r1 - 0.5f) * size * 5f * life - life * size * 2f
                    val spark = fade * (0.6f + 0.4f * sin(t * 9f + seed + j * 2f))
                    blob(brush, px, py, size * 0.4f, size * 0.4f, spark)
                    drawCircle(Color.White, 1.3f * d, Offset(px, py), alpha = spark.coerceIn(0f, 1f), blendMode = BlendMode.Plus)
                }
            }
        }
    }
}

/** Комета: раскалённая голова и пылающий хвост, летящие по штриху. */
internal fun DrawScope.comet(pts: List<Offset>, color: Color, width: Float, n: Int, t: Float) {
    if (pts.isEmpty()) return
    val d = 1.dp.toPx()
    val size = (8f + width * 2.2f) * d
    val brush = cached(color)
    val last = pts.size - 1
    val head = (t * 55f + n * 17) % (last + 40)
    for (j in 39 downTo 0) {
        val pos = head - j
        if (pos < 0f || pos > last) continue
        val i = pos.toInt()
        val p = pts[i] + (pts[minOf(last, i + 1)] - pts[i]) * (pos - i)
        val k = 1f - j / 40f
        val shake = sin(t * 14f + j * 2.1f) * size * 0.6f * (1f - k)
        blob(brush, p.x + shake, p.y - shake, size * (0.4f + k), size * (0.4f + k), 0.6f * k)
        if (j < 6) blob(WHITE, p.x, p.y, size * 0.6f * k, size * 0.6f * k, k)
    }
}
