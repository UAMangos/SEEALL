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

    /** Два спутника для дальних стран: первый связан со станцией и вторым ([peer]), второй - с вами. */
    var linkStation = true
    var linkUser = true
    var linkTowers = true
    var peer: RadioRelaySatellite? = null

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
        if (linkStation && stA > 0.02f) {
            val live = 0.30f + 0.70f * playK
            link(ds, signal.stTipX, signal.stTipY, sTopX, sTopY, SatCyan, 0.55f * a * stA * live, t, 0f, playK, true)
        }
        val usA = signal.usTipA
        val p = peer
        if (p != null && p.visible > 0.02f) {
            link(ds, sTopX, sTopY, p.screenX, p.screenY, SatCyan, 0.55f * a * p.visible, t, 0.25f, playK, true)
        }
        if (linkUser && usA > 0.02f) {
            val live = 0.30f + 0.70f * playK
            link(ds, sTopX, sTopY, signal.usTipX, signal.usTipY, SatPink, 0.55f * a * usA * live, t, 0.5f, playK, true)
        }
        val n = if (linkTowers) country.count() else 0
        val act = country.activeIndex()
        for (i in 0 until n) {
            val ta = country.tipA(i)
            if (ta <= 0.02f || i == act) continue
            link(ds, sTopX, sTopY, country.tipX(i), country.tipY(i), rcNeon(i), 0.22f * a * ta, t, 0.17f * i, playK, false)
        }

        // ---- корпус и крылья ----
        drawBody(ds, a, t)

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

    // круглый спутник: металлический шар с бликом и четыре медленно вращающихся «рожка»
    private fun drawBody(ds: DrawScope, a: Float, t: Float) {
        ds.drawCircle(color = SatCyan, radius = sc * 1.6f, center = Offset(sx, sy), alpha = 0.07f * a, blendMode = BlendMode.Plus)
        horns(ds, a, t, false)
        ds.drawCircle(color = SatGraphite, radius = 0.72f * sc, center = Offset(sx, sy), alpha = a)
        ds.drawCircle(color = SatMetal, radius = 0.60f * sc, center = Offset(sx - 0.07f * sc, sy - 0.07f * sc), alpha = 0.95f * a)
        ds.drawCircle(color = SatWhite, radius = 0.30f * sc, center = Offset(sx - 0.18f * sc, sy - 0.18f * sc), alpha = 0.55f * a)
        ds.drawCircle(color = SatWhite, radius = 0.10f * sc, center = Offset(sx - 0.26f * sc, sy - 0.26f * sc), alpha = a)
        ds.drawCircle(color = SatCyan, radius = 0.72f * sc, center = Offset(sx, sy), alpha = 0.8f * a, style = thin)
        horns(ds, a, t, true)
    }

    private fun horns(ds: DrawScope, a: Float, t: Float, front: Boolean) {
        for (i in 0 until 4) {
            val ph = t * 0.5f + i * 1.5707964f
            val depth = sin(ph)
            if ((depth >= 0f) != front) continue
            val x0 = sx + cos(ph) * 0.5f * sc
            val y0 = sy + (0.15f + 0.20f * depth) * sc
            val x1 = sx + cos(ph) * 2.3f * sc
            val y1 = sy + (1.25f + 0.55f * depth) * sc
            val al = (if (front) 1f else 0.5f) * a
            ds.drawLine(color = SatMetal, start = Offset(x0, y0), end = Offset(x1, y1), strokeWidth = 1.5f * su, alpha = al, cap = StrokeCap.Round)
            ds.drawCircle(color = SatPink, radius = 1.8f * su, center = Offset(x1, y1), alpha = al)
        }
    }
}
