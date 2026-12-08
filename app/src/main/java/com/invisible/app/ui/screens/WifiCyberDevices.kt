package com.invisible.app.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp as mix
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.invisible.app.ui.components.frameSeconds
import com.invisible.app.ui.theme.neonColor
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * Киберпанк-устройства для экранов Wi-Fi / LAN: многогранный 3D-роутер и голографический узел на
 * двухъярусной платформе.
 *
 * Правила (как в GpsSonarScreen): единый кадровый таймер frameSeconds(), отрисовка через drawWithCache.
 * Всё, что зависит только от размера и цвета (грани, кисти, Path, Stroke, вершины), строится ОДИН раз в кэше.
 * В кадре: ни одной новой кисти / Path / Stroke / массива — только арифметика Float, value-классы
 * Offset/Color и повторное использование Path из кэша. Положение всего считается по времени.
 */

private const val CTAU = 6.2831855f
private const val CPI = 3.1415927f
private const val CDEG = 0.017453292f

private fun sm01(x: Float): Float {
    val v = x.coerceIn(0f, 1f)
    return v * v * (3f - 2f * v)
}

private fun fr(x: Float): Float = x - floor(x)

private fun ol(a: Offset, b: Offset, t: Float): Offset = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

/** Билинейная точка на четырёхугольнике a-b (низ) / d-c (верх): u вдоль, v снизу вверх. */
private fun bil(a: Offset, b: Offset, c: Offset, d: Offset, u: Float, v: Float): Offset =
    ol(ol(a, b, u), ol(d, c, u), v)

private fun quadP(a: Offset, b: Offset, c: Offset, d: Offset): Path = Path().apply {
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    lineTo(d.x, d.y)
    close()
}

private fun DrawScope.segLines(a: FloatArray, color: Color, sw: Float) {
    var i = 0
    while (i + 3 < a.size) {
        drawLine(color, Offset(a[i], a[i + 1]), Offset(a[i + 2], a[i + 3]), sw, StrokeCap.Round)
        i += 4
    }
}

private fun addSeg(l: ArrayList<Float>, a: Offset, b: Offset) {
    l.add(a.x); l.add(a.y); l.add(b.x); l.add(b.y)
}

// ============================================================================
//  Мини-3D: камера с перспективой и дуги/кольца в пространстве
// ============================================================================

/** Камера: рыскание (yaw) вокруг вертикали и наклон вниз (pitch), перспективное деление. y — вверх, z — к зрителю. */
private class Cam(
    val ox: Float,
    val oy: Float,
    val sc: Float,
    yawDeg: Float,
    pitchDeg: Float,
    val dist: Float
) {
    val sY = sin(yawDeg * CDEG)
    val cY = cos(yawDeg * CDEG)
    val sX = sin(pitchDeg * CDEG)
    val cX = cos(pitchDeg * CDEG)

    fun p(x: Float, y: Float, z: Float): Offset {
        val x1 = x * cY - z * sY
        val z1 = x * sY + z * cY
        val y2 = y * cX - z1 * sX
        val z2 = y * sX + z1 * cX
        val k = dist / (dist - z2)
        return Offset(ox + x1 * k * sc, oy - y2 * k * sc)
    }

    /** Проекция z-компоненты горизонтальной нормали (nx, nz): > 0 — грань смотрит на зрителя. */
    fun nz(nx: Float, nzz: Float): Float = (nx * sY + nzz * cY) * cX
}

/**
 * Дуга окружности в пространстве: P(a) = C + r·(cos a·U + sin a·V). Полилиния собирается в один и тот же Path.
 * mode: 0 — только задняя часть (глубже центра), 1 — только передняя, 2 — вся дуга.
 */
private class Arc3D(private val cam: Cam, private val steps: Int) {
    val path = Path()

    fun build(
        cx: Float, cy: Float, cz: Float,
        ux: Float, uy: Float, uz: Float,
        vx: Float, vy: Float, vz: Float,
        r: Float, a0: Float, a1: Float, mode: Int
    ): Path {
        path.reset()
        var pen = false
        for (i in 0..steps) {
            val a = a0 + (a1 - a0) * i / steps
            val ca = cos(a)
            val sa = sin(a)
            val rx = r * (ca * ux + sa * vx)
            val ry = r * (ca * uy + sa * vy)
            val rz = r * (ca * uz + sa * vz)
            val depth = rx * cam.sY + rz * cam.cY
            val vis = mode == 2 || ((depth > 0f) == (mode == 1))
            if (vis) {
                val p = cam.p(cx + rx, cy + ry, cz + rz)
                if (!pen) {
                    path.moveTo(p.x, p.y)
                    pen = true
                } else {
                    path.lineTo(p.x, p.y)
                }
            } else {
                pen = false
            }
        }
        return path
    }
}

/** Грань-четырёхугольник с готовой кистью (градиент считается в кэше). horizontal — градиент вдоль a→b. */
private class CFace(
    val a: Offset,
    val b: Offset,
    val c: Offset,
    val d: Offset,
    top: Color,
    bottom: Color,
    horizontal: Boolean
) {
    val path: Path = quadP(a, b, c, d)
    val brush: Brush = if (horizontal) {
        Brush.horizontalGradient(0f to top, 1f to bottom, startX = a.x, endX = b.x)
    } else {
        Brush.verticalGradient(0f to top, 1f to bottom, startY = min(c.y, d.y), endY = max(a.y, b.y))
    }

    fun at(u: Float, v: Float): Offset = bil(a, b, c, d, u, v)
}

private fun frustumPath(cx: Float, yTop: Float, rTop: Float, yBot: Float, rBot: Float, sq: Float): Path = Path().apply {
    moveTo(cx - rTop, yTop)
    lineTo(cx - rBot, yBot)
    arcTo(Rect(cx - rBot, yBot - rBot * sq, cx + rBot, yBot + rBot * sq), 180f, -180f, false)
    lineTo(cx + rTop, yTop)
    arcTo(Rect(cx - rTop, yTop - rTop * sq, cx + rTop, yTop + rTop * sq), 0f, 180f, false)
    close()
}

