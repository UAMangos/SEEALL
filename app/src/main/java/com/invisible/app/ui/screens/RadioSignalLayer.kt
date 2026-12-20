package com.invisible.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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

/** Число сегментов дуги (узлов на один больше). */
private const val SG_SEG = 56

/** Высота обеих вышек в радиусах шара. */
private const val SG_TOWER_H = 0.085f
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

/** Точка пользователя для приёмной антенны: GPS либо центр страны. */
class RadioUserSpot(val lat: Double, val lon: Double, val code: String)

/** Слишком старую или грубую последнюю точку не берём: лучше центр страны, чем чужой город. */
private const val RADIO_LOCATION_MAX_AGE_MS = 6L * 60L * 60L * 1000L
private const val RADIO_LOCATION_MAX_ACCURACY_M = 50_000f

/**
 * Место пользователя: последняя известная GPS-точка (если разрешение уже выдано, запрос не показывается),
 * иначе центр страны устройства (сеть/SIM, затем Locale — та же логика, что у стартового каталога).
 * null - привязать не к чему. Вызывать вне главного потока.
 */
fun resolveRadioUserSpot(context: Context): RadioUserSpot? {
    val loc = radioLastKnownLocation(context)
    if (loc != null) {
        val c = RadioBrowserApi.nearestCountry(loc.latitude, loc.longitude)
        return RadioUserSpot(loc.latitude, loc.longitude, c?.code ?: "")
    }
    val cc = deviceCountry(context)
    val c = RadioBrowserApi.centerOf(cc) ?: return null
    return RadioUserSpot(c.lat, c.lon, c.code)
}

