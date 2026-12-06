package com.invisible.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.screens.VolumeButton
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// регулярная UV-сетка: 150 параллелей × 150 меридианов, без случайных сдвигов. Именно ровные ряды широты и долготы дают
// эффект переливающейся «шёлковой ткани», когда по ним проходит волна
private const val VROWS = 150
private const val VCOLS = 150
private const val VN = VROWS * VCOLS               // 22 500 точек
private const val VTAU = (2.0 * PI).toFloat()
private const val VHIDE_MS = 3000L             // через сколько кнопка «Выход» скрывается

// бакеты рендера: класс глубины (back → front) × тон освещения × оттенок. До двух вызовов drawPoints на бакет (гало и ядро)
private const val VD = 6
private const val VT = 6
private const val VH = 32
private const val VB = VD * VT * VH
private const val VHALO_MIN_T = 2              // гало получают только резкие классы и тона от этого уровня (гребни)

/**
 * Классы глубины по zn = z/R (−1 дальняя сторона … +1 ближняя точка). Depth-of-Field:
 *  0: zn < −0.2   — дальняя сторона, едва видна;
 *  1: −0.2…0.0, 2: 0.0…0.1 — край шара (верх, низ, бока): широкие мягкие полупрозрачные кружки-боке 4–7 px;
 *  3: 0.1…0.3     — переход к резкости;
 *  4: 0.3…0.6, 5: > 0.6 — лицевая поверхность: плотная яркая «чешуя» точек 2.4–3.4 px, которые перекрываются (PLUS).
 */
private val DOF_SIZE = floatArrayOf(1.0f, 7.0f, 5.5f, 3.4f, 2.9f, 2.4f)
private val DOF_ALPHA = floatArrayOf(0.10f, 0.13f, 0.17f, 0.70f, 0.95f, 1.00f)

/**
 * Палитра привязана к экрану: слева изумрудный #00FF88, в центре ярко-розовый (блик на гребнях бело-сиреневый #FFD6FF),
 * справа насыщенный кобальтовый #2563EB; между ними бирюзовый и фиолетовый переходы без «серой» середины.
 */
private val PAL_POS = floatArrayOf(0.00f, 0.22f, 0.50f, 0.74f, 1.00f)
private val PAL_R = floatArrayOf(0.000f, 0.070f, 1.000f, 0.540f, 0.145f)
private val PAL_G = floatArrayOf(1.000f, 0.780f, 0.200f, 0.235f, 0.388f)
private val PAL_B = floatArrayOf(0.533f, 0.780f, 0.800f, 1.000f, 0.922f)

private const val SHADOW_FLOOR = 0.35f         // порог теней: центр и вся передняя полусфера светятся, чёрной дыры нет
private const val BRIGHT = 2.6f                // общая яркость частиц (цвет при превышении 1 нормируется без потери оттенка)

// S-образные перекаты по всей лицевой поверхности: sin(lat*7 + sin(lon*3)*2.2 − t). Долгота берётся с кратностью 3
// (а не 2.5), чтобы волна замыкалась по меридиану без шва; скорость и размах зависят от музыки
private const val WK_LAT = 7f
private const val WK_SK = 3f
private const val WK_SA = 2.2f
private const val WAVE_SPEED = 1.5f

/** Всё состояние эффекта в примитивных массивах: в кадре ничего не создаётся (Zero-GC). */
private class VortexState {
    // направления частиц на единичной сфере
    val dx = FloatArray(VN)
    val dy = FloatArray(VN)
    val dz = FloatArray(VN)
    // широта, долгота и касательные базисы сетки (для волны и её градиента)
    val lat = FloatArray(VN)
    val sk = FloatArray(VN)        // sin(3·долгота)
    val ck = FloatArray(VN)        // cos(3·долгота)
    val cLat = FloatArray(VN)      // cos(широты), не меньше 0.2 (чтобы градиент по долготе не взрывался у полюсов)
    val cLon = FloatArray(VN)
    val sLon = FloatArray(VN)

    // результат кадра: экранная позиция и номер бакета
    val px = FloatArray(VN)
    val py = FloatArray(VN)
    val key = IntArray(VN)
    // подсчёт по бакетам и упорядоченные по бакетам координаты (счётная сортировка, без сортировки объектов)
    val cnt = IntArray(VB + 1)
    val ord = FloatArray(VN * 2)
    // таблица цветов бакетов (ARGB) и толщина точки по уровню глубины
    val lut = IntArray(VB)
    val lutHalo = IntArray(VB)
    val dotPx = FloatArray(VD * VT)      // диаметр ядра точки по (глубина, тон): гребни крупнее
    val haloPx = FloatArray(VD * VT)     // диаметр мягкого гало, 0 = без гало

