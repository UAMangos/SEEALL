package com.invisible.app.ui.screens

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import java.util.Locale

/*
 * ORBIT_SHORTWAVE • DX TUNER — центральная 3D-сцена.
 *
 * Zero-GC: все Path / Brush / Stroke / Paint / массивы создаются один раз
 * (при первом layout и при смене размера). В draw-фазе — только примитивы.
 * Перерисовка по кадрам идёт через mutableLongStateOf (читается только в draw-фазе,
 * поэтому рекомпозиции на каждый кадр нет).
 */

const val ORBIT_CITY_KYIV = 0
const val ORBIT_CITY_LONDON = 1
const val ORBIT_CITY_NEW_YORK = 2
const val ORBIT_CITY_TOKYO = 3
const val ORBIT_CITY_BERLIN = 4

/**
 * @param freqMhz            текущая частота (шкала 88..108 MHz), стрелка плавно доворачивается
 * @param stationLatDeg      широта выбранной станции — глобус плавно поворачивается к ней
 * @param stationLonDeg      долгота выбранной станции
 * @param activeCity         индекс активного города (ORBIT_CITY_*) с пульсирующим маячком [LIVE]
 * @param beatFlash          0..1, удар бита — глобус слегка «дышит», ободок вспыхивает
 * @param waveLabel          подпись волны под диском, например "WORLD SERVICE"
 * @param onSwipeStation     горизонтальный свайп: +1 (влево) = следующая станция, -1 (вправо) = предыдущая
 * @param onToggleFullscreen одиночный тап
 * @param onFreqSeek         провод пальцем по шкале частот — сдвиг луча (88..108 MHz)
 * @param onReticleCoords    координаты центра глобуса (прицела) для «Найти рядом»
 * @param markerLat          широты маркеров станций (длина массива = число маркеров, максимум 150)
 * @param markerLon          долготы маркеров станций
 * @param markerActive       индекс активного маркера (текущая станция) или -1
 * @param onMarkerTap        тап по маркеру: индекс станции
 */
@Composable
fun OrbitGlobeTuner(
    modifier: Modifier = Modifier,
    freqMhz: Float = 102.4f,
    stationLatDeg: Float = 50.45f,
    stationLonDeg: Float = 30.52f,
    activeCity: Int = ORBIT_CITY_KYIV,
    beatFlash: Float = 0f,
    waveLabel: String = "WORLD SERVICE",
    onSwipeStation: (delta: Int) -> Unit,
    onToggleFullscreen: () -> Unit,
    onFreqSeek: (Float) -> Unit = {},
    onReticleCoords: (lat: Double, lon: Double) -> Unit = { _, _ -> },
    markerLat: FloatArray = EMPTY_MARKERS,
    markerLon: FloatArray = EMPTY_MARKERS,
    markerActive: Int = -1,
    onMarkerTap: (index: Int) -> Unit = {},
) {
    val scene = remember { Scene() }

    SideEffect {
        scene.inFreq = freqMhz
        scene.inLat = stationLatDeg
        scene.inLon = stationLonDeg
        scene.inCity = activeCity
        scene.inBeat = beatFlash
        scene.inLabel = waveLabel
        scene.inMarkerActive = markerActive
        // XYZ маркеров пересчитываются только при смене самих массивов (не каждый кадр)
        if (scene.mkSrcLat !== markerLat || scene.mkSrcLon !== markerLon) {
            scene.loadMarkers(markerLat, markerLon)
        }
    }

    val currentTap by rememberUpdatedState(onToggleFullscreen)
    val currentSwipe by rememberUpdatedState(onSwipeStation)
    val currentFreqSeek by rememberUpdatedState(onFreqSeek)
    val currentReticle by rememberUpdatedState(onReticleCoords)
    val currentMarkerTap by rememberUpdatedState(onMarkerTap)

    LaunchedEffect(scene) {
        val last = LongArray(1)
        var lastLat = Double.NaN
        var lastLon = Double.NaN
        val onFrame: (Long) -> Unit = { now ->
            val prev = last[0]
            last[0] = now
            var dt = if (prev == 0L) 0.008f else (now - prev) * 1e-9f
            if (dt > 0.05f) dt = 0.05f
            scene.step(dt)
            scene.tick.longValue = now
            if (abs(scene.retLat - lastLat) > 0.05 || abs(scene.retLon - lastLon) > 0.05) {
                lastLat = scene.retLat
                lastLon = scene.retLon
                currentReticle(scene.retLat, scene.retLon)
            }
        }
        while (isActive) {
            withFrameNanosCompat(onFrame)
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { off ->
                    val hit = scene.hitMarker(off.x, off.y)
                    if (hit >= 0) currentMarkerTap(hit) else currentTap()
                })
            }
            .pointerInput(Unit) {
                // Режим выбирается заново на КАЖДЫЙ жест в onDragStart:
                // палец на шкале (диске) — настройка частоты, иначе — вращение глобуса.
                var freqMode = false
                detectDragGestures(
                    onDragStart = { offset ->
                        freqMode = scene.inDisc(offset.x, offset.y)
                        if (freqMode) currentFreqSeek(scene.freqFromX(offset.x))
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        if (freqMode) {
                            currentFreqSeek(scene.freqFromX(change.position.x))
                        } else {
                            // Свободное 3D-вращение: долгота + широта, без возврата
                            // «схватил и тянешь»: поверхность едет за пальцем (градусы на пиксель)
                            scene.dragTargetLon -= amount.x * DRAG_DEG_PER_PX
                            scene.dragTargetLat += amount.y * DRAG_DEG_PER_PX
                        }
                    },
                    // Смена станции свайпом — на карточке эфира и кнопками ⏮ / ⏭;
                    // здесь горизонтальный drag только вращает планету.
                    onDragEnd = { freqMode = false },
                    onDragCancel = { freqMode = false },
                )
            },
    ) {
        if (scene.tick.longValue >= 0L) drawOrbitScene(scene)
    }
}

private suspend fun withFrameNanosCompat(onFrame: (Long) -> Unit) {
    androidx.compose.runtime.withFrameNanos(onFrame)
}

// ───────────────────────── Константы ─────────────────────────

private const val TWO_PI = 6.2831855f
private const val PI_F = 3.1415927f
private const val DEG2RAD = 0.017453292f
private const val DRAG_DEG_PER_PX = 0.30f
private const val MAX_MARKERS = 150
private val EMPTY_MARKERS = FloatArray(0)
private const val FREQ_MIN = 88f
private const val FREQ_MAX = 108f
private const val ANG_LOW = 165f * DEG2RAD   // 88 MHz — слева
private const val ANG_HIGH = 15f * DEG2RAD   // 108 MHz — справа

private val Amber = Color(0xFFFFB347)
private val Coral = Color(0xFFFF6B4A)
private val CyanC = Color(0xFF4FD8FF)
private val Cream = Color(0xFFFFE2D6)

private val AMBER_ARGB: Int = 0xFFFFB347.toInt()
private val CORAL_ARGB: Int = 0xFFFF6B4A.toInt()
private val CYAN_ARGB: Int = 0xFF4FD8FF.toInt()
private val CREAM_ARGB: Int = 0xFFE8D9BC.toInt()

