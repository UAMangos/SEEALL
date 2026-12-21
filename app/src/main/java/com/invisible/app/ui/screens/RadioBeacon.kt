package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Вышка-маяк вместо «палки с отростками»: кольцо на земле, лёгкий конус света и парящий вращающийся кристалл
 * с маленькой орбитой. Без мачт и перекладин. Один общий объект на все слои радио; в кадре аллокаций нет
 * (один Path, кисти кэшируются по масштабу u).
 */
object RadioBeacon {

    private val path = Path()
    private val white = Color(0xFFEFFFFF)
    private var su = 0f
    private var thin = Stroke(1f)
    private var mid = Stroke(1f)

    // маленький кэш кистей: слои радио рисуют вышки с чуть разным масштабом, пересоздавать кисти каждый кадр нельзя
    private val keys = FloatArray(4)
    private val thins = arrayOfNulls<Stroke>(4)
    private val mids = arrayOfNulls<Stroke>(4)
    private var rr4 = 0

    private fun ensure(u: Float) {
        if (su == u) return
        for (i in 0 until 4) {
            if (keys[i] == u && thins[i] != null) {
                su = u
                thin = thins[i]!!
                mid = mids[i]!!
                return
            }
        }
        val i = rr4
        rr4 = (rr4 + 1) and 3
        keys[i] = u
        thins[i] = Stroke(width = 0.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        mids[i] = Stroke(width = 1.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        su = u
        thin = thins[i]!!
        mid = mids[i]!!
    }

    /**
     * [bx],[by] - основание на поверхности, [tx],[ty] - положение кристалла. [nx],[ny] - экранное направление нормали
     * к поверхности (вниз по экрану положительно), [vz] - глубина точки (1 - лицом к зрителю).
     * [size] - общий множитель размера, [t] - время, [seed] - сдвиг фазы у разных вышек.
     */
    fun draw(
        ds: DrawScope, bx: Float, by: Float, tx: Float, ty: Float,
        nx: Float, ny: Float, vz: Float,
        u0: Float, col: Color, a: Float, t: Float, seed: Float, size: Float = 1f, live: Float = 1f
    ) {
        if (a <= 0.01f) return
        val uq = Math.round(u0 * 20f) / 20f
        ensure(uq)
        val u = u0 * size
        var dx = tx - bx
        var dy = ty - by
        var len = hypot(dx, dy)
        if (len < 2f) {
            dx = 0f; dy = -1f; len = 1f
        }
        val ux = dx / len
        val uy = dy / len
        val qx = -uy
        val qy = ux

        // 1) кольцо на земле: эллипс по наклону поверхности
        var nl = hypot(nx, ny)
        var nux = 0f
        var nuy = -1f
        if (nl > 0.05f) {
            nux = nx / nl; nuy = ny / nl
        }
        val mx = -nuy
        val my = nux
        val flat = vz.coerceIn(0.18f, 1f)
        val rr = 12f * u
        ring(ds, bx, by, mx, my, nux, nuy, rr, rr * flat, col, 0.55f * a, mid)
        ring(ds, bx, by, mx, my, nux, nuy, rr * 0.55f, rr * 0.55f * flat, col, 0.35f * a, thin)
        ds.drawCircle(color = col, radius = 3.2f * u, center = Offset(bx, by), alpha = 0.55f * a, blendMode = BlendMode.Plus)
        ds.drawCircle(color = white, radius = 1.2f * u, center = Offset(bx, by), alpha = 0.9f * a)

        // 2) конус света от земли к кристаллу (два вложенных слоя, мягко)
        val bob = sin(t * 1.5f + seed) * 1.6f * u
        val cxp = tx + ux * bob
        val cyp = ty + uy * bob
        val hh = 9f * u
        val botx = cxp - ux * hh * 0.9f
        val boty = cyp - uy * hh * 0.9f
        cone(ds, bx, by, botx, boty, qx, qy, rr * 0.85f, 3.2f * u, col, 0.07f * a * live)
        cone(ds, bx, by, botx, boty, qx, qy, rr * 0.38f, 1.6f * u, col, 0.12f * a * live)

        // 3) парящий кристалл: «вращение» - сдвиг ближней вершины F между левым и правым краем
        val spin = t * 1.1f + seed * 1.7f
        val ww = 5.8f * u
        val w = ww * (0.62f + 0.38f * abs(cos(spin)))
        val s = sin(spin) * w * 0.55f
        val topx = cxp + ux * hh
        val topy = cyp + uy * hh
        val btx = cxp - ux * hh * 0.9f
        val bty = cyp - uy * hh * 0.9f
        val lx = cxp - qx * w
        val ly = cyp - qy * w
        val rx = cxp + qx * w
        val ry = cyp + qy * w
        val fx = cxp + qx * s
        val fy = cyp + qy * s
        // мягкое свечение вокруг камня (небольшое и спокойное)
        ds.drawCircle(color = col, radius = 13f * u, center = Offset(cxp, cyp), alpha = 0.10f * a * live, blendMode = BlendMode.Plus)
        val lit = 0.5f + 0.5f * sin(spin)
        tri(ds, topx, topy, lx, ly, fx, fy, col, (0.30f + 0.22f * (1f - lit)) * a)
        tri(ds, topx, topy, fx, fy, rx, ry, col, (0.30f + 0.22f * lit) * a)
        tri(ds, btx, bty, lx, ly, fx, fy, col, (0.12f + 0.12f * (1f - lit)) * a)
        tri(ds, btx, bty, fx, fy, rx, ry, col, (0.12f + 0.12f * lit) * a)
        // блик на верхней грани
        tri(ds, topx, topy, fx, fy, (lx + fx) * 0.5f, (ly + fy) * 0.5f, white, 0.40f * a)
        // контур и рёбра
        path.reset()
        path.moveTo(topx, topy); path.lineTo(rx, ry); path.lineTo(btx, bty); path.lineTo(lx, ly); path.close()
        ds.drawPath(path = path, color = col, alpha = 0.95f * a, style = thin)
        ds.drawLine(color = white, start = Offset(topx, topy), end = Offset(fx, fy), strokeWidth = 0.9f * u, alpha = 0.55f * a, cap = StrokeCap.Round)
        ds.drawLine(color = white, start = Offset(fx, fy), end = Offset(btx, bty), strokeWidth = 0.9f * u, alpha = 0.30f * a, cap = StrokeCap.Round)

        // 4) маленькая орбита вокруг кристалла и яркая точка на ней
        val orx = 11f * u
        val ory = 3.6f * u
        path.reset()
        for (k in 0..20) {
            val ang = k * (6.2831853f / 20f)
            val ex = cos(ang) * orx
            val ey = sin(ang) * ory
            val px = cxp + qx * ex + ux * ey
            val py = cyp + qy * ex + uy * ey
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        ds.drawPath(path = path, color = col, alpha = 0.40f * a, style = thin)
        val ph = t * 2.1f + seed
        val ox = cos(ph) * orx
        val oy = sin(ph) * ory
        val front = if (sin(ph) > 0f) 1f else 0.45f
        val dpx = cxp + qx * ox + ux * oy
        val dpy = cyp + qy * ox + uy * oy
        ds.drawCircle(color = col, radius = 3.4f * u, center = Offset(dpx, dpy), alpha = 0.35f * a * front, blendMode = BlendMode.Plus)
        ds.drawCircle(color = white, radius = 1.2f * u, center = Offset(dpx, dpy), alpha = 0.95f * a * front)
    }

    /** Лёгкая версия для сотен станций на глобусе: только маленький кристалл над точкой (около 5 вызовов отрисовки). */
    fun drawMini(ds: DrawScope, tx: Float, ty: Float, u: Float, col: Color, a: Float, t: Float, seed: Float) {
        if (a <= 0.01f) return
        val bob = sin(t * 1.5f + seed) * 1.0f * u
        val cy = ty + bob
        val hh = 5.2f * u
        val ww = 2.9f * u * (0.65f + 0.35f * abs(cos(t * 1.1f + seed * 1.7f)))
        path.reset()
        path.moveTo(tx, cy - hh); path.lineTo(tx + ww, cy); path.lineTo(tx, cy + hh * 0.9f); path.lineTo(tx - ww, cy); path.close()
        ds.drawPath(path = path, color = col, alpha = 0.55f * a)
        tri(ds, tx, cy - hh, tx - ww, cy, tx, cy, white, 0.35f * a)
        ds.drawLine(color = white, start = Offset(tx, cy - hh), end = Offset(tx, cy + hh * 0.9f), strokeWidth = 0.8f * u, alpha = 0.55f * a, cap = StrokeCap.Round)
        ds.drawCircle(color = col, radius = 6f * u, center = Offset(tx, cy), alpha = 0.10f * a, blendMode = BlendMode.Plus)
    }

    private fun tri(ds: DrawScope, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, c: Color, al: Float) {
        path.reset()
        path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close()
        ds.drawPath(path = path, color = c, alpha = al.coerceIn(0f, 1f))
    }

    private fun cone(
        ds: DrawScope, bx: Float, by: Float, tx: Float, ty: Float, qx: Float, qy: Float,
        halfBase: Float, halfTop: Float, c: Color, al: Float
    ) {
        path.reset()
        path.moveTo(bx - qx * halfBase, by - qy * halfBase)
        path.lineTo(tx - qx * halfTop, ty - qy * halfTop)
        path.lineTo(tx + qx * halfTop, ty + qy * halfTop)
        path.lineTo(bx + qx * halfBase, by + qy * halfBase)
        path.close()
        ds.drawPath(path = path, color = c, alpha = al.coerceIn(0f, 1f), blendMode = BlendMode.Plus)
    }

    private fun ring(
        ds: DrawScope, cx: Float, cy: Float, mx: Float, my: Float, nx: Float, ny: Float,
        major: Float, minor: Float, c: Color, al: Float, st: Stroke
    ) {
        path.reset()
        for (k in 0..24) {
            val ang = k * (6.2831853f / 24f)
            val ca = cos(ang)
            val sa = sin(ang)
            val px = cx + mx * major * ca + nx * minor * sa
            val py = cy + my * major * ca + ny * minor * sa
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        ds.drawPath(path = path, color = c, alpha = al.coerceIn(0f, 1f), style = st)
    }
}
