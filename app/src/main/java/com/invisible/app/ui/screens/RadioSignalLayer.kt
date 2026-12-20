package com.invisible.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableLongState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.invisible.app.compass.EarthGlobe
import com.invisible.app.data.system.UserFix
import com.invisible.app.data.system.WeatherTools
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private val SgCyan = Color(0xFF39F0FF)
private val SgWhite = Color(0xFFEFFFFF)
private val SgPink = Color(0xFFFF4FD8)
private val SgRed = Color(0xFFFF2D4A)
private val SgAmber = Color(0xFFFFB347)

/** Ближе этого расстояния станция считается «из вашего места»: одна вышка, без дуги и без второй подписи. */
private const val SG_NEAR_KM = 150.0

/** Период медленного «дыхания» вышки и расхода колец, с (4-6 с; 100 с времени кратны 5, шов цикла незаметен). */
private const val SG_BREATH_S = 5f

/** Полный круг дрейфа цвета, с. */
private const val SG_DRIFT_S = 60f

/** Опорные цвета дрейфа: голубой, фиолетовый, розовый, бирюзовый, снова голубой. Яркой зелени нет. */
private val SG_PAL_STOPS = intArrayOf(0x39F0FF, 0x9B7BFF, 0xFF5FCF, 0x2FE3D2)
private const val SG_PAL_N = 128

private val SG_PAL_R = FloatArray(SG_PAL_N)
private val SG_PAL_G = FloatArray(SG_PAL_N)
private val SG_PAL_B = FloatArray(SG_PAL_N)

/** Таблица палитры считается один раз: в кадре цвет берётся по индексу, без аллокаций. */
private val SG_PAL_READY: Boolean = run {
    val k = SG_PAL_STOPS.size
    for (i in 0 until SG_PAL_N) {
        val pos = i.toFloat() / SG_PAL_N * k
        val a = pos.toInt() % k
        val b = (a + 1) % k
        var f = pos - pos.toInt()
        f = f * f * (3f - 2f * f)
        val ca = SG_PAL_STOPS[a]
        val cb = SG_PAL_STOPS[b]
        val ra = ((ca shr 16) and 0xFF) / 255f
        val ga = ((ca shr 8) and 0xFF) / 255f
        val ba = (ca and 0xFF) / 255f
        val rb = ((cb shr 16) and 0xFF) / 255f
        val gb = ((cb shr 8) and 0xFF) / 255f
        val bb = (cb and 0xFF) / 255f
        SG_PAL_R[i] = ra + (rb - ra) * f
        SG_PAL_G[i] = ga + (gb - ga) * f
        SG_PAL_B[i] = ba + (bb - ba) * f
    }
    true
}

/** Цвет палитры в точке [t] (0..1, цикл). [sat] 0..1: насыщенность (1 - как есть). Без аллокаций. */
private fun sgPalette(t: Float, sat: Float): Color {
    val pos = (t - floor(t)) * SG_PAL_N
    val i0 = pos.toInt() and (SG_PAL_N - 1)
    val i1 = (i0 + 1) and (SG_PAL_N - 1)
    val f = pos - floor(pos)
    val r = SG_PAL_R[i0] + (SG_PAL_R[i1] - SG_PAL_R[i0]) * f
    val g = SG_PAL_G[i0] + (SG_PAL_G[i1] - SG_PAL_G[i0]) * f
    val b = SG_PAL_B[i0] + (SG_PAL_B[i1] - SG_PAL_B[i0]) * f
    val l = 0.3f * r + 0.59f * g + 0.11f * b
    return Color(l + (r - l) * sat, l + (g - l) * sat, l + (b - l) * sat, 1f)
}

/** Число сегментов дуги (узлов на один больше). */
private const val SG_SEG = 56

/** Высота обеих вышек в радиусах шара. */
private const val SG_TOWER_H = 0.16f
private const val SG_PI = 3.1415927f
private const val SG_TWO_PI = 6.2831855f
private const val SG_DEG2RAD = 0.017453292f
private const val SG_RAD2DEG = 57.29578f

/** Минимальная угловая разнесённость вышек (рад), чтобы дуга не вырождалась, если станция в вашем городе. */
private const val SG_MIN_OMEGA = 0.035f

/** Длительность плавной перестройки дуги при смене станции/точки пользователя, с. */
private const val SG_MORPH_S = 0.42f

/** Три импульса на дуге: расстояние между ними в долях длины дуги. */
private const val SG_SPACING = 1f / 3f

/** Смешение двух sRGB-цветов без выделения памяти (Compose lerp для Color создаёт ColorSpace-коннектор). */
private fun sgMix(a: Color, b: Color, t: Float): Color =
    Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha + (b.alpha - a.alpha) * t)

/** Точка пользователя для приёмной антенны. [source] - откуда взята (временная диагностика на подписи). */
class RadioUserSpot(val lat: Double, val lon: Double, val code: String, val source: String = "")

private const val RADIO_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

private fun spotFromFix(f: UserFix, tag: String): RadioUserSpot {
    val c = f.countryCode.takeIf { it.length == 2 } ?: RadioBrowserApi.nearestCountry(f.lat, f.lon)?.code.orEmpty()
    return RadioUserSpot(f.lat, f.lon, c, tag)
}

