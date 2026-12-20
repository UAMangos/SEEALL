package com.invisible.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.compass.EarthGlobe
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

private val RcCyan = Color(0xFF39F0FF)
private val RcPink = Color(0xFFFF4FD8)
private val RcTeal = Color(0xFF2FE3D2)
private val RcWhite = Color(0xFFEFFFFF)
private val RcAmber = Color(0xFFFFB347)
private val RcViolet = Color(0xFFA78BFF)

/** Сколько вышек рисует слой страны: активная станция + 2 других (или 3 топ, если активная из другой страны). */
const val RC_MAX = 3

/** Через сколько секунд без касаний и смены станции COUNTRY сам возвращается в FOCUS. */
const val RC_IDLE_S = 10f

private const val RC_LABEL_W_DP = 118f
private const val RC_LABEL_H_DP = 24f
private const val RC_LABEL_OFF_DP = 18f
private const val RC_TOWER_DP = 34f
private const val RC_EARTH_KM = 6371.0

/** Неоновый цвет вышки и подписи по номеру (циан, розовый, фиолетовый, бирюзовый, янтарь; яркой зелени нет). */
internal fun rcNeon(i: Int): Color = when (i % 5) {
    0 -> RcCyan
    1 -> RcPink
    2 -> RcViolet
    3 -> RcTeal
    else -> RcAmber
}

/** Светлая версия неонового цвета для жилы мачты: оттенок сохраняется (раньше всё било в белый и сливалось в «кашу»). */
private fun rcLight(c: Color): Color = Color(c.red * 0.55f + 0.45f, c.green * 0.55f + 0.45f, c.blue * 0.55f + 0.45f, 1f)

/** Приближение для страны: крупные страны видны целиком (около 1.8x), маленькие приближаются до потолка. */
fun rcZoomFor(radiusKm: Double): Float {
    val ang = sin((radiusKm / RC_EARTH_KM).coerceIn(0.005, 1.2))
    return (0.16 / ang).toFloat().coerceIn(1.8f, 3.2f)
}

/**
 * Режим COUNTRY: неоновые вышки до 3 станций выбранной страны и пул подписей.
 * Все массивы создаются один раз; в кадре (update, draw, labelX/labelY/labelAlpha, hitTower) нет аллокаций.
 * Позиция вышки = [mapLatLon] станции, то же место, где слой сигнала ставит антенну активной станции.
 */
class RadioCountryLayer {

    private var n = 0
    private val stations = arrayOfNulls<RadioStation>(RC_MAX)
    private val codes = Array(RC_MAX) { "" }
    private val ex = FloatArray(RC_MAX)
    private val ey = FloatArray(RC_MAX)
    private val ez = FloatArray(RC_MAX)

    // экранные данные последнего кадра
    private val lx = FloatArray(RC_MAX)
    private val ly = FloatArray(RC_MAX)
    private val la = FloatArray(RC_MAX)
    private val hx = FloatArray(RC_MAX)
    private val hy = FloatArray(RC_MAX)
    private val ha = FloatArray(RC_MAX)
    private val order = IntArray(RC_MAX)
    private val placed = IntArray(RC_MAX)
    private val tipX = FloatArray(RC_MAX)
    private val tipY = FloatArray(RC_MAX)
    private val side = FloatArray(RC_MAX)
    private val lw = FloatArray(RC_MAX)
    private val nameLen = IntArray(RC_MAX)
    private val ox = FloatArray(RC_MAX)
    private val oy = FloatArray(RC_MAX)

    private var activeIdx = -1
    private var activeId: String? = null
    private var amt = 0f
    private var idleS = 0f
    private var t = 0f
    private val tmp = FloatArray(5)

    private var strokeU = 0f
    private var ringStroke = Stroke(1.5f)
    private var leadStroke = Stroke(1f)

