package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Свечение клеток живёт между кадрами: ток заливает цепь от батарейки по очереди. */
internal class PipesGlow {
    val level = FloatArray(16)
    private var last = 0f

    fun update(t: Float, n: Int, tiles: List<Int>, power: IntArray) {
        val dt = (t - last).coerceIn(0f, 0.05f)
        last = t
        for (i in 0 until n * n) {
            val d = power[i]
            var fed = d == 0
            if (d > 0) for (bit in 0 until 4) {
                val j = neighbour(i, bit, n)
                if (j >= 0 && power[j] == d - 1 && level[j] > 0.6f && tiles[i] and (1 shl bit) != 0) fed = true
            }
            level[i] = if (fed) minOf(1f, level[i] + dt * 7f) else maxOf(0f, level[i] - dt * 6f)
        }
    }
}

/** Стороны: 0 верх, 1 право, 2 низ, 3 лево. */
private fun neighbour(i: Int, side: Int, n: Int) = when {
    side == 0 && i >= n -> i - n
    side == 1 && i % n < n - 1 -> i + 1
    side == 2 && i < n * (n - 1) -> i + n
    side == 3 && i % n > 0 -> i - 1
    else -> -1
}

private fun pipeNoise(k: Int): Float {
    val v = sin(k * 12.9898f) * 43758.547f
    return v - floor(v)
}

private val CYAN = Color(0xFF00E5FF)
private val PINK = Color(0xFFFF4FD8)
private val BRASS_DARK = Color(0xFF5C3F12)
private val BRASS = Color(0xFFC9973B)
private val BRASS_LIGHT = Color(0xFFFFE7A8)

/** Поле трубок. Кисти создаются один раз на размер. */
internal class PipesArt(private val width: Float, private val n: Int, private val hair: Float) {
    private val margin = width * 0.08f
    private val side = width * 0.84f / n
    private val gap = side * 0.03f
    private val depth = side * 0.09f
    private val tile = Size(side - gap * 2, side - gap * 2 - depth)
    private val round = CornerRadius(side * 0.14f)
    private val steel = Brush.linearGradient(listOf(Color(0xFF5B6273), Color(0xFF2C313F), Color(0xFF454C5E), Color(0xFF1B1E29)), Offset.Zero, Offset(side, side))
    private val rust = Brush.linearGradient(listOf(Color(0xFF5A3826), Color(0xFF24140E), Color(0xFF3F281B)), Offset.Zero, Offset(side, side))
    private val bevel = Brush.linearGradient(listOf(Color(0xCCFFFFFF), Color(0x11FFFFFF), Color(0xAA000000)), Offset.Zero, Offset(side, side))
    private val halo = Brush.radialGradient(listOf(Color(0xCCFFD97A), Color(0x44FFB340), Color.Transparent), Offset.Zero, margin * 1.7f)
    private val bulbOn = Brush.radialGradient(listOf(Color.White, Color(0xFFFFE89A), Color(0xFFFF9D2E)), Offset(-margin * 0.1f, -margin * 0.12f), margin * 0.55f)
    private val bulbOff = Brush.radialGradient(listOf(Color(0xFF8E95B5), Color(0xFF3A3F63), Color(0xFF1A1C33)), Offset(-margin * 0.15f, -margin * 0.18f), margin * 0.6f)
    private val cell = Brush.verticalGradient(listOf(Color(0xFF0F5A2A), Color(0xFF8CFFA0), Color(0xFF23A84A), Color(0xFF06331A)), -margin * 0.45f, margin * 0.45f)

    private fun DrawScope.endOf(s: Int, c: Offset) = when (s) {
        0 -> Offset(c.x, 0f)
        1 -> Offset(side, c.y)
        2 -> Offset(c.x, side - depth)
        else -> Offset(0f, c.y)
    }

    fun DrawScope.draw(t: Float, tiles: List<Int>, fixed: List<Int>, start: Int, lamps: List<Int>, power: IntArray, glow: PipesGlow, won: Boolean, moved: Int, from: Int, slide: Float) {
        glow.update(t, n, tiles, power)
        for (i in 0 until n * n) {
            val mask = tiles[i]
            if (mask == 0) continue
            val k = if (i == moved) 1f - slide else 0f
            val x = margin + (i % n + (from % n - i % n) * k) * side
            val y = margin + (i / n + (from / n - i / n) * k) * side
            translate(x, y) { plate(t, i, mask, i in fixed, tiles, glow.level[i], won) }
        }
        battery(t, margin + (start / n + 0.5f) * side, glow.level[start])
        for (lamp in lamps) {
            val lit = if (power[lamp] >= 0 && tiles[lamp] and 2 != 0) glow.level[lamp] else 0f
            translate(width - margin * 0.5f, margin + (lamp / n + 0.5f) * side) { lamp(t, lit) }
        }
    }