    // PLUS: цвета складываются, поэтому соседние точки на гребнях сливаются в яркие светящиеся хребты,
    // а ложбинки без наложений остаются тёмными
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.ROUND
        blendMode = android.graphics.BlendMode.PLUS
    }

    // время и фазы
    var lastT = -1f
    var clock = 0f
    var ph1 = 0f
    var ph2 = 0f
    var ph3 = 0f
    var hueT = 0f

    // музыка
    var peak = 0.3f
    var beat = 0f

    /** Кнопка «Выход» была видна в момент касания: только такое касание может её нажать. */
    var armed = false

    init {
        // регулярная UV-сетка: параллели с шагом π/110, меридианы с шагом 2π/110
        for (iy in 0 until VROWS) {
            val la = ((iy + 0.5f) / VROWS - 0.5f) * PI.toFloat()
            val cl = cos(la)
            val sl = sin(la)
            for (ix in 0 until VCOLS) {
                val i = iy * VCOLS + ix
                val lo = ix * VTAU / VCOLS
                val co = cos(lo)
                val so = sin(lo)
                dx[i] = cl * co
                dy[i] = sl
                dz[i] = cl * so
                lat[i] = la
                sk[i] = sin(WK_SK * lo)
                ck[i] = cos(WK_SK * lo)
                cLat[i] = max(cl, 0.2f)
                cLon[i] = co
                sLon[i] = so
            }
        }
        // цвет бакета: палитра × освещение; класс глубины задаёт прозрачность (боке и дальняя сторона почти прозрачные);
        // в тенях проглядывает мягкая тёмно-синяя фактура точек, на центральных гребнях — бело-сиреневый блик #FFD6FF
        for (d in 0 until VD) {
            val a = DOF_ALPHA[d]
            for (t in 0 until VT) {
                val f = t / (VT - 1f)
                val tone = (0.025f + 0.975f * f * sqrt(f)) * BRIGHT
                for (h in 0 until VH) {
                    val hq = (h + 0.5f) / VH
                    var seg = 0
                    while (seg < PAL_POS.size - 2 && hq > PAL_POS[seg + 1]) seg++
                    val fr = ((hq - PAL_POS[seg]) / (PAL_POS[seg + 1] - PAL_POS[seg])).coerceIn(0f, 1f)
                    var r = (PAL_R[seg] + (PAL_R[seg + 1] - PAL_R[seg]) * fr) * tone
                    var g = (PAL_G[seg] + (PAL_G[seg + 1] - PAL_G[seg]) * fr) * tone
                    var b = (PAL_B[seg] + (PAL_B[seg + 1] - PAL_B[seg]) * fr) * tone
                    val ci = max(0f, 1f - kotlin.math.abs(hq - 0.5f) / 0.28f)
                    val hl = 0.70f * ci * f * f * f
                    r += (1.00f * tone - r) * hl
                    g += (0.902f * tone - g) * hl
                    b += (1.00f * tone - b) * hl
                    // тон выше 1 нормируем по максимальному каналу: оттенок (изумруд, розовый, кобальт) не выгорает в белый или циан
                    val mx = max(r, max(g, b))
                    if (mx > 1f) { r /= mx; g /= mx; b /= mx }
                    val sb = (1f - f) * (1f - f)
                    r += 0.02f * sb
                    g += 0.07f * sb
                    b += 0.30f * sb
                    val k = (d * VT + t) * VH + h
                    val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
                    val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
                    val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
                    lut[k] = android.graphics.Color.argb((a * 255f).toInt(), ri, gi, bi)
                    lutHalo[k] = android.graphics.Color.argb((a * 0.10f * 255f).toInt(), ri, gi, bi)
                }
            }
        }
    }
}

/**
 * Заставка «Неоновый 3D-вихрь» (Particle Vortex Sphere): яркая рельефная светомасса с глубокими параллельными складками.
 * Идёт бесконечно, пока пользователь сам не выйдет:
 * кнопкой «Выход» или системным жестом «Назад». Кнопка через 3 с плавно гаснет и возвращается на 3 с от любого касания;
 * невидимая кнопка не нажимается (первое касание её только показывает). Сфера живёт сама: прикосновения её не вращают
 * и волн не вызывают, она плавно поворачивается сразу по трём осям.
 */
