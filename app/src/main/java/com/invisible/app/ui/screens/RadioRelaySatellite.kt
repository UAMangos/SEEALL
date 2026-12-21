package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.invisible.app.compass.EarthGlobe
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private val SatCyan = Color(0xFF39F0FF)
private val SatPink = Color(0xFFFF4FD8)
private val SatWhite = Color(0xFFEFFFFF)
private val SatGold = Color(0xFFE8B04A)
private val SatGoldDeep = Color(0xFFB9852B)
private val SatGraphite = Color(0xFF3A3F49)
private val SatGraphiteTop = Color(0xFF5A616E)
private val SatGraphiteSide = Color(0xFF2A2E36)
private val SatPanel = Color(0xFF16224A)
private val SatPanelLit = Color(0xFF2A3F86)
private val SatSapphire = Color(0xFF1740C8)
private val SatMetal = Color(0xFFC9CFD9)

/**
 * Спутник-ретранслятор для режима COUNTRY. Парит над страной и медленно дрейфует по небольшой орбите.
 * От вышек к нему идут тонкие лучи, от активной станции вверх бегут импульсы, а от спутника вниз к вашей точке.
 * Тело графитовое, крылья с золотой сеткой, параболическая антенна, сапфировая линза.
 * Все массивы и кисти создаются один раз, в кадре аллокаций нет.
 */
class RadioRelaySatellite {

    private var goal = 0f
    private var k = 0f
    private var time = 0f
    private var playK = 0f
    private var bassSm = 0f
    private var latR = 0f
    private var lonR = 0f
    private var hasCenter = false

    private val tmp = FloatArray(5)
    private val path = Path()

    // кисти по масштабу
    private var su = 0f
    private var thin = Stroke(1f)
    private var mid = Stroke(1f)
    private var glow = Stroke(1f)

    // преобразование локальных координат спутника в экран (поля, чтобы не плодить объекты)
    private var sx = 0f
    private var sy = 0f
    private var sc = 1f
    private var ca = 1f
    private var sa = 0f
    private var gx = 0f
    private var gy = 0f

    /** Положение спутника в последнем кадре (для будущих эффектов) и его видимость 0..1. */
    var screenX = 0f
        private set
    var screenY = 0f
        private set
    var visible = 0f
        private set

    fun setCountry(on: Boolean) {
        goal = if (on) 1f else 0f
    }

    /** Центр страны в градусах: над ним спутник и держится. */
    fun setCenter(lat: Float, lon: Float) {
        latR = lat * 0.017453292f
        lonR = lon * 0.017453292f
        hasCenter = true
    }

    fun update(dt: Float, playing: Boolean, bass: Float) {
        k += (goal - k) * (1f - exp(-dt / 0.9f))
        if (goal == 0f && k < 0.002f) k = 0f
        playK += ((if (playing) 1f else 0f) - playK) * (1f - exp(-dt / 0.5f))
        bassSm += (bass.coerceIn(0f, 1f) - bassSm) * (1f - exp(-dt / 0.25f))
        time += dt
        if (time > 2000f) time -= 2000f
    }

