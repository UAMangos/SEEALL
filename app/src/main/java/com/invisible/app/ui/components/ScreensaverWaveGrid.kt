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
 * Шейдер «Волновая сетка» = сплошная «пластилиновая» 3D-масса (мягкий неоновый пластилин / глянцевый шёлк).
 * Ни точек, ни проволочной сетки: каждый пиксель поверхности считается на GPU, поэтому масса гладкая и цельная.
 *
 * 1. Луч из камеры (высота 2,6, наклон вниз 42°) ищет поверхность: шаги по запасу высоты (быстро вдали от поверхности),
 *    затем 5 шагов бисекции уточняют точку (края складок без ступенек).
 * 2. Рельеф: воронка с валом и ямой в центре + расходящиеся кольцевые волны + крупные перекатывающиеся валы;
 *    координаты перед этим «скручены» медленным сдвигом (domain warp), поэтому складки змеятся и заворачиваются в пространстве.
 * 3. Нормаль считается конечными разностями высоты; свет честно скользит по складкам.
 * 4. Материал: тёмное неоновое тело (маджента → фиолет → синий, оттенок слегка плывёт по наклону), френель-кайма с отражением
 *    «неба», широкий и острый блики на гребнях, глубокие впадины темнее, но не чёрные. Вдали туман в фиолетовую дымку.
 *
 * Геометрия (лучи, фазы) считается во float; итоговый цвет отдаётся в half.
 */
