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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.screens.VolumeButton
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val VN = 2200                    // микро-частиц на сфере Фибоначчи
private const val VSHOCKS = 4                  // одновременных энергетических волн от тапов
private const val VSHOCK_LIFE = 1.8f           // секунд жизни волны
private const val VGOLDEN = 2.3999631f         // золотой угол, рад
private const val VTAU = (2.0 * PI).toFloat()
private const val VAUTO_SPIN = 0.28f           // собственное вращение сферы, рад/с
private const val VHIDE_MS = 3000L             // через сколько кнопка «Выход» скрывается

/** Неоновая палитра по кругу: изумруд #00FF88 → циан #00F3FF → пурпур #FF00FF → синий #0066FF → снова изумруд. */
private val PAL_R = floatArrayOf(0f, 0f, 1f, 0f)
private val PAL_G = floatArrayOf(1f, 0.953f, 0f, 0.4f)
private val PAL_B = floatArrayOf(0.533f, 1f, 1f, 1f)

/** Всё состояние эффекта в примитивных массивах: в кадре ничего не создаётся (Zero-GC). */
private class VortexState {
    // направления частиц на единичной сфере, широта/долгота и оттенок
    val dx = FloatArray(VN)
    val dy = FloatArray(VN)
    val dz = FloatArray(VN)
    val lat = FloatArray(VN)
    val lon = FloatArray(VN)
    val hue = FloatArray(VN)

    // результат кадра: экранная позиция, радиус точки, глубина 0..1, цвет и прозрачность, «гребень» волны
    val px = FloatArray(VN)
    val py = FloatArray(VN)
    val pr = FloatArray(VN)
    val pd = FloatArray(VN)
    val pcr = FloatArray(VN)
    val pcg = FloatArray(VN)
    val pcb = FloatArray(VN)
    val pca = FloatArray(VN)
    val pcrest = FloatArray(VN)

    // время и физика вращения
    var lastT = -1f
    var clock = 0f
    var ph1 = 0f
    var ph2 = 0f
    var hueT = 0f
    var yaw = 0f
    var pitch = 0.35f
    var vYaw = VAUTO_SPIN
    var vPitch = 0f
    var pendYaw = 0f
    var pendPitch = 0f
    var touching = false

    // музыка
    var peak = 0.3f
    var beat = 0f

    // энергетические волны от тапов
    val wx = FloatArray(VSHOCKS)
    val wy = FloatArray(VSHOCKS)
    val wt = FloatArray(VSHOCKS) { -100f }
    var wNext = 0
    // активные волны текущего кадра
    val aR = FloatArray(VSHOCKS)
    val aA = FloatArray(VSHOCKS)
    val aX = FloatArray(VSHOCKS)
    val aY = FloatArray(VSHOCKS)

    /** Кнопка «Выход» была видна в момент касания: только такое касание может её нажать. */
    var armed = false

    init {
        for (i in 0 until VN) {
            val z = 1f - 2f * (i + 0.5f) / VN
            val ring = sqrt(max(0f, 1f - z * z))
            val lo = ((i * VGOLDEN) % VTAU)
            lat[i] = asin(z)
            lon[i] = lo
            dx[i] = ring * cos(lo)
            dz[i] = ring * sin(lo)
            dy[i] = z
            hue[i] = lo / VTAU
        }
    }

    fun addShock(x: Float, y: Float) {
        wx[wNext] = x
        wy[wNext] = y
        wt[wNext] = clock
        wNext = (wNext + 1) % VSHOCKS
    }
}