private val CITY_NAME = arrayOf("KYIV", "LONDON", "NEW YORK", "TOKYO", "BERLIN")
private val CITY_SUB = arrayOf("[UA]", "[BBC 6]", "[WNYC]", "[88.5 MHz]", "[RBB 88.8]")
private val CITY_COL = intArrayOf(AMBER_ARGB, CYAN_ARGB, CYAN_ARGB, CORAL_ARGB, AMBER_ARGB)
private val LBL_ALIGN = arrayOf(
    Paint.Align.LEFT, Paint.Align.RIGHT, Paint.Align.RIGHT, Paint.Align.LEFT, Paint.Align.CENTER,
)
private val LBL_DX = floatArrayOf(9f, -9f, -10f, 9f, 0f)
private val LBL_DY = floatArrayOf(-13f, -13f, -8f, -13f, 24f)

private val FREQ_LABELS = arrayOf("88", "92", "96", "100", "104", "108")
private val DISC_RINGS = floatArrayOf(0.30f, 0.55f, 0.78f)
private val WEDGE_W = floatArrayOf(0.10f, 0.24f, 0.42f)
private val WEDGE_A = floatArrayOf(0.12f, 0.08f, 0.05f)
private val SAT_SPEED = floatArrayOf(0.9f, -0.7f, 0.5f)

// ───────────────────────── Геометрия (один раз) ─────────────────────────

private object Geo {
    const val ARC_N = 32
    const val ARC_COUNT = 6
    const val CITY_COUNT = 5
    const val RING_N = 72
    const val RING_COUNT = 3
    const val GRID_LINES = 17

    // lat, lon пары. Полигоны замкнуты неявно.
    private val NA = floatArrayOf(
        70f, -162f, 66f, -168f, 60f, -166f, 55f, -160f, 58f, -152f, 60f, -146f, 56f, -134f,
        49f, -125f, 40f, -124f, 34f, -120f, 28f, -114f, 23f, -110f, 19f, -105f, 16f, -96f,
        15f, -92f, 11f, -86f, 9f, -83f, 8f, -79f, 9f, -82f, 12f, -83f, 15f, -83f, 16f, -88f,
        21f, -87f, 21f, -90f, 19f, -91f, 18f, -94f, 22f, -97f, 26f, -97f, 29f, -94f, 30f, -88f,
        29f, -83f, 25f, -81f, 27f, -80f, 31f, -81f, 35f, -76f, 39f, -74f, 41f, -70f, 44f, -66f,
        47f, -61f, 47f, -53f, 52f, -56f, 58f, -62f, 60f, -64f, 62f, -70f, 58f, -78f, 62f, -78f,
        64f, -86f, 68f, -90f, 70f, -96f, 69f, -108f, 70f, -120f, 69f, -135f, 70f, -145f,
    )
    private val GREENLAND = floatArrayOf(
        60f, -44f, 65f, -52f, 70f, -54f, 76f, -60f, 82f, -50f, 83f, -30f, 80f, -18f, 72f, -22f, 66f, -34f,
    )
    private val SA = floatArrayOf(
        12f, -72f, 11f, -62f, 6f, -55f, 2f, -50f, -2f, -44f, -5f, -36f, -9f, -35f, -14f, -39f,
        -22f, -41f, -25f, -48f, -33f, -52f, -38f, -57f, -42f, -63f, -47f, -66f, -52f, -69f,
        -55f, -68f, -53f, -74f, -45f, -74f, -37f, -73f, -30f, -71f, -23f, -70f, -17f, -72f,
        -13f, -77f, -6f, -81f, -1f, -80f, 3f, -78f, 8f, -77f,
    )
    private val EURASIA = floatArrayOf(
        37f, -9f, 43f, -9f, 44f, -1f, 48f, -5f, 51f, 2f, 54f, 8f, 57f, 8f, 59f, 6f, 62f, 5f,
        66f, 12f, 70f, 20f, 71f, 28f, 69f, 33f, 67f, 41f, 68f, 44f, 68f, 60f, 72f, 70f, 76f, 95f,
        77f, 105f, 73f, 120f, 71f, 132f, 70f, 150f, 69f, 170f, 66f, 178f, 62f, 170f, 60f, 163f,
        56f, 162f, 51f, 156f, 52f, 150f, 59f, 143f, 55f, 135f, 48f, 140f, 43f, 133f, 40f, 129f,
        35f, 129f, 35f, 126f, 38f, 125f, 40f, 122f, 39f, 118f, 37f, 122f, 35f, 119f, 31f, 122f,
        26f, 120f, 22f, 114f, 21f, 108f, 18f, 106f, 12f, 109f, 9f, 105f, 10f, 103f, 6f, 102f,
        2f, 104f, 1f, 103f, 4f, 100f, 8f, 98f, 14f, 98f, 17f, 95f, 21f, 92f, 22f, 89f, 20f, 86f,
        16f, 82f, 13f, 80f, 8f, 77f, 10f, 76f, 15f, 74f, 21f, 72f, 23f, 68f, 25f, 66f, 25f, 57f,
        27f, 56f, 27f, 52f, 30f, 48f, 26f, 50f, 24f, 51f, 24f, 54f, 24f, 56f, 22f, 59f, 17f, 55f,
        13f, 45f, 13f, 43f, 20f, 39f, 28f, 34f, 30f, 33f, 31f, 34f, 36f, 36f, 37f, 30f, 37f, 27f,
        40f, 26f, 41f, 23f, 40f, 23f, 37f, 22f, 39f, 20f, 42f, 18f, 45f, 13f, 44f, 12f, 40f, 18f,
        38f, 16f, 41f, 13f, 44f, 9f, 43f, 6f, 43f, 3f, 41f, 1f, 37f, -1f, 36f, -5f,
    )
    private val AFRICA = floatArrayOf(
        36f, -6f, 36f, 10f, 33f, 12f, 32f, 20f, 31f, 30f, 30f, 32f, 22f, 37f, 15f, 40f, 12f, 44f,
        11f, 51f, 2f, 46f, -4f, 40f, -11f, 40f, -17f, 39f, -25f, 35f, -30f, 31f, -34f, 26f,
        -35f, 20f, -30f, 17f, -22f, 14f, -17f, 12f, -9f, 13f, -4f, 9f, 4f, 9f, 5f, 2f, 5f, -5f,
        4f, -8f, 7f, -12f, 11f, -16f, 15f, -17f, 21f, -17f, 28f, -13f, 32f, -9f,
    )
    private val AUSTRALIA = floatArrayOf(
        -11f, 132f, -12f, 137f, -17f, 141f, -11f, 142f, -19f, 147f, -25f, 153f, -33f, 152f,
        -38f, 147f, -39f, 144f, -35f, 138f, -32f, 134f, -32f, 128f, -34f, 123f, -35f, 117f,
        -31f, 115f, -22f, 114f, -20f, 119f, -15f, 124f, -14f, 129f,
    )
    private val JAPAN = floatArrayOf(
        45f, 142f, 43f, 145f, 38f, 141f, 35f, 140f, 34f, 136f, 34f, 132f, 31f, 131f, 34f, 130f, 37f, 137f, 41f, 140f,
    )
    private val BRITAIN = floatArrayOf(
        58f, -5f, 57f, -2f, 53f, 1f, 51f, 1f, 50f, -5f, 53f, -4f, 55f, -5f,
    )
    private val MADAGASCAR = floatArrayOf(
        -12f, 49f, -16f, 50f, -25f, 47f, -25f, 45f, -17f, 44f,
    )
    private val RAW: Array<FloatArray> =
        arrayOf(NA, GREENLAND, SA, EURASIA, AFRICA, AUSTRALIA, JAPAN, BRITAIN, MADAGASCAR)