    /**
     * Список страны (до [RC_MAX]); возвращает подписи в том же порядке, что и вышки.
     * [fallbackCode] - код страны для флага у станции без собственного countryCode. Вызывать вне кадра.
     */
    fun setStations(list: List<RadioStation>, currentId: String?, fallbackCode: String = ""): List<String> {
        val names = ArrayList<String>(RC_MAX)
        // 1) кандидаты: точка станции (как у слоя сигнала: далёкие от своей страны координаты - в центр страны)
        var k = 0
        for (s in list) {
            if (k >= RC_MAX) break
            val p = s.mapLatLon() ?: continue
            var la0 = p.first.toDouble()
            var lo0 = p.second.toDouble()
            val sc = s.countryCode.trim().uppercase(java.util.Locale.ROOT)
            if (sc.length == 2) {
                val c = RadioBrowserApi.centerOf(sc)
                if (c != null && RadioBrowserApi.distanceKm(la0, lo0, c.lat, c.lon) > RadioBrowserApi.radiusKmOf(sc) * 2.2 + 120.0) {
                    la0 = c.lat
                    lo0 = c.lon
                }
            }
            pLat[k] = la0
            pLon[k] = lo0
            stations[k] = s
            codes[k] = s.countryCode.ifBlank { fallbackCode }
            val label = (radioFlag(codes[k]) + " " + radioTruncate(s.name.trim(), 18)).trim()
            nameLen[k] = label.length
            names.add(label)
            k++
        }
        for (i in k until RC_MAX) {
            stations[i] = null
            codes[i] = ""
        }
        n = k
        // 2) разводим вышки: станции одной страны часто стоят в одной точке (столица или центр страны) и сливались в кашу.
        // Активную не двигаем (её вышку рисует слой сигнала в той же точке), остальных раздвигаем по кругу.
        val rKm = RadioBrowserApi.radiusKmOf(fallbackCode.ifBlank { stations[0]?.countryCode.orEmpty() })
        val minSep = (rKm * 0.22).coerceIn(45.0, 350.0)
        sepKm = minSep
        val done = BooleanArray(RC_MAX)
        fun place(i: Int) {
            val baseLa = pLat[i]
            val baseLo = pLon[i]
            var la1 = baseLa
            var lo1 = baseLo
            var attempt = 0
            while (attempt < 14 && tooClose(la1, lo1, done, i)) {
                val ang = (attempt + i * 2) * 2.399963
                val dist = minSep * (1.0 + 0.55 * (attempt / 3))
                val dLat = dist * cos(ang) / 111.0
                val dLon = dist * kotlin.math.sin(ang) / (111.0 * cos(Math.toRadians(baseLa)).coerceAtLeast(0.25))
                la1 = (baseLa + dLat).coerceIn(-80.0, 80.0)
                lo1 = baseLo + dLon
                attempt++
            }
            pLat[i] = la1
            pLon[i] = lo1
            done[i] = true
        }
        for (i in 0 until n) if (stations[i]?.id == currentId) place(i)
        for (i in 0 until n) if (!done[i]) place(i)
        for (i in 0 until n) {
            val la0 = (pLat[i] * 0.017453292519943295).toFloat()
            val lo0 = (pLon[i] * 0.017453292519943295).toFloat()
            ex[i] = cos(la0) * cos(lo0)
            ey[i] = cos(la0) * kotlin.math.sin(lo0)
            ez[i] = kotlin.math.sin(la0)
        }
        for (i in 0 until RC_MAX) {
            la[i] = 0f
            ha[i] = 0f
        }
        setActive(currentId)
        touch()
        return names
    }

    private val pLat = DoubleArray(RC_MAX)
    private val pLon = DoubleArray(RC_MAX)

    /** Есть ли уже размещённая вышка ближе [minSepKm] к точке (используется только в setStations, не в кадре). */
    private var sepKm = 60.0
    private fun tooClose(la1: Double, lo1: Double, done: BooleanArray, self: Int): Boolean {
        for (j in 0 until n) {
            if (j == self || !done[j]) continue
            if (RadioBrowserApi.distanceKm(la1, lo1, pLat[j], pLon[j]) < sepKm) return true
        }
        return false
    }

