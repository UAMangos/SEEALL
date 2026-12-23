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

private val HUES = List(12) { glow(com.invisible.app.ui.theme.neonColor(it / 12f)) }

private fun at(pts: List<Offset>, pos: Float): Offset {
    val p = pos.coerceIn(0f, (pts.size - 1).toFloat())
    val i = p.toInt()
    return pts[i] + (pts[minOf(pts.size - 1, i + 1)] - pts[i]) * (p - i)
}

private fun DrawScope.sizeOf(width: Float) = (7f + width * 2.2f) * 1.dp.toPx()

/** Поток: мягкое русло, бегущие по нему сгустки и брызги. */
internal fun DrawScope.stream(pts: List<Offset>, color: Color, width: Float, n: Int, t: Float) {
    val size = sizeOf(width)
    val brush = cached(color)
    along(pts, 70f) { x, y, s -> blob(brush, x, y + sin(t * 3f - s * 0.5f) * size * 0.3f, size, size, 0.25f) }
    for (j in 0 until 60) {
        val pos = ((rand(j + n) + t * (0.12f + 0.1f * rand(j * 7))) % 1f) * (pts.size - 1)
        val p = at(pts, pos)
        val dx = (rand(j * 3) - 0.5f) * size * 1.4f + sin(t * 4f + j) * size * 0.25f
        val dy = (rand(j * 5) - 0.5f) * size * 1.4f
        val r = size * (0.15f + 0.35f * rand(j * 11))
        blob(brush, p.x + dx, p.y + dy, r, r, 0.8f)
        blob(WHITE, p.x + dx, p.y + dy, r * 0.3f, r * 0.3f, 0.7f)
    }
}

/** Молния: ореол и вспышки с ветвящимися разрядами. */
internal fun DrawScope.strikes(pts: List<Offset>, color: Color, width: Float, n: Int, t: Float) {
    val size = sizeOf(width)
    val brush = cached(color)
    val frame = (t * 8f).toInt()
    along(pts, 50f) { x, y, s ->
        val seed = s * 131 + frame * 977 + n
        blob(brush, x, y, size * 1.8f, size * 1.8f, 0.14f)
        if (rand(seed) > 0.82f) {
            var px = x
            var py = y
            val angle = rand(seed + 1) * 6.28f
            for (k in 0 until 5) {
                val nx = px + (kotlin.math.cos(angle) + rand(seed + k * 3 + 2) - 0.5f) * size * 0.8f
                val ny = py + (sin(angle) + rand(seed + k * 3 + 3) - 0.5f) * size * 0.8f
                drawLine(Color.White, Offset(px, py), Offset(nx, ny), (2.2f - k * 0.35f) * 1.dp.toPx(), alpha = 1f - k * 0.18f, blendMode = BlendMode.Plus)
                px = nx
                py = ny
            }
            blob(WHITE, x, y, size * 0.7f, size * 0.7f, 0.8f)
        }
    }
}

/** Спираль: две объёмные нити, ближние шары крупнее и ярче дальних. */
internal fun DrawScope.helix(pts: List<Offset>, first: Color, second: Color, width: Float, t: Float) {
    val size = sizeOf(width)
    var lastX = pts[0].x - 1f
    var lastY = pts[0].y
    along(pts, 90f) { x, y, s ->
        val len = kotlin.math.hypot(x - lastX, y - lastY).coerceAtLeast(0.1f)
        val nx = -(y - lastY) / len
        val ny = (x - lastX) / len
        lastX = x
        lastY = y
        for (side in 0..1) {
            val phase = s * 0.45f - t * 3f + side * 3.1416f
            val depth = 0.5f + 0.5f * kotlin.math.cos(phase)
            val off = sin(phase) * size * 1.5f
            val r = size * (0.25f + 0.4f * depth)
            blob(cached(if (side == 0) first else second), x + nx * off, y + ny * off, r, r, 0.35f + 0.6f * depth)
            blob(WHITE, x + nx * off - r * 0.2f, y + ny * off - r * 0.2f, r * 0.25f, r * 0.25f, depth)
        }
    }
}

/** Сияние: колышущиеся занавесы света над линией. */
internal fun DrawScope.aurora(pts: List<Offset>, color: Color, width: Float, n: Int, t: Float) {
    val size = sizeOf(width)
    val base = cached(color)
    along(pts, 60f) { x, y, s ->
        blob(base, x, y, size * 0.8f, size * 0.8f, 0.5f)
        for (k in 0..2) {
            val wave = 0.5f + 0.5f * sin(s * 0.23f - t * (1.1f + k * 0.4f) + k * 2f + n)
            val tall = size * (2f + 4f * wave) * (1f + k * 0.35f)
            val hue = HUES[(s / 6 + k * 3 + n * 2 + 4) % 12]
            blob(if (k == 0) base else hue, x + sin(t * 0.9f + s * 0.17f + k) * size, y - tall * 0.8f, size * 0.55f, tall, 0.12f + 0.14f * wave)
        }
    }
}

/** Радуга: переливающиеся светящиеся ленты и блёстки. */
internal fun DrawScope.rainbow(pts: List<Offset>, width: Float, n: Int, t: Float) {
    val size = sizeOf(width)
    along(pts, 70f) { x, y, s ->
        for (band in 0 until 5) {
            val hue = HUES[(band * 2 + (t * 3f).toInt() + s / 5 + n) % 12]
            val py = y + (band - 2) * size * 0.5f + sin(s * 0.3f - t * 3f) * size * 0.6f
            blob(hue, x, py, size * 0.6f, size * 0.45f, 0.55f)
        }
        val life = (t * 0.6f + rand(s * 17 + n)) % 1f
        blob(WHITE, x + (rand(s) - 0.5f) * size * 4f, y - life * size * 3f, size * 0.16f, size * 0.16f, sin(3.1416f * life))
    }
}

/** Пульс: удары сердца, от линии расходятся световые волны. */
internal fun DrawScope.pulse(pts: List<Offset>, color: Color, width: Float, n: Int, t: Float) {
    val size = sizeOf(width)
    val brush = cached(color)
    val beat = (0.5f + 0.5f * sin(t * 4f + n)).let { it * it * it }
    along(pts, 60f) { x, y, _ ->
        for (k in 0..2) {
            val ring = (t * 0.6f + k / 3f) % 1f
            val r = size * (0.8f + 3.5f * ring)
            blob(brush, x, y, r, r, 0.12f * (1f - ring))
        }
        val core = size * (0.7f + 0.7f * beat)
        blob(brush, x, y, core, core, 0.5f + 0.4f * beat)
        blob(WHITE, x, y, core * 0.3f, core * 0.3f, 0.4f + 0.5f * beat)
    }
}