    private fun DrawScope.plate(t: Float, i: Int, mask: Int, locked: Boolean, tiles: List<Int>, lit: Float, won: Boolean) {
        val at = Offset(gap, gap)
        tileSide(if (locked) Color(0xFF8A6A55) else Color(0xFF6C7488), at, tile, round, depth)
        drawRoundRect(if (locked) rust else steel, at, tile, round)
        // шлифованный металл
        for (k in 1..9) {
            val y = gap + tile.height * k / 10f
            drawLine(Color.White.copy(alpha = 0.03f + 0.05f * pipeNoise(i * 17 + k)), Offset(gap * 3, y), Offset(side - gap * 3, y), hair)
        }
        drawRoundRect(bevel, at, tile, round, style = Stroke(hair * 2f))
        for (corner in 0 until 4) {
            val screw = Offset(if (corner % 2 == 0) side * 0.13f else side * 0.87f, if (corner < 2) side * 0.12f else side * 0.79f)
            drawCircle(Color(0xFF11131A), side * 0.034f, screw)
            drawCircle(Color(0xFFAAB2C4), side * 0.025f, screw)
            drawLine(Color(0xFF2A2E3A), screw - Offset(side * 0.017f, side * 0.017f), screw + Offset(side * 0.017f, side * 0.017f), hair)
        }
        val c = Offset(side / 2, side / 2 - depth / 2)
        val wave = 0.5f + 0.5f * sin(t * (if (won) 5f else 2f) - (i % n + i / n) * 0.8f)
        val neon = lerp(CYAN, PINK, wave)
        // корпус: тень, тёмный край, металл, блик со стороны света
        for (s in 0 until 4) if (mask and (1 shl s) != 0) {
            val end = endOf(s, c)
            val across = if (s % 2 == 0) Offset(side * 0.055f, 0f) else Offset(0f, side * 0.055f)
            val shadow = Offset(side * 0.03f, side * 0.05f)
            drawLine(Color.Black.copy(alpha = 0.35f), c + shadow, end + shadow, side * 0.27f)
            drawLine(Color(0xFF151821), c, end, side * 0.27f)
            drawLine(Color(0xFF7D869C), c - across * 0.25f, end - across * 0.25f, side * 0.19f)
            drawLine(Color.White.copy(alpha = 0.55f), c - across * 1.7f, end - across * 1.7f, side * 0.025f)
        }
        // стеклянное окно с плазмой
        for (s in 0 until 4) if (mask and (1 shl s) != 0) {
            val end = endOf(s, c)
            drawLine(Color(0xFF070A14), c, end, side * 0.13f)
            if (lit > 0f) {
                drawLine(neon.copy(alpha = 0.22f * lit), c, end, side * 0.36f, blendMode = BlendMode.Plus)
                drawLine(neon.copy(alpha = lit), c, end, side * 0.10f)
                // живой разряд: ломаная меняется 18 раз в секунду
                val seed = i * 131 + s * 37 + (t * 18f).toInt()
                val across = if (s % 2 == 0) Offset(side * 0.07f, 0f) else Offset(0f, side * 0.07f)
                var prev = c
                for (k in 1..5) {
                    val next = c + (end - c) * (k / 5f) + across * (if (k == 5) 0f else pipeNoise(seed + k * 7) - 0.5f)
                    drawLine(Color.White.copy(alpha = 0.9f * lit), prev, next, side * 0.018f, StrokeCap.Round)
                    prev = next
                }
                val flow = (t * 1.3f + s * 0.21f) % 1f
                drawCircle(Color.White.copy(alpha = lit * sin(PI.toFloat() * flow)), side * 0.035f, c + (end - c) * flow)
            }
            drawLine(Color.White.copy(alpha = 0.18f), c, end, side * 0.03f)
        }
        // латунные муфты на краях и узел в центре
        for (s in 0 until 4) if (mask and (1 shl s) != 0) {
            val end = endOf(s, c)
            val at2 = c + (end - c) * 0.84f
            val across = if (s % 2 == 0) Offset(side * 0.155f, 0f) else Offset(0f, side * 0.155f)
            drawLine(BRASS_DARK, at2 - across, at2 + across, side * 0.11f)
            drawLine(BRASS, at2 - across, at2 + across, side * 0.075f)
            drawLine(BRASS_LIGHT, at2 - across * 0.9f, at2 - across * 0.2f, side * 0.025f)
            // искры там, где ток выходит в никуда
            if (lit > 0.9f && open(i, s, tiles)) for (k in 0 until 5) {
                val life = (t * 2.2f + pipeNoise(i * 31 + s * 7 + k)) % 1f
                val angle = (s - 1) * PI.toFloat() / 2f + (pipeNoise(k * 53 + s + (t * 2.2f).toInt()) - 0.5f) * 2f
                val dir = Offset(cos(angle), sin(angle))
                val fall = Offset(0f, side * 0.16f * life * life)
                drawLine(BRASS_LIGHT.copy(alpha = 1f - life), end + dir * (side * 0.2f * life) + fall, end + dir * (side * (0.2f * life + 0.05f)) + fall, side * 0.014f, StrokeCap.Round)
            }
        }
        drawCircle(BRASS_DARK, side * 0.17f, c)
        drawCircle(BRASS, side * 0.14f, c - Offset(side * 0.008f, side * 0.01f))
        drawCircle(BRASS_LIGHT.copy(alpha = 0.8f), side * 0.045f, c - Offset(side * 0.055f, side * 0.06f))
        drawCircle(Color(0xFF070A14), side * 0.07f, c)
        if (lit > 0f) {
            drawCircle(neon.copy(alpha = 0.3f * lit), side * 0.16f, c, blendMode = BlendMode.Plus)
            drawCircle(neon.copy(alpha = lit), side * 0.052f, c)
        }
    }

