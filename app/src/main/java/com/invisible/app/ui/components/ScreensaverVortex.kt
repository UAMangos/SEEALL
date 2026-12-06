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

private const val VN = 14000                   // микро-частиц на сфере Фибоначчи
private const val VGOLDEN = 2.3999631f         // золотой угол, рад
private const val VTAU = (2.0 * PI).toFloat()
private const val VHIDE_MS = 3000L             // через сколько кнопка «Выход» скрывается

// бакеты рендера: глубина (far → near) × тон освещения × оттенок. Два вызова drawPoints на бакет (гало и ядро), цвет из готовой таблицы
private const val VD = 6
private const val VT = 6
private const val VH = 32
private const val VB = VD * VT * VH
private const val VHALO_MIN_T = 2              // гало получают только бакеты от этого тона и ярче (гребни)

/**
 * Палитра привязана к экрану, а не к сфере: слева изумрудно-зелёный #00FF88, в центре розово-фиолетовый неон #FF33CC,
 * справа насыщенный ультрамарин #1E50FF; между ними бирюзовый и фиолетовый переходы без «серой» середины.
 */
private val PAL_POS = floatArrayOf(0.00f, 0.22f, 0.50f, 0.74f, 0.88f, 1.00f)
private val PAL_R = floatArrayOf(0.000f, 0.070f, 1.000f, 0.540f, 0.118f, 0.231f)   // … → #1E50FF → #3B82F6
private val PAL_G = floatArrayOf(1.000f, 0.780f, 0.200f, 0.235f, 0.314f, 0.510f)
private val PAL_B = floatArrayOf(0.533f, 0.780f, 0.800f, 1.000f, 1.000f, 0.965f)

private const val SHADOW_FLOOR = 0.12f         // порог теней: ниже него — чёрная ложбинка
private const val BRIGHT = 1.38f               // общая яркость частиц (+38%)

// три волновых вектора: главная волна (|k| ≈ 5) катится 2–3 широкими диагональными гребнями, две другие совсем слабые и
// низкочастотные (|k| ≈ 3–4), чтобы не было мелкой бугристости: сфера остаётся округлым упругим шаром
private const val K1X = 2.6f; private const val K1Y = 4.2f; private const val K1Z = 1.0f; private const val A1 = 0.78f
private const val K2X = 1.8f; private const val K2Y = -2.6f; private const val K2Z = 2.0f; private const val A2 = 0.17f
private const val K3X = -1.6f; private const val K3Y = 1.8f; private const val K3Z = 2.4f; private const val A3 = 0.05f

