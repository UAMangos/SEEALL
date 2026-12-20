package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.invisible.app.compass.EarthGlobe
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private val RgCyan = Color(0xFF39F0FF)
private val RgWhite = Color(0xFFEFFFFF)

private const val RG_DEG2RAD = 0.017453292f
private const val RG_TWO_PI = 6.2831855f

/** Покачивание камеры вокруг текущей станции, градусы (0 = глобус просто вращается без привязки к станции). */
private const val RG_SWAY_DEG = 0f
private const val RG_SWAY_PERIOD_S = 42f
private const val RG_FREE_SPIN_DPS = 0f
private const val RG_GLIDE_TAU_S = 0.8f
private const val RG_REST_LAT = 18f
private const val RG_MAX_DOTS = 400

private fun rgWrapDiff(d: Float): Float {
    var x = d % 360f
    if (x > 180f) x -= 360f else if (x < -180f) x += 360f
    return x
}

private fun rgWrap180(x: Float): Float {
    var v = x % 360f
    if (v > 180f) v -= 360f else if (v < -180f) v += 360f
    return v
}

/**
 * Слои радио поверх [EarthGlobe]: неоновые точки станций, вышка активной станции с ореолом, камера и аудио-реакция.
 * Все массивы и буферы создаются заранее; в кадре (update, applyCamera, draw) нет ни одной аллокации.
 *
 * Аудио-реакция (вариант "В"): медленное дыхание от общего баса (постоянная 1.2 с) плюс импульс по бочке:
 * нарастание ~100 мс, спад ~600 мс, суммарное увеличение ореола и вышки не больше +35%.
 */
class RadioGlobeOverlay {

    // ---- станции списка ----
    private var n = 0
    private var ex = FloatArray(0)
    private var ey = FloatArray(0)
    private var ez = FloatArray(0)
    private var ecode = Array(0) { "" }

    // ---- активная станция ----
    private var hasActive = false
    private var ax = 0f
    private var ay = 0f
    private var az = 1f
    private var goalLat = 0f
    private var goalLon = 0f

    // ---- камера ----
    private var camLat = RG_REST_LAT
    private var camLon = 0f
    private var camInit = false
    private var swayT = 0f

    // ---- режим FOCUS ----
    private var focus = false
    private var focusAmt = 0f
    private var hasFocusGoal = false
    private var focusGoalLat = 0f
    private var focusGoalLon = 0f

    // ---- режим COUNTRY ----
    private var country = false
    private var hasCountryGoal = false
    private var countryLat = 0f
    private var countryLon = 0f

    // ---- звук ----
    private var breath = 0f
    private var kick = 0f
    private var kickGoal = 0f
    private var lastBeatSeq = -1
    private var idleT = 0f

    // ---- геометрия последнего кадра (для попадания пальцем) ----
    private var gx = 0f
    private var gy = 0f
    private var gr = 0f

    private val tmp = FloatArray(5)

    /** Точки станций списка. Вызывается при смене списка (не в кадре). */
    fun setStations(list: List<RadioStation>) {
        val cap = minOf(list.size, RG_MAX_DOTS)
        val nx = FloatArray(cap)
        val ny = FloatArray(cap)
        val nz = FloatArray(cap)
        val nc = Array(cap) { "" }
        var k = 0
        for (i in 0 until list.size) {
            if (k >= cap) break
            val p = list[i].mapLatLon() ?: continue
            val la = p.first * RG_DEG2RAD
            val lo = p.second * RG_DEG2RAD
            nx[k] = cos(la) * cos(lo)
            ny[k] = cos(la) * sin(lo)
            nz[k] = sin(la)
            nc[k] = list[i].countryCode
            k++
        }
        ex = nx
        ey = ny
        ez = nz
        ecode = nc
        n = k
    }

    /** Активная станция: вышка и цель камеры. null или станция без координат - вышки нет, глобус вращается сам. */
    fun setActive(st: RadioStation?) {
        val p = st?.mapLatLon()
        if (p == null) {
            hasActive = false
            return
        }
        goalLat = p.first
        goalLon = p.second
        val la = p.first * RG_DEG2RAD
        val lo = p.second * RG_DEG2RAD
        ax = cos(la) * cos(lo)
        ay = cos(la) * sin(lo)
        az = sin(la)
        hasActive = true
    }

