package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.invisible.app.compass.EarthGlobe
import kotlin.math.cos
import kotlin.math.sin

/** Подпись выбранного места: рисуется всегда и с высшим приоритетом. */
internal class PlanetSelLabel(val text: String, val lat: Double, val lon: Double)

/**
 * Подписи городов и стран на глобусе «Планеты». Список вшит в приложение (assets/planet_places.tsv, около 1400 записей),
 * интернет не нужен. Что видно, зависит от приближения: страны на дальнем плане, затем столицы и крупные города,
 * при сильном приближении - остальные. Подписи, которые налезают друг на друга, пропускаются в порядке важности.
 */
internal class PlanetLabelLayer private constructor(private val entries: Array<Entry>, private val countryCount: Int) {

    class Entry(
        val short: String,
        val full: String,
        val ex: Float,
        val ey: Float,
        val ez: Float,
        val tier: Int
    )

    private val out = FloatArray(5)
    private val rects = FloatArray(RECTS * 4)
    private val hitName = arrayOfNulls<String>(RECTS)
    private val hitXY = FloatArray(RECTS * 2)
    private var hits = 0

    class CityHit(val name: String, val lat: Double, val lon: Double)

    private val cityXY = FloatArray(RECTS * 2)
    private val cityIdx = IntArray(RECTS)
    private var cityHits = 0

    /** Подписанный город под пальцем или null. */
    fun cityAt(x: Float, y: Float, u: Float): CityHit? {
        var best = -1
        var bestD = 28f * u * 28f * u
        for (i in 0 until cityHits) {
            // берём ближайшее из двух: точка города или начало его подписи
            val dx = cityXY[i * 2] - x
            val dy = cityXY[i * 2 + 1] - y
            val dx2 = dx + 26f * u
            val d = minOf(dx * dx + dy * dy, dx2 * dx2 + dy * dy)
            if (d < bestD) { bestD = d; best = cityIdx[i] }
        }
        if (best < 0) return null
        val e = entries[best]
        return CityHit(
            e.short,
            Math.toDegrees(kotlin.math.asin(e.ez.toDouble().coerceIn(-1.0, 1.0))),
            Math.toDegrees(kotlin.math.atan2(e.ey.toDouble(), e.ex.toDouble()))
        )
    }

    /** Название страны под пальцем или null. */
    fun countryAt(x: Float, y: Float, u: Float): String? {
        var best: String? = null
        var bestD = 28f * u * 28f * u
        for (i in 0 until hits) {
            val dx = hitXY[i * 2] - x
            val dy = hitXY[i * 2 + 1] - y
            if (dx * dx + dy * dy < bestD) { bestD = dx * dx + dy * dy; best = hitName[i] }
        }
        return best
    }
    private val wCity = HashMap<String, Float>(512)
    private val wCountry = HashMap<String, Float>(256)
    private val wSel = HashMap<String, Float>(8)