    val CONT_COUNT: Int = RAW.size

    val cityLat = floatArrayOf(50.45f, 51.51f, 40.71f, 35.68f, 52.52f)
    val cityLon = floatArrayOf(30.52f, -0.13f, -74.01f, 139.69f, 13.40f)
    val cityXYZ = FloatArray(CITY_COUNT * 3)

    // KYIV–LONDON, LONDON–NEW YORK, KYIV–TOKYO, KYIV–BERLIN, BERLIN–LONDON, NEW YORK–KYIV
    val arcFrom = intArrayOf(0, 1, 0, 0, 4, 2)
    val arcTo = intArrayOf(1, 2, 3, 4, 1, 0)
    val arcXYZ = FloatArray(ARC_COUNT * (ARC_N + 1) * 3)

    val contStart: IntArray
    val contXYZ: FloatArray

    val gridStart = IntArray(GRID_LINES + 1)
    val gridXYZ: FloatArray

    val ringCos = FloatArray(RING_N + 1)
    val ringSin = FloatArray(RING_N + 1)
    val ringRadius = floatArrayOf(1.34f, 1.20f, 1.50f)
    val ringTiltX = floatArrayOf(0.30f, 0.46f, -0.26f)
    val ringTiltZ = floatArrayOf(0.28f, -0.40f, 0.10f)
    val ringPrec = floatArrayOf(0.22f, -0.16f, 0.12f)
    val ringCa = FloatArray(RING_COUNT)
    val ringSa = FloatArray(RING_COUNT)
    val ringCb = FloatArray(RING_COUNT)
    val ringSb = FloatArray(RING_COUNT)

    private fun setVec(dst: FloatArray, idx: Int, latDeg: Float, lonDeg: Float) {
        val la = latDeg * DEG2RAD
        val lo = lonDeg * DEG2RAD
        val cl = cos(la)
        dst[idx] = cl * sin(lo)
        dst[idx + 1] = sin(la)
        dst[idx + 2] = cl * cos(lo)
    }

    private fun segSteps(la0: Float, lo0: Float, la1: Float, lo1: Float): Int {
        val d = max(abs(la1 - la0), abs(lo1 - lo0))
        return max(1, ceil(d / 4f).toInt())
    }

    init {
        for (i in 0 until CITY_COUNT) setVec(cityXYZ, i * 3, cityLat[i], cityLon[i])

        // Орбитальные дуги: slerp между городами + подъём над поверхностью
        for (k in 0 until ARC_COUNT) {
            val a = arcFrom[k] * 3
            val b = arcTo[k] * 3
            val dot = (cityXYZ[a] * cityXYZ[b] + cityXYZ[a + 1] * cityXYZ[b + 1] +
                cityXYZ[a + 2] * cityXYZ[b + 2]).coerceIn(-1f, 1f)
            val om = acos(dot)
            val so = sin(om)
            val lift = 0.07f + 0.22f * om / PI_F
            for (i in 0..ARC_N) {
                val t = i.toFloat() / ARC_N
                val s0 = sin((1f - t) * om) / so
                val s1 = sin(t * om) / so
                val sc = 1f + lift * sin(PI_F * t)
                val o = (k * (ARC_N + 1) + i) * 3
                arcXYZ[o] = (s0 * cityXYZ[a] + s1 * cityXYZ[b]) * sc
                arcXYZ[o + 1] = (s0 * cityXYZ[a + 1] + s1 * cityXYZ[b + 1]) * sc
                arcXYZ[o + 2] = (s0 * cityXYZ[a + 2] + s1 * cityXYZ[b + 2]) * sc
            }
        }

        // Материки: интерполяция сегментов в мировые единичные векторы
        var total = 0
        for (c in RAW) {
            val n = c.size / 2
            for (i in 0 until n) {
                val j = (i + 1) % n
                total += segSteps(c[i * 2], c[i * 2 + 1], c[j * 2], c[j * 2 + 1])
            }
        }
        val cs = IntArray(RAW.size + 1)
        val cx = FloatArray(total * 3)
        var w = 0
        for (ci in RAW.indices) {
            val c = RAW[ci]
            cs[ci] = w
            val n = c.size / 2
            for (i in 0 until n) {
                val j = (i + 1) % n
                val la0 = c[i * 2]
                val lo0 = c[i * 2 + 1]
                val la1 = c[j * 2]
                val lo1 = c[j * 2 + 1]
                val k = segSteps(la0, lo0, la1, lo1)
                for (s in 0 until k) {
                    val f = s.toFloat() / k
                    setVec(cx, w * 3, la0 + (la1 - la0) * f, lo0 + (lo1 - lo0) * f)
                    w++
                }
            }
        }
        cs[RAW.size] = w
        contStart = cs
        contXYZ = cx

        // Сетка: 12 меридианов (шаг 30°) + 5 параллелей (-60..60 шаг 30°)
        val gx = FloatArray((12 * 31 + 5 * 61) * 3)
        var gp = 0
        var line = 0
        for (m in 0 until 12) {
            gridStart[line] = gp
            var lat = -90f
            while (lat <= 90.01f) {
                setVec(gx, gp * 3, lat, m * 30f)
                gp++
                lat += 6f
            }
            line++
        }
        for (p in 0 until 5) {
            gridStart[line] = gp
            val lat = -60f + p * 30f
            var lon = 0f
            while (lon <= 360.01f) {
                setVec(gx, gp * 3, lat, lon)
                gp++
                lon += 6f
            }
            line++
        }
        gridStart[line] = gp
        gridXYZ = gx

        // Декоративные орбитальные кольца
        for (i in 0..RING_N) {
            val th = i * TWO_PI / RING_N
            ringCos[i] = cos(th)
            ringSin[i] = sin(th)
        }
        for (k in 0 until RING_COUNT) {
            ringCa[k] = cos(ringTiltX[k])
            ringSa[k] = sin(ringTiltX[k])
            ringCb[k] = cos(ringTiltZ[k])
            ringSb[k] = sin(ringTiltZ[k])
        }
    }
}

// ───────────────────────── Состояние сцены (всё предвыделено) ─────────────────────────

private class Scene {
    val tick = mutableLongStateOf(0L)

    // входы (пишутся из SideEffect / жестов)
    var inFreq = 102.4f
    var inLat = 50.45f
    var inLon = 30.52f
    var inCity = 0
    var inBeat = 0f
    var inLabel: String = "WORLD SERVICE"
    var dragTargetLon = 0f   // градусы
    var dragTargetLat = 0f   // градусы
    private var lastInLat = Float.NaN
    private var lastInLon = Float.NaN