private fun cylBrush(cx: Float, r: Float, dark: Color, light: Color): Brush = Brush.horizontalGradient(
    0f to darkenColor(dark, 0.55f),
    0.22f to light,
    0.45f to dark,
    0.80f to darkenColor(dark, 0.45f),
    1f to darkenColor(dark, 0.80f),
    startX = cx - r,
    endX = cx + r
)

private val Copper = Color(0xFFE08A52)
private val CopperDark = Color(0xFF8A4A24)
private val Gold = Color(0xFFFFD36B)
private val GoldDark = Color(0xFFB8860B)

// ============================================================================
//  1. Киберпанк-роутер
// ============================================================================

private class CyberRouterCache(val u: Float, val w: Float, val h: Float, color: Color, color2: Color) {
    val cam = Cam(w * 0.5f, h * 0.80f, w * 0.285f, 28f, 24f, 7f)
    val arc = Arc3D(cam, 44)
    val bp = Path()

    private fun P(x: Float, y: Float, z: Float): Offset = cam.p(x, y, z)

    // постамент
    val plinthTop = CFace(P(-1.24f, 0f, 0.84f), P(1.24f, 0f, 0.84f), P(1.24f, 0f, -0.84f), P(-1.24f, 0f, -0.84f), Color(0xFF1B2634), Color(0xFF3A4C62), false)
    val plinthFront = CFace(P(-1.24f, -0.08f, 0.84f), P(1.24f, -0.08f, 0.84f), P(1.24f, 0f, 0.84f), P(-1.24f, 0f, 0.84f), Color(0xFF26323F), Color(0xFF06090D), false)
    val plinthRight = CFace(P(1.24f, -0.08f, 0.84f), P(1.24f, -0.08f, -0.84f), P(1.24f, 0f, -0.84f), P(1.24f, 0f, 0.84f), Color(0xFF18212B), Color(0xFF05080B), true)

    // корпус: два скошенных яруса
    val lowF = CFace(P(-1f, 0f, 0.62f), P(1f, 0f, 0.62f), P(0.96f, 0.26f, 0.57f), P(-0.96f, 0.26f, 0.57f), Color(0xFF4A5B70), Color(0xFF141B25), false)
    val lowR = CFace(P(1f, 0f, 0.62f), P(1f, 0f, -0.62f), P(0.96f, 0.26f, -0.57f), P(0.96f, 0.26f, 0.57f), Color(0xFF2C3846), Color(0xFF080C12), true)
    val upF = CFace(P(-0.96f, 0.26f, 0.57f), P(0.96f, 0.26f, 0.57f), P(0.76f, 0.50f, 0.43f), P(-0.76f, 0.50f, 0.43f), Color(0xFFB4C6D9), Color(0xFF4B5C70), false)
    val upR = CFace(P(0.96f, 0.26f, 0.57f), P(0.96f, 0.26f, -0.57f), P(0.76f, 0.50f, -0.43f), P(0.76f, 0.50f, 0.43f), Color(0xFF6C8095), Color(0xFF1A232E), true)
    val top = CFace(P(-0.76f, 0.50f, 0.43f), P(0.76f, 0.50f, 0.43f), P(0.76f, 0.50f, -0.43f), P(-0.76f, 0.50f, -0.43f), Color(0xFF9DB1C6), Color(0xFF4A5E75), false)

    // медная вставка по нижнему ярусу и золотые пластины на скосе
    val copperStrip = quadP(lowF.at(0.04f, 0.12f), lowF.at(0.96f, 0.12f), lowF.at(0.96f, 0.25f), lowF.at(0.04f, 0.25f))
    val copperBrush: Brush = Brush.horizontalGradient(
        0f to Color(0xFF9C5428), 0.3f to Color(0xFFF2A36B), 0.5f to Color(0xFFB5652F),
        0.8f to Color(0xFFE8935A), 1f to Color(0xFF7A3F1C),
        startX = lowF.a.x, endX = lowF.b.x
    )
    val goldPlateL = quadP(upF.at(0.05f, 0.14f), upF.at(0.19f, 0.14f), upF.at(0.19f, 0.86f), upF.at(0.05f, 0.86f))
    val goldPlateR = quadP(upF.at(0.81f, 0.14f), upF.at(0.95f, 0.14f), upF.at(0.95f, 0.86f), upF.at(0.81f, 0.86f))
    val goldBrush: Brush = Brush.verticalGradient(
        0f to Color(0xFFFFE9A6), 0.5f to Gold, 1f to GoldDark,
        startY = min(upF.c.y, upF.d.y), endY = max(upF.a.y, upF.b.y)
    )
    val copperRightStrip = quadP(upR.at(0.08f, 0.40f), upR.at(0.92f, 0.40f), upR.at(0.92f, 0.52f), upR.at(0.08f, 0.52f))
    val copperRightBrush: Brush = Brush.horizontalGradient(
        0f to Color(0xFFD07A44), 1f to Color(0xFF6E3818), startX = upR.a.x, endX = upR.b.x
    )

    // глубокие ниши решёток охлаждения (правый бок + два окна на фронте)
    val recessR = quadP(lowR.at(0.07f, 0.12f), lowR.at(0.93f, 0.12f), lowR.at(0.93f, 0.88f), lowR.at(0.07f, 0.88f))
    val recessFL = quadP(lowF.at(0.05f, 0.34f), lowF.at(0.25f, 0.34f), lowF.at(0.25f, 0.90f), lowF.at(0.05f, 0.90f))
    val recessFR = quadP(lowF.at(0.75f, 0.34f), lowF.at(0.95f, 0.34f), lowF.at(0.95f, 0.90f), lowF.at(0.75f, 0.90f))

    // щели решёток: x0,y0,x1,y1; группа 0 — фронт (color), 1 — бок (color2)
    val slits: FloatArray
    val slitGroup: IntArray

    // микро-индикаторы на лицевой грани
    val ledX: FloatArray
    val ledY: FloatArray
    val ledGlow: Brush