/**
 * Заставка «Неоновый 3D-вихрь» (Particle Vortex Sphere). Идёт бесконечно, пока пользователь сам не выйдет:
 * кнопкой «Выход» или системным жестом «Назад». Кнопка через 3 с плавно гаснет и возвращается на 3 с от любого касания;
 * невидимая кнопка не нажимается (первое касание её только показывает), поэтому случайный тап или вращение сферы
 * пальцем заставку не закрывают. Палец закручивает сферу, тап пускает по ней энергетическую волну.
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
                    // смотрим на касания первыми и ничего не поглощаем: кнопка под пальцем остаётся рабочей
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    st.armed = btnAlpha.value > 0.6f
                    touchTick++
                    var moved = false
                    st.touching = true
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        val ddx = ch.position.x - down.position.x
                        val ddy = ch.position.y - down.position.y
                        if (!moved && sqrt(ddx * ddx + ddy * ddy) > viewConfiguration.touchSlop) moved = true
                        if (moved) {
                            val pc = ch.positionChange()
                            st.pendYaw += pc.x * 0.008f
                            st.pendPitch -= pc.y * 0.008f
                        }
                    }
                    st.touching = false
                    if (!moved) st.addShock(down.position.x, down.position.y)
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
                    listOf(Color(0x40103CFF), Color(0x14081C80), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = rad * 1.9f
                )
                val ringStroke = Stroke(2f * u)
                onDrawBehind {
                    drawVortex(st, time.value, cx, cy, rad, u, fog, ringStroke)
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

private fun DrawScope.drawVortex(
    st: VortexState, t: Float, cx: Float, cy: Float, rad: Float, u: Float, fog: Brush, ringStroke: Stroke
) {
    // ---- время кадра
    val dt = if (st.lastT < 0f) 0.008f else (t - st.lastT).coerceIn(0f, 0.05f)
    st.lastT = t
    st.clock += dt

    // ---- музыка: нормируем и сглаживаем; без разрешения на звук остаётся мягкое «дыхание»
    val raw = MusicPulse.pulse.floatValue
    st.peak = max(0.25f, max(st.peak - dt * 0.05f, raw))
    val tgt = (raw / st.peak).coerceIn(0f, 1f)
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 6f else 2.2f))
    val breath = 0.5f + 0.5f * sin(st.clock * 1.3f)
    val pulse = (st.beat + 0.20f * breath).coerceIn(0f, 1.2f)
    val amp = 0.11f + 0.07f * pulse                // размах складок
    val speed = 1f + 0.30f * pulse                 // скорость волн
    // фазы волн копятся, поэтому скорость меняется без скачков
    st.ph1 += dt * 2.5f * speed
    st.ph2 += dt * 1.7f * speed
    st.hueT += dt * 0.045f

    // ---- вращение: палец закручивает сферу, после отпускания она по инерции возвращается к своему вращению
    if (st.touching) {
        val k = min(1f, dt * 14f)
        val inv = 1f / max(dt, 0.001f)
        st.vYaw += (st.pendYaw * inv - st.vYaw) * k
        st.vPitch += (st.pendPitch * inv - st.vPitch) * k
        st.yaw += st.pendYaw
        st.pitch += st.pendPitch
        st.pendYaw = 0f
        st.pendPitch = 0f
    } else {
        st.yaw += st.vYaw * dt
        st.pitch += st.vPitch * dt
        st.vYaw += (VAUTO_SPIN - st.vYaw) * min(1f, dt * 1.3f)
        st.vPitch *= exp(-2.2f * dt)
        st.pitch += (0.35f - st.pitch) * min(1f, dt * 0.6f)
    }
    st.pitch = st.pitch.coerceIn(-1.25f, 1.25f)
    if (st.yaw > VTAU) st.yaw -= VTAU else if (st.yaw < -VTAU) st.yaw += VTAU
    val cyw = cos(st.yaw)
    val syw = sin(st.yaw)
    val cp = cos(st.pitch)
    val sp = sin(st.pitch)

    // ---- активные энергетические волны этого кадра
    var nAct = 0
    for (k in 0 until VSHOCKS) {
        val age = st.clock - st.wt[k]
        if (age < 0f || age > VSHOCK_LIFE) continue
        val f = age / VSHOCK_LIFE
        st.aR[nAct] = age * rad * 1.25f
        st.aA[nAct] = (1f - f) * (1f - f)
        st.aX[nAct] = st.wx[k]
        st.aY[nAct] = st.wy[k]
        nAct++
    }
    val sigma = rad * 0.16f
    val focal = rad * 3.4f

    // ---- фон: тёмно-синий туман за сферой, дышит в такт музыке
    drawCircle(fog, radius = rad * 1.9f, center = Offset(cx, cy), alpha = 0.55f + 0.35f * pulse)

    // ---- расчёт всех частиц
    for (i in 0 until VN) {
        val la = st.lat[i]
        val lo = st.lon[i]
        // гармонические 3D-волны-складки
        val wv = sin(la * 6f + lo * 4f - st.ph1) + 0.5f * cos(la * 3f - lo * 5f + st.ph2)
        val r = rad * (1f + amp * wv * 0.667f)
        val x = st.dx[i] * r
        val y = st.dy[i] * r
        val z = st.dz[i] * r
        // поворот: сначала вокруг вертикали, потом наклон
        val x1 = x * cyw + z * syw
        val z1 = -x * syw + z * cyw
        val y2 = y * cp - z1 * sp
        val z2 = y * sp + z1 * cp

        // энергетическая волна: кольцо расходится от места тапа и выталкивает частицы
        var lift = 0f
        if (nAct > 0) {
            val sx0 = cx + x1
            val sy0 = cy + y2
            for (k in 0 until nAct) {
                val ex = sx0 - st.aX[k]
                val ey = sy0 - st.aY[k]
                val z0 = (sqrt(ex * ex + ey * ey) - st.aR[k]) / sigma
                if (z0 > -3f && z0 < 3f) lift += exp(-z0 * z0) * st.aA[k]
            }
            lift = min(lift, 1.4f)
        }
        val g = 1f + 0.16f * lift
        val persp = focal / (focal - z2 * g)
        val sx = cx + x1 * g * persp
        val sy = cy + y2 * g * persp
        st.px[i] = sx
        st.py[i] = sy

        // глубина 0 (дальняя сторона) .. 1 (ближняя)
        val d = (0.5f + 0.5f * z2 / (rad * (1f + amp))).coerceIn(0f, 1f)
        st.pd[i] = d
        val crest = ((wv + 1.5f) * 0.3333f).coerceIn(0f, 1f)
        st.pcrest[i] = crest
        st.pr[i] = (0.55f + 1.7f * d * d + 1.5f * crest * d * d + 1.2f * lift) * u * persp

        // цвет: плавный перелив по поверхности, на дальней стороне уходит в тёмно-синий туман глубины
        val hp = (st.hue[i] + la * 0.11f + st.hueT) % 1f
        val pos = (if (hp < 0f) hp + 1f else hp) * 4f
        val i0 = pos.toInt().coerceIn(0, 3)
        val i1 = (i0 + 1) and 3
        val fr = pos - i0
        var cr = PAL_R[i0] + (PAL_R[i1] - PAL_R[i0]) * fr
        var cg = PAL_G[i0] + (PAL_G[i1] - PAL_G[i0]) * fr
        var cb = PAL_B[i0] + (PAL_B[i1] - PAL_B[i0]) * fr
        val bright = 0.55f + 0.45f * crest + 0.5f * lift
        cr *= bright
        cg *= bright
        cb *= bright
        val fg = (1f - d) * (1f - d) * 0.85f
        st.pcr[i] = (cr + (0.02f - cr) * fg).coerceIn(0f, 1f)
        st.pcg[i] = (cg + (0.05f - cg) * fg).coerceIn(0f, 1f)
        st.pcb[i] = (cb + (0.30f - cb) * fg).coerceIn(0f, 1f)
        st.pca[i] = (0.30f + 0.70f * d).coerceIn(0f, 1f)
    }

    // ---- рисование: сначала дальняя половина (обычное смешивание, туман), затем ближняя (свечение Plus)
    for (i in 0 until VN) {
        if (st.pd[i] >= 0.5f) continue
        drawCircle(
            Color(st.pcr[i], st.pcg[i], st.pcb[i], st.pca[i] * 0.75f),
            st.pr[i], Offset(st.px[i], st.py[i])
        )
    }
    for (i in 0 until VN) {
        val d = st.pd[i]
        if (d < 0.5f) continue
        val p = Offset(st.px[i], st.py[i])
        if (st.pcrest[i] > 0.62f && d > 0.6f) {
            // гребни волн светятся мягким ореолом
            drawCircle(
                Color(st.pcr[i], st.pcg[i], st.pcb[i], 0.10f + 0.10f * pulse),
                st.pr[i] * 3.2f, p, blendMode = BlendMode.Plus
            )
        }
        drawCircle(
            Color(st.pcr[i], st.pcg[i], st.pcb[i], st.pca[i]),
            st.pr[i], p, blendMode = BlendMode.Plus
        )
    }

    // ---- кольца энергетических волн поверх сферы
    for (k in 0 until nAct) {
        drawCircle(
            Color(0f, 0.953f, 1f, 0.55f * st.aA[k]),
            st.aR[k], Offset(st.aX[k], st.aY[k]), style = ringStroke, blendMode = BlendMode.Plus
        )
    }
}
