package com.invisible.app.ui.components

import android.graphics.RuntimeShader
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
import androidx.compose.ui.graphics.ShaderBrush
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
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val WG_TAU = (2.0 * PI).toFloat()
private const val WG_HIDE_MS = 3000L          // через сколько кнопка «Выход» скрывается
private const val WG_WAVE_SPEED = 1.5f        // скорость бега круговых волн (рад/с)

/**
 * Шейдер «Волновая сетка» (по видео iStock): наклонная плоскость из светящихся точек, в центре воронка с кольцевыми волнами.
 * Вся картинка считается попиксельно на GPU, точек-объектов нет (никаких drawPoints и аллокаций в кадре).
 *
 * 1. Луч из камеры (высота 2,4, наклон вниз 42°) пересекается с поверхностью-рельефом: 3 итерации «плоскость → высота → плоскость».
 * 2. Рельеф: воронка с валом и ямой в центре + расходящиеся кольцевые волны (с лёгкой спиральной асимметрией) + медленная зыбь.
 * 3. Сетка точек задана в плоскости (шаг по x плотнее, чем по z): вблизи видны отдельные точки, вдаль они сливаются в линии.
 *    Для этого размер точки сравнивается с размером пикселя на поверхности (LOD), без муара и мерцания.
 * 4. Цвет: слева маджента #FF29D9, в середине фиолет, справа синий #243DFF; яркость от наклона поверхности, на склонах бело-сиреневый блик.
 * 5. Вдали точки темнеют (туман) и растворяются в фиолетовой дымке у горизонта.
 *
 * Геометрия (лучи, фазы) считается во float; цвет и яркость в half (fp16).
 */
private const val WAVEGRID_AGSL = """
uniform float2 iR;    // размер экрана в пикселях
uniform float4 iA;    // x = фаза кольцевых волн (0..2π), y = пульс музыки 0..1.2, z = дрейф палитры, w = не используется
uniform float2 iB;    // фазы медленной зыби (0..2π)

// рельеф: воронка в точке (0, 2.9) + кольцевые волны + зыбь
float hf(float x, float z) {
    float dx = x;
    float dz = z - 2.9;
    float r = sqrt(dx * dx + dz * dz) + 0.0001;
    float R = 1.5 + 0.15 * iA.y;
    float rim = 0.50 * exp(-(r - R) * (r - R) / 0.65) - 0.70 * exp(-r * r / 0.9);
    float rip = 0.26 * sin(2.7 * r - iA.x + 1.3 * dz / (r + 0.35)) * exp(-r * 0.20) * smoothstep(0.8, 2.0, r);
    float sw = 0.12 * sin(x * 0.7 + iB.x) * sin(z * 0.55 - iB.y);
    return rim + rip + sw;
}

// одномерный профиль «точки» с учётом размера пикселя fp: далеко от камеры плавно переходит в среднюю яркость (без муара)
float prof(float c, float sp, float rad, float fp) {
    float q = fract(c / sp) - 0.5;
    float sig = max(rad, 0.6 * fp);
    float a = rad / sig;
    float rw = sig / sp;
    float bump = a * exp(-(q / rw) * (q / rw) * 2.0);
    float mean = min(rad * 2.5066 / sp, 1.0);
    return mix(bump, mean, smoothstep(0.18, 0.50, 0.6 * fp / sp));
}

half4 main(float2 fc) {
    float f = 0.85 * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    float3 d = normalize(float3(u, v * 0.7431448 - 0.6691306, v * 0.6691306 + 0.7431448));   // наклон камеры 42° вниз
    float dy = d.y;
    half3 hazeC = half3(0.17, 0.035, 0.30);
    float hzv = exp(-max(-dy, 0.0) * 7.0);
    half3 sky = hazeC * half(hzv * hzv) + half3(0.02, 0.008, 0.05) * half(0.4 + 0.6 * clamp(1.0 - fc.y / iR.y * 2.5, 0.0, 1.0));
    if (dy > -0.03) {
        return half4(sky, 1.0);
    }
    float sy = max(-dy, 0.03);

    // пересечение луча с рельефом: 3 итерации
    float hh = 0.0;
    for (int i = 0; i < 3; i++) {
        float tt0 = (2.4 - hh) / sy;
        hh = mix(hh, hf(d.x * tt0, d.z * tt0), 0.8);
    }
    float tt = (2.4 - hh) / sy;
    float x = d.x * tt;
    float z = d.z * tt;
    float h = hf(x, z);

    // нормаль по двум конечным разностям, свет сверху-слева-спереди
    float e = 0.06;
    float gx = (hf(x + e, z) - h) / e;
    float gz = (hf(x, z + e) - h) / e;
    float3 n = normalize(float3(-gx, 1.0, -gz));
    float3 L = normalize(float3(-0.4, 0.75, -0.5));
    float lit = clamp(dot(n, L), 0.0, 1.0);
    float3 Hv = normalize(L - d);
    float spec = pow(clamp(dot(n, Hv), 0.0, 1.0), 24.0);

    // сетка точек: шаг по x плотнее, чем по z; размер пикселя на поверхности для LOD
    float fpx = tt / f;
    float fpz = fpx / sy;
    float dotv = prof(x, 0.095, 0.032, fpx) * prof(z, 0.16, 0.032, fpz);
    float glow = prof(x, 0.095, 0.083, fpx) * prof(z, 0.16, 0.083, fpz) * 0.20;

    // палитра по экрану: маджента → фиолет → синий, медленно плывёт
    float hp = clamp(0.5 + 0.55 * (fc.x - 0.5 * iR.x) / iR.x * 2.0 + 0.10 * sin(iA.z) + 0.05 * h, 0.0, 1.0);
    half3 cM = half3(1.0, 0.16, 0.85);
    half3 cV = half3(0.62, 0.18, 1.0);
    half3 cBl = half3(0.14, 0.24, 1.0);
    half3 base = mix(mix(cM, cV, half(smoothstep(0.0, 0.5, hp))), cBl, half(smoothstep(0.5, 1.0, hp)));

    float fog = exp(-tt * 0.07);
    half br = half((0.40 + 0.95 * lit) * fog);
    half3 col = base * (half(dotv) * br * 1.25) + base * (half(glow) * br)
        + half3(0.9, 0.85, 1.0) * half(spec * dotv * fog * 0.9);
    col += hazeC * half(1.0 - fog);
    col = clamp(col, half3(0.0), half3(1.0));

    // дизеринг ±0.5/255: убирает ступеньки градиента, зерном не выглядит
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + half3(half(dn * (1.0 / 255.0))), half3(0.0), half3(1.0));
    return half4(col, 1.0);
}
"""