    // кромки
    val copperEdges: FloatArray
    val neonEdges: FloatArray
    val whiteEdges: FloatArray
    val goldEdges: FloatArray

    // стеклянная панель и ядро
    val glass = CFace(P(-0.46f, 0.528f, 0.26f), P(0.46f, 0.528f, 0.26f), P(0.46f, 0.528f, -0.26f), P(-0.46f, 0.528f, -0.26f), Color(0xFF07122A), Color(0xFF020510), false)
    val glassGloss = quadP(
        P(-0.40f, 0.530f, 0.20f), P(-0.10f, 0.530f, 0.20f), P(0.18f, 0.530f, -0.20f), P(-0.12f, 0.530f, -0.20f)
    )
    val coreC = P(0f, 0.55f, 0f)
    val coreR = 0.36f * w * 0.285f
    val coreGlow: Brush = Brush.radialGradient(
        0f to color.copy(alpha = 0.95f), 0.35f to color.copy(alpha = 0.40f), 1f to Color.Transparent,
        center = Offset.Zero, radius = coreR
    )
    val coreRx = 0.24f * w * 0.285f
    val coreRy = coreRx * cam.sX

    // основания антенн-лезвий
    val rootX = floatArrayOf(-0.62f, -0.22f, 0.22f, 0.62f)
    val rootZ = -0.33f
    val rootP: Array<Offset> = Array(4) { P(rootX[it], 0.50f, rootZ) }
    val tilt = floatArrayOf(-26f, -9f, 9f, 26f)
    val bladeLen = floatArrayOf(1.00f, 1.25f, 1.25f, 1.00f)
    val tipGlow: Brush = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.95f), 0.25f to mix(color, color2, 0.5f).copy(alpha = 0.85f), 1f to Color.Transparent,
        center = Offset.Zero, radius = 14f * u
    )
    val pulseGlow: Brush = Brush.radialGradient(
        0f to Color.White, 0.35f to mix(color, color2, 0.4f).copy(alpha = 0.8f), 1f to Color.Transparent,
        center = Offset.Zero, radius = 8f * u
    )

    // свечение пола
    val floorC = P(0f, -0.08f, 0f)
    val floorTL = Offset(floorC.x - 1.7f * w * 0.285f, floorC.y - 0.62f * w * 0.285f)
    val floorSize = Size(3.4f * w * 0.285f, 1.24f * w * 0.285f)
    val floorGlow: Brush = Brush.radialGradient(
        0f to color.copy(alpha = 0.9f), 1f to Color.Transparent, center = floorC, radius = 1.7f * w * 0.285f
    )
    val contactTL = Offset(floorC.x - 1.4f * w * 0.285f, floorC.y - 0.40f * w * 0.285f)
    val contactSize = Size(2.8f * w * 0.285f, 0.80f * w * 0.285f)

    // толщины линий
    val sWide = Stroke(12f * u, cap = StrokeCap.Round)
    val sMid = Stroke(6f * u, cap = StrokeCap.Round)
    val sThin = Stroke(2f * u, cap = StrokeCap.Round)
    val sHair = Stroke(1.1f * u)
    val sFrame = Stroke(1.6f * u)

    init {
        val sl = ArrayList<Float>()
        val gr = ArrayList<Int>()
        // боковая решётка: 7 щелей
        for (i in 0..6) {
            val uu = 0.12f + 0.126f * i
            addSeg(sl, lowR.at(uu, 0.20f), lowR.at(uu, 0.80f)); gr.add(1)
        }
        // фронтальные решётки: по 4 щели
        for (i in 0..3) {
            val uu = 0.09f + 0.048f * i
            addSeg(sl, lowF.at(uu, 0.42f), lowF.at(uu, 0.82f)); gr.add(0)
            val u2 = 0.79f + 0.048f * i
            addSeg(sl, lowF.at(u2, 0.42f), lowF.at(u2, 0.82f)); gr.add(0)
        }
        slits = sl.toFloatArray()
        slitGroup = gr.toIntArray()

        val lx = FloatArray(9)
        val ly = FloatArray(9)
        for (i in 0..8) {
            val p = lowF.at(0.35f + 0.0375f * i, 0.62f)
            lx[i] = p.x
            ly[i] = p.y
        }
        ledX = lx
        ledY = ly
        ledGlow = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.9f), 0.4f to Color.White.copy(alpha = 0.35f), 1f to Color.Transparent,
            center = Offset.Zero, radius = 6.5f * u
        )

        val ce = ArrayList<Float>()
        addSeg(ce, plinthTop.a, plinthTop.b)
        addSeg(ce, plinthTop.b, plinthTop.c)
        copperEdges = ce.toFloatArray()

        val ne = ArrayList<Float>()
        addSeg(ne, lowF.a, lowF.b)
        addSeg(ne, lowR.a, lowR.b)
        neonEdges = ne.toFloatArray()

        val we = ArrayList<Float>()
        addSeg(we, upF.d, upF.c)      // верхняя кромка скоса
        addSeg(we, upF.a, upF.b)      // перелом между ярусами
        addSeg(we, top.a, top.d)
        addSeg(we, top.d, top.c)
        addSeg(we, lowF.d, lowF.a)
        whiteEdges = we.toFloatArray()

        val ge = ArrayList<Float>()
        addSeg(ge, upF.d, upF.c)
        addSeg(ge, upR.d, upR.c)
        goldEdges = ge.toFloatArray()
    }
}

@Composable
internal fun CyberRouterView(
    scanning: Boolean,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF00E5FF),
    color2: Color = Color.Unspecified,
    baseHeight: Dp = 300.dp
) {
    val ext = animateFloatAsState(
        targetValue = if (scanning) 1f else 0f,
        animationSpec = tween(1300, easing = FastOutSlowInEasing),
        label = "cyberAntennas"
    )
    val clock = frameSeconds()
    val c2 = if (color2 == Color.Unspecified) color else color2
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(baseHeight)
            .drawWithCache {
                val c = CyberRouterCache(1.dp.toPx(), size.width, size.height, color, c2)
                onDrawBehind { drawCyberRouter(c, ext.value, clock.value, color, c2) }
            }
    )
}