/** Всё состояние эффекта в примитивных массивах: в кадре ничего не создаётся (Zero-GC). */
private class VortexState {
    // направления частиц на единичной сфере
    val dx = FloatArray(VN)
    val dy = FloatArray(VN)
    val dz = FloatArray(VN)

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
        // случайный микро-сдвиг (jitter) широты и долготы каждой частицы: регулярные ряды «вязаного узора» исчезают,
        // частицы образуют однородную плотную массу (генерация один раз, в кадре ничего не создаётся)
        val rnd = java.util.Random(20261206L)
        for (i in 0 until VN) {
            val zi = (i + 0.5f + (rnd.nextFloat() - 0.5f) * 0.6f).coerceIn(0f, VN.toFloat())
            val z = 1f - 2f * zi / VN
            val ring = sqrt(max(0f, 1f - z * z))
            val lo = (((i + (rnd.nextFloat() - 0.5f) * 0.6f) * VGOLDEN) % VTAU + VTAU) % VTAU
            dx[i] = ring * cos(lo)
            dz[i] = ring * sin(lo)
            dy[i] = z
        }
        // цвет бакета: палитра × освещение; дальняя сторона почти уходит в чёрный (глубина), ложбинки (низкий тон) — глубокая тень
        for (d in 0 until VD) {
            val dn = (d + 0.5f) / VD
            val fg = (1f - dn) * (1f - dn) * 0.92f
            val a = (0.10f + 0.90f * dn * dn).coerceIn(0f, 1f)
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
                    // в тенях проглядывает мягкая тёмно-синяя фактура точек (низкие тона не чёрные)
                    val sb = (1f - f) * (1f - f)
                    r += 0.02f * sb
                    g += 0.07f * sb
                    b += 0.30f * sb
                    r += (0.005f - r) * fg
                    g += (0.010f - g) * fg
                    b += (0.060f - b) * fg
                    val k = (d * VT + t) * VH + h
                    val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
                    val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
                    val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
                    lut[k] = android.graphics.Color.argb((a * 255f).toInt(), ri, gi, bi)
                    lutHalo[k] = android.graphics.Color.argb((a * 0.07f * 255f).toInt(), ri, gi, bi)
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
                // диаметр ядра: ложбинки ~0.8 px, гребни 1.4 px (дальние) … 2.4 px (ближние); вокруг гребней слабое гало ×2.2, которое
                // при сложении (PLUS) сливает соседние точки в сплошной светящийся хребет. На плотных экранах чуть крупнее
                val pxK = (u / 2.75f).coerceIn(0.9f, 1.5f)
                for (d in 0 until VD) {
                    val crest = 1.2f + 1.2f * (d + 0.5f) / VD
                    for (t in 0 until VT) {
                        val f = t / (VT - 1f)
                        val core = (0.8f + (crest - 0.8f) * f * f) * pxK
                        st.dotPx[d * VT + t] = core
                        st.haloPx[d * VT + t] = if (t >= VHALO_MIN_T) core * 2.2f else 0f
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
    val amp = 0.095f + 0.010f * pulse              // размах складок: упругий округлый шар с шелковистыми складками
    val speed = 1f + 0.22f * pulse                 // скорость волн
    // фазы копятся, поэтому скорость меняется без скачков; волны медленные и вязкие
    st.ph1 += dt * 0.95f * speed
    st.ph2 += dt * 0.62f * speed
    st.ph3 += dt * 0.47f * speed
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
    val lx = -0.30f; val ly = -0.45f; val lz = 0.85f
    val lox = m00 * lx + m10 * ly + m20 * lz
    val loy = m01 * lx + m11 * ly + m21 * lz
    val loz = m02 * lx + m12 * ly + m22 * lz
    val focal = rad * 3.4f
    val zNorm = 0.5f / (rad * (1f + amp))

    // ---- фон: едва заметный тёмно-синий туман за сферой, дышит в такт музыке
    val hd = 0.08f * sin(st.hueT * 8f)             // медленный дрейф цветов вдоль экрана
    drawCircle(fog, radius = rad * 1.9f, center = Offset(cx, cy), alpha = 0.35f + 0.25f * pulse)

    // ---- проход 1: положение, освещение рельефа и бакет каждой частицы
    java.util.Arrays.fill(st.cnt, 0)
    for (i in 0 until VN) {
        val ddx = st.dx[i]
        val ddy = st.dy[i]
        val ddz = st.dz[i]
        val a1 = K1X * ddx + K1Y * ddy + K1Z * ddz - st.ph1
        val a2 = K2X * ddx + K2Y * ddy + K2Z * ddz + st.ph2
        val a3 = K3X * ddx + K3Y * ddy + K3Z * ddz - st.ph3
        val c1 = A1 * cos(a1)
        val c2 = A2 * cos(a2)
        val c3 = A3 * cos(a3)
        val wv = A1 * sin(a1) + A2 * sin(a2) + A3 * sin(a3)   // -1..1, округлые многослойные гармоники
        // градиент складок вдоль поверхности → наклон нормали (рельефное освещение)
        val gx = c1 * K1X + c2 * K2X + c3 * K3X
        val gy = c1 * K1Y + c2 * K2Y + c3 * K3Y
        val gz = c1 * K1Z + c2 * K2Z + c3 * K3Z
        val gd = gx * ddx + gy * ddy + gz * ddz
        val nx = ddx - amp * (gx - gd * ddx)
        val ny = ddy - amp * (gy - gd * ddy)
        val nz = ddz - amp * (gz - gd * ddz)
        val lit = (nx * lox + ny * loy + nz * loz) / sqrt(nx * nx + ny * ny + nz * nz)
        val ls = (0.5f + 0.5f * lit).coerceIn(0f, 1f)
        val crest = ((ls - SHADOW_FLOOR) * 1.14f).coerceIn(0f, 1f)   // порог теней 0.12: объём читается целиком
        val shade = crest * crest * (3f - 2f * crest)
        val sxn = m00 * ddx + m01 * ddy + m02 * ddz
        // правый склон подсвечен сильнее: иначе он уходит в черноту и виден только левый край
        val tone = (shade * (0.55f + 0.45f * (0.5f + 0.5f * wv)) * (1f + 0.35f * max(0f, sxn))).coerceAtMost(1f)

        val r = rad * (1f + amp * wv)
        val x = ddx * r
        val y = ddy * r
        val z = ddz * r
        val z2 = m20 * x + m21 * y + m22 * z
        val persp = focal / (focal - z2)
        st.px[i] = cx + (m00 * x + m01 * y + m02 * z) * persp
        st.py[i] = cy + (m10 * x + m11 * y + m12 * z) * persp

        val d01 = (0.5f + z2 * zNorm).coerceIn(0f, 0.9999f)
        val dl = (d01 * VD).toInt()
        val tl = (tone * VT).toInt().coerceIn(0, VT - 1)
        // оттенок привязан к экранной координате: слева зелёный, в центре розово-фиолетовый, справа ультрамарин
        val hp = 0.5f + 0.47f * sxn + 0.05f * wv + hd
        val hb = (hp.coerceIn(0f, 0.9999f) * VH).toInt()
        val k = (dl * VT + tl) * VH + hb
        st.key[i] = k
        st.cnt[k + 1]++
    }

    // ---- проход 2: префиксные суммы → начало каждого бакета
    for (b in 0 until VB) st.cnt[b + 1] += st.cnt[b]

    // ---- проход 3: раскладываем координаты по бакетам (дальние бакеты идут первыми)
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