    /** Вход в FOCUS и выход из него: камера перестаёт качаться и ведёт себя спокойно, вышка HOME плавно гаснет. */
    fun setFocus(on: Boolean) {
        focus = on
    }

    /** Куда камера смотрит при входе в FOCUS (середина между вышками). */
    fun setFocusGoal(lat: Float, lon: Float) {
        if (!lat.isFinite() || !lon.isFinite()) return
        focusGoalLat = lat
        focusGoalLon = lon
        hasFocusGoal = true
    }

    fun clearFocusGoal() {
        hasFocusGoal = false
    }

    /** COUNTRY включён: камера плавно доводится к центру выбранной страны (см. [setCountryGoal]). */
    fun setCountry(on: Boolean) {
        country = on
    }

    /** Центр выбранной страны, куда камера встаёт в COUNTRY. */
    fun setCountryGoal(lat: Float, lon: Float) {
        if (!lat.isFinite() || !lon.isFinite()) return
        countryLat = lat
        countryLon = lon
        hasCountryGoal = true
    }

    /**
     * Перед сменой FOCUS и COUNTRY: камера подхватывает текущий центр вида вместе с ручным смещением пальцами,
     * смещение обнуляется. Картинка не прыгает, дальше камера плавно идёт к новой цели.
     */
    fun adoptCamera(earth: EarthGlobe) {
        camLat = earth.centerLat.toFloat()
        camLon = earth.centerLon.toFloat()
        camInit = true
        earth.absorbOffsets()
    }

    fun geomX(): Float = gx

    fun geomY(): Float = gy

    /** Код страны ближайшей к точке экрана (sx, sy) точки станции списка в пределах [maxPx], иначе null. Вызывать из жеста, не из кадра. */
    fun nearestDotCode(earth: EarthGlobe, sx: Float, sy: Float, maxPx: Float): String? {
        val o = tmp
        var best = -1
        var bd = maxPx * maxPx
        for (i in 0 until n) {
            // Станция без кода страны (например, из мирового топа) не должна перекрывать соседнюю точку со страной.
            if (ecode[i].isBlank()) continue
            earth.project(ex[i], ey[i], ez[i], gx, gy, o)
            if (o[2] < 0.10f) continue
            val dx = o[0] - sx
            val dy = o[1] - sy
            val d = dx * dx + dy * dy
            if (d < bd) {
                bd = d
                best = i
            }
        }
        if (best < 0) return null
        return ecode[best]
    }

    /** Плавное включение FOCUS 0..1 (smoothstep): по нему экран раскладывает глобус и слой антенн. */
    fun focusEase(): Float {
        val t = focusAmt
        return t * t * (3f - 2f * t)
    }

    /** Тап по глобусу: короткая вспышка ореола. */
    fun ping() {
        kickGoal = maxOf(kickGoal, 0.8f)
    }

    fun hitGlobe(x: Float, y: Float): Boolean = gr > 8f && hypot(x - gx, y - gy) <= gr

    fun setGeom(cx: Float, cy: Float, rad: Float) {
        gx = cx
        gy = cy
        gr = rad
    }

    /** Множитель радиуса шара: очень мягкое дыхание (до ~2.4%). */
    fun globeScale(): Float = 1f

    /** Сила ореола атмосферы 0..1: только от музыки (бас и бочка), без звука 0. */
    fun glow(): Float = (0.55f * breath + 0.9f * kick).coerceIn(0f, 1f)

    /** Множитель ореола и вышки: 1 + не больше 0.35. */
    private fun haloScale(): Float = 1f + minOf(0.35f, 0.14f * breath + 0.30f * kick)

    /** Прибавка яркости ореола на ударе: ритм виден и по свету, не только по размеру. */
    private fun haloGain(): Float = 1f + 1.1f * kick + 0.5f * breath