/** Объёмные волны: горизонтальные кольца и купольные меридианы вокруг роутера (mode 0 — задняя часть, 1 — передняя). */
private fun DrawScope.drawRouterWaves(c: CyberRouterCache, wOn: Float, t: Float, color: Color, color2: Color, mode: Int) {
    if (wOn <= 0.01f) return
    val spd = 1f / 2.6f
    val aMode = if (mode == 0) 0.45f else 1f
    for (k in 0..3) {
        val tt = fr(t * spd + k * 0.25f)
        val a = wOn * aMode * (1f - tt).pow(1.3f) * (tt * 5f).coerceAtMost(1f)
        if (a <= 0.01f) continue
        val r = 0.95f + 0.85f * tt
        val y0 = 0.55f + 0.30f * tt
        val col = mix(color, color2, tt)
        val tint = lightenColor(col, 0.35f)
        // горизонтальное кольцо
        var p = c.arc.build(0f, y0, 0f, 1f, 0f, 0f, 0f, 0f, 1f, r, 0f, CTAU, mode)
        if (mode == 1) {
            // «толщина» кольца спереди: тёмная кромка ниже
            translate(0f, 3f * c.u) { drawPath(p, darkenColor(col, 0.6f).copy(alpha = 0.45f * a), style = c.sMid) }
        }
        drawPath(p, col.copy(alpha = 0.10f * a), style = c.sWide)
        drawPath(p, col.copy(alpha = 0.24f * a), style = c.sMid)
        drawPath(p, tint.copy(alpha = 0.85f * a), style = c.sThin)
        // купольные меридианы: оболочка волны в пространстве
        val yk = 0.62f
        p = c.arc.build(0f, y0, 0f, 0f, 0f, 1f, 0f, yk, 0f, r, 0f, CPI, mode)
        drawPath(p, col.copy(alpha = 0.16f * a), style = c.sMid)
        drawPath(p, tint.copy(alpha = 0.55f * a), style = c.sHair)
        if (mode == 1) {
            p = c.arc.build(0f, y0, 0f, 1f, 0f, 0f, 0f, yk, 0f, r, 0f, CPI, 2)
            drawPath(p, col.copy(alpha = 0.16f * a), style = c.sMid)
            drawPath(p, tint.copy(alpha = 0.55f * a), style = c.sHair)
        }
    }
}