    /** Очистка списка: в HOME вышки страны не рисуются. */
    fun clearStations() {
        for (i in 0 until RC_MAX) {
            stations[i] = null
            codes[i] = ""
            la[i] = 0f
            ha[i] = 0f
        }
        n = 0
        activeIdx = -1
    }

    /** Активная станция: её вышку рисует слой сигнала, здесь только пульсирующее кольцо. */
    fun setActive(id: String?) {
        activeId = id
        var f = -1
        if (id != null) {
            for (i in 0 until n) {
                if (stations[i]?.id == id) {
                    f = i
                    break
                }
            }
        }
        activeIdx = f
    }

    /** Касание экрана или смена станции: таймер автовозврата начинается заново. */
    fun touch() {
        idleS = 0f
    }

    /**
     * Шаг за кадр. [inCountry] - включён ли таймер автовозврата (только режим COUNTRY);
     * [visible] - показывать ли слой (COUNTRY или мягкий слой топ-станций страны вещания в FOCUS).
     * true один раз, когда в COUNTRY прошло [RC_IDLE_S] секунд бездействия.
     */
    fun update(dt: Float, inCountry: Boolean, visible: Boolean = inCountry): Boolean {
        t += dt
        amt += ((if (visible) 1f else 0f) - amt) * (1f - exp(-dt / 0.35f))
        if (amt < 0.002f && !visible) amt = 0f
        if (!inCountry) {
            idleS = 0f
            return false
        }
        idleS += dt
        if (idleS >= RC_IDLE_S) {
            idleS = 0f
            return true
        }
        return false
    }

    fun stationAt(i: Int): RadioStation? = if (i in 0 until n) stations[i] else null

    fun labelX(i: Int): Float = lx[i]
    fun labelY(i: Int): Float = ly[i]
    fun labelAlpha(i: Int): Float = la[i]

    /** +1: подпись растёт вправо от точки привязки, -1: влево (её край стоит у конца линии к вышке). */
    fun labelSide(i: Int): Float = side[i]

    private fun ensureStroke(u: Float) {
        if (strokeU == u) return
        strokeU = u
        ringStroke = Stroke(1.6f * u)
        leadStroke = Stroke(1.1f * u, cap = StrokeCap.Round)
    }