    /**
     * Шаг анимации за кадр. [bass] - общий бас 0..1 (MusicPulse.bass), [beatSeq] и [beatStrength] - детектор бочки.
     * Без звука ореол мягко дышит сам по себе.
     */
    fun update(dt: Float, playing: Boolean, bass: Float, beatSeq: Int, beatStrength: Float) {
        idleT += dt
        focusAmt += ((if (focus) 1f else 0f) - focusAmt) * (1f - exp(-dt / 0.30f))
        if (focus && focusAmt > 0.999f) focusAmt = 1f
        if (!focus && focusAmt < 0.001f) focusAmt = 0f
        val bassIn = if (playing) bass.coerceIn(0f, 1f) else 0f
        breath += (bassIn - breath) * (1f - exp(-dt / (if (bassIn > breath) 0.06f else 0.35f)))

        if (lastBeatSeq < 0) lastBeatSeq = beatSeq
        if (beatSeq != lastBeatSeq) {
            if (playing && beatSeq > lastBeatSeq) kickGoal = maxOf(kickGoal, beatStrength.coerceIn(0f, 1f))
            lastBeatSeq = beatSeq
        }
        if (kickGoal > 0f) {
            // нарастание: до цели за ~40 мс
            kick += dt / 0.04f * kickGoal
            if (kick >= kickGoal) {
                kick = kickGoal
                kickGoal = 0f
            }
        } else if (kick > 0f) {
            // спад: постоянная 0.16 с, то есть ~500 мс до практического нуля
            kick *= exp(-dt / 0.16f)
            if (kick < 0.002f) kick = 0f
        }

        // камера: в FOCUS не качается, плавно встаёт на середину между вышками, дальше глобус крутят пальцы
        swayT += dt
        val k = 1f - exp(-dt / (if (focus) 0.45f else RG_GLIDE_TAU_S))
        val countryGoal = focus && country && hasCountryGoal
        if (countryGoal || hasActive) {
            val tLat: Float
            val tLon: Float
            if (countryGoal) {
                tLat = countryLat.coerceIn(-70f, 70f)
                tLon = countryLon
            } else if (focus) {
                if (hasFocusGoal) {
                    tLat = focusGoalLat.coerceIn(-60f, 60f)
                    tLon = focusGoalLon
                } else {
                    tLat = (goalLat * 0.8f).coerceIn(-55f, 55f)
                    tLon = goalLon
                }
            } else {
                tLat = (goalLat * 0.55f + 10f).coerceIn(-40f, 55f)
                tLon = if (RG_SWAY_DEG > 0f) goalLon + RG_SWAY_DEG * sin(swayT * (RG_TWO_PI / RG_SWAY_PERIOD_S)) else goalLon
            }
            if (!camInit) {
                camLat = tLat
                camLon = tLon
                camInit = true
            }
            camLon = rgWrap180(camLon + rgWrapDiff(tLon - camLon) * k)
            camLat += (tLat - camLat) * k
        } else if (!focus) {
            camLon = rgWrap180(camLon + RG_FREE_SPIN_DPS * dt)
            camLat += (RG_REST_LAT - camLat) * k
            camInit = true
        }
    }

    fun applyCamera(earth: EarthGlobe) {
        earth.setExternalView(camLat, camLon)
    }