@SuppressLint("MissingPermission")
private fun radioLastKnownLocation(context: Context): Location? {
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!fine && !coarse) return null
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    var best: Location? = null
    val now = System.currentTimeMillis()
    val providers = arrayOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
    for (p in providers) {
        try {
            val l = lm.getLastKnownLocation(p) ?: continue
            if (l.latitude == 0.0 && l.longitude == 0.0) continue
            if (now - l.time > RADIO_LOCATION_MAX_AGE_MS) continue
            if (l.hasAccuracy() && l.accuracy > RADIO_LOCATION_MAX_ACCURACY_M) continue
            val b = best
            if (b == null || l.time > b.time) best = l
        } catch (_: Exception) {
        }
    }
    return best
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
    private var ax = 1f
    private var ay = 0f
    private var az = 0f
    private var bx = 1f
    private var by = 0f
    private var bz = 0f

    /** Центр между вышками (для камеры при входе в FOCUS). */
    var hasMid = false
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
    private var flowK = 0f
    private var bufK = 0f
    private var bassSm = 0f
    private var phase = 0f
    private var arrive = 0f
    private var jagT = 0f
    private var rng = 0x2545F491

    /** Множитель высоты над поверхностью: 1/зум, чтобы дуга и вышки не уезжали за экран при приближении. */
    private var hz = 1f

    // ---- результат последнего draw для плавающих подписей ----
    private val labelXs = FloatArray(2)
    private val labelYs = FloatArray(2)
    private val labelAs = FloatArray(2)
    private val capText = arrayOf("ПЕРЕДАЧА", "ПРИЁМ")
    private val lblText = arrayOf("", "")
    private val lblRect = RectF()
    private val lblBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE0081020.toInt() }
    private val lblEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val lblCap = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val lblTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEAF6FF.toInt(); isFakeBoldText = true }

    /** Тексты подписей (вызывает [RadioSignalLabel]); рисуются прямо на холсте, без отставания на кадр. */
    fun setLabelText(i: Int, caption: String, text: String) {
        if (i !in 0..1) return
        capText[i] = caption
        lblText[i] = radioTruncate(text, 24)
    }

    private fun drawLabel(ds: DrawScope, i: Int, x: Float, y: Float, u: Float, col: Color, a: Float) {
        if (a <= 0.02f || lblText[i].isEmpty()) return
        val nc = ds.drawContext.canvas.nativeCanvas
        lblCap.textSize = 8.5f * u * 1.15f
        lblTxt.textSize = 12.5f * u * 1.15f
        lblCap.color = col.toArgb()
        lblEdge.color = col.toArgb()
        lblEdge.strokeWidth = 1.2f * u
        val capW = lblCap.measureText(capText[i])
        val txtW = lblTxt.measureText(lblText[i])
        val w = maxOf(capW, txtW) + 18f * u
        val h = 32f * u
        var left = x - w * 0.5f
        val maxL = ds.size.width - w - 4f * u
        if (left > maxL) left = maxL
        if (left < 4f * u) left = 4f * u
        var top = y - h - 6f * u
        if (top < 4f * u) top = y + 22f * u
        val ia = (a * 255f).toInt().coerceIn(0, 255)
        lblBg.alpha = (ia * 0.88f).toInt()
        lblEdge.alpha = (ia * 0.75f).toInt()
        lblCap.alpha = ia
        lblTxt.alpha = ia
        lblRect.set(left, top, left + w, top + h)
        nc.drawRoundRect(lblRect, 11f * u, 11f * u, lblBg)
        nc.drawRoundRect(lblRect, 11f * u, 11f * u, lblEdge)
        nc.drawText(capText[i], left + (w - capW) * 0.5f, top + 12.5f * u, lblCap)
        nc.drawText(lblText[i], left + (w - txtW) * 0.5f, top + 26f * u, lblTxt)
    }

    // ---- кисти ----
    private var strokeU = 0f
    private var glowStroke = Stroke(1f)
    private var coreStroke = Stroke(1f)
    private var packetGlowStroke = Stroke(1f)
    private var packetCoreStroke = Stroke(1f)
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
        userCode: String = ""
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
        // Координаты станций в Radio Browser вводят люди: бывают в океане, в соседней стране, с перепутанными знаками.
        // Если точка слишком далеко от своей страны по офлайн-таблице, ставим вышку в центр страны (стабильно, без «ухода в океан»).
        var sLat = stLat
        var sLon = stLon
        if (sLat != null && sLon != null && stCode.length == 2) {
            val c = RadioBrowserApi.centerOf(stCode)
            if (c != null) {
                val lim = RadioBrowserApi.radiusKmOf(stCode) * 2.2 + 120.0
                if (RadioBrowserApi.distanceKm(sLat.toDouble(), sLon.toDouble(), c.lat, c.lon) > lim) {
                    sLat = c.lat.toFloat()
                    sLon = c.lon.toFloat()
                }
            }
        }
        if (sLat != null && sLon != null) {
            val la = sLat * SG_DEG2RAD
            val lo = sLon * SG_DEG2RAD
            ax = cos(la) * cos(lo)
            ay = cos(la) * sin(lo)
            az = sin(la)
            hasSt = true
            midLat = sLat
            midLon = sLon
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
        if (hasSt && hasUser) {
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
        val peak = 0.05f + 0.20f * (om / SG_PI)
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

        flowK = maxOf(playK, 0.35f * (1f - bufK))
        phase += dt * (0.30f + 0.25f * bassSm) * flowK
        if (phase >= SG_SPACING) {
            phase -= SG_SPACING
            if (flowK > 0.3f) arrive = 1f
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
        ensureStrokes(u)
        hz = 1f / earth.userZoom.coerceAtLeast(1f)

        if (hasArc) {
            projectArc(earth, cx, cy, u)
            drawArc(ds, u, alpha)
        }
        val hs = 1f + 0.30f * bassSm * playK
        drawTower(ds, earth, ax, ay, az, cx, cy, u, alpha, hs, true, 0)
        if (hasUser) {
            val ux = if (hasArc) nx[SG_SEG] else bx
            val uy = if (hasArc) ny[SG_SEG] else by
            val uz = if (hasArc) nz[SG_SEG] else bz
            drawTower(ds, earth, ux, uy, uz, cx, cy, u, alpha, hs, false, 1)
        }
    }

    private fun projectArc(earth: EarthGlobe, cx: Float, cy: Float, u: Float) {
        val amp = 0.006f + 0.022f * bassSm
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
            // точка за диском шара скрыта; за краем (вне диска) видна
            vis[i] = !(o[2] < 0f && o[3] * o[3] + o[4] * o[4] < 1f)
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
        val col = sgMix(SgCyan, SgRed, bufK)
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

        // эфир: три неоновых импульса от станции к пользователю
        if (flowK > 0.02f) {
            val tint = sgMix(SgCyan, SgPink, 0.55f * bassSm)
            val tail = SG_SEG * 0.14f
            for (j in 0..2) {
                val s = phase + j * SG_SPACING
                val head = s * SG_SEG
                val fadeIn = minOf(1f, s * 8f)
                val pa = flowK * alpha * fadeIn
                appendRange(maxOf(0f, head - tail), head, false)
                ds.drawPath(path = path, color = tint, alpha = 0.32f * pa, style = packetGlowStroke, blendMode = BlendMode.Plus)
                appendRange(maxOf(0f, head - tail * 0.55f), head, false)
                ds.drawPath(path = path, color = SgWhite, alpha = 0.90f * pa, style = packetCoreStroke)
                val i = head.toInt().coerceIn(0, SG_SEG - 1)
                if (vis[i] && vis[i + 1]) {
                    val f = head - i
                    val hx = px[i] + (px[i + 1] - px[i]) * f
                    val hy = py[i] + (py[i + 1] - py[i]) * f
                    val hr = 1f + 0.5f * bassSm
                    ds.drawCircle(color = tint, radius = 9f * u * hr, center = Offset(hx, hy), alpha = 0.28f * pa, blendMode = BlendMode.Plus)
                    ds.drawCircle(color = SgWhite, radius = 2.6f * u, center = Offset(hx, hy), alpha = pa)
                }
            }
        }
    }

    private fun drawTower(
        ds: DrawScope, earth: EarthGlobe, vx: Float, vy: Float, vz: Float,
        cx: Float, cy: Float, u: Float, alpha: Float, hs: Float, transmitter: Boolean, idx: Int
    ) {
        val o = tmp
        earth.project(vx, vy, vz, cx, cy, o)
        val bvz = o[2]
        if (bvz < -0.02f) return
        val bxp = o[0]
        val byp = o[1]
        val fade = ((bvz + 0.02f) * 6f).coerceIn(0f, 1f) * alpha
        val th = 1f + SG_TOWER_H * hz
        earth.project(vx * th, vy * th, vz * th, cx, cy, o)
        val tx = o[0]
        val ty = o[1]
        if (o[2] < 0f && o[3] * o[3] + o[4] * o[4] < 1f) return
        val ox = o[3]
        val oy = -o[4]
        val base = Offset(bxp, byp)
        val tip = Offset(tx, ty)
        val col = if (transmitter) SgCyan else SgPink

        // основание
        ds.drawCircle(color = col, radius = 20f * u * hs, center = base, alpha = 0.16f * fade)
        ds.drawCircle(color = col, radius = 4.6f * u, center = base, alpha = 0.85f * fade)
        // ствол
        ds.drawLine(color = col, start = base, end = tip, strokeWidth = stemGlowStroke.width, alpha = 0.22f * fade, cap = StrokeCap.Round)
        ds.drawLine(color = SgWhite, start = base, end = tip, strokeWidth = stemCoreStroke.width, alpha = 0.92f * fade, cap = StrokeCap.Round)

        val dx = tx - bxp
        val dy = ty - byp
        val len = sqrt(dx * dx + dy * dy)
        if (len > 2f) {
            val qx = -dy / len
            val qy = dx / len
            if (transmitter) {
                // две перекладины передающей вышки
                bar(ds, bxp + dx * 0.5f, byp + dy * 0.5f, qx, qy, 4.8f * u, col, fade)
                bar(ds, bxp + dx * 0.75f, byp + dy * 0.75f, qx, qy, 3.2f * u, col, fade)
            } else {
                // приёмная антенна: чаша-"галочка" на вершине, раскрыта наружу
                val ux = ox
                val uy = oy
                val ul = hypot(ux, uy)
                val nxo = if (ul > 1e-3f) ux / ul else 0f
                val nyo = if (ul > 1e-3f) uy / ul else -1f
                val hw = 6.5f * u
                val hh = 5.5f * u
                ds.drawLine(color = col, start = tip, end = Offset(tx + qx * hw + nxo * hh, ty + qy * hw + nyo * hh), strokeWidth = dishStroke.width, alpha = 0.95f * fade, cap = StrokeCap.Round)
                ds.drawLine(color = col, start = tip, end = Offset(tx - qx * hw + nxo * hh, ty - qy * hw + nyo * hh), strokeWidth = dishStroke.width, alpha = 0.95f * fade, cap = StrokeCap.Round)
            }
        }
        // верхушка
        ds.drawCircle(color = col, radius = 15f * u * hs, center = tip, alpha = 0.26f * fade, blendMode = BlendMode.Plus)
        ds.drawCircle(color = SgWhite, radius = 3.2f * u, center = tip, alpha = fade)

        // флаг страны у основания вышки
        val code = if (transmitter) stCode else userCode
        if (code.isNotBlank()) {
            RadioFlagBadge.draw(ds, bxp + 10f * u, byp + 7f * u, u, code, 8.5f, fade, col)
        }

        // приёмная вышка: расходящиеся волны приёма (усилены, когда камера возвращается к пользователю)
        if (!transmitter && playK > 0.04f) {
            val boost = 1f + 0.9f * rxK
            val rings = if (rxK > 0.5f) 3 else 2
            for (j in 0 until rings) {
                val ph = (time * 0.85f + j / rings.toFloat()) % 1f
                val fr = 1f - ph
                val ra = fr * fr * 0.55f * playK * fade * boost
                if (ra > 0.01f) {
                    val rr = (5f + 22f * ph) * u
                    ds.drawCircle(color = SgCyan, radius = rr, center = tip, alpha = ra.coerceAtMost(1f), style = ringStroke)
                }
            }
        }

        // кольцо "сигнал дошёл" на приёмнике
        if (!transmitter && arrive > 0f) {
            val rr = (5f + 24f * (1f - arrive)) * u
            ds.drawCircle(color = SgCyan, radius = rr, center = tip, alpha = 0.65f * arrive * fade, style = ringStroke)
        }

        labelXs[idx] = tx
        labelYs[idx] = ty - 6f * u
        labelAs[idx] = fade
        drawLabel(ds, idx, tx, ty, u, col, fade)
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
    // Подпись рисуется самим слоем на холсте (см. RadioSignalLayer.drawLabel): так она всегда там, где вышка.
    SideEffect { layer.setLabelText(index, caption, text) }
}