    /** Открытый конец: у соседа (или за краем) нет встречной трубы. Выходы к лампам не искрят. */
    private fun open(i: Int, s: Int, tiles: List<Int>): Boolean {
        val j = neighbour(i, s, n)
        if (j < 0) return !(s == 1) && !(s == 3 && i % n == 0)
        return tiles[j] and (1 shl ((s + 2) % 4)) == 0
    }

    private fun DrawScope.battery(t: Float, y: Float, lit: Float) {
        translate(margin * 0.42f, y) {
            drawLine(BRASS, Offset(margin * 0.3f, 0f), Offset(margin * 0.62f, 0f), side * 0.08f)
            drawRoundRect(cell, Offset(-margin * 0.36f, -margin * 0.45f), Size(margin * 0.68f, margin * 0.9f), CornerRadius(margin * 0.16f))
            drawRect(Color(0xFFD7DCE8), Offset(-margin * 0.2f, -margin * 0.58f), Size(margin * 0.36f, margin * 0.14f))
            drawLine(Color.White, Offset(-margin * 0.14f, -margin * 0.18f), Offset(margin * 0.1f, -margin * 0.18f), hair * 2f)
            drawLine(Color.White, Offset(-margin * 0.02f, -margin * 0.3f), Offset(-margin * 0.02f, -margin * 0.06f), hair * 2f)
            if (lit > 0f) drawCircle(Color(0xFF7CFF6B).copy(alpha = 0.18f + 0.1f * sin(t * 5f)), margin * 0.6f, Offset.Zero, blendMode = BlendMode.Plus)
        }
    }

    private fun DrawScope.lamp(t: Float, lit: Float) {
        val m = margin
        if (lit > 0f) {
            val pulse = lit * (0.85f + 0.15f * sin(t * 9f))
            drawCircle(halo, m * 1.7f, Offset.Zero, alpha = pulse, blendMode = BlendMode.Plus)
            for (k in 0 until 8) {
                val a = k * PI.toFloat() / 4f + t * 0.5f
                val dir = Offset(cos(a), sin(a))
                drawLine(Color(0xFFFFE89A).copy(alpha = 0.6f * pulse), dir * (m * 0.65f), dir * (m * (0.95f + 0.12f * sin(t * 4f + k))), hair * 2f, StrokeCap.Round)
            }
        }
        drawCircle(bulbOff, m * 0.46f, Offset.Zero)
        if (lit > 0f) drawCircle(bulbOn, m * 0.46f, Offset.Zero, alpha = lit)
        // нить накала
        val wire = lerp(Color(0xFF9AA0BC), Color(0xFFFF6A00), lit)
        var prev = Offset(-m * 0.18f, m * 0.3f)
        for (k in 0..6) {
            val next = Offset(-m * 0.18f + m * 0.06f * k, if (k % 2 == 0) -m * 0.02f else -m * 0.14f)
            drawLine(wire, prev, next, hair * 1.5f, StrokeCap.Round)
            prev = next
        }
        drawLine(wire, prev, Offset(m * 0.18f, m * 0.3f), hair * 1.5f)
        drawCircle(Color.White.copy(alpha = 0.7f), m * 0.08f, Offset(-m * 0.2f, -m * 0.22f))
        drawRect(Color(0xFF8B8F9E), Offset(-m * 0.22f, m * 0.36f), Size(m * 0.44f, m * 0.3f))
        for (k in 0 until 3) drawLine(Color(0xFF3C3F4C), Offset(-m * 0.22f, m * (0.43f + 0.09f * k)), Offset(m * 0.22f, m * (0.4f + 0.09f * k)), hair * 1.5f)
    }
}
