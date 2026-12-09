package com.invisible.app.data.system

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

/** Состояние поиска вышки по замерам. */
enum class FixState {
    /** У текущей соты нет Timing Advance (он есть только в LTE): по замерам искать нечем. */
    NO_TA,

    /** Замеров мало или вы прошли слишком короткий путь. */
    COLLECTING,

    /** Расстояние известно, а сторона нет: замеры лежат почти на одной линии (или данные не сходятся). */
    AMBIGUOUS,

    /** Положение вышки найдено. */
    FIXED
}

/**
 * Результат оценки. [lat]/[lon] заполнены только при [FixState.FIXED]; [sigmaM] — грубая погрешность положения.
 * [ringM] — среднее расстояние по Timing Advance за последние замеры (для подсказки, когда сторона неизвестна).
 */
class TowerFix(
    val state: FixState,
    val lat: Double,
    val lon: Double,
    val sigmaM: Double,
    val count: Int,
    val ringM: Double
) {
    companion object {
        val NONE = TowerFix(FixState.COLLECTING, Double.NaN, Double.NaN, Double.NaN, 0, Double.NaN)
    }
}

/**
 * Определяет положение вышки по замерам Timing Advance вдоль вашего пути.
 *
 * Каждый замер — «вышка на расстоянии d от этой точки» (d = TA × 78,12 м, шаг ±39 м). Одно кольцо не даёт
 * направления, поэтому нужен путь не по прямой: по нескольким точкам решается задача наименьших квадратов,
 * а зеркальное решение (вышка по другую сторону прямого участка) отсекается проверкой неоднозначности.
 *
 * Шум при стоянии на месте: новый замер берётся, только когда вы сдвинулись заметно дальше погрешности GPS.
 * Класс не зависит от Android и не потокобезопасен: вызывайте из одного потока.
 */
class TowerLocator {

    private val xs = DoubleArray(MAX_SAMPLES)
    private val ys = DoubleArray(MAX_SAMPLES)
    private val ds = DoubleArray(MAX_SAMPLES)
    private val sg = DoubleArray(MAX_SAMPLES)
    private var n = 0
    private var cellKey = ""
    private var lat0 = Double.NaN
    private var lon0 = Double.NaN
    private var mPerDegLon = 1.0

    // кандидат на новый замер: принимается, только если вы остаётесь далеко от прошлого замера и на следующем чтении
    private var pendingValid = false

    /** Последний результат. Меняется только вместе с [version]. */
    var fix: TowerFix = TowerFix.NONE
        private set

    /** Растёт при каждом изменении [fix]: по нему интерфейс понимает, что пора обновиться. */
    var version = 0
        private set

    fun reset() {
        n = 0
        pendingValid = false
        lat0 = Double.NaN
        lon0 = Double.NaN
        publish(TowerFix.NONE)
    }