@Composable
fun NeonVortexScreensaver(onExit: () -> Unit) {
    BackHandler { onExit() }
    val time = frameSeconds()
    val st = remember { VortexState() }
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(touchTick) {
        shown = true
        delay(VHIDE_MS)
        shown = false
    }
    val btnAlpha = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "vortexExitAlpha"
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    // касание только показывает кнопку «Выход»; смотрим первыми и ничего не поглощаем, кнопка под пальцем остаётся рабочей
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    st.armed = btnAlpha.value > 0.6f
                    touchTick++
                }
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val u = 1.dp.toPx()
                val cx = w * 0.5f
                val cy = h * 0.5f
                val rad = min(w, h) * 0.36f          // строгий круг 1:1 в центре экрана
                val fog = Brush.radialGradient(
                    listOf(Color(0x28103CFF), Color(0x0C081C80), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = rad * 1.9f
                )
                // диаметр по классу глубины (DOF_SIZE): резкие передние точки 1.3–1.8 px, боке по краю 5.5–7 px; на плотных экранах чуть крупнее.
                // Гало (слабое, ×2.4) только у резких классов на ярких тонах
                val pxK = (u / 2.75f).coerceIn(0.9f, 1.5f)
                for (d in 0 until VD) {
                    for (t in 0 until VT) {
                        val f = t / (VT - 1f)
                        val core = if (d in 1..2) DOF_SIZE[d] * pxK else DOF_SIZE[d] * (0.85f + 0.30f * f) * pxK
                        st.dotPx[d * VT + t] = core
                        st.haloPx[d * VT + t] = if (d >= 3 && t >= VHALO_MIN_T) core * 2.4f else 0f
                    }
                }
                onDrawBehind {
                    drawVortex(st, time.value, cx, cy, rad, fog)
                }
            }
    ) {
        VolumeButton(
            text = "Выход",
            color = NeonCyan,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 36.dp)
                .graphicsLayer { alpha = btnAlpha.value },
            onClick = {
                if (st.armed) {
                    AudioEngine.back()
                    onExit()
                }
            }
        )
    }
}