private fun fixTag(f: UserFix): String = when {
    f.approximate -> "IP"
    f.source == "GPS" -> "GPS"
    else -> "СЕТЬ"
}

/**
 * Мгновенное место без ожидания: последняя точка, найденная общим определителем (её пишет и экран погоды),
 * иначе центр страны (сеть, часовой пояс, SIM, регион). null - привязать не к чему. Можно вызывать вне главного потока.
 */
fun quickRadioUserSpot(context: Context): RadioUserSpot? {
    val f = WeatherTools.cachedFix(context, RADIO_CACHE_MAX_AGE_MS)
    if (f != null && !f.approximate) return spotFromFix(f, "КЭШ")
    val c = RadioBrowserApi.centerOf(deviceCountry(context)) ?: return null
    return RadioUserSpot(c.lat, c.lon, c.code, "СТРАНА")
}

/**
 * Место пользователя тем же способом, что и погода: свежая точка GPS-экрана, Fused, GPS/сеть, недавняя последняя точка,
 * при полной неудаче - примерное место по IP. Страна определяется по этой точке, а не по SIM.
 * Если ничего не вышло - [quickRadioUserSpot]. Вызывать вне главного потока (ожидание до ~20 с).
 */
suspend fun resolveRadioUserSpot(context: Context): RadioUserSpot? {
    val f = WeatherTools.locateFix(context)
    if (f != null) return spotFromFix(f, fixTag(f))
    return quickRadioUserSpot(context)
}

/**
 * Слой FOCUS поверх [EarthGlobe]: две вышки (передатчик станции и приёмник пользователя), приподнятая дуга большого круга
 * между ними и живая волна сигнала. Все массивы, Stroke и единственный [Path] создаются заранее; в кадре
 * ([update], [draw]) нет ни одной аллокации.
 *
 * Эфир идёт: по дуге от станции к пользователю бегут три неоновых импульса, дуга мягко дышит от баса (MusicPulse.bass).
 * Буферизация: красная рваная дуга с разрывами и дрожью. Остановлено: тусклая тонкая дуга.
 */
class RadioSignalLayer {

    // ---- концы дуги (единичные векторы) ----
    private var hasSt = false
    private var hasUser = false
    private var hasArc = false
    /** Станция рядом с пользователем (< SG_NEAR_KM): рисуется одна вышка, без дуги и приёмной вышки. */
    private var near = false
    private var ax = 1f
    private var ay = 0f
    private var az = 0f
    private var bx = 1f
    private var by = 0f
    private var bz = 0f

    /** Центр между вышками (для камеры при входе в FOCUS). */
    var hasMid = false
        private set

    /** Угол между антеннами в градусах (0, если дуги нет). */
    var spreadDeg = 0f
        private set
    var midLat = 0f
        private set
    var midLon = 0f
        private set

    // ---- узлы дуги (считаются при смене концов) ----
    private val nx = FloatArray(SG_SEG + 1)
    private val ny = FloatArray(SG_SEG + 1)
    private val nz = FloatArray(SG_SEG + 1)
    private val baseR = FloatArray(SG_SEG + 1)
    // Стартовые узлы для плавной перестройки дуги при смене станции/места пользователя (morphK 0..1).
    private val mrX = FloatArray(SG_SEG + 1)
    private val mrY = FloatArray(SG_SEG + 1)
    private val mrZ = FloatArray(SG_SEG + 1)
    private val mrR = FloatArray(SG_SEG + 1)
    private var morphK = 1f
    private var stCode = ""
    private var userCode = ""
    private var rxGoal = 0f
    private var appear = 1f
    private var oldK = 0f
    private var oax = 1f
    private var oay = 0f
    private var oaz = 0f
    private var rxK = 0f
    private val env = FloatArray(SG_SEG + 1)
    private val tt = FloatArray(SG_SEG + 1)

    // ---- кадровые буферы ----
    private val px = FloatArray(SG_SEG + 1)
    private val py = FloatArray(SG_SEG + 1)
    private val vis = BooleanArray(SG_SEG + 1)
    private val jag = FloatArray(SG_SEG + 1)
    private val gap = BooleanArray(SG_SEG + 1)
    private val tmp = FloatArray(5)
    private val path = Path()

    // ---- состояние ----
    private var time = 0f
    private var playK = 0f
    private var bufK = 0f
    private var bassSm = 0f
    private var phase = 0f
    private var arrive = 0f
    private var drift = 0f
    private var driftOff = 0f
    private var driftOffGoal = 0f
    private var reactGoal = 0f
    private var stLabelHidden = false
    private var reactK = 0f
    private var loudSm = 0f
    private var tCol = SgCyan
    private var jagT = 0f
    private var rng = 0x2545F491

    /** Множитель высоты над поверхностью: 1/зум, чтобы дуга и вышки не уезжали за экран при приближении. */
    private var hz = 1f

    /** Рост вышки при приближении (в пикселях она не должна становиться мельче). */
    private var towerK = 1f