private fun DrawScope.drawCyberRouter(c: CyberRouterCache, ext: Float, t: Float, color: Color, color2: Color) {
    val u = c.u
    val cam = c.cam
    val e = sm01(ext)
    val wOn = ((e - 0.30f) / 0.70f).coerceIn(0f, 1f)
    val breath = 0.5f - 0.5f * cos(t * 1.5f)
    val chase = fr(t / 1.1f)

    // свечение пола и контактная тень
    drawOval(c.floorGlow, c.floorTL, c.floorSize, alpha = 0.22f + 0.30f * e)
    drawOval(Color.Black.copy(alpha = 0.40f), c.contactTL, c.contactSize)

    // тонкие голографические кольца на полу (в покое слабо, при сканировании ярче)
    for (k in 0..1) {
        val p = c.arc.build(0f, -0.08f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 1.55f + 0.22f * k + 0.04f * sin(t * 1.6f + k), 0f, CTAU, 2)
        drawPath(p, color.copy(alpha = (0.10f + 0.30f * e) * (1f - 0.4f * k)), style = c.sHair)
    }

    // задняя часть объёмных волн
    drawRouterWaves(c, wOn, t, color, color2, 0)

    // --- постамент ---
    drawPath(c.plinthRight.path, c.plinthRight.brush)
    drawPath(c.plinthFront.path, c.plinthFront.brush)
    drawPath(c.plinthTop.path, c.plinthTop.brush)
    segLines(c.copperEdges, Copper.copy(alpha = 0.90f), 2f * u)
    segLines(c.copperEdges, Gold.copy(alpha = 0.30f), 0.8f * u)

    // --- корпус ---
    drawPath(c.lowR.path, c.lowR.brush)
    drawPath(c.lowF.path, c.lowF.brush)
    drawPath(c.upR.path, c.upR.brush)
    drawPath(c.upF.path, c.upF.brush)
    drawPath(c.top.path, c.top.brush)
    // глянец на скосе и крышке
    drawPath(c.top.path, Color.White.copy(alpha = 0.06f))

    // медные / золотые вставки
    drawPath(c.copperStrip, c.copperBrush)
    drawPath(c.copperRightStrip, c.copperRightBrush)
    drawPath(c.goldPlateL, c.goldBrush)
    drawPath(c.goldPlateR, c.goldBrush)

    // кромки
    segLines(c.whiteEdges, Color.White.copy(alpha = 0.55f), 1.2f * u)
    segLines(c.goldEdges, Gold.copy(alpha = 0.85f), 1.6f * u)
    segLines(c.neonEdges, color.copy(alpha = 0.40f + 0.35f * e), 1.6f * u)

    // решётки охлаждения: тёмные ниши и светящиеся щели
    drawPath(c.recessR, Color(0xE6020508))
    drawPath(c.recessFL, Color(0xE6020508))
    drawPath(c.recessFR, Color(0xE6020508))
    val vent = 0.50f + 0.50f * e
    var i = 0
    var s = 0
    while (i + 3 < c.slits.size) {
        val g = c.slitGroup[s]
        val col = if (g == 1) color2 else color
        val ph = 0.5f + 0.5f * sin(t * 2.0f - s * 0.8f)
        val a = (0.30f + 0.70f * ph) * vent
        val p0 = Offset(c.slits[i], c.slits[i + 1])
        val p1 = Offset(c.slits[i + 2], c.slits[i + 3])
        drawLine(col.copy(alpha = 0.16f * a), p0, p1, 5.5f * u, StrokeCap.Round)
        drawLine(lightenColor(col, 0.25f).copy(alpha = 0.95f * a), p0, p1, 1.8f * u, StrokeCap.Round)
        i += 4
        s++
    }

    // микро-индикаторы
    for (k in 0..8) {
        val b = if (e > 0.5f) {
            val ph = ((chase * 9f - k) % 9f + 9f) % 9f
            (1f - ph / 4f).coerceIn(0.12f, 1f)
        } else {
            0.14f + 0.30f * breath * (0.6f + 0.4f * sin(k * 1.3f))
        }
        val lc = when (k % 3) {
            0 -> color
            1 -> color2
            else -> Color(0xFF00FF9D)
        }
        translate(c.ledX[k], c.ledY[k]) {
            drawCircle(c.ledGlow, radius = 6.5f * u, center = Offset.Zero, alpha = 0.55f * b)
            drawCircle(Color(0xFF02050A), radius = 2.3f * u, center = Offset.Zero)
            drawCircle(lc.copy(alpha = 0.35f + 0.65f * b), radius = 1.6f * u, center = Offset.Zero)
        }
    }

    // --- стеклянная панель со светящимся ядром ---
    drawPath(c.glass.path, c.glass.brush)
    val pulse = if (e > 0.5f) 0.55f + 0.45f * (0.5f + 0.5f * sin(t * 5f)) else 0.30f + 0.30f * breath
    translate(c.coreC.x, c.coreC.y) {
        drawCircle(c.coreGlow, radius = c.coreR, center = Offset.Zero, alpha = 0.40f + 0.60f * pulse)
        drawOval(
            color.copy(alpha = 0.55f), Offset(-c.coreRx, -c.coreRy), Size(c.coreRx * 2f, c.coreRy * 2f), style = c.sHair
        )
        drawArc(
            lightenColor(color2, 0.4f).copy(alpha = 0.95f), (t * 150f) % 360f, 70f, false,
            Offset(-c.coreRx * 0.62f, -c.coreRy * 0.62f), Size(c.coreRx * 1.24f, c.coreRy * 1.24f), style = c.sThin
        )
        drawCircle(Color.White.copy(alpha = 0.55f + 0.45f * pulse), radius = 2.6f * u, center = Offset.Zero)
    }
    drawPath(c.glassGloss, Color.White.copy(alpha = 0.10f))
    drawPath(c.glass.path, Gold.copy(alpha = 0.80f), style = c.sFrame)

    // --- антенны-лезвия ---
    if (e > 0.01f) {
        for (b in 0..3) {
            val root = c.rootP[b]
            // посадочная щель с медным ободком
            drawOval(Color(0xFF05080C), Offset(root.x - 11f * u, root.y - 4f * u), Size(22f * u, 8f * u))
            drawOval(Copper.copy(alpha = 0.85f), Offset(root.x - 11f * u, root.y - 4f * u), Size(22f * u, 8f * u), style = c.sHair)
            val len = c.bladeLen[b] * e
            if (len < 0.03f) continue
            val a = c.tilt[b] * CDEG + sin(t * 1.3f + b * 1.7f) * 0.03f * e
            val sA = sin(a)
            val cA = cos(a)
            val bx = c.rootX[b]
            val by = 0.50f
            val bz = c.rootZ
            val lean = -0.10f
            val tx = bx + sA * len
            val ty = by + cA * len
            val tz = bz + lean * len
            val hwB = 0.075f
            val hwT = 0.026f
            val th = 0.02f
            val b1 = cam.p(bx - cA * hwB, by + sA * hwB, bz + th)
            val b2 = cam.p(bx + cA * hwB, by - sA * hwB, bz + th)
            val t2 = cam.p(tx + cA * hwT, ty - sA * hwT, tz + th)
            val t1 = cam.p(tx - cA * hwT, ty + sA * hwT, tz + th)
            val b2b = cam.p(bx + cA * hwB, by - sA * hwB, bz - th)
            val t2b = cam.p(tx + cA * hwT, ty - sA * hwT, tz - th)
            val bp = c.bp
            // боковая грань (толщина лезвия)
            bp.reset()
            bp.moveTo(b2.x, b2.y); bp.lineTo(b2b.x, b2b.y); bp.lineTo(t2b.x, t2b.y); bp.lineTo(t2.x, t2.y); bp.close()
            drawPath(bp, Color(0xFF0E141C))
            // лицевая грань
            bp.reset()
            bp.moveTo(b1.x, b1.y); bp.lineTo(b2.x, b2.y); bp.lineTo(t2.x, t2.y); bp.lineTo(t1.x, t1.y); bp.close()
            drawPath(bp, mix(Color(0xFF2B3744), color, 0.12f + 0.10f * wOn))
            // неоновые кромки и центральная жила
            val colB = if (b % 2 == 0) color else color2
            drawLine(colB.copy(alpha = 0.85f * e), b1, t1, 1.5f * u, StrokeCap.Round)
            drawLine(colB.copy(alpha = 0.95f * e), b2, t2, 1.8f * u, StrokeCap.Round)
            val mid0 = ol(b1, b2, 0.5f)
            val mid1 = ol(t1, t2, 0.5f)
            drawLine(Color.White.copy(alpha = 0.18f * e), mid0, mid1, 1f * u)
            // бегущие световые импульсы по лезвию
            val sp = 0.9f
            for (q in 0..1) {
                val f = fr(t * sp + b * 0.23f + q * 0.5f)
                val h0 = cam.p(bx + sA * len * f, by + cA * len * f, bz + lean * len * f)
                val f1 = (f - 0.09f).coerceAtLeast(0f)
                val f2 = (f - 0.20f).coerceAtLeast(0f)
                val h1 = cam.p(bx + sA * len * f1, by + cA * len * f1, bz + lean * len * f1)
                val h2 = cam.p(bx + sA * len * f2, by + cA * len * f2, bz + lean * len * f2)
                val fa = sin(f * CPI) * e
                drawLine(colB.copy(alpha = 0.30f * fa), h2, h1, 3f * u, StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.70f * fa), h1, h0, 2.2f * u, StrokeCap.Round)
                translate(h0.x, h0.y) { drawCircle(c.pulseGlow, radius = 8f * u, center = Offset.Zero, alpha = fa) }
            }
            // светящийся наконечник
            val tp = cam.p(tx, ty, tz)
            translate(tp.x, tp.y) {
                drawCircle(c.tipGlow, radius = 14f * u, center = Offset.Zero, alpha = wOn * (0.7f + 0.3f * sin(t * 4f + b)))
            }
        }
    }

    // передняя часть объёмных волн
    drawRouterWaves(c, wOn, t, color, color2, 1)
}