private fun DrawScope.drawVortex(st: VortexState, t: Float, cx: Float, cy: Float, rad: Float, fog: Brush) {
    // ---- время кадра
    val dt = if (st.lastT < 0f) 0.008f else (t - st.lastT).coerceIn(0f, 0.05f)
    st.lastT = t
    st.clock += dt
    val ck = st.clock

    // ---- музыка: нормируем и мягко сглаживаем; без разрешения на звук остаётся спокойное «дыхание»
    val raw = MusicPulse.pulse.floatValue
    st.peak = max(0.25f, max(st.peak - dt * 0.05f, raw))
    val tgt = (raw / st.peak).coerceIn(0f, 1f)
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 3.5f else 1.6f))
    val breath = 0.5f + 0.5f * sin(ck * 1.1f)
    val pulse = (st.beat + 0.20f * breath).coerceIn(0f, 1.2f)
    val amp = 0.070f + 0.025f * pulse              // размах складок: упругий округлый шар с шелковистыми складками
    val speed = 1f + 0.22f * pulse                 // скорость волн
    // фазы копятся, поэтому скорость меняется без скачков; волны медленные и вязкие
    st.ph1 += dt * WAVE_SPEED * speed
    st.hueT += dt * 0.035f

    // ---- автономное 3D-вращение сразу по трём осям: плавные синусоиды с разным периодом
    val yaw = 0.40f * ck + 0.55f * sin(ck * 0.13f)
    val pitch = 0.50f * sin(ck * 0.11f + 1.0f) + 0.22f * sin(ck * 0.071f)
    val roll = 0.38f * sin(ck * 0.087f + 2.0f)
    val cy0 = cos(yaw); val sy0 = sin(yaw)
    val cp = cos(pitch); val sp = sin(pitch)
    val cr = cos(roll); val sr = sin(roll)
    val m00 = cr * cy0 - sr * sp * sy0
    val m01 = -sr * cp
    val m02 = cr * sy0 + sr * sp * cy0
    val m10 = sr * cy0 + cr * sp * sy0
    val m11 = cr * cp
    val m12 = sr * sy0 - cr * sp * cy0
    val m20 = -cp * sy0
    val m21 = sp
    val m22 = cp * cy0
    // свет (сверху-слева-спереди) переводим в систему сферы один раз за кадр
    val lx = -0.10f; val ly = -0.30f; val lz = 0.95f   // фронтально-верхний свет: прямо на зрителя
    val lox = m00 * lx + m10 * ly + m20 * lz
    val loy = m01 * lx + m11 * ly + m21 * lz
    val loz = m02 * lx + m12 * ly + m22 * lz
    val focal = rad * 3.4f
    val invRad = 1f / rad

    // ---- фон: едва заметный тёмно-синий туман за сферой, дышит в такт музыке
    val hd = 0.08f * sin(st.hueT * 8f)             // медленный дрейф цветов вдоль экрана
    drawCircle(fog, radius = rad * 1.9f, center = Offset(cx, cy), alpha = 0.35f + 0.25f * pulse)

    // ---- проход 1: положение, освещение рельефа и бакет каждой частицы
    java.util.Arrays.fill(st.cnt, 0)
    for (i in 0 until VN) {
        val ddx = st.dx[i]
        val ddy = st.dy[i]
        val ddz = st.dz[i]
        // S-образная волна sin(lat*7 + sin(lon*3)*2.2 − t): две тригонометрии на частицу
        val aw = WK_LAT * st.lat[i] + WK_SA * st.sk[i] - st.ph1
        val wv = sin(aw)
        val cw = cos(aw)
        // градиент волны вдоль поверхности (по широте и по долготе) → наклон нормали (рельефное освещение)
        val gLat = WK_LAT * cw
        val gLon = WK_SA * WK_SK * st.ck[i] * cw / st.cLat[i]
        val co = st.cLon[i]
        val so = st.sLon[i]
        val nx = ddx - amp * (-ddy * co * gLat - so * gLon)
        val ny = ddy - amp * (st.cLat[i] * gLat)
        val nz = ddz - amp * (-ddy * so * gLat + co * gLon)
        val lit = (nx * lox + ny * loy + nz * loz) / sqrt(nx * nx + ny * ny + nz * nz)
        val ls = (0.5f + 0.5f * lit).coerceIn(0f, 1f)
        val crest = ((ls - SHADOW_FLOOR) / (1f - SHADOW_FLOOR)).coerceIn(0f, 1f)
        val shade = crest * crest * (3f - 2f * crest)
        val sxn = m00 * ddx + m01 * ddy + m02 * ddz
        // правый склон подсвечен сильнее: иначе он уходит в черноту и виден только левый край
        val tone = (0.15f + 0.85f * shade * (0.55f + 0.45f * (0.5f + 0.5f * wv)) * (1f + 0.35f * max(0f, sxn))).coerceAtMost(1f)   // 0.15 — минимальная базовая яркость

        val r = rad * (1f + amp * wv)
        val x = ddx * r
        val y = ddy * r
        val z = ddz * r
        val z2 = m20 * x + m21 * y + m22 * z
        val persp = focal / (focal - z2)
        st.px[i] = cx + (m00 * x + m01 * y + m02 * z) * persp
        st.py[i] = cy + (m10 * x + m11 * y + m12 * z) * persp

        // класс глубины для Depth-of-Field: zn = z/R; край шара (zn около 0) становится мягким боке, передние гребни резкие
        val zn = z2 * invRad
        val dl = if (zn < -0.2f) 0 else if (zn < 0f) 1 else if (zn < 0.1f) 2 else if (zn < 0.3f) 3 else if (zn < 0.6f) 4 else 5
        val tl = (tone * VT).toInt().coerceIn(0, VT - 1)
        // оттенок привязан к экранной координате: слева изумруд, в центре розовый, справа кобальт
        val hp = 0.5f + 0.47f * sxn + 0.05f * wv + hd
        val hb = (hp.coerceIn(0f, 0.9999f) * VH).toInt()
        val k = (dl * VT + tl) * VH + hb
        st.key[i] = k
        st.cnt[k + 1]++
    }

    // ---- проход 2: префиксные суммы → начало каждого бакета
    for (b in 0 until VB) st.cnt[b + 1] += st.cnt[b]

    // ---- проход 3: раскладываем координаты по бакетам (дальние классы идут первыми)
    for (i in 0 until VN) {
        val k = st.key[i]
        val p = st.cnt[k]++
        st.ord[p * 2] = st.px[i]
        st.ord[p * 2 + 1] = st.py[i]
    }
    // после раскладки cnt[k] = конец бакета k; начало бакета k — конец предыдущего

    // ---- проход 4: на бакет два вызова drawPoints (мягкое гало гребней и ядро), без объектов в кадре
    val nc = drawContext.canvas.nativeCanvas
    val paint = st.paint
    var start = 0
    for (b in 0 until VB) {
        val end = st.cnt[b]
        if (end > start) {
            val di = b / VH
            val hw = st.haloPx[di]
            if (hw > 0f) {
                paint.strokeWidth = hw
                paint.color = st.lutHalo[b]
                nc.drawPoints(st.ord, start * 2, (end - start) * 2, paint)
            }
            paint.strokeWidth = st.dotPx[di]
            paint.color = st.lut[b]
            nc.drawPoints(st.ord, start * 2, (end - start) * 2, paint)
        }
        start = end
    }
}
