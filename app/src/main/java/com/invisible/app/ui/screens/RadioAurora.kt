package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

private const val AU_TWO_PI = 6.2831855f

/** Сегментов в ленте по ободку глобуса. */
private const val AU_SEG = 72

/** Вихрей над горизонтом на главном экране и сегментов в каждом. */
private const val AU_RAYS = 7
private const val AU_RAY_SEG = 12

/**
 * Опорные цвета (цикл замкнут): голубой, фиолетовый, пурпурный, бирюзовый, синий.
 * Яркой зелени и жёлтого нет.
 */
private val AU_STOPS = intArrayOf(0x39F0FF, 0x9B7BFF, 0xFF5FCF, 0x2FE3D2, 0x4F8CFF)
private const val AU_PAL_N = 128
private val AU_PAL_R = FloatArray(AU_PAL_N)
private val AU_PAL_G = FloatArray(AU_PAL_N)
private val AU_PAL_B = FloatArray(AU_PAL_N)

/** Таблица палитры считается один раз: в кадре цвет берётся по индексу без аллокаций. */
private val AU_PAL_READY: Boolean = run {
    val k = AU_STOPS.size
    for (i in 0 until AU_PAL_N) {
        val pos = i.toFloat() / AU_PAL_N * k
        val a = pos.toInt() % k
        val b = (a + 1) % k
        var f = pos - pos.toInt()
        f = f * f * (3f - 2f * f)
        val ca = AU_STOPS[a]
        val cb = AU_STOPS[b]
        val ra = ((ca shr 16) and 0xFF) / 255f
        val ga = ((ca shr 8) and 0xFF) / 255f
        val ba = (ca and 0xFF) / 255f
        val rb = ((cb shr 16) and 0xFF) / 255f
        val gb = ((cb shr 8) and 0xFF) / 255f
        val bb = (cb and 0xFF) / 255f
        AU_PAL_R[i] = ra + (rb - ra) * f
        AU_PAL_G[i] = ga + (gb - ga) * f
        AU_PAL_B[i] = ba + (bb - ba) * f
    }
    true
}

private fun auPal(t: Float): Color {
    val pos = (t - floor(t)) * AU_PAL_N
    val i0 = pos.toInt() and (AU_PAL_N - 1)
    val i1 = (i0 + 1) and (AU_PAL_N - 1)
    val f = pos - floor(pos)
    return Color(
        AU_PAL_R[i0] + (AU_PAL_R[i1] - AU_PAL_R[i0]) * f,
        AU_PAL_G[i0] + (AU_PAL_G[i1] - AU_PAL_G[i0]) * f,
        AU_PAL_B[i0] + (AU_PAL_B[i1] - AU_PAL_B[i0]) * f,
        1f
    )
}

/**
 * Два плавных неоновых эффекта вместо мигания Земли:
 *  - [drawRim] (полный глобус): тонкая лента вдоль ободка, как северное сияние; яркие участки медленно плывут по кругу,
 *    цвет перетекает по палитре. Яркость Земли не меняется.
 *  - [drawSwirls] (главный экран): разноцветные вихри над горизонтом по центру. Музыка медленно меняет их яркость и размер
 *    (рост быстрее спада), без неё они живут тише и ниже.
 * Все таблицы заранее; в кадре нет аллокаций. Периоды делят 600 с, поэтому шов времени незаметен.
 */
class RadioAurora {

    private var time = 0f
    private var live = 0f
    private var loud = 0f
    private var grow = 0f

    private val cs = FloatArray(AU_SEG + 1)
    private val sn = FloatArray(AU_SEG + 1)
    private val rx = FloatArray(AU_SEG + 1)
    private val ry = FloatArray(AU_SEG + 1)

    init {
        for (i in 0..AU_SEG) {
            val a = AU_TWO_PI * i / AU_SEG
            cs[i] = cos(a)
            sn[i] = sin(a)
        }
    }

    /** [bass] 0..1 (0, если реакция на музыку выключена). */
    fun update(dt: Float, playing: Boolean, bass: Float) {
        time += dt
        if (time >= 600f) time -= 600f
        live += ((if (playing) 1f else 0f) - live) * (1f - exp(-dt / 0.8f))
        val b = bass.coerceIn(0f, 1f)
        loud += (b - loud) * (1f - exp(-dt / (if (b > loud) 0.40f else 1.3f)))
        grow += (b - grow) * (1f - exp(-dt / (if (b > grow) 0.50f else 1.1f)))
    }