    // маркеры станций (всё выделено один раз)
    var inMarkerActive = -1
    var mkSrcLat: FloatArray? = null
    var mkSrcLon: FloatArray? = null
    var mkN = 0
    val mkXYZ = FloatArray(MAX_MARKERS * 3)
    val mkSx = FloatArray(MAX_MARKERS)
    val mkSy = FloatArray(MAX_MARKERS)
    val mkVis = FloatArray(MAX_MARKERS)

    fun loadMarkers(lat: FloatArray, lon: FloatArray) {
        mkSrcLat = lat
        mkSrcLon = lon
        val n = min(min(lat.size, lon.size), MAX_MARKERS)
        mkN = n
        for (i in 0 until n) {
            val la = lat[i] * DEG2RAD
            val lo = lon[i] * DEG2RAD
            val cl = cos(la)
            mkXYZ[i * 3] = cl * sin(lo)
            mkXYZ[i * 3 + 1] = sin(la)
            mkXYZ[i * 3 + 2] = cl * cos(lo)
            mkVis[i] = 0f
        }
    }

    /** Ближайший к точке касания видимый маркер (радиус ~24 dp) или -1. */
    fun hitMarker(x: Float, y: Float): Int {
        var best = -1
        var bestD = (24f * u) * (24f * u)
        for (i in 0 until mkN) {
            if (mkVis[i] < 0.3f) continue
            val dx = mkSx[i] - x
            val dy = mkSy[i] - y
            val d = dx * dx + dy * dy
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        return best
    }

    private fun wrap180(a: Float): Float {
        val r = (a + 180f) % 360f
        return (if (r < 0f) r + 360f else r) - 180f
    }
    // координаты центра глобуса (прицела), считаются в step (не в draw)
    var retLat = 0.0
    var retLon = 0.0

    // анимация
    var primed = false
    var time = 0f
    var lonDeg = 30.52f
    var latDeg = 30f
    var rotDragLon = 0f
    var rotDragLat = 0f
    var needle = ANG_LOW
    var beat = 0f
    var pulse = 1f

    // кэш тригонометрии кадра + выход проекции
    var cosL = 1f
    var sinL = 0f
    var cosT = 1f
    var sinT = 0f
    var px = 0f
    var py = 0f
    var pz = 0f

    // layout
    var lw = -1f
    var lh = -1f
    var u = 1f
    var cx = 0f
    var cy = 0f
    var radius = 1f
    var rp = 1f
    var dcx = 0f
    var dcy = 0f
    var drx = 1f
    var dry = 1f
    var ts = 12f

    lateinit var bgGlow: Brush
    lateinit var rimHalo: Brush
    lateinit var body: Brush
    lateinit var limbShade: Brush
    lateinit var innerGlow: Brush

    var sHair: Stroke = Stroke(1f)
    var sThin: Stroke = Stroke(1f)
    var sMed: Stroke = Stroke(1f)
    var sGlow: Stroke = Stroke(1f)
    var sDash: Stroke = Stroke(1f)

    val fillPath = Path()
    val strokePath = Path()
    val gridPath = Path()
    val arcPath = Path()
    val wedge = Path()
    val ringBack = Array(Geo.RING_COUNT) { Path() }
    val ringFront = Array(Geo.RING_COUNT) { Path() }
    private val ringCp = FloatArray(Geo.RING_COUNT)
    private val ringSp = FloatArray(Geo.RING_COUNT)

    val nameP = Paint(Paint.ANTI_ALIAS_FLAG)
    val subP = Paint(Paint.ANTI_ALIAS_FLAG)
    val tickP = Paint(Paint.ANTI_ALIAS_FLAG)
    val capP = Paint(Paint.ANTI_ALIAS_FLAG)
    val dirP = Paint(Paint.ANTI_ALIAS_FLAG)

    val liveSb = StringBuilder(40)
    val capSb = StringBuilder(64)
    val retSb = StringBuilder(56)
    private var keyFc = -1
    private var keyLabel: String? = null
    private var keyRetLat = Double.NaN
    private var keyRetLon = Double.NaN

    init {
        nameP.typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        nameP.letterSpacing = 0.05f
        subP.typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        tickP.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        tickP.textAlign = Paint.Align.CENTER
        capP.typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        capP.textAlign = Paint.Align.CENTER
        capP.letterSpacing = 0.04f
        dirP.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        dirP.textAlign = Paint.Align.CENTER
    }

    // ── шаг анимации ──
    fun step(dt: Float) {
        time += dt
        if (!primed) {
            primed = true
            lonDeg = inLon
            latDeg = inLat * 0.6f
            val tf0 = ((inFreq - FREQ_MIN) / (FREQ_MAX - FREQ_MIN)).coerceIn(0f, 1f)
            needle = ANG_LOW - (ANG_LOW - ANG_HIGH) * tf0
        }
        // новая станция — глобус возвращается к ней (ручной поворот сбрасывается плавно)
        if (inLat != lastInLat || inLon != lastInLon) {
            if (!lastInLat.isNaN()) {
                val w = rotDragLon - wrap180(rotDragLon) // чтобы не крутить лишние обороты назад
                rotDragLon -= w
                dragTargetLon = 0f
                dragTargetLat = 0f
            }
            lastInLat = inLat
            lastInLon = inLon
        }
        val k = 1f - exp(-dt * 3.0f)
        val dl = ((inLon - lonDeg + 540f) % 360f) - 180f
        lonDeg += dl * k
        if (lonDeg > 180f) lonDeg -= 360f else if (lonDeg < -180f) lonDeg += 360f
        latDeg += (inLat * 0.6f - latDeg) * k
        // свободное вращение пальцем (долгота + широта), без возврата в исходную точку
        rotDragLon += (dragTargetLon - rotDragLon) * (1f - exp(-dt * 10f))
        rotDragLat += (dragTargetLat - rotDragLat) * (1f - exp(-dt * 10f))

        // широта вида с учётом ручного поворота не выходит за ±85°
        dragTargetLat = dragTargetLat.coerceIn(-85f - latDeg, 85f - latDeg)

        // прицел = реальный центр видимой полусферы: база + ручной поворот (без sway — стабильно)
        retLat = (latDeg + rotDragLat).coerceIn(-90f, 90f).toDouble()
        retLon = wrap180(lonDeg + rotDragLon).toDouble()

        val tf = ((inFreq - FREQ_MIN) / (FREQ_MAX - FREQ_MIN)).coerceIn(0f, 1f)
        val nt = ANG_LOW - (ANG_LOW - ANG_HIGH) * tf
        needle += (nt - needle) * (1f - exp(-dt * 6f))

        val b = inBeat.coerceIn(0f, 1f)
        beat = if (b > beat) b else max(0f, beat - dt * 3.5f)
        pulse = 1f + 0.035f * beat

        updateStrings()
    }

    private fun updateStrings() {
        // координаты прицела — только при изменении вращения (без аллокаций каждый кадр)
        if (retLat != keyRetLat || retLon != keyRetLon) {
            keyRetLat = retLat
            keyRetLon = retLon
            retSb.setLength(0)
            appendCoord(retSb, retLat, retLon)
        }
        val fc = (inFreq * 100f + 0.5f).toInt()
        if (fc == keyFc && inLabel === keyLabel) return
        keyFc = fc
        keyLabel = inLabel
        liveSb.setLength(0)
        liveSb.append("[LIVE • ")
        appendFixed(liveSb, (inFreq * 10f + 0.5f).toInt(), 1)
        liveSb.append(" MHz]")
        capSb.setLength(0)
        appendFixed(capSb, fc, 2)
        capSb.append(" MHz // ").append(inLabel)
    }

    /** "50°27′N 30°31′E" в StringBuilder (без аллокаций при повторном вызове). */
    private fun appendCoord(sb: StringBuilder, lat: Double, lon: Double) {
        val la = if (lat >= 0.0) 'N' else 'S'
        val lo = if (lon >= 0.0) 'E' else 'W'
        val al = abs(lat)
        val ol = abs(lon)
        val laD = al.toInt()
        val laM = ((al - laD) * 60.0).toInt()
        val loD = ol.toInt()
        val loM = ((ol - loD) * 60.0).toInt()
        sb.append(laD).append('°').append(String.format(Locale.US, "%02d", laM)).append('′').append(la)
        sb.append(' ').append(loD).append('°').append(String.format(Locale.US, "%02d", loM)).append('′').append(lo)
    }

    /** Попадание точки в эллипс диска (шкала частот) — для drag-настройки. */
    fun inDisc(x: Float, y: Float): Boolean {
        if (lw <= 0f) return false
        val dx = (x - dcx) / drx
        val dy = (y - dcy) / dry
        return dx * dx + dy * dy <= 1f
    }

    /** X по ширине диска → частота 88..108 MHz. */
    fun freqFromX(x: Float): Float {
        if (lw <= 0f) return 98f
        val t = ((x - dcx) / (drx * 2f)).coerceIn(-1f, 1f)
        return 88f + (t + 1f) * 10f
    }

    // ── layout (только при смене размера) ──
    fun ensureLayout(w: Float, h: Float) {
        if (w == lw && h == lh) return
        lw = w
        lh = h
        u = w / 400f
        cx = w * 0.5f
        cy = h * 0.355f
        radius = min(w * 0.31f, h * 0.285f)
        drx = min(w * 0.40f, h * 0.38f)
        dry = drx * 0.27f
        dcx = cx
        dcy = h * 0.775f
        ts = w * 0.030f
        val r = radius

        bgGlow = Brush.radialGradient(
            0f to Amber.copy(alpha = 0.12f),
            0.55f to Coral.copy(alpha = 0.04f),
            1f to Color.Transparent,
            center = Offset(cx, cy),
            radius = r * 2.1f,
        )
        rimHalo = Brush.radialGradient(
            0f to Color.Transparent,
            0.70f to Color.Transparent,
            0.80f to Coral.copy(alpha = 0.28f),
            0.84f to Amber.copy(alpha = 0.70f),
            0.90f to Coral.copy(alpha = 0.25f),
            1f to Color.Transparent,
            center = Offset(cx, cy),
            radius = r * 1.22f,
        )
        body = Brush.radialGradient(
            0f to Color(0xFF3A342D),
            0.55f to Color(0xFF1A1714),
            1f to Color(0xFF070605),
            center = Offset(cx - r * 0.30f, cy - r * 0.35f),
            radius = r * 1.55f,
        )
        limbShade = Brush.radialGradient(
            0f to Color.Transparent,
            0.62f to Color.Transparent,
            1f to Color(0x99000000),
            center = Offset(cx, cy),
            radius = r,
        )
        innerGlow = Brush.radialGradient(
            0f to Color.Transparent,
            0.72f to Color.Transparent,
            0.88f to Coral.copy(alpha = 0.16f),
            1f to Amber.copy(alpha = 0.60f),
            center = Offset(cx - r * 0.10f, cy - r * 0.12f),
            radius = r,
        )

        sHair = Stroke(width = 0.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        sThin = Stroke(width = 1.1f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        sMed = Stroke(width = 1.8f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        sGlow = Stroke(width = 5.0f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        sDash = Stroke(
            width = 1.1f * u,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * u, 7f * u), 0f),
        )

        nameP.textSize = ts
        subP.textSize = ts * 0.82f
        tickP.textSize = ts * 0.78f
        capP.textSize = ts * 1.05f
        dirP.textSize = ts * 0.80f
    }

    // ── подготовка кадра ──
    fun prepareFrame() {
        val lon = (lonDeg + rotDragLon + sin(time * 0.21f) * 3f) * DEG2RAD
        val lat = (latDeg + rotDragLat + sin(time * 0.17f) * 2f) * DEG2RAD
        cosL = cos(lon)
        sinL = sin(lon)
        cosT = cos(lat)
        sinT = sin(lat)
        rp = radius * pulse
        buildRings()
        buildContinents()
    }

    /** Мировой вектор → экранные координаты глобуса (px,py = плоскость, pz = глубина). */
    fun rot(wx: Float, wy: Float, wz: Float) {
        val x1 = wx * cosL - wz * sinL
        val z1 = wx * sinL + wz * cosL
        px = x1
        py = wy * cosT - z1 * sinT
        pz = wy * sinT + z1 * cosT
    }

    fun ringPt(k: Int, c: Float, s: Float) {
        val r = Geo.ringRadius[k]
        val x0 = c * r
        val y1 = -s * r * Geo.ringSa[k]
        val z1 = s * r * Geo.ringCa[k]
        val cp = ringCp[k]
        val sp = ringSp[k]
        val x2 = x0 * cp - z1 * sp
        val z2 = x0 * sp + z1 * cp
        px = x2 * Geo.ringCb[k] - y1 * Geo.ringSb[k]
        py = x2 * Geo.ringSb[k] + y1 * Geo.ringCb[k]
        pz = z2
    }

    private fun buildRings() {
        for (k in 0 until Geo.RING_COUNT) {
            val phi = time * Geo.ringPrec[k]
            ringCp[k] = cos(phi)
            ringSp[k] = sin(phi)
            val back = ringBack[k]
            val front = ringFront[k]
            back.rewind()
            front.rewind()
            var prevCls = 0
            var prevX = 0f
            var prevY = 0f
            for (i in 0..Geo.RING_N) {
                ringPt(k, Geo.ringCos[i], Geo.ringSin[i])
                val sx = cx + px * radius
                val sy = cy - py * radius
                val cls = if (pz >= 0f) 1 else if (px * px + py * py > 1f) 2 else 0
                if (cls != 0) {
                    val p = if (cls == 1) front else back
                    if (prevCls == cls) {
                        p.lineTo(sx, sy)
                    } else if (prevCls != 0) {
                        p.moveTo(prevX, prevY)
                        p.lineTo(sx, sy)
                    } else {
                        p.moveTo(sx, sy)
                    }
                }
                prevCls = cls
                prevX = sx
                prevY = sy
            }
        }
    }

    private fun limbArc(p: Path, a0: Float, a1: Float) {
        var d = a1 - a0
        while (d > PI_F) d -= TWO_PI
        while (d < -PI_F) d += TWO_PI
        val steps = (abs(d) / 0.12f).toInt() + 1
        for (i in 1 until steps) {
            val a = a0 + d * i / steps
            p.lineTo(cx + cos(a) * rp, cy - sin(a) * rp)
        }
    }

    /** Заливка и контуры материков с честной отсечкой по видимому полушарию. */
    private fun buildContinents() {
        val fp = fillPath
        val sp = strokePath
        fp.rewind()
        sp.rewind()
        for (ci in 0 until Geo.CONT_COUNT) {
            val st = Geo.contStart[ci]
            val n = Geo.contStart[ci + 1] - st
            var havePrev = false
            var prevVis = false
            var ox = 0f
            var oy = 0f
            var oz = 0f
            var hasExit = false
            var exitAng = 0f
            var hasFirst = false
            var firstAng = 0f
            for (j in 0..n) {
                val o = (st + (if (j == n) 0 else j)) * 3
                rot(Geo.contXYZ[o], Geo.contXYZ[o + 1], Geo.contXYZ[o + 2])
                val nx = px
                val ny = py
                val nz = pz
                val vis = nz > 0f
                if (!havePrev) {
                    if (vis) {
                        val sx = cx + nx * rp
                        val sy = cy - ny * rp
                        fp.moveTo(sx, sy)
                        sp.moveTo(sx, sy)
                    }
                } else if (prevVis && vis) {
                    val sx = cx + nx * rp
                    val sy = cy - ny * rp
                    fp.lineTo(sx, sy)
                    sp.lineTo(sx, sy)
                } else if (prevVis) {
                    val t = oz / (oz - nz)
                    var lx = ox + (nx - ox) * t
                    var ly = oy + (ny - oy) * t
                    val len = sqrt(lx * lx + ly * ly)
                    if (len > 1e-5f) {
                        lx /= len
                        ly /= len
                    }
                    val sx = cx + lx * rp
                    val sy = cy - ly * rp
                    fp.lineTo(sx, sy)
                    sp.lineTo(sx, sy)
                    exitAng = atan2(ly, lx)
                    hasExit = true
                } else if (vis) {
                    val t = oz / (oz - nz)
                    var lx = ox + (nx - ox) * t
                    var ly = oy + (ny - oy) * t
                    val len = sqrt(lx * lx + ly * ly)
                    if (len > 1e-5f) {
                        lx /= len
                        ly /= len
                    }
                    val ang = atan2(ly, lx)
                    val ex = cx + lx * rp
                    val ey = cy - ly * rp
                    if (hasExit) {
                        limbArc(fp, exitAng, ang)
                        fp.lineTo(ex, ey)
                    } else {
                        fp.moveTo(ex, ey)
                        hasFirst = true
                        firstAng = ang
                    }
                    sp.moveTo(ex, ey)
                    val sx = cx + nx * rp
                    val sy = cy - ny * rp
                    fp.lineTo(sx, sy)
                    sp.lineTo(sx, sy)
                }
                havePrev = true
                prevVis = vis
                ox = nx
                oy = ny
                oz = nz
            }
            if (!prevVis && hasExit && hasFirst) limbArc(fp, exitAng, firstAng)
            fp.close()
        }
    }

    // эллипс диска частот
    fun ex(a: Float, r: Float): Float = dcx + drx * r * cos(a)
    fun ey(a: Float, r: Float): Float = dcy + dry * r * sin(a)
}

private fun appendFixed(sb: StringBuilder, scaled: Int, decimals: Int) {
    val div = if (decimals == 1) 10 else 100
    sb.append(scaled / div).append('.')
    val frac = scaled % div
    if (decimals == 2 && frac < 10) sb.append('0')
    sb.append(frac)
}

private fun Paint.argb(base: Int, a: Float) {
    val ai = (a * 255f).toInt().coerceIn(0, 255)
    color = (ai shl 24) or (base and 0x00FFFFFF)
}

private fun DrawScope.text(cs: CharSequence, x: Float, y: Float, p: Paint) {
    drawContext.canvas.nativeCanvas.drawText(cs, 0, cs.length, x, y, p)
}

// ───────────────────────── Рисование ─────────────────────────

private fun DrawScope.drawOrbitScene(s: Scene) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    s.ensureLayout(w, h)
    s.prepareFrame()

    drawRings(s, false)
    drawGlobe(s)
    drawArcs(s)
    drawCities(s)
    drawMarkers(s)
    drawRings(s, true)
    drawDisc(s)
    drawReticle(s)
}

private fun DrawScope.drawRings(s: Scene, front: Boolean) {
    for (k in 0 until Geo.RING_COUNT) {
        val path = if (front) s.ringFront[k] else s.ringBack[k]
        val col = if (k == 1) CyanC else Amber
        val st = when (k) {
            0 -> s.sMed
            1 -> s.sThin
            else -> s.sDash
        }
        if (front) {
            drawPath(path, col, alpha = 0.10f, style = s.sGlow)
            drawPath(path, col, alpha = 0.80f, style = st)
            // «спутник» на кольце
            val th = s.time * SAT_SPEED[k] + k * 2.1f
            s.ringPt(k, cos(th), sin(th))
            if (s.pz >= 0f) {
                val sx = s.cx + s.px * s.radius
                val sy = s.cy - s.py * s.radius
                drawCircle(col, radius = 5f * s.u, center = Offset(sx, sy), alpha = 0.25f)
                drawCircle(col, radius = 2.2f * s.u, center = Offset(sx, sy), alpha = 0.95f)
            }
        } else {
            drawPath(path, col, alpha = 0.30f, style = st)
        }
    }
}

private fun DrawScope.drawGlobe(s: Scene) {
    val c = Offset(s.cx, s.cy)
    val rp = s.rp
    val flash = 0.7f + 0.3f * s.beat

    drawCircle(brush = s.bgGlow, radius = s.radius * 2.1f, center = c, alpha = flash)
    drawCircle(brush = s.rimHalo, radius = s.radius * 1.22f, center = c, alpha = flash)
    drawCircle(brush = s.body, radius = rp, center = c)

    // сетка меридианов / параллелей
    val g = s.gridPath
    g.rewind()
    for (l in 0 until Geo.GRID_LINES) {
        var pen = false
        for (i in Geo.gridStart[l] until Geo.gridStart[l + 1]) {
            val o = i * 3
            s.rot(Geo.gridXYZ[o], Geo.gridXYZ[o + 1], Geo.gridXYZ[o + 2])
            if (s.pz > 0.01f) {
                val x = s.cx + s.px * rp
                val y = s.cy - s.py * rp
                if (pen) g.lineTo(x, y) else g.moveTo(x, y)
                pen = true
            } else {
                pen = false
            }
        }
    }
    drawPath(g, Amber, alpha = 0.15f, style = s.sHair)

    // материки: заливка + мягкое свечение + контур
    drawPath(s.fillPath, Amber, alpha = 0.17f)
    drawPath(s.strokePath, Amber, alpha = 0.14f, style = s.sGlow)
    drawPath(s.strokePath, Amber, alpha = 0.90f, style = s.sThin)

    // объём: затемнение к краю + тёплое внутреннее свечение ободка
    drawCircle(brush = s.limbShade, radius = rp, center = c)
    drawCircle(brush = s.innerGlow, radius = rp, center = c, alpha = flash)

    // ободок
    drawCircle(Coral, radius = rp + 1.2f * s.u, center = c, alpha = 0.35f + 0.4f * s.beat, style = s.sThin)
    drawCircle(Amber, radius = rp, center = c, alpha = 0.55f + 0.35f * s.beat, style = s.sMed)
}

private fun DrawScope.drawArcs(s: Scene) {
    val rp = s.rp
    val u = s.u
    val n = Geo.ARC_N
    for (k in 0 until Geo.ARC_COUNT) {
        val path = s.arcPath
        path.rewind()
        var pen = false
        val base = k * (n + 1) * 3
        for (i in 0..n) {
            val o = base + i * 3
            s.rot(Geo.arcXYZ[o], Geo.arcXYZ[o + 1], Geo.arcXYZ[o + 2])
            val vis = s.pz > 0f || (s.px * s.px + s.py * s.py) > 1.02f
            if (vis) {
                val x = s.cx + s.px * rp
                val y = s.cy - s.py * rp
                if (pen) path.lineTo(x, y) else path.moveTo(x, y)
                pen = true
            } else {
                pen = false
            }
        }
        val touchesActive = Geo.arcFrom[k] == s.inCity || Geo.arcTo[k] == s.inCity
        val col = if (touchesActive) Coral else if (k % 2 == 0) CyanC else Amber
        drawPath(path, col, alpha = 0.16f + 0.10f * s.beat, style = s.sGlow)
        drawPath(path, col, alpha = if (touchesActive) 0.95f else 0.75f, style = s.sThin)

        // бегущий импульс сигнала
        val tt = (s.time * 0.22f + k * 0.37f) % 1f
        val f = tt * n
        val i0 = min(f.toInt(), n - 1)
        val fr = f - i0
        val a = base + i0 * 3
        val b = a + 3
        s.rot(
            Geo.arcXYZ[a] + (Geo.arcXYZ[b] - Geo.arcXYZ[a]) * fr,
            Geo.arcXYZ[a + 1] + (Geo.arcXYZ[b + 1] - Geo.arcXYZ[a + 1]) * fr,
            Geo.arcXYZ[a + 2] + (Geo.arcXYZ[b + 2] - Geo.arcXYZ[a + 2]) * fr,
        )
        if (s.pz > 0f || (s.px * s.px + s.py * s.py) > 1.02f) {
            val dx = s.cx + s.px * rp
            val dy = s.cy - s.py * rp
            drawCircle(col, radius = 5.5f * u, center = Offset(dx, dy), alpha = 0.28f)
            drawCircle(Cream, radius = 1.9f * u, center = Offset(dx, dy), alpha = 0.95f)
        }
    }
}

private fun DrawScope.drawCities(s: Scene) {
    val u = s.u
    val rp = s.rp
    for (i in 0 until Geo.CITY_COUNT) {
        val o = i * 3
        s.rot(Geo.cityXYZ[o], Geo.cityXYZ[o + 1], Geo.cityXYZ[o + 2])
        if (s.pz < 0.04f) continue
        val sx = s.cx + s.px * rp
        val sy = s.cy - s.py * rp
        val vis = ((s.pz - 0.04f) / 0.30f).coerceIn(0f, 1f)
        val active = i == s.inCity
        val col = Color(if (active) CORAL_ARGB else CITY_COL[i])
        val c = Offset(sx, sy)

        if (active) {
            val ph = (s.time * 0.9f) % 1f
            val ph2 = (ph + 0.5f) % 1f
            drawCircle(col, radius = (5f + 18f * ph) * u, center = c, alpha = (1f - ph) * 0.8f * vis, style = s.sThin)
            drawCircle(col, radius = (5f + 18f * ph2) * u, center = c, alpha = (1f - ph2) * 0.5f * vis, style = s.sThin)
            drawCircle(Amber, radius = (10f + 3f * s.beat) * u, center = c, alpha = 0.28f * vis)
            drawCircle(col, radius = (3.8f + 1.2f * s.beat) * u, center = c, alpha = vis)
            drawCircle(Cream, radius = 1.5f * u, center = c, alpha = vis)
        } else {
            drawCircle(col, radius = 7f * u, center = c, alpha = 0.22f * vis)
            drawCircle(col, radius = 4.5f * u, center = c, alpha = 0.6f * vis, style = s.sThin)
            drawCircle(col, radius = 2.4f * u, center = c, alpha = vis)
        }

        // подписи
        val lx = sx + LBL_DX[i] * u
        val ly = sy + LBL_DY[i] * u
        s.nameP.textAlign = LBL_ALIGN[i]
        s.subP.textAlign = LBL_ALIGN[i]
        s.nameP.argb(if (active) AMBER_ARGB else CREAM_ARGB, vis)
        s.subP.argb(CREAM_ARGB, vis * 0.85f)
        text(CITY_NAME[i], lx, ly, s.nameP)
        val subY = ly + s.ts * 1.05f
        if (active) text(s.liveSb, lx, subY, s.subP) else text(CITY_SUB[i], lx, subY, s.subP)
    }
}

/** Маркеры станций: точки на поверхности; активная — коралловая с пульсацией. Без аллокаций. */
private fun DrawScope.drawMarkers(s: Scene) {
    val u = s.u
    val rp = s.rp
    for (i in 0 until s.mkN) {
        val o = i * 3
        s.rot(s.mkXYZ[o], s.mkXYZ[o + 1], s.mkXYZ[o + 2])
        if (s.pz < 0.04f) {
            s.mkVis[i] = 0f
            continue
        }
        val sx = s.cx + s.px * rp
        val sy = s.cy - s.py * rp
        val vis = ((s.pz - 0.04f) / 0.30f).coerceIn(0f, 1f)
        s.mkSx[i] = sx
        s.mkSy[i] = sy
        s.mkVis[i] = vis
        val c = Offset(sx, sy)
        if (i == s.inMarkerActive) continue // активную рисуем последней — поверх остальных
        drawCircle(Amber, radius = 4.2f * u, center = c, alpha = 0.16f * vis)
        drawCircle(Cream, radius = 1.7f * u, center = c, alpha = 0.85f * vis)
    }
    val a = s.inMarkerActive
    if (a in 0 until s.mkN && s.mkVis[a] > 0f) {
        val c = Offset(s.mkSx[a], s.mkSy[a])
        val vis = s.mkVis[a]
        val ph = (s.time * 0.9f) % 1f
        drawCircle(Coral, radius = (5f + 16f * ph) * u, center = c, alpha = (1f - ph) * 0.7f * vis, style = s.sThin)
        drawCircle(Coral, radius = (7f + 2f * s.beat) * u, center = c, alpha = 0.30f * vis)
        drawCircle(Coral, radius = (3.4f + 1f * s.beat) * u, center = c, alpha = vis)
        drawCircle(Cream, radius = 1.3f * u, center = c, alpha = vis)
    }
}

private fun DrawScope.drawDisc(s: Scene) {
    val u = s.u
    val dcx = s.dcx
    val dcy = s.dcy
    val rx = s.drx
    val ry = s.dry

    // «стеклянная» подложка диска
    drawOval(CyanC, Offset(dcx - rx, dcy - ry), Size(2f * rx, 2f * ry), alpha = 0.05f)
    drawOval(CyanC, Offset(dcx - rx * 0.72f, dcy - ry * 0.72f), Size(rx * 1.44f, ry * 1.44f), alpha = 0.05f)

    // толщина диска
    drawOval(Amber, Offset(dcx - rx, dcy - ry + 3.5f * u), Size(2f * rx, 2f * ry), alpha = 0.22f, style = s.sThin)

    // концентрические кольца
    for (i in DISC_RINGS.indices) {
        val r = DISC_RINGS[i]
        drawOval(Amber, Offset(dcx - rx * r, dcy - ry * r), Size(2f * rx * r, 2f * ry * r), alpha = 0.22f, style = s.sHair)
    }

    // вращающиеся спицы и бегущие насечки
    val spin = s.time * 0.12f
    for (i in 0 until 24) {
        val a = spin + i * (TWO_PI / 24f)
        drawLine(
            Amber,
            Offset(s.ex(a, 0.10f), s.ey(a, 0.10f)),
            Offset(s.ex(a, 1f), s.ey(a, 1f)),
            strokeWidth = 0.7f * u,
            alpha = 0.09f,
        )
    }
    val spin2 = -s.time * 0.20f
    for (i in 0 until 36) {
        val a = spin2 + i * (TWO_PI / 36f)
        drawLine(
            Amber,
            Offset(s.ex(a, 0.86f), s.ey(a, 0.86f)),
            Offset(s.ex(a, 0.91f), s.ey(a, 0.91f)),
            strokeWidth = 1.0f * u,
            alpha = 0.28f,
        )
    }

    // внешний обод
    drawOval(Amber, Offset(dcx - rx, dcy - ry), Size(2f * rx, 2f * ry), alpha = 0.18f, style = s.sGlow)
    drawOval(Amber, Offset(dcx - rx, dcy - ry), Size(2f * rx, 2f * ry), alpha = 0.80f, style = s.sMed)

    // сектор-«радар» за стрелкой
    val na = s.needle
    for (wi in 0 until 3) {
        val wp = s.wedge
        wp.rewind()
        wp.moveTo(dcx, dcy)
        val wd = WEDGE_W[wi]
        for (i in 0..8) {
            val a = na + wd * i / 8f
            wp.lineTo(s.ex(a, 1f), s.ey(a, 1f))
        }
        wp.close()
        drawPath(wp, Coral, alpha = WEDGE_A[wi])
    }

    // шкала 88..108 MHz
    s.tickP.argb(AMBER_ARGB, 0.95f)
    for (j in 0..40) {
        val t = j / 40f
        val a = ANG_LOW - (ANG_LOW - ANG_HIGH) * t
        val major = j % 8 == 0
        val mid = j % 4 == 0
        val r0 = if (major) 0.87f else if (mid) 0.92f else 0.96f
        drawLine(
            Amber,
            Offset(s.ex(a, r0), s.ey(a, r0)),
            Offset(s.ex(a, 1f), s.ey(a, 1f)),
            strokeWidth = (if (major) 1.8f else 1.0f) * u,
            cap = StrokeCap.Round,
            alpha = if (major) 0.95f else 0.55f,
        )
        if (major) {
            text(FREQ_LABELS[j / 8], s.ex(a, 1.14f), s.ey(a, 1.14f) + s.ts * 0.35f, s.tickP)
        }
    }

    // W / E
    s.dirP.argb(AMBER_ARGB, 0.6f)
    text("W", dcx - rx * 1.07f, dcy + s.ts * 0.3f, s.dirP)
    text("E", dcx + rx * 1.07f, dcy + s.ts * 0.3f, s.dirP)

    // светящаяся стрелка-луч
    val tx = s.ex(na, 1f)
    val ty = s.ey(na, 1f)
    val hx = s.ex(na, 0.06f)
    val hy = s.ey(na, 0.06f)
    val hot = s.beat
    drawLine(Coral, Offset(hx, hy), Offset(tx, ty), strokeWidth = 9f * u, cap = StrokeCap.Round, alpha = 0.10f + 0.12f * hot)
    drawLine(Coral, Offset(hx, hy), Offset(tx, ty), strokeWidth = 5f * u, cap = StrokeCap.Round, alpha = 0.22f)
    drawLine(Coral, Offset(hx, hy), Offset(tx, ty), strokeWidth = 2.2f * u, cap = StrokeCap.Round, alpha = 0.95f)
    drawLine(Cream, Offset(hx, hy), Offset(tx, ty), strokeWidth = 0.9f * u, cap = StrokeCap.Round, alpha = 0.90f)
    drawCircle(Coral, radius = 7f * u, center = Offset(tx, ty), alpha = 0.25f + 0.2f * hot)
    drawCircle(Cream, radius = 2.2f * u, center = Offset(tx, ty), alpha = 1f)
    drawCircle(Amber, radius = 3.4f * u, center = Offset(dcx, dcy), alpha = 0.9f)

    // подпись текущей волны под диском
    s.capP.argb(CORAL_ARGB, 1f)
    text(s.capSb, dcx, dcy + ry * 1.14f + s.ts * 2.4f, s.capP)
}

/** Центральное перекрестие прицела + координаты под ним (нужны для «Найти рядом»). */
private fun DrawScope.drawReticle(s: Scene) {
    val c = Offset(s.cx, s.cy)
    val r = 18f * s.u
    drawCircle(Amber, radius = r, center = c, alpha = 0.30f, style = s.sHair)
    drawCircle(Coral, radius = r * 0.42f, center = c, alpha = 0.55f, style = s.sHair)
    drawLine(Coral, Offset(c.x - r * 1.9f, c.y), Offset(c.x - r * 0.7f, c.y), 1.4f * s.u, cap = StrokeCap.Round, alpha = 0.9f)
    drawLine(Coral, Offset(c.x + r * 0.7f, c.y), Offset(c.x + r * 1.9f, c.y), 1.4f * s.u, cap = StrokeCap.Round, alpha = 0.9f)
    drawLine(Coral, Offset(c.x, c.y - r * 1.9f), Offset(c.x, c.y - r * 0.7f), 1.4f * s.u, cap = StrokeCap.Round, alpha = 0.9f)
    drawLine(Coral, Offset(c.x, c.y + r * 0.7f), Offset(c.x, c.y + r * 1.9f), 1.4f * s.u, cap = StrokeCap.Round, alpha = 0.9f)
    drawCircle(Color.White, radius = 2f * s.u, center = c)
    // координаты под прицелом (retSb готов в step, без аллокаций здесь)
    s.capP.argb(CREAM_ARGB, 0.95f)
    text(s.retSb, s.cx, s.cy + r * 2.7f, s.capP)
}