    // ---- результат последнего draw для плавающих подписей ----
    private val labelXs = FloatArray(2)
    private val labelYs = FloatArray(2)
    private val labelAs = FloatArray(2)

    // ---- кисти ----
    private var strokeU = 0f
    private var glowStroke = Stroke(1f)
    private var coreStroke = Stroke(1f)
    private var packetGlowStroke = Stroke(1f)
    private var packetCoreStroke = Stroke(1f)
    private var ribbonStroke = Stroke(1f)
    private var ribbonT = 0f
    private var stemGlowStroke = Stroke(1f)
    private var stemCoreStroke = Stroke(1f)
    private var ringStroke = Stroke(1f)
    private var dishStroke = Stroke(1f)

    init {
        for (i in 0..SG_SEG) {
            val t = i.toFloat() / SG_SEG
            tt[i] = t
            env[i] = sin(SG_PI * t)
        }
        refreshJag()
    }

    fun labelAlpha(i: Int): Float = labelAs[i]
    fun labelX(i: Int): Float = labelXs[i]
    fun labelY(i: Int): Float = labelYs[i]

    /**
     * Концы дуги. Станция без координат ([stLat] или [stLon] null) - вышки и дуги нет; пользователь без координат - только вышка станции.
     * [stCode]/[userCode] - коды стран для флагов-бейджей у вышек.
     * Вызывается при смене станции или места пользователя (не в кадре).
     * Если дуга уже была, новая плавно «перестраивается» из старой (morphK 0 -> 1), а импульсы стартуют заново от станции.
     */
    fun setEndpoints(
        stLat: Float?,
        stLon: Float?,
        uLat: Double?,
        uLon: Double?,
        stCode: String = "",
        userCode: String = "",
        sameCountry: Boolean = false
    ) {
        this.stCode = stCode
        this.userCode = userCode
        val hadArc = hasArc
        // Снимок текущего (возможно, ещё перестраивающегося) вида дуги - старт для следующей морфинга.
        if (hadArc) {
            val k = morphK
            for (i in 0..SG_SEG) {
                var x = mrX[i] + (nx[i] - mrX[i]) * k
                var y = mrY[i] + (ny[i] - mrY[i]) * k
                var z = mrZ[i] + (nz[i] - mrZ[i]) * k
                val l = sqrt(x * x + y * y + z * z)
                if (l > 1e-5f) {
                    x /= l; y /= l; z /= l
                }
                mrX[i] = x
                mrY[i] = y
                mrZ[i] = z
                mrR[i] = mrR[i] + (baseR[i] - mrR[i]) * k
            }
        }
        val oldAx = ax; val oldAy = ay; val oldAz = az
        val oldHadSt = hasSt
        hasSt = false
        hasUser = false
        hasArc = false
        hasMid = false
        near = false
        if (stLat != null && stLon != null) {
            val la = stLat * SG_DEG2RAD
            val lo = stLon * SG_DEG2RAD
            ax = cos(la) * cos(lo)
            ay = cos(la) * sin(lo)
            az = sin(la)
            hasSt = true
            midLat = stLat
            midLon = stLon
            hasMid = true
        }
        if (uLat != null && uLon != null) {
            val la = (uLat * SG_DEG2RAD).toFloat()
            val lo = (uLon * SG_DEG2RAD).toFloat()
            bx = cos(la) * cos(lo)
            by = cos(la) * sin(lo)
            bz = sin(la)
            hasUser = true
        }
        if (hasSt) {
            // у каждой станции свой стартовый оттенок: при смене станции цвет мягко сдвигается
            val moved = !oldHadSt || oldAx * ax + oldAy * ay + oldAz * az < 0.99999f
            if (moved) {
                driftOffGoal += 0.17f
                if (oldHadSt) {
                    oax = oldAx; oay = oldAy; oaz = oldAz
                    oldK = 1f
                }
                appear = 0f
            }
        }
        if (hasSt && hasUser) {
            val dd = (ax * bx + ay * by + az * bz).coerceIn(-1f, 1f)
            near = acos(dd) * 6371.0 < SG_NEAR_KM || sameCountry
            spreadDeg = if (near) 0f else acos(dd) * SG_RAD2DEG
        } else {
            spreadDeg = 0f
        }
        if (hasSt && hasUser && near) {
            morphK = 1f
        } else if (hasSt && hasUser) {
            buildNodes()
            if (hadArc) {
                morphK = 0f
            } else {
                morphK = 1f
                for (i in 0..SG_SEG) {
                    mrX[i] = nx[i]; mrY[i] = ny[i]; mrZ[i] = nz[i]; mrR[i] = baseR[i]
                }
            }
            // Смена станции (а не только точки пользователя): импульсы снова идут от новой вышки.
            val stationChanged = !oldHadSt || oldAx * ax + oldAy * ay + oldAz * az < 0.99999f
            if (stationChanged) {
                phase = 0f
                arrive = 0f
            }
        } else {
            morphK = 1f
        }
    }

    /** В COUNTRY подпись станции рисует слой страны (вместе с линиями), поэтому подпись слоя сигнала скрывается. */
    fun setStationLabelHidden(hidden: Boolean) {
        stLabelHidden = hidden
    }

