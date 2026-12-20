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
private val RcLime = Color(0xFFB6FF3C)
private val RcWhite = Color(0xFFEFFFFF)
private val RcAmber = Color(0xFFFFB347)
private val RcViolet = Color(0xFFA78BFF)

/** Сколько вышек рисует слой страны: активная станция + 2 других (или 3 топ, если активная из другой страны). */
const val RC_MAX = 3

/** Через сколько секунд без касаний и смены станции COUNTRY сам возвращается в FOCUS. */
const val RC_IDLE_S = 10f

private const val RC_LABEL_W_DP = 112f
private const val RC_LABEL_GAP_DP = 17f
private const val RC_TOWER_DP = 52f
private const val RC_EARTH_KM = 6371.0

/** Неоновый цвет вышки и подписи по номеру (циан, розовый, лайм). */
internal fun rcNeon(i: Int): Color = when (i % 5) {
    0 -> RcCyan
    1 -> RcPink
    2 -> RcLime
    3 -> RcAmber
    else -> RcViolet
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

    private var activeIdx = -1
    private var activeId: String? = null
    private var amt = 0f
    private var idleS = 0f
    private var t = 0f
    private val tmp = FloatArray(5)

    private var strokeU = 0f
    private var ringStroke = Stroke(1.5f)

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
            names.add(radioTruncate(s.name.trim(), 24))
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

    private fun ensureStroke(u: Float) {
        if (strokeU == u) return
        strokeU = u
        ringStroke = Stroke(1.6f * u)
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
            val pulse = 0.5f + 0.5f * sin(t * 1.3f + i * 1.7f)

            hx[i] = (bx + tx) * 0.5f
            hy[i] = (by + ty) * 0.5f
            ha[i] = a

            if (i == activeIdx) {
                // кольцо вокруг активной вышки (сама антенна рисуется слоем сигнала)
                for (r in 0..1) {
                    val ph = (t * 0.30f + r * 0.5f) % 1f
                    val k = 1f - ph
                    val rise = minOf(1f, ph * 4f)
                    ds.drawCircle(RcPink.copy(alpha = 0.85f * k * k * a * rise * rise * (3f - 2f * rise)), (10f + 36f * ph) * u, base, style = ringStroke)
                }
                continue
            }

            // основание
            ds.drawCircle(col.copy(alpha = 0.22f * a), 26f * u, base)
            ds.drawCircle(col.copy(alpha = 0.90f * a), 6f * u, base)
            // мачта: широкое свечение и тонкая яркая жила
            ds.drawLine(col.copy(alpha = 0.38f * a), base, tip, 13f * u, StrokeCap.Round)
            ds.drawLine(rcLight(col).copy(alpha = 0.98f * a), base, tip, 3.6f * u, StrokeCap.Round)
            // перекладины
            val dx = tx - bx
            val dy = ty - by
            val inv = 1f / (kotlin.math.sqrt(dx * dx + dy * dy) + 0.001f)
            val px = -dy * inv
            val py = dx * inv
            crossbar(ds, col, bx + dx * 0.55f, by + dy * 0.55f, px, py, 7.5f * u, a)
            crossbar(ds, col, bx + dx * 0.78f, by + dy * 0.78f, px, py, 5.0f * u, a)
            // верхушка
            ds.drawCircle(col.copy(alpha = 0.18f * a), (23f + 8f * pulse) * u, tip)
            ds.drawCircle(col.copy(alpha = 0.40f * a), (14f + 4f * pulse) * u, tip)
            ds.drawCircle(col.copy(alpha = 0.95f * a), 8f * u, tip)
            ds.drawCircle(RcWhite.copy(alpha = a), 2.8f * u, tip)

            // флаг страны у основания вышки
            val fc = codes[i]
            if (fc.isNotBlank()) RadioFlagBadge.draw(ds, bx + 13f * u, by + 9f * u, u, fc, 10f, a, col)

            // место подписи: над верхушкой
            lx[i] = tx
            ly[i] = ty - 9f * u
            la[i] = a
        }
        declutter(u, hgt)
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
     * Простое расталкивание подписей: видимые подписи сортируются по Y (сверху вниз), перекрывшаяся
     * по горизонтали сдвигается вниз под уже размещённую. Если сдвиг получается слишком большим
     * (подпись «уезжает» от своей вышки) или выходит за нижний край экрана — подпись скрывается.
     */
    private fun declutter(u: Float, screenH: Float) {
        var m = 0
        for (i in 0 until n) {
            if (la[i] <= 0.01f) continue
            var j = m
            while (j > 0 && ly[order[j - 1]] > ly[i]) {
                order[j] = order[j - 1]
                j--
            }
            order[j] = i
            m++
        }
        val gap = RC_LABEL_GAP_DP * u
        val wd = RC_LABEL_W_DP * u * 0.9f
        val maxShift = gap * 2.2f
        var pc = 0
        for (a in 0 until m) {
            val ia = order[a]
            val baseY = ly[ia]
            var needY = baseY
            for (b in 0 until pc) {
                val ib = placed[b]
                if (abs(lx[ia] - lx[ib]) < wd) {
                    val below = ly[ib] + gap
                    if (below > needY) needY = below
                }
            }
            if (needY - baseY > maxShift || needY > screenH - 4f * u) {
                // не помещается рядом со своей вышкой — скрываем подпись (сама вышка остаётся и нажимается)
                la[ia] = 0f
                continue
            }
            ly[ia] = needY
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
        val halfW = RC_LABEL_W_DP * u * 0.3f
        for (i in 0 until n) {
            if (la[i] < 0.25f) continue
            if (abs(x - lx[i]) <= halfW && y <= ly[i] + 4f * u && y >= ly[i] - 20f * u) return i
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
                    .widthIn(max = (RC_LABEL_W_DP + 12f).dp)
                    .graphicsLayer {
                        @Suppress("UNUSED_VARIABLE")
                        val tk = tick.longValue
                        alpha = if (text.isEmpty()) 0f else layer.labelAlpha(i)
                        translationX = layer.labelX(i) - size.width * 0.5f
                        translationY = layer.labelY(i) - size.height
                    }
                    .background(col.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