// ============================================================================
//  2. Голографический узел LAN на двухъярусной платформе
// ============================================================================

private class CyberNodeCache(val u: Float, val w: Float, val h: Float, color: Color, color2: Color) {
    val cx = w * 0.5f
    val sq = 0.40f
    val cam = Cam(cx, h * 0.86f, w * 0.27f, 0f, 23.6f, 14f)
    val sc = cam.sc
    val arc = Arc3D(cam, 44)

    // модельные высоты
    val y0 = 0f
    val y1 = 0.24f
    val y2 = 0.46f
    val rLow = 1.55f
    val rUp = 1.08f
    val dr = 0.84f
    val coreMy = y2 + 0.46f

    private fun yAt(my: Float): Float = cam.p(0f, my, 0f).y

    val yLowTop = yAt(y1)
    val yLowBot = yAt(y0)
    val yUpTop = yAt(y2)
    val yUpBot = yAt(y1)
    val rLowPx = rLow * sc
    val rUpPx = rUp * sc
    val drPx = dr * sc

    val lowSide: Path = frustumPath(cx, yLowTop, rLowPx, yLowBot, rLowPx, sq)
    val lowSideBrush: Brush = cylBrush(cx, rLowPx, Color(0xFF3A4D63), Color(0xFF8DA3BA))
    val upSide: Path = frustumPath(cx, yUpTop, rUpPx, yUpBot, rUpPx, sq)
    val upSideBrush: Brush = cylBrush(cx, rUpPx, Color(0xFF45596F), Color(0xFFA6BBD0))
    val lowTopBrush: Brush = Brush.radialGradient(
        0f to Color(0xFF7C93AB), 1f to Color(0xFF1A2634), center = Offset(cx, yLowTop - rLowPx * sq * 0.3f), radius = rLowPx * 1.1f
    )
    val upTopBrush: Brush = Brush.radialGradient(
        0f to Color(0xFF9DB3C9), 1f to Color(0xFF202E3F), center = Offset(cx, yUpTop - rUpPx * sq * 0.3f), radius = rUpPx * 1.1f
    )
    val sideShade: Brush = Brush.verticalGradient(
        0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f), startY = yLowTop, endY = yLowBot + rLowPx * sq
    )

    // иллюминаторы по окружности нижнего яруса
    val portN = 11
    val portX = FloatArray(portN)
    val portY = FloatArray(portN)
    val portW = FloatArray(portN)
    val portGlow: Brush = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.9f), 0.45f to Color.White.copy(alpha = 0.30f), 1f to Color.Transparent,
        center = Offset.Zero, radius = 7f * u
    )

    // стеклянный купол
    val domeBase = yUpTop
    val domePath: Path = Path().apply {
        arcTo(Rect(cx - drPx, domeBase - drPx, cx + drPx, domeBase + drPx), 180f, 180f, true)
        arcTo(Rect(cx - drPx, domeBase - drPx * sq, cx + drPx, domeBase + drPx * sq), 0f, 180f, false)
        close()
    }
    val domeGloss: Path = Path().apply {
        arcTo(Rect(cx - drPx * 0.86f, domeBase - drPx * 0.86f, cx + drPx * 0.86f, domeBase + drPx * 0.86f), 200f, 55f, true)
        arcTo(Rect(cx - drPx * 0.70f, domeBase - drPx * 0.62f, cx + drPx * 0.70f, domeBase + drPx * 0.78f), 255f, -55f, false)
        close()
    }
    val domeBrush: Brush = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.24f), 0.5f to color.copy(alpha = 0.07f), 1f to color.copy(alpha = 0.30f),
        center = Offset(cx - drPx * 0.30f, domeBase - drPx * 0.62f), radius = drPx * 1.45f
    )

    // энергетическая сфера: тёмная сердцевина (кисть статична), неон считается по времени и рисуется цветом
    val coreC = cam.p(0f, coreMy, 0f)
    val coreR = 0.34f * sc
    val coreDark: Brush = Brush.radialGradient(
        0f to Color(0xFF101C2E), 0.55f to Color(0xFF070D18), 1f to Color(0xFF02050A),
        center = Offset(-coreR * 0.22f, -coreR * 0.26f), radius = coreR * 1.2f
    )

    val sWide = Stroke(10f * u, cap = StrokeCap.Round)
    val sCopper = Stroke(3.6f * u, cap = StrokeCap.Round)
    val sNeon = Stroke(1.6f * u, cap = StrokeCap.Round)
    val sThin = Stroke(1.2f * u)
    val sRim = Stroke(1.6f * u)
    val sRimM = Stroke(2.6f * u)
    val sRimW = Stroke(7f * u)

    init {
        for (i in 0 until portN) {
            val a = CPI * (0.10f + 0.80f * i / (portN - 1))
            portX[i] = cx + cos(a) * rLowPx * 0.985f
            portY[i] = (yLowTop + yLowBot) * 0.5f + sin(a) * rLowPx * sq * 0.985f
            portW[i] = sin(a)
        }
    }
}

@Composable
internal fun CyberLanNodeView(
    scanning: Boolean,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF00FF9D),
    color2: Color = Color.Unspecified,
    baseHeight: Dp = 300.dp
) {
    val ext = animateFloatAsState(
        targetValue = if (scanning) 1f else 0f,
        animationSpec = tween(1100, easing = FastOutSlowInEasing),
        label = "cyberNodeWake"
    )
    val clock = frameSeconds()
    val c2 = if (color2 == Color.Unspecified) color else color2
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(baseHeight)
            .drawWithCache {
                val c = CyberNodeCache(1.dp.toPx(), size.width, size.height, color, c2)
                onDrawBehind { drawCyberNode(c, ext.value, clock.value, color, c2) }
            }
    )
}