    /** Рисовать после [EarthGlobe.drawGlobe] в том же кадре. */
    fun draw(ds: DrawScope, earth: EarthGlobe, cx: Float, cy: Float, u: Float) {
        val rad = earth.projectedRadius
        if (rad < 8f) return
        val o = tmp

        // точки станций списка; в FOCUS каждая вырастает в маленькую неоновую вышку
        val fe = focusEase()
        for (i in 0 until n) {
            earth.project(ex[i], ey[i], ez[i], cx, cy, o)
            val vz = o[2]
            if (vz < 0.10f) continue
            val a = ((vz - 0.10f) * 2.5f).coerceIn(0f, 1f)
            val c = Offset(o[0], o[1])
            ds.drawCircle(color = RgCyan.copy(alpha = 0.25f * a), radius = 6.5f * u, center = c)
            ds.drawCircle(color = RgCyan.copy(alpha = 0.95f * a), radius = 2.4f * u, center = c)
            if (fe > 0.05f) {
                val hh = 15f * u * fe
                val tp = Offset(o[0] + o[3] * hh * 0.6f, o[1] - (o[4] * 0.6f + 0.55f * vz + 0.25f) * hh)
                ds.drawLine(color = RgCyan.copy(alpha = 0.30f * a * fe), start = c, end = tp, strokeWidth = 4.5f * u, cap = StrokeCap.Round)
                ds.drawLine(color = RgWhite.copy(alpha = 0.85f * a * fe), start = c, end = tp, strokeWidth = 1.2f * u, cap = StrokeCap.Round)
                ds.drawCircle(color = RgCyan.copy(alpha = 0.35f * a * fe), radius = 5.5f * u, center = tp)
                ds.drawCircle(color = RgWhite.copy(alpha = a * fe), radius = 1.8f * u, center = tp)
            }
        }

        if (!hasActive) return
        earth.project(ax, ay, az, cx, cy, o)
        val vz = o[2]
        // в FOCUS вышку рисует слой антенн (RadioSignalLayer), вышка HOME плавно гаснет
        val vis = ((vz + 0.06f) * 5f).coerceIn(0f, 1f) * (1f - focusAmt)
        if (vis <= 0f) return

        val bx = o[0]
        val by = o[1]
        val hs = haloScale()
        val hg = haloGain()
        val h = rad * 0.14f * (1f + (hs - 1f) * 0.5f)
        // вышка растёт от поверхности наружу; у центра диска она идёт вверх по экрану
        val tx = bx + o[3] * h
        val ty = by - o[4] * h - h * 0.5f * maxOf(vz, 0f)
        val base = Offset(bx, by)
        val tip = Offset(tx, ty)

        // ореол у основания
        ds.drawCircle(color = RgCyan.copy(alpha = (0.10f * hg).coerceAtMost(0.5f) * vis), radius = 26f * u * hs, center = base)
        ds.drawCircle(color = RgCyan.copy(alpha = (0.18f * hg).coerceAtMost(0.8f) * vis), radius = 14f * u * hs, center = base)
        ds.drawCircle(color = RgCyan.copy(alpha = 0.60f * vis), radius = 3.6f * u, center = base)

        // ствол вышки
        ds.drawLine(color = RgCyan.copy(alpha = 0.22f * vis), start = base, end = tip, strokeWidth = 6f * u, cap = StrokeCap.Round)
        ds.drawLine(color = RgWhite.copy(alpha = 0.92f * vis), start = base, end = tip, strokeWidth = 1.8f * u, cap = StrokeCap.Round)

        // перекладины
        val dx = tx - bx
        val dy = ty - by
        val len = sqrt(dx * dx + dy * dy)
        if (len > 2f) {
            val px = -dy / len
            val py = dx / len
            crossbar(ds, bx + dx * 0.55f, by + dy * 0.55f, px, py, 5.5f * u, vis)
            crossbar(ds, bx + dx * 0.78f, by + dy * 0.78f, px, py, 3.5f * u, vis)
        }

        // верхушка: пульсирующий ореол
        ds.drawCircle(color = RgCyan.copy(alpha = (0.10f * hg).coerceAtMost(0.5f) * vis), radius = 22f * u * hs, center = tip)
        ds.drawCircle(color = RgCyan.copy(alpha = (0.22f * hg).coerceAtMost(0.8f) * vis), radius = 12f * u * hs, center = tip)
        ds.drawCircle(color = RgCyan.copy(alpha = 0.55f * vis), radius = 5.5f * u * (1f + (hs - 1f) * 0.6f), center = tip)
        ds.drawCircle(color = RgWhite.copy(alpha = vis), radius = 2.4f * u, center = tip)
    }

    private fun crossbar(ds: DrawScope, mx: Float, my: Float, px: Float, py: Float, half: Float, vis: Float) {
        ds.drawLine(
            color = RgCyan.copy(alpha = 0.85f * vis),
            start = Offset(mx - px * half, my - py * half),
            end = Offset(mx + px * half, my + py * half),
            strokeWidth = half * 0.3f,
            cap = StrokeCap.Round
        )
    }
}
