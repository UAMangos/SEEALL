package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Неоновая решётчатая радиобашня: три ноги (задняя даёт объём), пояса и крестовые раскосы, шпиль с огнём
 * и кольца эфира. Только линии и круги: в кадре нет аллокаций. Параметры те же, что у RadioBeacon.draw.
 */
object RadioTower {

    private val white = Color(0xFFEFFFFF)
    private val red = Color(0xFFFF2D4A)
    private const val SECTIONS = 5
    private var ring = Stroke(2f)
    private var ringU = 0f

    @Suppress("UNUSED_PARAMETER")
    fun draw(
        ds: DrawScope, bx: Float, by: Float, tx: Float, ty: Float,
        nx: Float, ny: Float, vz: Float,
        u0: Float, col: Color, a: Float, t: Float, seed: Float, size: Float = 1f, live: Float = 1f
    ) {
        if (a <= 0.01f) return
        val u = u0 * size
        if (ringU != u0) {
            ringU = u0
            ring = Stroke(1.4f * u0)
        }
        var x0 = bx
        var y0 = by
        // башня смотрит прямо на зрителя: задаём минимальную высоту, вершина остаётся в (tx, ty)
        if (hypot(tx - x0, ty - y0) < 30f * u) {
            val dx = x0 - tx
            val dy = y0 - ty
            val d = hypot(dx, dy)
            if (d < 1f) {
                x0 = tx
                y0 = ty + 30f * u
            } else {
                x0 = tx + dx / d * 30f * u
                y0 = ty + dy / d * 30f * u
            }
        }
        val len = hypot(tx - x0, ty - y0)
        val ux = (tx - x0) / len
        val uy = (ty - y0) / len
        val qx = -uy
        val qy = ux

        val base = Offset(x0, y0)
        ds.drawCircle(color = col, radius = 15f * u, center = base, alpha = 0.10f * a, blendMode = BlendMode.Plus)
        ds.drawCircle(color = col, radius = 3.5f * u, center = base, alpha = 0.60f * a)

        val wb = 10f * u
        val wt = 1.6f * u
        // задняя нога
        line(ds, x0 + ux * 3f * u + qx * 2.5f * u, y0 + uy * 3f * u + qy * 2.5f * u, tx, ty, col, 0.40f * a, 1.0f * u)

        var lx = x0 - qx * wb
        var ly = y0 - qy * wb
        var rx = x0 + qx * wb
        var ry = y0 + qy * wb
        // свечение боковых ног
        glow(ds, lx, ly, tx - qx * wt, ty - qy * wt, col, 0.20f * a, 6f * u)
        glow(ds, rx, ry, tx + qx * wt, ty + qy * wt, col, 0.20f * a, 6f * u)
        line(ds, lx, ly, rx, ry, col, 0.90f * a, 1.6f * u)

        for (i in 1..SECTIONS) {
            val s = i / SECTIONS.toFloat()
            val w = wb + (wt - wb) * s
            val cx = x0 + (tx - x0) * s
            val cy = y0 + (ty - y0) * s
            val l2x = cx - qx * w
            val l2y = cy - qy * w
            val r2x = cx + qx * w
            val r2y = cy + qy * w
            line(ds, lx, ly, l2x, l2y, col, 0.95f * a, 1.7f * u)
            line(ds, rx, ry, r2x, r2y, col, 0.95f * a, 1.7f * u)
            line(ds, l2x, l2y, r2x, r2y, col, 0.75f * a, 1.1f * u)
            line(ds, lx, ly, r2x, r2y, col, 0.50f * a, 0.8f * u)
            line(ds, rx, ry, l2x, l2y, col, 0.50f * a, 0.8f * u)
            lx = l2x
            ly = l2y
            rx = r2x
            ry = r2y
        }
        // блик по оси и шпиль
        line(ds, x0, y0, tx, ty, white, 0.35f * a, 0.8f * u)
        val sx = tx + ux * 7f * u
        val sy = ty + uy * 7f * u
        line(ds, tx, ty, sx, sy, white, 0.85f * a, 1.0f * u)

        // огонь на вершине: чем живее эфир, тем чаще мигает
        val blink = 0.5f + 0.5f * sin(t * (2f + 3f * live) + seed)
        val top = Offset(sx, sy)
        ds.drawCircle(color = red, radius = 6f * u, center = top, alpha = 0.35f * blink * a, blendMode = BlendMode.Plus)
        ds.drawCircle(color = red, radius = 2f * u, center = top, alpha = (0.4f + 0.6f * blink) * a)

        // два расходящихся кольца эфира
        for (j in 0 until 2) {
            var ph = t * 0.4f + j * 0.5f + seed * 0.13f
            ph -= floor(ph)
            val al = (1f - ph) * (1f - ph) * 0.35f * a * live
            if (al > 0.01f) {
                ds.drawCircle(color = col, radius = (4f + 20f * ph) * u, center = top, alpha = al.coerceAtMost(1f), blendMode = BlendMode.Plus, style = ring)
            }
        }
    }

    private fun line(ds: DrawScope, x0: Float, y0: Float, x1: Float, y1: Float, c: Color, al: Float, w: Float) {
        ds.drawLine(color = c, start = Offset(x0, y0), end = Offset(x1, y1), strokeWidth = w, alpha = al.coerceIn(0f, 1f), cap = StrokeCap.Round)
    }

    private fun glow(ds: DrawScope, x0: Float, y0: Float, x1: Float, y1: Float, c: Color, al: Float, w: Float) {
        ds.drawLine(color = c, start = Offset(x0, y0), end = Offset(x1, y1), strokeWidth = w, alpha = al.coerceIn(0f, 1f), cap = StrokeCap.Round, blendMode = BlendMode.Plus)
    }
}