    /** Рисовать после [EarthGlobe.drawGlobe] и до слоя сигнала. */
    fun draw(ds: DrawScope, earth: EarthGlobe, cx: Float, cy: Float, u: Float) {
        for (i in 0 until RC_MAX) {
            la[i] = 0f
            ha[i] = 0f
        }
        if (n == 0 || amt < 0.01f || earth.projectedRadius < 8f) return
        ensureStroke(u)
        val o = tmp
        val w = ds.size.width
        val hgt = ds.size.height
        val h = RC_TOWER_DP * u
        for (i in 0 until n) {
            earth.project(ex[i], ey[i], ez[i], cx, cy, o)
            val vz = o[2]
            val a = ((vz - 0.12f) * 3f).coerceIn(0f, 1f) * amt
            if (a <= 0.01f) continue
            val bx = o[0]
            val by = o[1]
            if (bx < -40f || bx > w + 40f || by < -40f || by > hgt + 40f) continue
            val tx = bx + o[3] * h * 0.6f
            val ty = by - (o[4] * 0.6f + 0.55f * vz + 0.25f) * h
            val base = Offset(bx, by)
            val tip = Offset(tx, ty)
            val col = rcNeon(i)
            val pulse = 0.5f + 0.5f * sin(t * 2.4f + i * 1.7f)

            hx[i] = (bx + tx) * 0.5f
            hy[i] = (by + ty) * 0.5f
            ha[i] = a

            if (i == activeIdx) {
                // кольцо вокруг активной вышки (сама антенна рисуется слоем сигнала); подпись и линия - как у остальных
                for (r in 0..1) {
                    val ph = (t * 0.8f + r * 0.5f) % 1f
                    val k = 1f - ph
                    ds.drawCircle(RcPink.copy(alpha = 0.85f * k * k * a), (8f + 24f * ph) * u, base, style = ringStroke)
                }
                tipX[i] = bx
                tipY[i] = by - 10f * u
                la[i] = a
                continue
            }

            // основание
            ds.drawCircle(col.copy(alpha = 0.20f * a), 18f * u, base)
            ds.drawCircle(col.copy(alpha = 0.85f * a), 4.2f * u, base)
            // мачта: широкое свечение и тонкая яркая жила
            ds.drawLine(col.copy(alpha = 0.35f * a), base, tip, 8f * u, StrokeCap.Round)
            ds.drawLine(rcLight(col).copy(alpha = 0.95f * a), base, tip, 2.2f * u, StrokeCap.Round)
            // перекладины
            val dx = tx - bx
            val dy = ty - by
            val inv = 1f / (kotlin.math.sqrt(dx * dx + dy * dy) + 0.001f)
            val px = -dy * inv
            val py = dx * inv
            crossbar(ds, col, bx + dx * 0.55f, by + dy * 0.55f, px, py, 5.0f * u, a)
            crossbar(ds, col, bx + dx * 0.78f, by + dy * 0.78f, px, py, 3.2f * u, a)
            // верхушка
            ds.drawCircle(col.copy(alpha = 0.18f * a), (15f + 6f * pulse) * u, tip)
            ds.drawCircle(col.copy(alpha = 0.40f * a), (9f + 3f * pulse) * u, tip)
            ds.drawCircle(col.copy(alpha = 0.95f * a), 5.4f * u, tip)
            ds.drawCircle(RcWhite.copy(alpha = a), 1.8f * u, tip)

            // флаг страны у основания вышки
            val fc = codes[i]
            if (fc.isNotBlank()) RadioFlagBadge.draw(ds, bx + 10f * u, by + 7f * u, u, fc, 8f, a, col)

            tipX[i] = tx
            tipY[i] = ty
            la[i] = a
        }
        placeLabels(u, w, hgt, cx)
        // у каждой подписи своя тонкая линия к вышке
        for (i in 0 until n) {
            if (la[i] <= 0.01f) continue
            val col = rcNeon(i)
            val ex2 = lx[i]
            val ey2 = ly[i] - RC_LABEL_H_DP * u * 0.5f
            ds.drawLine(col.copy(alpha = 0.55f * la[i]), Offset(tipX[i], tipY[i]), Offset(ex2, ey2), leadStroke.width, StrokeCap.Round)
            ds.drawCircle(col.copy(alpha = 0.9f * la[i]), 1.8f * u, Offset(ex2, ey2))
        }
    }

    private fun crossbar(ds: DrawScope, col: Color, mx: Float, my: Float, px: Float, py: Float, half: Float, a: Float) {
        ds.drawLine(
            color = col.copy(alpha = 0.85f * a),
            start = Offset(mx - px * half, my - py * half),
            end = Offset(mx + px * half, my + py * half),
            strokeWidth = half * 0.3f,
            cap = StrokeCap.Round
        )
    }

