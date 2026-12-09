package com.invisible.app.data.system

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Оценка положения вышки по замерам телефона, без OpenCellID.
 *
 * Идея: пока вы идёте, на каждой GPS-точке записывается расстояние до вышки по Timing Advance
 * (точность около ±78 м у LTE). Три и больше точек, не лежащих на одной линии, дают пересечение кругов,
 * то есть примерное положение вышки. Чем больше пройдено, тем точнее. На одном месте направление не найти.
 */
class TowerLocator {

    private class Sample(val x: Double, val y: Double, val d: Double)

    /** Результат: азимут (по истинному северу) и расстояние от последней точки, погрешность в метрах. */
    class Estimate(
        val bearingDeg: Float,
        val distanceM: Double,
        val errorM: Double,
        /** Полуширина сектора неопределённости, градусы. */
        val spreadDeg: Float,
        val samples: Int
    )

    private val lats = ArrayList<Double>()
    private val lons = ArrayList<Double>()
    private val dists = ArrayList<Double>()
    private var cellKey = ""

    val count: Int get() = lats.size

    /** Новая сота — замеры старой вышки не годятся. */
    fun resetFor(key: String) {
        if (key != cellKey) {
            cellKey = key
            lats.clear(); lons.clear(); dists.clear()
        }
    }

    /**
     * Добавить замер: [lat]/[lon] — точка телефона, [d] — расстояние до вышки по Timing Advance в метрах.
     * Точка принимается, если телефон сместился минимум на 20 м от предыдущей. Хранится до 14 последних.
     */
    fun add(lat: Double, lon: Double, d: Double): Boolean {
        if (d <= 0.0) return false
        if (lats.isNotEmpty()) {
            val dx = (lon - lons.last()) * M_PER_DEG_LAT * cos(Math.toRadians(lat))
            val dy = (lat - lats.last()) * M_PER_DEG_LAT
            if (hypot(dx, dy) < MIN_STEP_M) return false
        }
        if (lats.size >= MAX_SAMPLES) {
            lats.removeAt(0); lons.removeAt(0); dists.removeAt(0)
        }
        lats.add(lat); lons.add(lon); dists.add(d)
        return true
    }

    /** Оценка или null, если замеров мало, они лежат почти на одной линии или не сходятся. */
    fun estimate(): Estimate? {
        val n = lats.size
        if (n < 3) return null
        val lat0 = lats.average()
        val lon0 = lons.average()
        val kx = M_PER_DEG_LAT * cos(Math.toRadians(lat0))
        val s = ArrayList<Sample>(n)
        for (i in 0 until n) s.add(Sample((lons[i] - lon0) * kx, (lats[i] - lat0) * M_PER_DEG_LAT, dists[i]))

        // Разброс точек: наименьшая главная ось ковариации. Почти одна линия → зеркальная неоднозначность.
        val mx = s.sumOf { it.x } / n
        val my = s.sumOf { it.y } / n
        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        for (p in s) {
            val ax = p.x - mx
            val ay = p.y - my
            sxx += ax * ax; syy += ay * ay; sxy += ax * ay
        }
        sxx /= n; syy /= n; sxy /= n
        val tr = sxx + syy
        val det = sxx * syy - sxy * sxy
        val minEig = tr / 2.0 - sqrt((tr * tr / 4.0 - det).coerceAtLeast(0.0))
        if (sqrt(minEig.coerceAtLeast(0.0)) < MIN_SPREAD_M) return null

        // Гаусс-Ньютон с демпфированием из нескольких стартовых точек вокруг центра замеров.
        val meanD = s.sumOf { it.d } / n
        var bestX = 0.0
        var bestY = 0.0
        var bestRms = Double.MAX_VALUE
        for (k in 0 until 8) {
            val a = k * PI / 4.0
            var X = mx + meanD * kotlin.math.sin(a)
            var Y = my + meanD * cos(a)
            var lambda = 1.0
            var cost = rss(s, X, Y)
            for (iter in 0 until 40) {
                var jtj00 = 0.0
                var jtj01 = 0.0
                var jtj11 = 0.0
                var jtr0 = 0.0
                var jtr1 = 0.0
                for (p in s) {
                    val dx = X - p.x
                    val dy = Y - p.y
                    val r = hypot(dx, dy).coerceAtLeast(1e-6)
                    val j0 = dx / r
                    val j1 = dy / r
                    val res = r - p.d
                    jtj00 += j0 * j0; jtj01 += j0 * j1; jtj11 += j1 * j1
                    jtr0 += j0 * res; jtr1 += j1 * res
                }
                val a00 = jtj00 + lambda
                val a11 = jtj11 + lambda
                val dd = a00 * a11 - jtj01 * jtj01
                if (kotlin.math.abs(dd) < 1e-12) break
                val stepX = -(a11 * jtr0 - jtj01 * jtr1) / dd
                val stepY = -(a00 * jtr1 - jtj01 * jtr0) / dd
                val c2 = rss(s, X + stepX, Y + stepY)
                if (c2 < cost) {
                    X += stepX; Y += stepY; cost = c2; lambda = (lambda * 0.5).coerceAtLeast(1e-3)
                    if (hypot(stepX, stepY) < 0.05) break
                } else {
                    lambda *= 4.0
                    if (lambda > 1e6) break
                }
            }
            val rms = sqrt(cost / n)
            if (rms < bestRms) { bestRms = rms; bestX = X; bestY = Y }
        }

        // Погрешность не меньше шага Timing Advance, иначе уверенность была бы ложной.
        val err = bestRms.coerceAtLeast(TA_STEP_M)
        val last = s.last()
        val vx = bestX - last.x
        val vy = bestY - last.y
        val dist = hypot(vx, vy)
        if (dist < 1.0) return null
        // Если замеры не сходятся (ошибка сравнима с расстоянием), направление недостоверно.
        if (err > dist * 0.9 && err > 3 * TA_STEP_M) return null
        val spread = Math.toDegrees(atan(err / dist)).coerceIn(6.0, 90.0)
        if (spread > 75.0) return null
        val bearing = (Math.toDegrees(atan2(vx, vy)) + 360.0) % 360.0
        return Estimate(bearing.toFloat(), dist, err, spread.toFloat(), n)
    }

    private fun rss(s: List<Sample>, X: Double, Y: Double): Double {
        var c = 0.0
        for (p in s) {
            val r = hypot(X - p.x, Y - p.y) - p.d
            c += r * r
        }
        return c
    }

    companion object {
        private const val M_PER_DEG_LAT = 111_320.0
        private const val MIN_STEP_M = 20.0
        private const val MIN_SPREAD_M = 25.0
        private const val MAX_SAMPLES = 14
        private const val TA_STEP_M = 78.12
    }
}