    private val cityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL) }
    private val countryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.08f
    }
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var paintU = -1f

    private fun ensurePaints(u: Float) {
        if (paintU == u) return
        paintU = u
        wCity.clear(); wCountry.clear(); wSel.clear()
        for (p in arrayOf(cityPaint, countryPaint, selPaint)) {
            p.setShadowLayer(3.5f * u, 0f, 1f * u, 0xF0000000.toInt())
        }
        cityPaint.textSize = 12f * u
        countryPaint.textSize = 11f * u
        selPaint.textSize = 14.5f * u
    }

    private fun width(p: Paint, s: String): Float {
        val m = if (p === selPaint) wSel else if (p === countryPaint) wCountry else wCity
        return m.getOrPut(s) { p.measureText(s) }
    }

    /**
     * [alpha] 0..1 - степень включения расширенного режима. [avoid] - пары x,y экранных точек (например, «моя точка»),
     * вокруг которых подписи не ставятся; [avoidN] - сколько пар заполнено.
     */
    fun draw(
        ds: DrawScope, earth: EarthGlobe, cx: Float, cy: Float, u: Float, alpha: Float,
        sel: PlanetSelLabel?, avoid: FloatArray, avoidN: Int, all: Boolean,
        countriesOnly: Boolean = false
    ) {
        hits = 0
        cityHits = 0
        if (alpha <= 0.02f || earth.projectedRadius < 40f) return
        ensurePaints(u)
        val zoom = earth.userZoom
        val canvas = ds.drawContext.canvas.nativeCanvas
        val w = ds.size.width
        val h = ds.size.height
        var n = 0

        // точки, которые нельзя закрывать
        for (i in 0 until avoidN) {
            val ax = avoid[i * 2]
            val ay = avoid[i * 2 + 1]
            n = addRect(n, ax - 14f * u, ay - 14f * u, ax + 14f * u, ay + 14f * u)
        }

        // выбранное место: всегда, поверх всего
        if (sel != null) {
            val (ex, ey, ez) = unit(sel.lat, sel.lon)
            earth.project(ex, ey, ez, cx, cy, out)
            if (out[2] > 0.04f) {
                val x = out[0]
                val y = out[1]
                val tw = width(selPaint, sel.text)
                val left = (x - tw / 2f).coerceIn(6f * u, (w - tw - 6f * u).coerceAtLeast(6f * u))
                val ty = y - 22f * u
                selPaint.color = 0xFFFFC857.toInt()
                selPaint.alpha = (255 * alpha).toInt()
                canvas.drawText(sel.text, left, ty, selPaint)
                n = addRect(n, left - 4f * u, ty - 16f * u, left + tw + 4f * u, ty + 6f * u)
            }
        }

        if (!all) return // подписи выключены: остаётся только выбранное место

        // страны: только на дальнем плане, плавно гаснут при приближении
        countryPaint.textSize = 11f * u
        wCountry.clear()
        val countryA = alpha
        if (countryA > 0.02f) {
            for (i in 0 until countryCount) {
                if (n >= MAX_LABELS) break
                val e = entries[i]
                earth.project(e.ex, e.ey, e.ez, cx, cy, out)
                val depth = out[2]
                if (depth < 0.25f) continue
                val x = out[0]
                val y = out[1]
                val tw = width(countryPaint, e.short)
                if (x - tw / 2f < 4f * u || x + tw / 2f > w - 4f * u || y < 20f * u || y > h - 20f * u) continue
                val l = x - tw / 2f
                val t = y - 10f * u
                val r = x + tw / 2f
                val b = y + 5f * u
                val busy = hit(n, l, t, r, b)
                if (busy) continue
                if (hits < RECTS) { hitName[hits] = e.short; hitXY[hits * 2] = x; hitXY[hits * 2 + 1] = y; hits++ }
                n = addRect(n, l, t, r, b)
                val fade = ((depth - 0.15f) / 0.25f).coerceIn(0f, 1f)
                countryPaint.color = 0xFF9FEFFF.toInt()
                countryPaint.alpha = (200 * countryA * fade).toInt()
                canvas.drawText(e.short, x, y + 3f * u, countryPaint)
            }
        }

        // города: ярусы по приближению; список уже отсортирован по важности
        if (countriesOnly) return
        val withCountry = zoom >= COUNTRY_IN_LABEL_ZOOM
        var maxTier = 0
        for (t in 1..4) if (zoom >= TIER_ZOOM[t - 1]) maxTier = t
        if (maxTier == 0) return
        for (i in countryCount until entries.size) {
            if (n >= RECTS) break
            val e = entries[i]
            if (e.tier > maxTier) break
            val fadeIn = ((zoom - TIER_ZOOM[e.tier - 1]) / 0.5f).coerceIn(0f, 1f)
            earth.project(e.ex, e.ey, e.ez, cx, cy, out)
            val depth = out[2]
            if (depth < 0.12f) continue
            val x = out[0]
            val y = out[1]
            if (x < -20f * u || x > w + 20f * u || y < -20f * u || y > h + 20f * u) continue
            val text = if (withCountry) e.full else e.short
            val tw = width(cityPaint, text)
            val l = x + 6f * u
            val t = y - 9f * u
            val r = l + tw
            val b = y + 6f * u
            if (r > w - 2f * u) continue
            if (hit(n, l - 8f * u, t, r, b)) continue
            n = addRect(n, l - 8f * u, t, r, b)
            if (cityHits < RECTS) { cityIdx[cityHits] = i; cityXY[cityHits * 2] = x; cityXY[cityHits * 2 + 1] = y; cityHits++ }
            val fade = ((depth - 0.12f) / 0.2f).coerceIn(0f, 1f) * fadeIn * alpha
            dotPaint.color = 0xFFFFFFFF.toInt()
            dotPaint.alpha = (230 * fade).toInt()
            canvas.drawCircle(x, y, 2.2f * u, dotPaint)
            cityPaint.color = 0xFFFFFFFF.toInt()
            cityPaint.alpha = (235 * fade).toInt()
            canvas.drawText(text, l, y + 4f * u, cityPaint)
        }
    }

    private fun addRect(n: Int, l: Float, t: Float, r: Float, b: Float): Int {
        if (n >= RECTS) return n
        val k = n * 4
        rects[k] = l; rects[k + 1] = t; rects[k + 2] = r; rects[k + 3] = b
        return n + 1
    }

    private fun hit(n: Int, l: Float, t: Float, r: Float, b: Float): Boolean {
        for (i in 0 until n) {
            val k = i * 4
            if (l < rects[k + 2] && r > rects[k] && t < rects[k + 3] && b > rects[k + 1]) return true
        }
        return false
    }

    companion object {
        private const val MAX_LABELS = 34
        private const val RECTS = 240
        private const val COUNTRY_FADE_END = 2.8f
        private const val COUNTRY_IN_LABEL_ZOOM = 2.2f
        private val TIER_ZOOM = floatArrayOf(1.0f, 2.2f, 3.5f, 5.5f)

        private fun unit(lat: Double, lon: Double): Triple<Float, Float, Float> {
            val la = Math.toRadians(lat)
            val lo = Math.toRadians(lon)
            return Triple((cos(la) * cos(lo)).toFloat(), (cos(la) * sin(lo)).toFloat(), sin(la).toFloat())
        }

        /** Читает assets/planet_places.tsv: страны (C) идут первыми, затем города по ярусу и населению. */
        fun load(context: Context): PlanetLabelLayer? = runCatching {
            val list = ArrayList<Entry>(1500)
            var countries = 0
            context.assets.open("planet_places.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val p = line.split('\t')
                    if (p.size < 6) continue
                    val lat = p[3].toDoubleOrNull() ?: continue
                    val lon = p[4].toDoubleOrNull() ?: continue
                    val (x, y, z) = unit(lat, lon)
                    val isCountry = p[0] == "C"
                    val name = p[1]
                    val full = if (isCountry || p[2].isBlank()) name else "$name (${p[2]})"
                    list.add(Entry(name, full, x, y, z, if (isCountry) 0 else (p[5].toIntOrNull() ?: 4).coerceIn(1, 4)))
                    if (isCountry) countries++
                }
            }
            if (list.isEmpty()) null else PlanetLabelLayer(list.toTypedArray(), countries)
        }.getOrNull()
    }
}