/** Кольцо вокруг ядра: наклон beta вокруг X, вращение omega вокруг Y; mode 0 — за ядром, 1 — перед ядром. */
private fun DrawScope.nodeRing(c: CyberNodeCache, r: Float, beta: Float, omega: Float, col: Color, e: Float, mode: Int) {
    val sB = sin(beta)
    val cB = cos(beta)
    val sO = sin(omega)
    val cO = cos(omega)
    val p = c.arc.build(
        0f, c.coreMy, 0f,
        cO, 0f, sO,
        -cB * sO, -sB, cB * cO,
        r, 0f, CTAU, mode
    )
    drawPath(p, col.copy(alpha = 0.12f * (0.5f + 0.5f * e)), style = c.sWide)
    drawPath(p, (if (mode == 0) CopperDark else Copper).copy(alpha = 0.95f), style = c.sCopper)
    drawPath(p, lightenColor(col, 0.3f).copy(alpha = 0.55f + 0.45f * e), style = c.sNeon)
}

private fun DrawScope.drawCyberNode(c: CyberNodeCache, ext: Float, t: Float, color: Color, color2: Color) {
    val u = c.u
    val cx = c.cx
    val sq = c.sq
    val e = sm01(ext)
    val breath = 0.5f - 0.5f * cos(t / 4.0f * CTAU)
    val pulse = if (e > 0.5f) 0.55f + 0.45f * (0.5f + 0.5f * sin(t * 5f)) else 0.25f + 0.35f * breath

    // чёткое отражение и тонкий кант диска на полу (без размытого свечения)
    val base = lightenColor(color, 0.25f)
    drawOval(
        base.copy(alpha = 0.30f + 0.30f * e), Offset(cx - c.rLowPx * 1.06f, c.yLowBot - c.rLowPx * 1.06f * sq),
        Size(c.rLowPx * 2.12f, c.rLowPx * 2.12f * sq), style = c.sThin
    )
    drawArc(
        base.copy(alpha = 0.22f + 0.22f * e), 0f, 180f, false,
        Offset(cx - c.rLowPx * 0.98f, c.yLowBot + 3f * u - c.rLowPx * 0.98f * sq), Size(c.rLowPx * 1.96f, c.rLowPx * 1.96f * sq), style = c.sNeon
    )
    // расходящиеся 3D-кольца по полу при сканировании
    if (e > 0.01f) {
        for (k in 0..2) {
            val tt = fr(t / 2.6f + k / 3f)
            val rr = c.rLowPx * (1.00f + 0.85f * tt)
            val a = e * (1f - tt).pow(1.5f) * (tt * 6f).coerceAtMost(1f)
            if (a > 0.01f) {
                val col = mix(color, color2, tt)
                drawOval(col.copy(alpha = 0.10f * a), Offset(cx - rr, c.yLowBot - rr * sq), Size(rr * 2f, rr * 2f * sq), style = c.sWide)
                drawOval(lightenColor(col, 0.3f).copy(alpha = 0.75f * a), Offset(cx - rr, c.yLowBot - rr * sq), Size(rr * 2f, rr * 2f * sq), style = c.sThin)
            }
        }
    }

    // --- нижний ярус ---
    drawPath(c.lowSide, c.lowSideBrush)
    drawPath(c.lowSide, c.sideShade)
    // медный пояс и иллюминаторы
    drawArc(
        Copper.copy(alpha = 0.90f), 0f, 180f, false,
        Offset(cx - c.rLowPx, c.yLowTop - c.rLowPx * sq + (c.yLowBot - c.yLowTop) * 0.22f), Size(c.rLowPx * 2f, c.rLowPx * 2f * sq), style = c.sRim
    )
    for (i in 0 until c.portN) {
        val tw = 0.5f + 0.5f * sin(t * 2.6f + i * 1.9f)
        val a = 0.40f + 0.60f * tw * (0.5f + 0.5f * e)
        val pw = c.portW[i]
        translate(c.portX[i], c.portY[i]) {
            drawCircle(c.portGlow, radius = 7f * u, center = Offset.Zero, alpha = a * 0.55f)
            drawOval(Color(0xFF02060B), Offset(-3.4f * u * pw, -2.6f * u), Size(6.8f * u * pw, 5.2f * u))
            drawOval(mix(color, Color.White, 0.35f).copy(alpha = a), Offset(-2.4f * u * pw, -1.7f * u), Size(4.8f * u * pw, 3.4f * u))
        }
    }
    drawOval(c.lowTopBrush, Offset(cx - c.rLowPx, c.yLowTop - c.rLowPx * sq), Size(c.rLowPx * 2f, c.rLowPx * 2f * sq))
    drawOval(
        color.copy(alpha = 0.35f + 0.55f * e), Offset(cx - c.rLowPx * 0.93f, c.yLowTop - c.rLowPx * 0.93f * sq),
        Size(c.rLowPx * 1.86f, c.rLowPx * 1.86f * sq), style = c.sNeon
    )
    // бегущая огибающая дуга по краю нижнего яруса
    drawArc(
        lightenColor(color2, 0.4f).copy(alpha = 0.35f + 0.60f * e), (t * (70f + 110f * e)) % 360f, 52f, false,
        Offset(cx - c.rLowPx * 0.93f, c.yLowTop - c.rLowPx * 0.93f * sq), Size(c.rLowPx * 1.86f, c.rLowPx * 1.86f * sq), style = c.sCopper
    )

    // --- верхний ярус ---
    drawPath(c.upSide, c.upSideBrush)
    drawArc(
        Gold.copy(alpha = 0.85f), 0f, 180f, false,
        Offset(cx - c.rUpPx, c.yUpTop - c.rUpPx * sq + (c.yUpBot - c.yUpTop) * 0.30f), Size(c.rUpPx * 2f, c.rUpPx * 2f * sq), style = c.sRim
    )
    drawOval(c.upTopBrush, Offset(cx - c.rUpPx, c.yUpTop - c.rUpPx * sq), Size(c.rUpPx * 2f, c.rUpPx * 2f * sq))
    drawOval(
        color2.copy(alpha = 0.40f + 0.50f * e), Offset(cx - c.rUpPx * 0.90f, c.yUpTop - c.rUpPx * 0.90f * sq),
        Size(c.rUpPx * 1.80f, c.rUpPx * 1.80f * sq), style = c.sNeon
    )
    // световое пятно от ядра на крышке
    drawOval(
        color.copy(alpha = 0.10f + 0.26f * pulse), Offset(cx - c.drPx * 0.85f, c.yUpTop - c.drPx * 0.85f * sq),
        Size(c.drPx * 1.70f, c.drPx * 1.70f * sq)
    )

    // --- внутри купола: задние части колец, ядро, передние части колец ---
    val spin = 1f + 1.4f * e
    nodeRing(c, 0.42f, 1.22f, t * 0.9f * spin, color, e, 0)
    nodeRing(c, 0.54f, 0.35f, -t * 1.3f * spin, color2, e, 0)
    nodeRing(c, 0.66f, -0.70f, t * 0.6f * spin, color, e, 0)

    val core = c.coreC
    val bob = sin(t / 2.8f * CTAU) * u * 1.6f * (1f - e)
    // плавный зацикленный перелив неона: циан -> синий -> пурпурный -> изумруд (~8 с на цикл)
    val ph = fr(t * 0.12f)
    val n1 = neonColor(ph)
    val n2 = neonColor(fr(ph + 0.5f))
    val hi = mix(n1, Color.White, 0.55f)
    translate(core.x, core.y + bob) {
        val r = c.coreR
        // мягкое гало (ступени вместо кисти: цвет меняется каждый кадр, объектов не создаём)
        for (i in 0..3) {
            drawCircle(n1.copy(alpha = (0.05f + 0.11f * pulse) * (1f - 0.22f * i)), r * (1.30f + 0.42f * i), Offset.Zero)
        }
        // тёмная глянцевая сердцевина
        drawCircle(c.coreDark, radius = r, center = Offset.Zero)
        // внутреннее энергетическое ядро: пульсирует и переливается
        drawCircle(n2.copy(alpha = 0.16f + 0.20f * pulse), r * 0.50f, Offset.Zero)
        drawCircle(n1.copy(alpha = 0.40f + 0.35f * pulse), r * 0.26f, Offset.Zero)
        drawCircle(hi.copy(alpha = 0.70f + 0.30f * pulse), r * 0.11f, Offset.Zero)
        // неоновый ободок Френеля: от широкой мягкой полосы к тонкой яркой кромке
        drawCircle(n1.copy(alpha = 0.16f), r * 0.90f, Offset.Zero, style = c.sRimW)
        drawCircle(n1.copy(alpha = 0.40f), r * 0.95f, Offset.Zero, style = c.sRimM)
        drawCircle(mix(n1, Color.White, 0.25f).copy(alpha = 0.95f), r * 0.99f, Offset.Zero, style = c.sThin)
        // цветной рефлекс снизу (второй цвет перелива)
        drawArc(n2.copy(alpha = 0.55f), 20f, 140f, false, Offset(-r * 0.84f, -r * 0.84f), Size(r * 1.68f, r * 1.68f), style = c.sNeon)
        // вращающиеся меридианы на сфере: эллипс шириной |cos| даёт объёмное вращение
        for (k in 0..1) {
            val cw = abs(cos(t * (1.1f + 0.9f * e) + k * 1.4f))
            if (cw > 0.05f) {
                drawArc(
                    (if (k == 0) n1 else n2).copy(alpha = 0.22f + 0.40f * cw), 0f, 360f, false,
                    Offset(-r * cw, -r), Size(r * 2f * cw, r * 2f), style = c.sThin
                )
            }
        }
        drawOval((if (e > 0.5f) n2 else n1).copy(alpha = 0.30f), Offset(-r, -r * sq), Size(r * 2f, r * 2f * sq), style = c.sThin)
        // блик
        drawCircle(Color.White.copy(alpha = 0.40f + 0.25f * pulse), radius = r * 0.13f, center = Offset(-r * 0.34f, -r * 0.40f))
    }
    // искры вокруг ядра: цвета разнесены по фазе перелива
    for (k in 0..6) {
        val a = t * (0.8f + 0.2f * (k % 3)) * (1f + e) + k * 0.9f
        val rr = c.coreR * (1.6f + 0.25f * (k % 3))
        val sx = core.x + cos(a) * rr
        val sy = core.y + sin(a) * rr * 0.55f - c.coreR * 0.2f
        val sa = 0.40f + 0.50f * (0.5f + 0.5f * sin(t * 3f + k))
        val sc2 = neonColor(fr(ph + k * 0.14f))
        drawCircle(sc2.copy(alpha = 0.28f * sa), (3.6f + (k % 3)) * u, Offset(sx, sy))
        drawCircle(mix(sc2, Color.White, 0.6f).copy(alpha = sa), (1.3f + 0.4f * (k % 3)) * u, Offset(sx, sy))
    }
    nodeRing(c, 0.42f, 1.22f, t * 0.9f * spin, color, e, 1)
    nodeRing(c, 0.54f, 0.35f, -t * 1.3f * spin, color2, e, 1)
    nodeRing(c, 0.66f, -0.70f, t * 0.6f * spin, color, e, 1)

    // --- стеклянный купол поверх всего ---
    drawPath(c.domePath, c.domeBrush)
    drawPath(c.domeGloss, Color.White.copy(alpha = 0.22f))
    drawOval(
        color.copy(alpha = 0.55f + 0.35f * e), Offset(cx - c.drPx, c.domeBase - c.drPx * sq), Size(c.drPx * 2f, c.drPx * 2f * sq), style = c.sRim
    )
    drawPath(c.domePath, color.copy(alpha = 0.35f + 0.40f * e), style = c.sRim)
}