    /** Лента по ободку. [alpha] 0..1 - степень включения полного глобуса. */
    fun drawRim(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float) {
        if (alpha <= 0.01f || rad < 8f) return
        val lw = 1f + 0.15f * loud
        val gain = (0.85f + 0.15f * loud) * alpha
        for (r in 0..1) {
            val base = rad * (1.012f + 0.028f * r)
            for (i in 0..AU_SEG) {
                val f = i.toFloat() / AU_SEG
                val wob = rad * 0.007f * sin(AU_TWO_PI * (5f * f + time / 15f + r * 0.3f))
                val rr = base + wob
                rx[i] = cx + cs[i] * rr
                ry[i] = cy + sn[i] * rr
            }
            for (i in 0 until AU_SEG) {
                val f = i.toFloat() / AU_SEG
                val w1 = 0.5f + 0.5f * sin(AU_TWO_PI * (2f * f - time / 12f + r * 0.37f))
                val w2 = 0.6f + 0.4f * sin(AU_TWO_PI * (3f * f + time / 20f))
                val b = 0.16f + 0.84f * w1 * w1 * w2
                val col = auPal(f + time / 60f + r * 0.2f)
                val a = b * gain * (if (r == 0) 1f else 0.5f)
                val s = Offset(rx[i], ry[i])
                val e = Offset(rx[i + 1], ry[i + 1])
                if (r == 0) {
                    ds.drawLine(color = col, start = s, end = e, strokeWidth = 8f * u * lw, cap = StrokeCap.Butt, alpha = 0.22f * a, blendMode = BlendMode.Plus)
                }
                ds.drawLine(color = col, start = s, end = e, strokeWidth = (if (r == 0) 1.9f else 1.2f) * u * lw, cap = StrokeCap.Butt, alpha = 0.9f * a)
            }
        }
    }

    /**
     * Вихри над верхним краем глобуса. [alpha] 0..1 - степень главного экрана, [topSpace] - свободная высота над глобусом
     * в пикселях (вихри не лезут под верхнюю панель).
     */
    fun drawSwirls(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float, topSpace: Float) {
        if (alpha <= 0.01f || rad < 8f || topSpace < 20f) return
        val vigor = 0.55f + 0.45f * live
        val sizeK = (0.80f + 0.45f * grow) * (0.70f + 0.30f * live)
        val gain = alpha * vigor * (0.85f + 0.15f * loud)
        for (i in 0 until AU_RAYS) {
            val f = (i + 0.5f) / AU_RAYS * 2f - 1f
            val dxr = f * rad * 0.62f
            val h = sqrt((rad * rad - dxr * dxr).coerceAtLeast(1f))
            val bx = cx + dxr
            val by = cy - h * 0.995f
            val nx0 = dxr / rad
            val ny0 = -h / rad
            val tx0 = -ny0
            val ty0 = nx0
            val per = 14f + 2f * (i % 3)
            val len0 = rad * (0.30f + 0.18f * (1f - kotlin.math.abs(f))) * (0.78f + 0.22f * sin(AU_TWO_PI * (time / per + i * 0.31f)))
            val len = minOf(len0 * sizeK, topSpace * 0.95f)
            var pxp = bx
            var pyp = by
            for (k in 1..AU_RAY_SEG) {
                val s = k.toFloat() / AU_RAY_SEG
                val sway = sin(AU_TWO_PI * (1.1f * s - time / 10f + i * 0.43f)) * 0.16f * len * s
                val curl = sin(AU_TWO_PI * (0.55f * s - time / 15f + i * 0.2f)) * 0.07f * len * s * s
                val off = sway + curl
                val x = bx + nx0 * len * s + tx0 * off
                val y = by + ny0 * len * s + ty0 * off
                val inv = 1f - s
                val a = inv * inv * (0.4f + 0.6f * minOf(1f, s * 5f)) * gain
                if (a > 0.01f) {
                    val col = auPal(i * 0.17f + time / 50f + 0.1f * s)
                    val ws = 1f - 0.55f * s
                    val s0 = Offset(pxp, pyp)
                    val e0 = Offset(x, y)
                    ds.drawLine(color = col, start = s0, end = e0, strokeWidth = 11f * u * ws * (0.9f + 0.3f * grow), cap = StrokeCap.Round, alpha = 0.20f * a, blendMode = BlendMode.Plus)
                    ds.drawLine(color = col, start = s0, end = e0, strokeWidth = 2.6f * u * ws, cap = StrokeCap.Round, alpha = 0.85f * a)
                }
                pxp = x
                pyp = y
            }
        }
    }
}