private const val WAVEGRID_AGSL = """
uniform float2 iR;    // размер экрана в пикселях
uniform float4 iA;    // x = фаза кольцевых волн (0..2π), y = пульс музыки 0..1.2, z = дрейф палитры, w = фаза крупных валов (0..2π)
uniform float2 iB;    // фазы скрутки/зыби (0..2π)

// высота массы в точке (x, z): воронка в (0, 2.9) + кольца + перекатывающиеся валы, координаты скручены
float hf(float x, float z) {
    float xw = x + 0.45 * sin(z * 0.85 + iB.x);
    float zw = z + 0.40 * sin(x * 0.95 - iB.y + 1.3);
    float dx = xw;
    float dz = zw - 2.9;
    float r = sqrt(dx * dx + dz * dz) + 0.0001;
    float R = 1.6 + 0.18 * iA.y;
    float rim = 0.55 * exp(-(r - R) * (r - R) / 0.8) - 0.85 * exp(-r * r / 1.1);
    float rip = 0.30 * sin(2.4 * r - iA.x + 1.3 * dz / (r + 0.35)) * exp(-r * 0.16) * smoothstep(0.6, 1.8, r);
    float roll = (0.34 + 0.10 * iA.y) * sin(1.05 * xw + 0.7 * zw - iA.w) + 0.22 * sin(0.6 * xw - 1.0 * zw + iA.w * 0.7 + 1.0);
    return rim + rip + roll;
}

half4 main(float2 fc) {
    float f = 0.85 * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    float3 d = normalize(float3(u, v * 0.7431448 - 0.6691306, v * 0.6691306 + 0.7431448));   // наклон камеры 42° вниз
    float3 hazeC = float3(0.17, 0.035, 0.30);
    float hzv = exp(-max(-d.y, 0.0) * 7.0);
    float3 sky = hazeC * (hzv * hzv) + float3(0.02, 0.008, 0.05) * (0.4 + 0.6 * clamp(1.0 - fc.y / iR.y * 2.5, 0.0, 1.0));
    if (d.y > -0.03) {
        return half4(half3(sky), 1.0);
    }
    float sy = -d.y;
    float camY = 2.6;

    // поиск поверхности: шаги по запасу высоты
    float t = 0.6;
    float tp = t;
    float hitT = -1.0;
    for (int i = 0; i < 44; i++) {
        float py = camY + d.y * t;
        float g = py - hf(d.x * t, d.z * t);
        if (g < 0.004 * t) {
            hitT = t;
            break;
        }
        tp = t;
        t += max(0.03 * t, 0.55 * g / (sy + 0.35));
        if (t > 26.0) {
            break;
        }
    }
    if (hitT < 0.0) {
        return half4(half3(sky), 1.0);
    }
    // бисекция между последним «над» и первым «под»
    float lo = tp;
    float hi = hitT;
    for (int k = 0; k < 5; k++) {
        float tm = 0.5 * (lo + hi);
        float g = camY + d.y * tm - hf(d.x * tm, d.z * tm);
        if (g > 0.0) {
            lo = tm;
        } else {
            hi = tm;
        }
    }
    float tt = 0.5 * (lo + hi);
    float x = d.x * tt;
    float z = d.z * tt;
    float h = hf(x, z);

    // нормаль по двум конечным разностям
    float e = 0.05;
    float gx = (hf(x + e, z) - h) / e;
    float gz = (hf(x, z + e) - h) / e;
    float3 n = normalize(float3(-gx, 1.0, -gz));
    float3 L = normalize(float3(-0.4, 0.75, -0.5));
    float3 Hv = normalize(L - d);
    float ndl = dot(n, L);
    float diff = clamp(0.5 + 0.5 * ndl, 0.0, 1.0);
    diff = diff * diff;
    float ndv = clamp(dot(n, -d), 0.0, 1.0);

    // палитра по экрану: маджента → фиолет → синий, медленно плывёт, чуть сдвигается наклоном
    float hp = clamp(0.5 + 0.9 * (fc.x - 0.5 * iR.x) / iR.x + 0.10 * sin(iA.z) + 0.06 * h + 0.16 * n.x, 0.0, 1.0);
    float3 cM = float3(1.0, 0.16, 0.85);
    float3 cV = float3(0.62, 0.18, 1.0);
    float3 cB = float3(0.14, 0.28, 1.0);
    float3 cC = float3(0.10, 0.80, 1.0);
    float3 base = mix(mix(cM, cV, smoothstep(0.0, 0.5, hp)), cB, smoothstep(0.45, 1.0, hp));
    float crest = smoothstep(-0.2, 1.0, h);
    base = mix(base, cC, 0.30 * crest * smoothstep(0.4, 1.0, hp));

    // тело: впадины темнее, но не чёрные
    float ao = smoothstep(-1.0, 0.6, h);
    float3 col = base * (0.10 + 0.80 * diff) * (0.45 + 0.55 * ao);
    col += cV * 0.10 * (1.0 - ao);

    // френель-кайма с отражением «неба»
    float3 rf = reflect(d, n);
    float3 env = mix(float3(0.10, 0.02, 0.22), float3(1.0, 0.35, 0.90), smoothstep(-0.2, 0.8, rf.y));
    float fres = pow(1.0 - ndv, 3.0);
    col += env * fres * (0.55 + 0.25 * iA.y);

    // блики: широкий мягкий и острый на гребнях
    float nh = clamp(dot(n, Hv), 0.0, 1.0);
    float spec = pow(nh, 40.0) * 0.55 + pow(nh, 260.0) * 1.3;
    col += float3(1.0, 0.86, 1.0) * spec * (0.55 + 0.45 * crest) * (0.65 + 0.35 * iA.y);

    float fog = exp(-tt * 0.06);
    col = mix(hazeC, col, fog);
    col = 1.0 - exp(-col * 1.3);

    // дизеринг ±0.5/255: убирает ступеньки градиента, зерном не выглядит
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + float3(dn * (1.0 / 255.0)), float3(0.0), float3(1.0));
    return half4(half3(col), 1.0);
}
"""

/** Всё состояние эффекта: числа и один шейдер на всё время жизни экрана. В кадре ничего не создаётся (Zero-GC). */
private class WaveGridState {
    var lastT = -1f
    var clock = 0f
    var ph1 = 0f
    var phA = 0f
    var phB = 0f
    var phC = 0f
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
 * Заставка «Волновая сетка»: сплошная текучая «пластилиновая» 3D-масса (без точек и сетки): в центре воронка с расходящимися кольцевыми волнами,
 * крупные валы перекатываются, складки заворачиваются в пространстве; цвет от маджента слева к синему справа. Идёт бесконечно, пока пользователь сам не выйдет: кнопкой «Выход» или жестом «Назад».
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
    st.phC = (st.phC + dt * 0.55f * speed) % WG_TAU   // крупные перекатывающиеся валы, ускоряются с музыкой
    st.hueT += dt * 0.035f
    val hd = st.hueT * 8f                           // медленный дрейф цвета (в шейдере sin)

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, pulse, hd, st.phC)
            sh.setFloatUniform("iB", st.phA, st.phB)
            drawRect(brush = br)
            return
        } catch (_: Throwable) {
            st.failed = true
        }
    }
    drawRect(fallback)
}