    /**
     * Раскладка подписей без пересечений: подпись стоит сбоку от своей вышки (к внешнему краю экрана), её край - у конца
     * тонкой линии к вышке. Подписи сортируются по Y; если две пересекаются по горизонтали и вертикали, нижняя уходит вниз.
     * Подписи вышек за горизонтом не получают прозрачности (la = 0) и не раскладываются.
     */
    private fun placeLabels(u: Float, w: Float, screenH: Float, cx: Float) {
        val hh = RC_LABEL_H_DP * u
        val off = RC_LABEL_OFF_DP * u
        val minY = 118f * u
        val maxY = screenH - 10f * u
        var m = 0
        for (i in 0 until n) {
            if (la[i] <= 0.01f) continue
            val sd = if (tipX[i] < cx) -1f else 1f
            side[i] = sd
            lw[i] = minOf(RC_LABEL_W_DP, 14f + 6.4f * nameLen[i]) * u
            var ax = tipX[i] + sd * off
            // подпись целиком на экране
            if (sd > 0f && ax + lw[i] > w - 6f * u) ax = w - 6f * u - lw[i]
            if (sd < 0f && ax - lw[i] < 6f * u) ax = 6f * u + lw[i]
            lx[i] = ax
            ly[i] = (tipY[i] - 6f * u).coerceIn(minY, maxY)
            // порядок по Y (вставкой, без аллокаций)
            var j = m
            while (j > 0 && ly[order[j - 1]] > ly[i]) {
                order[j] = order[j - 1]
                j--
            }
            order[j] = i
            m++
        }
        var pc = 0
        for (a in 0 until m) {
            val ia = order[a]
            val l0 = if (side[ia] > 0f) lx[ia] else lx[ia] - lw[ia]
            val r0 = l0 + lw[ia]
            var needY = ly[ia]
            for (b in 0 until pc) {
                val ib = placed[b]
                val l1 = if (side[ib] > 0f) lx[ib] else lx[ib] - lw[ib]
                val r1 = l1 + lw[ib]
                if (l0 < r1 + 4f * u && r0 > l1 - 4f * u) {
                    val below = ly[ib] + hh + 4f * u
                    if (below > needY) needY = below
                }
            }
            ly[ia] = needY.coerceAtMost(screenH - 4f * u)
            placed[pc++] = ia
        }
    }

    /** Номер вышки под пальцем (сама вышка или её подпись) либо -1. Активную станцию тоже можно тапнуть. */
    fun hitTower(x: Float, y: Float, u: Float): Int {
        if (n == 0 || amt < 0.3f) return -1
        var best = -1
        var bd = (30f * u) * (30f * u)
        for (i in 0 until n) {
            if (ha[i] < 0.25f) continue
            val dx = x - hx[i]
            val dy = y - hy[i]
            val d = dx * dx + dy * dy
            if (d < bd) {
                bd = d
                best = i
            }
        }
        if (best >= 0) return best
        for (i in 0 until n) {
            if (la[i] < 0.25f) continue
            val l0 = if (side[i] > 0f) lx[i] else lx[i] - lw[i]
            if (x >= l0 - 4f * u && x <= l0 + lw[i] + 4f * u && y <= ly[i] + 4f * u && y >= ly[i] - RC_LABEL_H_DP * u) return i
        }
        return -1
    }
}

/**
 * Пул из [RC_MAX] подписей. Текст меняется только при смене списка страны; позиция и прозрачность
 * берутся в graphicsLayer каждый кадр из [layer] (без рекомпозиции).
 */
@Composable
fun RadioCountryLabels(names: List<String>, layer: RadioCountryLayer, tick: LongState) {
    Box(Modifier.fillMaxSize()) {
        for (i in 0 until RC_MAX) {
            val text = if (i < names.size) names[i] else ""
            val col = rcNeon(i)
            Text(
                text = text,
                color = RcWhite,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                style = TextStyle(shadow = Shadow(color = col, blurRadius = 10f)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .widthIn(max = RC_LABEL_W_DP.dp)
                    .graphicsLayer {
                        @Suppress("UNUSED_VARIABLE")
                        val tk = tick.longValue
                        alpha = if (text.isEmpty()) 0f else layer.labelAlpha(i)
                        // край подписи стоит у конца линии к вышке; сама подпись растёт наружу
                        translationX = if (layer.labelSide(i) > 0f) layer.labelX(i) else layer.labelX(i) - size.width
                        translationY = layer.labelY(i) - size.height
                    }
                    .background(col.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