    /**
     * Добавляет замер. Возвращает true, если результат изменился.
     * [cellKey] — идентификатор соты: при её смене прежние замеры сбрасываются (кольца были вокруг другой вышки).
     * [accuracyM] — точность GPS в метрах (плохие позиции отбрасываются), [ta] — Timing Advance или null.
     */
    fun add(cellKey: String, lat: Double, lon: Double, accuracyM: Float, ta: Int?): Boolean {
        val before = version
        if (cellKey != this.cellKey) {
            this.cellKey = cellKey
            reset()
        }
        if (ta == null || ta < 0) {
            if (n == 0 && fix.state != FixState.NO_TA) publish(noTa())
            return version != before
        }
        if (accuracyM.isNaN() || accuracyM <= 0f || accuracyM > MAX_ACCURACY_M) return version != before
        if (lat0.isNaN()) {
            lat0 = lat
            lon0 = lon
            mPerDegLon = M_PER_DEG_LAT * cos(lat * PI / 180.0)
        }
        val x = (lon - lon0) * mPerDegLon
        val y = (lat - lat0) * M_PER_DEG_LAT
        if (n > 0) {
            val dx = x - xs[n - 1]
            val dy = y - ys[n - 1]
            val minStep = max(MIN_STEP_M, MIN_STEP_ACC_K * accuracyM)
            if (dx * dx + dy * dy < minStep * minStep) {
                // стоите на месте или GPS подрагивает: новых замеров нет, шума нет
                pendingValid = false
                return version != before
            }
            if (!pendingValid) {
                // одиночный «скачок» GPS не принимаем: нужно, чтобы вы остались далеко и на следующем чтении
                pendingValid = true
                return version != before
            }
        }
        pendingValid = false
        if (n == MAX_SAMPLES) {
            // забываем самый старый замер
            System.arraycopy(xs, 1, xs, 0, n - 1)
            System.arraycopy(ys, 1, ys, 0, n - 1)
            System.arraycopy(ds, 1, ds, 0, n - 1)
            System.arraycopy(sg, 1, sg, 0, n - 1)
            n--
        }
        xs[n] = x
        ys[n] = y
        // TA = 0 значит «ближе половины шага»: берём середину этого интервала
        ds[n] = if (ta == 0) 20.0 else ta * TA_STEP_M
        sg[n] = sqrt(TA_SIGMA_M * TA_SIGMA_M + accuracyM.toDouble() * accuracyM.toDouble())
        n++
        publish(solve())
        return true
    }

    private fun noTa() = TowerFix(FixState.NO_TA, Double.NaN, Double.NaN, Double.NaN, 0, Double.NaN)

    private fun publish(f: TowerFix) {
        fix = f
        version++
    }

    // ------------------------------------------------------------------------------------------------
    //  Решение
    // ------------------------------------------------------------------------------------------------

    private class Sol(val x: Double, val y: Double, val cost: Double)