/** Всё состояние эффекта: числа и один шейдер на всё время жизни экрана. В кадре ничего не создаётся (Zero-GC). */
private class WaveGridState {
    var lastT = -1f
    var clock = 0f
    var ph1 = 0f
    var phA = 0f
    var phB = 0f
    var hueT = 0f

    // музыка
    var peak = 0.3f
    var beat = 0f

    /** Кнопка «Выход» была видна в момент касания: только такое касание может её нажать. */
    var armed = false

    var shader: RuntimeShader? = null
    var brush: ShaderBrush? = null
    var failed = false

    fun ensureShader() {
        if (shader == null && !failed) {
            try {
                val s = RuntimeShader(WAVEGRID_AGSL)
                shader = s
                brush = ShaderBrush(s)
            } catch (_: Throwable) {
                failed = true
            }
        }
    }
}

/**
 * Заставка «Волновая сетка»: светящиеся точки на наклонной плоскости, в центре воронка с расходящимися кольцевыми волнами,
 * цвет от маджента слева к синему справа. Идёт бесконечно, пока пользователь сам не выйдет: кнопкой «Выход» или жестом «Назад».
 * Кнопка через 3 с плавно гаснет и возвращается на 3 с от любого касания; невидимая кнопка не нажимается
 * (первое касание её только показывает). Касания волны не вызывают. Волны чуть ускоряются и воронка «дышит» в такт музыке.
 */
@Composable
fun WaveGridScreensaver(onExit: () -> Unit) {
    BackHandler { onExit() }
    val time = frameSeconds()
    val st = remember { WaveGridState() }
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(touchTick) {
        shown = true
        delay(WG_HIDE_MS)
        shown = false
    }
    val btnAlpha = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "waveGridExitAlpha"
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
                // запасной вариант, если шейдер не поддержан: простой градиент маджента → синий
                val fallback = Brush.linearGradient(
                    listOf(Color(0xFFB0189A), Color(0xFF5A1FB0), Color(0xFF1F2FA0)),
                    start = Offset(0f, h * 0.5f),
                    end = Offset(w, h * 0.5f)
                )
                st.ensureShader()
                onDrawBehind {
                    drawWaveGrid(st, time.value, w, h, fallback)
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

private fun DrawScope.drawWaveGrid(st: WaveGridState, t: Float, w: Float, h: Float, fallback: Brush) {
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
    val speed = 1f + 0.22f * pulse
    // фазы копятся, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * WG_WAVE_SPEED * speed) % WG_TAU
    st.phA = (st.phA + dt * 0.50f) % WG_TAU
    st.phB = (st.phB + dt * 0.40f) % WG_TAU
    st.hueT += dt * 0.035f
    val hd = st.hueT * 8f                           // медленный дрейф цвета (в шейдере sin)

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, pulse, hd, 0f)
            sh.setFloatUniform("iB", st.phA, st.phB)
            drawRect(brush = br)
            return
        } catch (_: Throwable) {
            st.failed = true
        }
    }
    drawRect(fallback)
}
