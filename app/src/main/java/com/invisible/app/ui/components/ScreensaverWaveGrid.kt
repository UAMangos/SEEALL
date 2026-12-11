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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val WG_TAU = (2.0 * PI).toFloat()
private const val WG_HIDE_MS = 3000L          // через сколько кнопка «Выход» скрывается
private const val WG_WAVE_SPEED = 1.5f        // скорость бега круговых волн (рад/с)

/**
 * Шейдер «Волновая сетка» = сплошная «пластилиновая» 3D-масса (мягкий неоновый пластилин / глянцевый шёлк) с ОДНОЙ глубокой воронкой
 * строго по центру экрана. Ни точек, ни проволочной сетки: каждый пиксель поверхности считается на GPU, поэтому масса гладкая и цельная.
 *
 * 1. Луч из камеры (высота 2,8, наклон вниз ≈49°) ищет поверхность: шаги по запасу высоты с учётом наклона рельефа,
 *    затем 5 шагов бисекции уточняют точку (края складок без ступенек). Центр воронки (ZC) подобран так, что луч из центра экрана
 *    попадает ровно в её дно: воронка стоит посередине экрана.
 * 2. Рельеф: гауссова воронка + мягкий вал по краю + кольцевые волны, расходящиеся от центра. Складки колец «заворачиваются» гармониками
 *    2θ и 3θ (их фазы медленно плывут), поэтому кольца змеятся и перекатываются, но остаются концентрическими: боковых воронок нет.
 * 3. Нормаль считается конечными разностями высоты; свет честно скользит по складкам.
 * 4. Материал: цвет по глубине и радиусу (циан → электрик → фиолет → маджента), глубина темнее, но не чёрная, с переливом; френель-кайма,
 *    глянцевые неоновые блики на гребнях. Музыка углубляет воронку, усиливает кольца и блики. Вдали туман в фиолетовую дымку.
 *
 * Геометрия (лучи, фазы) считается во float; итоговый цвет отдаётся в half.
 */