    /** Кнопка «в такт музыке»: ореол и кольца ещё и очень плавно следуют за громкостью. Выключена - только мягкое дыхание. */
    fun setReactive(on: Boolean) {
        reactGoal = if (on) 1f else 0f
    }

    /** Усиленная волна приёма у вышки пользователя (после автовозврата/в FOCUS). */
    fun setUserFocus(on: Boolean) {
        rxGoal = if (on) 1f else 0f
    }

    private fun buildNodes() {
        var d = (ax * bx + ay * by + az * bz).coerceIn(-1f, 1f)
        var om = acos(d)
        if (om < SG_MIN_OMEGA) {
            // станция в вашем городе: чуть раздвигаем вышки к востоку, чтобы дуга была видна
            var ex = -ay
            var ey = ax
            val len = hypot(ex, ey)
            if (len < 1e-4f) {
                ex = 1f
                ey = 0f
            } else {
                ex /= len
                ey /= len
            }
            val c = cos(SG_MIN_OMEGA)
            val s = sin(SG_MIN_OMEGA)
            bx = ax * c + ex * s
            by = ay * c + ey * s
            bz = az * c
            d = (ax * bx + ay * by + az * bz).coerceIn(-1f, 1f)
            om = SG_MIN_OMEGA
        }
        val anti = d < -0.9995f
        var qx = 0f
        var qy = 0f
        var qz = 0f
        if (anti) {
            // противоположные точки: любая плоскость через ось, берём перпендикуляр к a и оси Z
            om = SG_PI
            qx = ay
            qy = -ax
            val len = hypot(qx, qy)
            if (len < 1e-4f) {
                qx = 1f
                qy = 0f
            } else {
                qx /= len
                qy /= len
            }
        }
        val sinO = sin(om)
        val peak = 0.03f + 0.10f * (om / SG_PI)
        for (i in 0..SG_SEG) {
            val t = tt[i]
            if (anti) {
                val c = cos(SG_PI * t)
                val s = sin(SG_PI * t)
                nx[i] = ax * c + qx * s
                ny[i] = ay * c + qy * s
                nz[i] = az * c + qz * s
            } else {
                val w0 = sin((1f - t) * om) / sinO
                val w1 = sin(t * om) / sinO
                nx[i] = ax * w0 + bx * w1
                ny[i] = ay * w0 + by * w1
                nz[i] = az * w0 + bz * w1
            }
            baseR[i] = 1f + SG_TOWER_H + peak * env[i]
        }
        hasArc = true
        val m = SG_SEG / 2
        midLat = (atan2(nz[m], hypot(nx[m], ny[m])) * SG_RAD2DEG)
        midLon = (atan2(ny[m], nx[m]) * SG_RAD2DEG)
    }

    private fun rnd(): Float {
        var x = rng
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rng = x
        return ((x ushr 8) and 0xFFFF) / 65535f
    }

    private fun refreshJag() {
        for (i in 0..SG_SEG) {
            jag[i] = rnd() * 2f - 1f
            gap[i] = i in 3 until (SG_SEG - 2) && !gap[i - 1] && rnd() < 0.14f
        }
    }

    /**
     * Шаг анимации. [bass] - общий бас 0..1 (MusicPulse.bass). Эфир ([playing]) и буферизация ([buffering]) плавно перетекают друг в друга.
     */
    fun update(dt: Float, playing: Boolean, buffering: Boolean, bass: Float) {
        time += dt
        if (time >= 100f) time -= 100f
        if (morphK < 1f) morphK = minOf(1f, morphK + dt / SG_MORPH_S)
        rxK += (rxGoal - rxK) * (1f - exp(-dt / 0.35f))
        val kf = 1f - exp(-dt / 0.35f)
        playK += ((if (playing && !buffering) 1f else 0f) - playK) * kf
        bufK += ((if (buffering) 1f else 0f) - bufK) * kf
        bassSm += (bass.coerceIn(0f, 1f) - bassSm) * (1f - exp(-dt / 0.18f))
        if (appear < 1f) appear = minOf(1f, appear + dt / 1.2f)
        if (oldK > 0f) oldK = maxOf(0f, oldK - dt / 0.55f)
        // очень сглаженная громкость: медленно нарастает, ещё медленнее спадает
        val lb = bass.coerceIn(0f, 1f)
        loudSm += (lb - loudSm) * (1f - exp(-dt / (if (lb > loudSm) 0.40f else 1.3f)))
        reactK += (reactGoal - reactK) * (1f - exp(-dt / 0.5f))
        drift += dt / SG_DRIFT_S
        if (drift >= 1f) drift -= 1f
        driftOff += (driftOffGoal - driftOff) * (1f - exp(-dt / 1.4f))
        if (driftOffGoal > 50f) {
            driftOffGoal -= 50f
            driftOff -= 50f
        }

        phase += dt * (0.062f + 0.010f * loudSm) * playK
        ribbonT += dt * 0.085f * playK
        if (ribbonT >= 100f) ribbonT -= 100f
        if (phase >= SG_SPACING) {
            phase -= SG_SPACING
            if (playK > 0.3f) arrive = 1f
        }
        if (arrive > 0f) arrive = maxOf(0f, arrive - dt / 0.9f)

        if (bufK > 0.01f) {
            jagT += dt
            if (jagT >= 0.06f) {
                jagT = 0f
                refreshJag()
            }
        }
    }