    private fun ensure(u: Float) {
        if (su == u) return
        su = u
        thin = Stroke(width = 1.0f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        mid = Stroke(width = 1.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        glow = Stroke(width = 5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    private fun m(lx: Float, ly: Float) {
        gx = sx + (lx * ca - ly * sa) * sc
        gy = sy + (lx * sa + ly * ca) * sc
    }

    /** Рисовать после слоя страны и слоя сигнала. */
    fun draw(ds: DrawScope, earth: EarthGlobe, cx: Float, cy: Float, u: Float, country: RadioCountryLayer, signal: RadioSignalLayer) {
        visible = 0f
        if (k < 0.01f || !hasCenter || earth.projectedRadius < 8f) return
        ensure(u)
        val zoom = earth.userZoom.coerceAtLeast(1f)
        val hz = 1f / zoom
        val t = time
        // небольшая орбита над центром страны; высота и размах уменьшаются с приближением, чтобы спутник не уходил с экрана
        val la = latR + 0.085f * hz * sin(0.21f * t)
        val lo = lonR + 0.14f * hz * sin(0.13f * t + 1.0f)
        val r = 1f + 0.30f * hz
        val vx = cos(la) * cos(lo)
        val vy = cos(la) * sin(lo)
        val vz0 = sin(la)
        val o = tmp
        earth.project(vx * r, vy * r, vz0 * r, cx, cy, o)
        val depth = o[2]
        val inDisc = r * sqrt((1f - depth * depth).coerceAtLeast(0f)) < 1f
        if (depth < 0f && inDisc) return
        val appear = k * k * (3f - 2f * k)
        val w = ds.size.width
        // влёт: спутник въезжает сверху-слева и успокаивается
        val fly = (1f - appear) * (1f - appear)
        sx = o[0] - fly * w * 0.45f
        sy = o[1] - fly * 140f * u
        sc = 10.5f * u * (1f + 0.04f * bassSm)
        // покачивание по тангажу и лёгкий наклон: вид 3/4
        val ang = -0.22f + 0.16f * sin(0.7f * t) + 0.05f * sin(1.9f * t)
        ca = cos(ang)
        sa = sin(ang)
        val a = appear
        screenX = sx
        screenY = sy
        visible = a

        // ---- лучи связи ----
        val sTopX = sx
        val sTopY = sy + sc * 0.1f
        val stA = signal.stTipA
        if (stA > 0.02f) {
            val live = 0.30f + 0.70f * playK
            link(ds, signal.stTipX, signal.stTipY, sTopX, sTopY, SatCyan, 0.55f * a * stA * live, t, 0f, playK, true)
        }
        val usA = signal.usTipA
        if (usA > 0.02f) {
            val live = 0.30f + 0.70f * playK
            link(ds, sTopX, sTopY, signal.usTipX, signal.usTipY, SatPink, 0.55f * a * usA * live, t, 0.5f, playK, true)
        }
        val n = country.count()
        val act = country.activeIndex()
        for (i in 0 until n) {
            val ta = country.tipA(i)
            if (ta <= 0.02f || i == act) continue
            link(ds, sTopX, sTopY, country.tipX(i), country.tipY(i), rcNeon(i), 0.22f * a * ta, t, 0.17f * i, playK, false)
        }

        // ---- корпус и крылья ----
        drawBody(ds, a, t)

        // ---- волны антенны вниз к Земле ----
        if (playK > 0.05f) {
            for (j in 0 until 2) {
                var ph = t * 0.45f + j * 0.5f
                ph -= kotlin.math.floor(ph)
                val fr = 1f - ph
                val ra = fr * fr * 0.55f * a * playK
                if (ra > 0.01f) {
                    m(0.35f, -0.95f)
                    ds.drawCircle(color = SatCyan, radius = (3f + 20f * ph) * u, center = Offset(gx, gy), alpha = ra.coerceAtMost(1f), style = thin)
                }
            }
        }
    }

    /** Луч от (x0,y0) к (x1,y1) слегка изогнутой дугой; [packets] - бегущие вдоль неё световые точки. */
    private fun link(
        ds: DrawScope, x0: Float, y0: Float, x1: Float, y1: Float,
        col: Color, al: Float, t: Float, off: Float, playK: Float, strong: Boolean
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val len = hypot(dx, dy)
        if (len < 4f) return
        val bulge = 0.10f * len
        var qx = -dy / len
        var qy = dx / len
        if (qy > 0f) {
            qx = -qx; qy = -qy
        }
        val mx = (x0 + x1) * 0.5f + qx * bulge
        val my = (y0 + y1) * 0.5f + qy * bulge
        path.reset()
        path.moveTo(x0, y0)
        path.quadraticTo(mx, my, x1, y1)
        if (strong) ds.drawPath(path = path, color = col, alpha = al * 0.30f, style = glow, blendMode = BlendMode.Plus)
        ds.drawPath(path = path, color = col, alpha = al * (if (strong) 0.9f else 0.7f), style = if (strong) mid else thin)
        val cnt = if (strong) 3 else 1
        val spd = if (strong) 0.33f else 0.18f
        for (j in 0 until cnt) {
            var s = t * spd * (0.4f + 0.6f * playK) + off + j / cnt.toFloat()
            s -= kotlin.math.floor(s)
            val e = sin(3.1415927f * s)
            val is1 = 1f - s
            val px = is1 * is1 * x0 + 2f * s * is1 * mx + s * s * x1
            val py = is1 * is1 * y0 + 2f * s * is1 * my + s * s * y1
            val pa = al * e * (if (strong) 1f else 0.8f) * (0.3f + 0.7f * playK)
            if (pa > 0.02f) {
                ds.drawCircle(color = col, radius = (if (strong) 4.2f else 2.6f) * su, center = Offset(px, py), alpha = (pa * 0.5f).coerceAtMost(1f), blendMode = BlendMode.Plus)
                ds.drawCircle(color = SatWhite, radius = (if (strong) 1.4f else 0.9f) * su, center = Offset(px, py), alpha = pa.coerceAtMost(1f))
            }
        }
    }

    private fun quad(ds: DrawScope, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, c: Color, al: Float) {
        path.reset()
        m(x0, y0); path.moveTo(gx, gy)
        m(x1, y1); path.lineTo(gx, gy)
        m(x2, y2); path.lineTo(gx, gy)
        m(x3, y3); path.lineTo(gx, gy)
        path.close()
        ds.drawPath(path = path, color = c, alpha = al.coerceIn(0f, 1f))
    }

    private fun seg(ds: DrawScope, x0: Float, y0: Float, x1: Float, y1: Float, c: Color, al: Float, wpx: Float) {
        m(x0, y0)
        val ax = gx
        val ay = gy
        m(x1, y1)
        ds.drawLine(color = c, start = Offset(ax, ay), end = Offset(gx, gy), strokeWidth = wpx, alpha = al.coerceIn(0f, 1f), cap = StrokeCap.Round)
    }

    private fun drawBody(ds: DrawScope, a: Float, t: Float) {
        val u = su
        // мягкая подсветка вокруг (спокойная)
        ds.drawCircle(color = SatCyan, radius = sc * 1.5f, center = Offset(sx, sy), alpha = 0.05f * a, blendMode = BlendMode.Plus)

        // крылья: по три панели с каждой стороны, дальняя сторона чуть меньше (перспектива 3/4)
        val persp = 0.13f + 0.04f * sin(0.55f * t)
        for (side in -1..1 step 2) {
            val sd = side.toFloat()
            // штанга
            seg(ds, sd * 0.5f, 0.02f, sd * 3.3f, 0.02f, Color(0xFFB8BEC8), 0.9f * a, 1.3f * u)
            for (i in 0 until 3) {
                val xa = 0.64f + i * 0.88f
                val xb = xa + 0.82f
                val ha = 0.52f * (1f + sd * persp * xa * 0.38f)
                val hb = 0.52f * (1f + sd * persp * xb * 0.38f)
                quad(ds, sd * xa, -ha, sd * xb, -hb, sd * xb, hb, sd * xa, ha, SatPanel, 0.97f * a)
                // верхняя половина светлее: блик на ячейках
                quad(ds, sd * xa, -ha, sd * xb, -hb, sd * xb, 0f, sd * xa, 0f, SatPanelLit, 0.55f * a)
                // золотая сетка: рамка, середина и перекладины
                seg(ds, sd * xa, -ha, sd * xb, -hb, SatGold, 0.95f * a, 1.1f * u)
                seg(ds, sd * xb, -hb, sd * xb, hb, SatGold, 0.95f * a, 1.1f * u)
                seg(ds, sd * xb, hb, sd * xa, ha, SatGold, 0.95f * a, 1.1f * u)
                seg(ds, sd * xa, ha, sd * xa, -ha, SatGold, 0.95f * a, 1.1f * u)
                val xm = (xa + xb) * 0.5f
                val hm = (ha + hb) * 0.5f
                seg(ds, sd * xm, -hm, sd * xm, hm, SatGold, 0.55f * a, 0.8f * u)
                seg(ds, sd * xa, 0f, sd * xb, 0f, SatGold, 0.55f * a, 0.8f * u)
                seg(ds, sd * xa, -ha * 0.5f, sd * xb, -hb * 0.5f, SatGold, 0.35f * a, 0.7f * u)
                seg(ds, sd * xa, ha * 0.5f, sd * xb, hb * 0.5f, SatGold, 0.35f * a, 0.7f * u)
            }
        }

        // корпус: передняя грань, верх и правая боковая грань
        quad(ds, 0.5f, -0.42f, 0.64f, -0.62f, 0.64f, 0.26f, 0.5f, 0.46f, SatGraphiteSide, 0.98f * a)
        quad(ds, -0.5f, -0.42f, -0.36f, -0.62f, 0.64f, -0.62f, 0.5f, -0.42f, SatGraphiteTop, 0.98f * a)
        quad(ds, -0.5f, -0.42f, 0.5f, -0.42f, 0.5f, 0.46f, -0.5f, 0.46f, SatGraphite, 0.99f * a)
        // золотая МЛИ-накладка внизу корпуса: складки через чередование оттенков
        for (i in 0 until 5) {
            val xa = -0.5f + i * 0.2f
            val c = if (i % 2 == 0) SatGold else SatGoldDeep
            quad(ds, xa, 0.20f, xa + 0.2f, 0.20f, xa + 0.2f, 0.46f, xa, 0.46f, c, 0.97f * a)
        }
        seg(ds, -0.5f, 0.20f, 0.5f, 0.20f, SatWhite, 0.35f * a, 0.8f * u)
        // контур
        seg(ds, -0.5f, -0.42f, 0.5f, -0.42f, SatWhite, 0.45f * a, 0.9f * u)
        seg(ds, 0.5f, -0.42f, 0.5f, 0.46f, SatWhite, 0.30f * a, 0.9f * u)

        // сапфировая линза
        m(-0.12f, -0.08f)
        val lx = gx
        val ly = gy
        ds.drawCircle(color = SatSapphire, radius = 0.20f * sc, center = Offset(lx, ly), alpha = 0.55f * a, blendMode = BlendMode.Plus)
        ds.drawCircle(color = SatSapphire, radius = 0.16f * sc, center = Offset(lx, ly), alpha = 0.98f * a)
        ds.drawCircle(color = SatMetal, radius = 0.17f * sc, center = Offset(lx, ly), alpha = 0.85f * a, style = thin)
        m(-0.17f, -0.14f)
        ds.drawCircle(color = SatWhite, radius = 0.045f * sc, center = Offset(gx, gy), alpha = 0.9f * a)

        // параболическая антенна на штанге; чаша смотрит вниз к Земле
        seg(ds, 0.2f, -0.5f, 0.35f, -0.95f, Color(0xFFB8BEC8), 0.95f * a, 1.3f * u)
        val dcx = 0.35f
        val dcy = -0.95f
        val axx = -0.45f
        val axy = 0.89f
        val prx = -axy
        val pry = axx
        val rim = 0.42f
        val dep = 0.18f
        path.reset()
        m(dcx + prx * rim, dcy + pry * rim); path.moveTo(gx, gy)
        for (j in 1..8) {
            val th = j * (3.1415927f / 8f)
            val pxl = dcx + prx * rim * cos(th) - axx * dep * sin(th)
            val pyl = dcy + pry * rim * cos(th) - axy * dep * sin(th)
            m(pxl, pyl); path.lineTo(gx, gy)
        }
        path.close()
        ds.drawPath(path = path, color = SatMetal, alpha = 0.97f * a)
        seg(ds, dcx + prx * rim, dcy + pry * rim, dcx - prx * rim, dcy - pry * rim, SatWhite, 0.85f * a, 1.2f * u)
        // облучатель
        seg(ds, dcx, dcy, dcx + axx * 0.40f, dcy + axy * 0.40f, SatMetal, 0.9f * a, 1.0f * u)
        m(dcx + axx * 0.40f, dcy + axy * 0.40f)
        ds.drawCircle(color = SatCyan, radius = 0.07f * sc, center = Offset(gx, gy), alpha = (0.5f + 0.5f * playK) * a, blendMode = BlendMode.Plus)
        ds.drawCircle(color = SatWhite, radius = 0.03f * sc, center = Offset(gx, gy), alpha = a)

        // антенна-хлыст с мигающим огоньком
        seg(ds, -0.35f, -0.62f, -0.55f, -1.05f, SatMetal, 0.85f * a, 0.9f * u)
        val bl = 0.5f + 0.5f * sin(6.2831853f * t / 3f)
        m(-0.55f, -1.05f)
        ds.drawCircle(color = Color(0xFFFF2D4A), radius = 0.10f * sc, center = Offset(gx, gy), alpha = 0.30f * bl * a, blendMode = BlendMode.Plus)
        ds.drawCircle(color = Color(0xFFFF2D4A), radius = 0.035f * sc, center = Offset(gx, gy), alpha = (0.35f + 0.65f * bl) * a)
    }
}