private const val WAVEGRID_AGSL = """
uniform float2 iR;    // размер экрана в пикселях
uniform float4 iA;    // x = фаза кольцевых волн (0..2π), y = пульс музыки 0..1.2, z = дрейф палитры, w = фаза медленной зыби (0..2π)
uniform float4 iB;    // (cos φ1, sin φ1, cos φ2, sin φ2): фазы складок колец, считаются на CPU один раз за кадр

const float ZC = 3.39;      // центр воронки по глубине: луч из центра экрана попадает ровно в дно воронки
const float CAMY = 2.8;     // высота камеры
const float CA = 0.65998;   // cos наклона камеры (0,85 рад ≈ 48,7° вниз)
const float SA = 0.75128;   // sin наклона камеры

// высота массы в точке (x, z): ОДНА воронка в (0, ZC) с мягким валом по краю, от неё расходятся кольцевые волны;
// складки колец заворачиваются гармониками 2θ и 3θ (без atan: sin/cos углов считаются из dx/r и dz/r)
float hf(float x, float z) {
    float dx = x;
    float dz = z - ZC;
    float r2 = dx * dx + dz * dz;
    float r = sqrt(r2) + 0.0001;
    float u = dx / r;
    float w = dz / r;
    float s2 = 2.0 * u * w;                      // sin 2θ
    float c2 = u * u - w * w;                    // cos 2θ
    float s3 = 3.0 * w - 4.0 * w * w * w;        // sin 3θ
    float c3 = 4.0 * u * u * u - 3.0 * u;        // cos 3θ
    float rd = 0.34 * (s2 * iB.x + c2 * iB.y) + 0.22 * (s3 * iB.z - c3 * iB.w);
    float grow = smoothstep(0.5, 2.6, r);
    float R = 1.85 + 0.5 * rd * grow;            // вал воронки слегка «дышит» по кругу
    float well = -(1.0 + 0.12 * iA.y) * exp(-r2 / 1.5);
    float lip = 0.42 * exp(-(r - R) * (r - R) / 0.9);
    float rip = (0.30 + 0.08 * iA.y) * sin(2.7 * r + 1.4 * rd * grow - iA.x) * exp(-0.13 * r) * smoothstep(0.9, 2.5, r);
    float swell = 0.06 * sin(0.55 * x + 0.40 * z - iA.w);
    return well + lip + rip + swell;
}

// палитра глубины: циан → электрик → фиолет → маджента
float3 pal4(float x) {
    float3 c0 = float3(0.08, 0.85, 1.00);   // циан
    float3 c1 = float3(0.14, 0.34, 1.00);   // электрик-синий
    float3 c2 = float3(0.60, 0.22, 1.00);   // фиолет
    float3 c3 = float3(1.00, 0.16, 0.82);   // маджента
    float k = clamp(x, 0.0, 1.0) * 3.0;
    float3 c = mix(c0, c1, smoothstep(0.0, 1.0, k));
    c = mix(c, c2, smoothstep(1.0, 2.0, k));
    c = mix(c, c3, smoothstep(2.0, 3.0, k));
    return c;
}

half4 main(float2 fc) {
    float f = 0.85 * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    float3 d = normalize(float3(u, v * CA - SA, v * SA + CA));
    float3 hazeC = float3(0.10, 0.030, 0.24);
    float hzv = exp(-max(-d.y, 0.0) * 7.0);
    float3 sky = hazeC * (hzv * hzv) + float3(0.012, 0.008, 0.045);
    if (d.y > -0.03) {
        return half4(half3(sky), 1.0);
    }
    float sy = -d.y;
    float sxz = sqrt(max(1.0 - sy * sy, 0.0));

    // поиск поверхности: шаги по запасу высоты с учётом наклона рельефа
    float t = 0.5;
    float tp = t;
    float hitT = -1.0;
    for (int i = 0; i < 46; i++) {
        float g = CAMY + d.y * t - hf(d.x * t, d.z * t);
        if (g < 0.003 * t) {
            hitT = t;
            break;
        }
        tp = t;
        t += max(0.015 * t, 0.6 * g / (sy + 1.3 * sxz));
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
        float g = CAMY + d.y * tm - hf(d.x * tm, d.z * tm);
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
    float e = 0.04;
    float gx = (hf(x + e, z) - h) / e;
    float gz = (hf(x, z + e) - h) / e;
    float3 n = normalize(float3(-gx, 1.0, -gz));
    float3 L = normalize(float3(-0.35, 0.80, -0.50));
    float3 Hv = normalize(L - d);
    float diff = clamp(0.5 + 0.5 * dot(n, L), 0.0, 1.0);
    diff = diff * diff * diff;
    float ndv = clamp(dot(n, -d), 0.0, 1.0);

    // 0 в глубине воронки, 1 на гребнях
    float crest = smoothstep(-0.95, 0.55, h);
    float rr = length(float2(x, z - ZC));
    float hp = clamp(0.60 * smoothstep(0.0, 5.0, rr) + 0.40 * crest + 0.10 * sin(iA.z) + 0.08 * n.x, 0.0, 1.0);
    float3 base = pal4(hp);

    // тело: в глубине плавное затемнение, но не чёрное
    float ao = smoothstep(-1.05, 0.15, h);
    float3 col = base * (0.035 + 1.10 * diff) * mix(0.16, 1.0, ao);
    // перелив в глубине воронки: цвет скользит по склону
    float3 irid = pal4(fract(hp * 1.4 + 0.45 * h + 0.25 * sin(iA.z * 1.3)));
    col += irid * (1.0 - ao) * 0.10;
    // холодная контровая подсветка с дальней стороны
    float3 L2 = normalize(float3(0.60, 0.35, 0.70));
    float rimL = clamp(dot(n, L2), 0.0, 1.0);
    col += pal4(hp + 0.35) * rimL * rimL * rimL * 0.14;

    // френель-кайма с отражением «неба»
    float3 rf = reflect(d, n);
    float3 env = mix(float3(0.06, 0.02, 0.18), pal4(0.55 + 0.35 * rf.x) * 0.9, smoothstep(-0.2, 0.8, rf.y));
    float fres = pow(1.0 - ndv, 4.0);
    col += env * fres * (0.38 + 0.22 * iA.y);

    // глянцевые блики на гребнях: широкий мягкий и острый
    float nh = clamp(dot(n, Hv), 0.0, 1.0);
    float spec = pow(nh, 60.0) * 0.28 + pow(nh, 300.0) * 0.90;
    col += mix(float3(1.0, 0.90, 1.0), base, 0.30) * spec * (0.35 + 0.65 * crest) * (0.70 + 0.45 * iA.y);
    // неоновая подсветка самих гребней: вспыхивает в такт музыке
    col += base * crest * crest * crest * (0.14 + 0.22 * iA.y);

    float fog = exp(-tt * 0.07);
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
 * Заставка «Волновая сетка»: сплошная текучая «пластилиновая» 3D-масса (без точек и сетки) с одной глубокой воронкой строго по центру
 * экрана: от неё расходятся мягкие концентрические кольцевые волны, складки плавно заворачиваются в пространстве; в глубине плавное
 * затемнение и перелив циан → электрик → фиолет → маджента, на гребнях глянцевые неоновые блики. Идёт бесконечно, пока пользователь сам
 * не выйдет: кнопкой «Выход» или жестом «Назад». Кнопка через 3 с плавно гаснет и возвращается на 3 с от любого касания; невидимая
 * кнопка не нажимается (первое касание её только показывает). Касания волны не вызывают. В такт музыке ([MusicPulse]) воронка
 * углубляется, кольца вздымаются, блики вспыхивают, затухание плавное.
 */
@Composable
fun WaveGridScreensaver(onExit: () -> Unit) {
    BackHandler { onExit() }
    // пульсом управляет MainActivity по настройке «Настройки → Заставка → пульс»: здесь его принудительно не включаем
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
    val raw = MusicPulse.bass.floatValue * 0.7f + MusicPulse.mid.floatValue * 0.3f
    st.peak = max(0.25f, max(st.peak - dt * 0.05f, raw))
    val tgt = (raw / st.peak).coerceIn(0f, 1f)
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 3.0f else 1.4f))
    val breath = 0.5f + 0.5f * sin(ck * 1.1f)
    val pulse = (st.beat + 0.20f * breath + MusicPulse.treb.floatValue * 0.2f).coerceIn(0f, 1.2f)
    val speed = 1f + 0.22f * pulse
    // фазы копятся, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * WG_WAVE_SPEED * speed) % WG_TAU
    st.phA = (st.phA + dt * 0.50f) % WG_TAU
    st.phB = (st.phB + dt * 0.40f) % WG_TAU
    st.phC = (st.phC + dt * 0.30f) % WG_TAU        // очень медленная общая зыбь поверхности
    st.hueT += dt * 0.035f
    val hd = st.hueT * 8f                           // медленный дрейф цвета (в шейдере sin)

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, pulse, hd, st.phC)
            sh.setFloatUniform("iB", cos(st.phA), sin(st.phA), cos(st.phB), sin(st.phB))
            drawRect(brush = br)
            return
        } catch (_: Throwable) {
            st.failed = true
        }
    }
    drawRect(fallback)
}