    private fun ensureStrokes(u: Float) {
        if (strokeU == u) return
        strokeU = u
        glowStroke = Stroke(width = 7f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        coreStroke = Stroke(width = 1.7f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        packetGlowStroke = Stroke(width = 8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        packetCoreStroke = Stroke(width = 3f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        ribbonStroke = Stroke(width = 16f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        stemGlowStroke = Stroke(width = 5f * u, cap = StrokeCap.Round)
        stemCoreStroke = Stroke(width = 1.8f * u, cap = StrokeCap.Round)
        ringStroke = Stroke(width = 1.6f * u)
        dishStroke = Stroke(width = 1.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    /** Рисовать после [EarthGlobe.drawGlobe] в том же кадре. [alpha] - степень включения режима FOCUS 0..1. */
    fun draw(ds: DrawScope, earth: EarthGlobe, cx: Float, cy: Float, u: Float, alpha: Float) {
        labelAs[0] = 0f
        labelAs[1] = 0f
        if (alpha <= 0.01f || !hasSt) return
        if (earth.projectedRadius < 8f) return
        val zoom = earth.userZoom.coerceAtLeast(1f)
        // при приближении дуга и импульсы тоньше (до 0,4 от обычной), вышки крупнее (до 1,5)
        val zk = (1f / sqrt(zoom)).coerceIn(0.4f, 1f)
        val tk = (1f + 0.2f * (zoom - 1f)).coerceIn(1f, 1.5f)
        ensureStrokes(u * (Math.round(zk * 20f) / 20f))
        hz = 1f / zoom
        towerK = tk
        // цвет вышки станции: медленный дрейф по палитре; при включённой кнопке насыщенность чуть следует за громкостью
        val sat = 1f - 0.18f * (1f - loudSm) * reactK
        tCol = sgPalette(drift + driftOff, sat)

        val ap = appear * appear * (3f - 2f * appear)
        if (hasArc && !near) {
            projectArc(earth, cx, cy, u)
            drawArc(ds, u * (Math.round(zk * 20f) / 20f), alpha * ap)
        }
        val hs = 1f + 0.18f * loudSm * playK
        if (oldK > 0.01f) {
            val oe = oldK * oldK * (3f - 2f * oldK)
            drawTower(ds, earth, oax, oay, oaz, cx, cy, u * tk, alpha * oe, hs, true, -1)
        }
        drawTower(ds, earth, ax, ay, az, cx, cy, u * tk, alpha * ap, hs, true, 0)
        if (hasUser && !near) {
            val ux = if (hasArc) nx[SG_SEG] else bx
            val uy = if (hasArc) ny[SG_SEG] else by
            val uz = if (hasArc) nz[SG_SEG] else bz
            drawTower(ds, earth, ux, uy, uz, cx, cy, u * tk, alpha, hs, false, 1)
        }
        if (stLabelHidden) labelAs[0] = 0f
    }

    private fun projectArc(earth: EarthGlobe, cx: Float, cy: Float, u: Float) {
        val amp = 0.006f + 0.022f * loudSm
        val o = tmp
        val mk = morphK
        for (i in 0..SG_SEG) {
            val t = tt[i]
            var vx: Float
            var vy: Float
            var vz: Float
            var r0: Float
            if (mk < 0.999f) {
                // Плавная перестройка дуги: интерполяция единичных векторов с нормализацией + радиус.
                var x = mrX[i] + (nx[i] - mrX[i]) * mk
                var y = mrY[i] + (ny[i] - mrY[i]) * mk
                var z = mrZ[i] + (nz[i] - mrZ[i]) * mk
                val l = sqrt(x * x + y * y + z * z)
                if (l > 1e-5f) {
                    x /= l; y /= l; z /= l
                } else {
                    x = nx[i]; y = ny[i]; z = nz[i]
                }
                vx = x; vy = y; vz = z
                r0 = mrR[i] + (baseR[i] - mrR[i]) * mk
            } else {
                vx = nx[i]; vy = ny[i]; vz = nz[i]
                r0 = baseR[i]
            }
            var r = 1f + (r0 - 1f) * hz
            if (playK > 0.001f) {
                val w = sin(SG_TWO_PI * (4.5f * t - 1.1f * time)) * 0.7f + sin(SG_TWO_PI * (9f * t - 1.7f * time)) * 0.3f
                r += playK * amp * hz * env[i] * w
            }
            if (bufK > 0.001f) r += bufK * 0.028f * hz * env[i] * jag[i]
            earth.project(vx * r, vy * r, vz * r, cx, cy, o)
            px[i] = o[0]
            py[i] = o[1]
            // дуга рисуется только на обращённой к зрителю стороне: часть за горизонтом не торчит в космос
            vis[i] = o[2] > -0.02f
        }
        if (bufK > 0.001f) {
            // рваная дрожь поперёк дуги
            for (i in 1 until SG_SEG) {
                val dx = px[i + 1] - px[i - 1]
                val dy = py[i + 1] - py[i - 1]
                val l = hypot(dx, dy)
                if (l > 1e-3f) {
                    val j = jag[SG_SEG - i] * bufK * 4f * u / l
                    px[i] += -dy * j
                    py[i] += dx * j
                }
            }
        }
    }

    /** Один Path на всё: строится заново (reset, moveTo, lineTo) для каждого штриха. */
    private fun appendRange(fa: Float, fb: Float, gaps: Boolean) {
        path.reset()
        var down = false
        val i0 = floor(fa).toInt().coerceIn(0, SG_SEG)
        val i1 = ceil(fb).toInt().coerceIn(0, SG_SEG)
        for (i in i0..i1) {
            var x = px[i]
            var y = py[i]
            var v = vis[i]
            if (i < fa && i < SG_SEG) {
                val f = fa - i
                x = px[i] + (px[i + 1] - px[i]) * f
                y = py[i] + (py[i + 1] - py[i]) * f
                v = vis[i] && vis[i + 1]
            } else if (i > fb && i > 0) {
                val f = i - fb
                x = px[i] + (px[i - 1] - px[i]) * f
                y = py[i] + (py[i - 1] - py[i]) * f
                v = vis[i] && vis[i - 1]
            }
            if (!v) {
                down = false
                continue
            }
            if (!down || (gaps && gap[i])) path.moveTo(x, y) else path.lineTo(x, y)
            down = true
        }
    }

    private fun drawArc(ds: DrawScope, u: Float, alpha: Float) {
        val col = sgMix(tCol, SgRed, bufK)
        val flick = 1f - bufK * 0.45f * (0.5f + 0.5f * jag[5])
        val arcA = (0.30f + 0.40f * playK + 0.55f * bufK) * alpha * flick

        appendRange(0f, SG_SEG.toFloat(), bufK > 0.5f)
        ds.drawPath(path = path, color = col, alpha = arcA * 0.35f, style = glowStroke, blendMode = BlendMode.Plus)
        ds.drawPath(path = path, color = col, alpha = arcA, style = coreStroke)

        // буферизация: искры на концах разрывов
        if (bufK > 0.5f) {
            val sa = bufK * alpha * flick
            for (i in 3 until SG_SEG - 2) {
                if (gap[i] && vis[i] && vis[i - 1]) {
                    ds.drawCircle(color = SgAmber, radius = 1.8f * u, center = Offset(px[i], py[i]), alpha = 0.9f * sa)
                    ds.drawCircle(color = SgRed, radius = 4.5f * u, center = Offset(px[i - 1], py[i - 1]), alpha = 0.35f * sa)
                }
            }
        }

        // эфир: две длинные мягкие «ленты света» медленно тянутся от станции к пользователю (проход ~12 с, без точек и вспышек)
        if (playK > 0.02f) {
            val tint = sgMix(tCol, SgPink, 0.35f * loudSm)
            for (j in 0..1) {
                var s = ribbonT + j * 0.5f
                s -= floor(s)
                val env = sin(SG_PI * s)
                val pa = playK * alpha * env * env
                if (pa > 0.01f) {
                    val head = s * SG_SEG
                    val len = SG_SEG * 0.50f
                    // хвост из трёх вложенных слоёв: длинный бледный, средний и короткий яркий у головы
                    appendRange(maxOf(0f, head - len), head, false)
                    ds.drawPath(path = path, color = tint, alpha = 0.10f * pa, style = ribbonStroke, blendMode = BlendMode.Plus)
                    appendRange(maxOf(0f, head - len * 0.62f), head, false)
                    ds.drawPath(path = path, color = tint, alpha = 0.20f * pa, style = packetGlowStroke, blendMode = BlendMode.Plus)
                    appendRange(maxOf(0f, head - len * 0.30f), head, false)
                    ds.drawPath(path = path, color = SgWhite, alpha = 0.45f * pa, style = packetCoreStroke)
                }
            }
        }
    }

    private fun drawTower(
        ds: DrawScope, earth: EarthGlobe, vx: Float, vy: Float, vz: Float,
        cx: Float, cy: Float, u0: Float, alpha: Float, hs: Float, transmitter: Boolean, idx: Int
    ) {
        val u = u0 * 1.3f
        val o = tmp
        earth.project(vx, vy, vz, cx, cy, o)
        val bvz = o[2]
        if (bvz < -0.02f) return
        val bxp = o[0]
        val byp = o[1]
        val fade = ((bvz + 0.02f) * 6f).coerceIn(0f, 1f) * alpha
        if (fade <= 0.005f) return
        val th = 1f + SG_TOWER_H * hz * towerK
        earth.project(vx * th, vy * th, vz * th, cx, cy, o)
        val tx = o[0]
        val ty = o[1]
        if (o[2] < 0f && o[3] * o[3] + o[4] * o[4] < 1f) return
        val ox = o[3]
        val oy = -o[4]
        val base = Offset(bxp, byp)
        val tip = Offset(tx, ty)
        val col = if (transmitter) tCol else SgPink
        val dx = tx - bxp
        val dy = ty - byp
        val len = sqrt(dx * dx + dy * dy)

        // основание: мягкий ореол и яркая точка
        ds.drawCircle(color = col, radius = 14f * u * hs, center = base, alpha = 0.12f * fade, blendMode = BlendMode.Plus)
        ds.drawCircle(color = col, radius = 4f * u, center = base, alpha = 0.70f * fade)

        if (len > 2f) {
            val qx = -dy / len
            val qy = dx / len
            // площадка у основания
            ds.drawLine(color = col, start = Offset(bxp - qx * 9f * u, byp - qy * 9f * u), end = Offset(bxp + qx * 9f * u, byp + qy * 9f * u), strokeWidth = 2.4f * u, alpha = 0.80f * fade, cap = StrokeCap.Round)
            // решётчатая мачта: две ноги, сужающиеся кверху, и зигзаг между ними
            val wBase = 4.6f * u
            val wTop = 1.4f * u
            val l0x = bxp - qx * wBase
            val l0y = byp - qy * wBase
            val r0x = bxp + qx * wBase
            val r0y = byp + qy * wBase
            val l1x = tx - qx * wTop
            val l1y = ty - qy * wTop
            val r1x = tx + qx * wTop
            val r1y = ty + qy * wTop
            ds.drawLine(color = col, start = base, end = tip, strokeWidth = 8f * u, alpha = 0.18f * fade, cap = StrokeCap.Round, blendMode = BlendMode.Plus)
            ds.drawLine(color = col, start = Offset(l0x, l0y), end = Offset(l1x, l1y), strokeWidth = 2.0f * u, alpha = 0.95f * fade, cap = StrokeCap.Round)
            ds.drawLine(color = col, start = Offset(r0x, r0y), end = Offset(r1x, r1y), strokeWidth = 2.0f * u, alpha = 0.95f * fade, cap = StrokeCap.Round)
            var zx = l0x
            var zy = l0y
            for (k in 1..5) {
                val s = k / 5f
                val w = wBase + (wTop - wBase) * s
                val sd = if (k % 2 == 1) 1f else -1f
                val zx2 = bxp + dx * s + qx * w * sd
                val zy2 = byp + dy * s + qy * w * sd
                ds.drawLine(color = col, start = Offset(zx, zy), end = Offset(zx2, zy2), strokeWidth = 1.3f * u, alpha = 0.65f * fade, cap = StrokeCap.Round)
                zx = zx2
                zy = zy2
            }
            ds.drawLine(color = SgWhite, start = base, end = tip, strokeWidth = 1.0f * u, alpha = 0.50f * fade, cap = StrokeCap.Round)
            if (transmitter) {
                // две перекладины передатчика
                bar(ds, bxp + dx * 0.55f, byp + dy * 0.55f, qx, qy, 8f * u, col, fade)
                bar(ds, bxp + dx * 0.78f, byp + dy * 0.78f, qx, qy, 5.5f * u, col, fade)
                // красный маячок: очень плавное мигание раз в 4 с
                val bk = 0.5f + 0.5f * sin(SG_TWO_PI * time / 4f)
                val bs = bk * bk * (3f - 2f * bk)
                val bpx = bxp + dx * 0.90f + qx * 3f * u
                val bpy = byp + dy * 0.90f + qy * 3f * u
                ds.drawCircle(color = SgRed, radius = 6f * u, center = Offset(bpx, bpy), alpha = 0.30f * bs * fade, blendMode = BlendMode.Plus)
                ds.drawCircle(color = SgRed, radius = 1.8f * u, center = Offset(bpx, bpy), alpha = (0.35f + 0.65f * bs) * fade)
            } else {
                // приёмная антенна: чаша на вершине, раскрыта наружу, с облучателем
                val ul = hypot(ox, oy)
                val nxo = if (ul > 1e-3f) ox / ul else 0f
                val nyo = if (ul > 1e-3f) oy / ul else -1f
                val hw = 11f * u
                val hh = 8f * u
                ds.drawLine(color = col, start = tip, end = Offset(tx + qx * hw + nxo * hh, ty + qy * hw + nyo * hh), strokeWidth = 2.6f * u, alpha = 0.95f * fade, cap = StrokeCap.Round)
                ds.drawLine(color = col, start = tip, end = Offset(tx - qx * hw + nxo * hh, ty - qy * hw + nyo * hh), strokeWidth = 2.6f * u, alpha = 0.95f * fade, cap = StrokeCap.Round)
                val hx = tx + nxo * 7f * u
                val hy = ty + nyo * 7f * u
                ds.drawLine(color = SgWhite, start = tip, end = Offset(hx, hy), strokeWidth = 1.2f * u, alpha = 0.80f * fade, cap = StrokeCap.Round)
                ds.drawCircle(color = SgWhite, radius = 1.8f * u, center = Offset(hx, hy), alpha = 0.90f * fade)
            }
        }
        if (transmitter) {
            // Мягкое дыхание ореола (цикл ~5 с) и кольца, медленно расходящиеся от вышки. Кольцо рождается плавно.
            val breath = 0.5f + 0.5f * sin(SG_TWO_PI * time / SG_BREATH_S)
            val react = 1f + 0.25f * loudSm * reactK
            val live = 0.35f + 0.65f * playK
            val hr = (13f + 9f * breath * playK) * u * react
            ds.drawCircle(color = col, radius = hr * 2.1f, center = tip, alpha = 0.06f * fade * live, blendMode = BlendMode.Plus)
            ds.drawCircle(color = col, radius = hr * 1.25f, center = tip, alpha = 0.13f * fade * live, blendMode = BlendMode.Plus)
            ds.drawCircle(color = col, radius = hr * 0.6f, center = tip, alpha = 0.26f * fade * live, blendMode = BlendMode.Plus)
            if (playK > 0.02f) {
                val amp = fade * playK * (1f + 0.35f * loudSm * reactK)
                for (j in 0 until 3) {
                    var ph = time / SG_BREATH_S + j / 3f
                    ph -= floor(ph)
                    val e = ph * ph * (3f - 2f * ph)
                    val fr = 1f - ph
                    val rs = minOf(1f, ph * 5f)
                    val ra = fr * fr * 0.46f * amp * rs * rs * (3f - 2f * rs)
                    if (ra > 0.01f) {
                        val rr = (7f + 50f * e) * u * react
                        ds.drawCircle(color = col, radius = rr, center = tip, alpha = (ra * 0.28f).coerceAtMost(1f), style = glowStroke, blendMode = BlendMode.Plus)
                        ds.drawCircle(color = col, radius = rr, center = tip, alpha = ra.coerceAtMost(1f), style = ringStroke)
                    }
                }
            }
        }

        // верхушка
        ds.drawCircle(color = col, radius = 11f * u * hs, center = tip, alpha = 0.18f * fade, blendMode = BlendMode.Plus)
        ds.drawCircle(color = SgWhite, radius = 2.4f * u, center = tip, alpha = fade)
        ds.drawCircle(color = col, radius = 4.2f * u, center = tip, alpha = 0.55f * fade, blendMode = BlendMode.Plus)

        // флаг страны у основания вышки
        val code = if (transmitter) stCode else userCode
        if (code.isNotBlank()) {
            RadioFlagBadge.draw(ds, bxp + 12f * u, byp + 8f * u, u, code, 8.5f, fade, col)
        }

        // приёмная вышка: расходящиеся волны приёма, медленные (период ~3.6 с), кольцо рождается плавно
        if (!transmitter && playK > 0.04f) {
            val boost = 1f + 0.9f * rxK
            val rings = if (rxK > 0.5f) 3 else 2
            for (j in 0 until rings) {
                val ph = (time * 0.28f + j / rings.toFloat()) % 1f
                val fr = 1f - ph
                val rs = minOf(1f, ph * 5f)
                val ra = fr * fr * 0.55f * playK * fade * boost * rs * rs * (3f - 2f * rs)
                if (ra > 0.01f) {
                    val rr = (6f + 30f * ph) * u
                    ds.drawCircle(color = SgCyan, radius = rr, center = tip, alpha = ra.coerceAtMost(1f), style = ringStroke)
                }
            }
        }

        // кольцо "сигнал дошёл" на приёмнике
        if (!transmitter && arrive > 0f) {
            val rr = (6f + 30f * (1f - arrive)) * u
            ds.drawCircle(color = SgCyan, radius = rr, center = tip, alpha = 0.65f * arrive * fade, style = ringStroke)
        }

        if (idx >= 0) {
            labelXs[idx] = tx
            labelYs[idx] = ty - 12f * u0
            labelAs[idx] = fade
        }
    }

    private fun bar(ds: DrawScope, mx: Float, my: Float, qx: Float, qy: Float, half: Float, col: Color, fade: Float) {
        ds.drawLine(
            color = col,
            start = Offset(mx - qx * half, my - qy * half),
            end = Offset(mx + qx * half, my + qy * half),
            strokeWidth = half * 0.32f,
            alpha = 0.85f * fade,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Плавающая подпись вышки (флаг + город или станция). Позиция и прозрачность читаются из [RadioSignalLayer] внутри
 * graphicsLayer-блока по кадровому счётчику [tick], поэтому рекомпозиции на каждый кадр нет; подпись центрируется над вершиной вышки.
 * Должна лежать в Box, который заполняет тот же экран, что и Canvas глобуса.
 */
@Composable
fun RadioSignalLabel(
    caption: String,
    text: String,
    layer: RadioSignalLayer,
    index: Int,
    tick: MutableLongState,
    accent: Color
) {
    Box(
        Modifier
            .graphicsLayer {
                @Suppress("UNUSED_VARIABLE")
                val t = tick.longValue
                alpha = layer.labelAlpha(index)
                translationX = layer.labelX(index) - size.width * 0.5f
                translationY = layer.labelY(index) - size.height - 4f * density
            }
            .clip(RoundedCornerShape(12.dp))
            .background(RadioGlass)
            .border(1.dp, RadioGlassEdge, RoundedCornerShape(12.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (caption.isNotBlank()) {
                Text(
                    text = caption,
                    color = accent,
                    fontSize = 8.sp,
                    letterSpacing = 1.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
            Text(
                text = text,
                color = RadioInk,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