    private fun solve(): TowerFix {
        var mean = 0.0
        for (i in 0 until n) mean += ds[i]
        mean /= n
        if (n < MIN_SAMPLES) return TowerFix(FixState.COLLECTING, Double.NaN, Double.NaN, Double.NaN, n, mean)

        // протяжённость пути: наибольшее расстояние между двумя замерами
        var extent2 = 0.0
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val dx = xs[i] - xs[j]
                val dy = ys[i] - ys[j]
                extent2 = max(extent2, dx * dx + dy * dy)
            }
        }
        if (extent2 < MIN_EXTENT_M * MIN_EXTENT_M) {
            return TowerFix(FixState.COLLECTING, Double.NaN, Double.NaN, Double.NaN, n, mean)
        }
        var cx = 0.0
        var cy = 0.0
        for (i in 0 until n) {
            cx += xs[i]
            cy += ys[i]
        }
        cx /= n
        cy /= n

        // несколько стартов по кругу: у задачи по кольцам два зеркальных минимума, нужны оба
        val r0 = max(mean, 60.0)
        val sols = ArrayList<Sol>(STARTS)
        for (k in 0 until STARTS) {
            val a = 2.0 * PI * k / STARTS
            sols.add(refine(cx + r0 * kotlin.math.cos(a), cy + r0 * kotlin.math.sin(a)))
        }
        var best = sols[0]
        for (s in sols) if (s.cost < best.cost) best = s
        // лучший минимум, заметно удалённый от найденного
        var other: Sol? = null
        for (s in sols) {
            val dx = s.x - best.x
            val dy = s.y - best.y
            if (dx * dx + dy * dy > SEPARATE_M * SEPARATE_M && (other == null || s.cost < other.cost)) other = s
        }
        val rms = sqrt(best.cost / n)
        if (rms > MAX_RMS) {
            // замеры не сходятся к одной точке: сота сменилась «молча» или мешает отражённый сигнал
            return TowerFix(FixState.AMBIGUOUS, Double.NaN, Double.NaN, Double.NaN, n, mean)
        }
        if (other != null && other.cost - best.cost < max(AMBIG_ABS, AMBIG_REL * best.cost)) {
            return TowerFix(FixState.AMBIGUOUS, Double.NaN, Double.NaN, Double.NaN, n, mean)
        }
        val sigma = positionSigma(best.x, best.y, best.cost)
        val lat = lat0 + best.y / M_PER_DEG_LAT
        val lon = lon0 + best.x / mPerDegLon
        return TowerFix(FixState.FIXED, lat, lon, sigma, n, mean)
    }

    /** Левенберг—Марквардт по сумме квадратов нормированных невязок кольцевых замеров. */
    private fun refine(sx: Double, sy: Double): Sol {
        var px = sx
        var py = sy
        var cost = cost(px, py)
        var lambda = 1.0
        for (iter in 0 until MAX_ITER) {
            var a = 0.0
            var b = 0.0
            var c = 0.0
            var g0 = 0.0
            var g1 = 0.0
            for (i in 0 until n) {
                val dx = px - xs[i]
                val dy = py - ys[i]
                val r = max(sqrt(dx * dx + dy * dy), 1e-6)
                val res = (r - ds[i]) / sg[i]
                val j0 = dx / r / sg[i]
                val j1 = dy / r / sg[i]
                a += j0 * j0
                b += j0 * j1
                c += j1 * j1
                g0 += j0 * res
                g1 += j1 * res
            }
            var improved = false
            for (tries in 0 until 6) {
                val m00 = a + lambda
                val m11 = c + lambda
                val det = m00 * m11 - b * b
                if (abs(det) < 1e-12) {
                    lambda *= 10.0
                    continue
                }
                val stepX = -(m11 * g0 - b * g1) / det
                val stepY = -(m00 * g1 - b * g0) / det
                val nx = px + stepX
                val ny = py + stepY
                val nc = cost(nx, ny)
                if (nc < cost) {
                    px = nx
                    py = ny
                    cost = nc
                    lambda = max(lambda * 0.4, 1e-4)
                    improved = true
                    if (stepX * stepX + stepY * stepY < 0.0025) return Sol(px, py, cost)
                    break
                }
                lambda *= 4.0
            }
            if (!improved) break
        }
        return Sol(px, py, cost)
    }

    private fun cost(px: Double, py: Double): Double {
        var s = 0.0
        for (i in 0 until n) {
            val dx = px - xs[i]
            val dy = py - ys[i]
            val res = (sqrt(dx * dx + dy * dy) - ds[i]) / sg[i]
            s += res * res
        }
        return s
    }

    /** Грубая погрешность положения: след обратной матрицы Гаусса—Ньютона, увеличенный при плохой подгонке. */
    private fun positionSigma(px: Double, py: Double, cost: Double): Double {
        var a = 0.0
        var b = 0.0
        var c = 0.0
        for (i in 0 until n) {
            val dx = px - xs[i]
            val dy = py - ys[i]
            val r = max(sqrt(dx * dx + dy * dy), 1e-6)
            val j0 = dx / r / sg[i]
            val j1 = dy / r / sg[i]
            a += j0 * j0
            b += j0 * j1
            c += j1 * j1
        }
        val det = a * c - b * b
        if (det < 1e-9) return SIGMA_MAX_M
        val trace = (a + c) / det
        val scale = max(1.0, sqrt(cost / max(1, n - 2)))
        return (sqrt(trace) * scale).coerceIn(10.0, SIGMA_MAX_M)
    }

    companion object {
        const val TA_STEP_M = 78.12
        private const val M_PER_DEG_LAT = 111_320.0
        private const val MAX_SAMPLES = 60
        private const val MIN_SAMPLES = 4
        const val MIN_SAMPLES_PUBLIC = MIN_SAMPLES
        private const val MAX_ACCURACY_M = 35f
        private const val MIN_STEP_M = 20.0
        private const val MIN_STEP_ACC_K = 2.2
        private const val MIN_EXTENT_M = 60.0
        private const val TA_SIGMA_M = 30.0
        private const val STARTS = 12
        private const val MAX_ITER = 40
        private const val SEPARATE_M = 80.0
        private const val AMBIG_ABS = 6.0
        private const val AMBIG_REL = 0.30
        private const val MAX_RMS = 3.5
        private const val SIGMA_MAX_M = 2000.0
    }
}
