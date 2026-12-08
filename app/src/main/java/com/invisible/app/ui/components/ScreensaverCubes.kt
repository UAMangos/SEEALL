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

private const val CB_TAU = (2.0 * PI).toFloat()
private const val CB_HIDE_MS = 3000L          // через сколько кнопка «Выход» скрывается
private const val CB_WAVE_SPEED = 1.15f       // скорость бега волны по ленте (рад/с)

/**
 * Шейдер «Неоновые кубики 3D-лентой». Стена СПЛОШНЫХ непрозрачных кубиков со скруглёнными рёбрами стоит в перспективе; высота
 * каждого кубика берётся из гладкого поля-ленты (бегущие волны + медленная скрутка + «заворачивание» координат), поэтому вся стена
 * плавно изгибается, мягко поднимается гребнями и опускается, как гибкая пластичная лента. Попиксельно, на GPU: ни путей, ни аллокаций в кадре.
 *
 * 1. Луч камеры (высота 3,2, наклон вниз 36°, лёгкое покачивание по курсу) идёт по сетке ячеек (DDA, до 56 шагов).
 * 2. В каждой ячейке стоит скруглённый блок (SDF roundBox, радиус скругления ~17% ячейки; между блоками зазор): если луч проходит
 *    через его объём, 8 шагов трассировки по SDF находят точку на фаске. Передние блоки честно перекрывают задние.
 * 3. Нормаль блока считается аналитически по SDF и чуть подмешивается к нормали гладкой ленты: верхи «наклоняются» вместе с волной.
 * 4. Материал: глубокий тёмно-индиговый / графитово-синий матово-глянцевый корпус, острый и мягкий блики, френель с отражением «неба»,
 *    по верхней грани бежит глянцевый перелив, который вспыхивает на гребнях и в такт музыке.
 * 5. Неоновая окантовка по скруглённым рёбрам (циан, электрик-синий, фиолет, маджента, мята) + светлые искры в углах; вокруг силуэтов
 *    ближних блоков мягкое неоновое гало (блум без отдельных проходов). Вдали туман в тёмно-синий.
 *
 * Если шейдер не собрался, остаётся тёмный градиентный фон (заставка не падает).
 */
private const val CUBES_AGSL = """
uniform float2 iR;    // размер экрана в пикселях
uniform float4 iA;    // x = фаза бегущих волн (0..2π), y = размах ленты, z = пульс музыки 0..1.2, w = дрейф палитры (0..1)
uniform float2 iB;    // фазы медленной скрутки (0..2π)
uniform float iC;     // покачивание камеры по курсу (рад)

const float CS = 0.24;     // шаг сетки кубиков в мире
const float BR = 0.042;    // радиус скругления рёбер и углов
const float BHX = 0.102;   // полуразмер блока по X и Z (вместе со скруглением; между блоками остаётся зазор)
const float BHH = 0.64;    // высота блока (верх = высота ленты в ячейке)

// «заворачивание» ленты: координаты плавно сдвигаются бегущей скруткой, гребни скручиваются в пространстве
float2 warp(float2 c) {
    return c + 0.30 * float2(sin(c.y * 0.75 + iB.x), sin(c.x * 0.65 - iB.y + 1.3));
}

// высота ленты в точке мира (x, z): три бегущие волны + скрутка по диагонали
float H(float2 c0) {
    float2 c = warp(c0);
    float w1 = sin(c.x * 0.90 + c.y * 0.55 - iA.x);
    float w2 = sin(c.y * 1.10 - c.x * 0.40 + iA.x * 0.7 + 1.7 * sin(c.x * 0.60 + iB.x));
    float w3 = sin(length(c - float2(0.0, 4.0)) * 1.20 - iA.x * 1.1);
    float tw = sin(c.y * 0.35 - iB.y) * sin(c.x * 0.50 + iB.x * 0.6);
    return iA.y * (0.55 * w1 + 0.45 * w2 + 0.35 * w3 + 0.40 * tw);
}

// расстояние до скруглённого блока (b = полуразмеры «внутренней» коробки, r = радиус скругления)
float sdBox(float3 p, float3 b, float r) {
    float3 q = abs(p) - b;
    return length(max(q, float3(0.0))) + min(max(q.x, max(q.y, q.z)), 0.0) - r;
}

float3 pal(float x) {
    float3 c0 = float3(0.13, 0.83, 0.93);   // циан
    float3 c1 = float3(0.20, 0.45, 1.00);   // электрик-синий
    float3 c2 = float3(0.63, 0.44, 1.00);   // фиолет
    float3 c3 = float3(1.00, 0.32, 0.80);   // маджента
    float3 c4 = float3(0.18, 0.90, 0.66);   // мята
    float f = fract(x) * 5.0;
    float3 c = mix(c0, c1, smoothstep(0.0, 1.0, f));
    c = mix(c, c2, smoothstep(1.0, 2.0, f));
    c = mix(c, c3, smoothstep(2.0, 3.0, f));
    c = mix(c, c4, smoothstep(3.0, 4.0, f));
    c = mix(c, c0, smoothstep(4.0, 5.0, f));
    return c;
}

half4 main(float2 fc) {
    float3 bg = float3(0.014, 0.020, 0.048);
    float f = 1.15 * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    float3 d = normalize(float3(u, v * 0.809 - 0.588, v * 0.588 + 0.809));   // наклон камеры 36° вниз
    float cyw = cos(iC);
    float syw = sin(iC);
    d = float3(d.x * cyw - d.z * syw, d.y, d.x * syw + d.z * cyw);
    if (d.y > -0.02) {
        float hz = exp(-max(-d.y, 0.0) * 9.0);
        return half4(half3(bg + float3(0.05, 0.03, 0.14) * hz), 1.0);
    }
    float3 ro = float3(0.0, 3.2, 0.0);
    float3 bb = float3(BHX - BR, 0.5 * BHH - BR, BHX - BR);

    float2 dxz = float2(abs(d.x) < 0.0001 ? 0.0001 : d.x, abs(d.z) < 0.0001 ? 0.0001 : d.z);
    float2 stp = sign(dxz);
    float2 tD = abs(float2(CS, CS) / dxz);
    float2 cell = floor(ro.xz / CS);
    float2 tM = ((cell + max(stp, float2(0.0))) * CS - ro.xz) / dxz;

    float tEnter = 0.0;
    bool hit = false;
    float hitT = 0.0;
    float2 hc = cell;
    float hgt = 0.0;
    float minD = 1000.0;     // ближайший «промах» мимо блоков: из него рисуется мягкое неоновое гало вокруг силуэтов
    float missT = 1.0;
    float missHue = 0.0;
    for (int i = 0; i < 56; i++) {
        float2 cw = (cell + 0.5) * CS;
        float hg = H(cw);
        float tExit = min(tM.x, tM.y);
        float tyTop = (hg - ro.y) / d.y;
        float tyBot = (hg - BHH - ro.y) / d.y;
        float t0 = max(tEnter, tyTop);
        float t1 = min(tExit, tyBot);
        float3 ctr = float3(cw.x, hg - 0.5 * BHH, cw.y);
        if (t0 < t1) {
            // луч проходит через объём ячейки: короткая трассировка скруглённого блока
            float t = t0;
            for (int k = 0; k < 8; k++) {
                float dd = sdBox(ro + d * t - ctr, bb, BR);
                if (dd < 0.0010 + 0.0004 * t) {
                    hit = true;
                    break;
                }
                t += dd;
                if (t > t1) {
                    break;
                }
            }
            if (hit) {
                hitT = t;
                hc = cell;
                hgt = hg;
                break;
            }
        }
        if (tEnter < 9.0) {
            float tm = 0.5 * (tEnter + tExit);
            float dm = max(sdBox(ro + d * tm - ctr, bb, BR), 0.0);
            if (dm < minD) {
                minD = dm;
                missT = tm;
                missHue = 0.5 * (cw.x * 0.13 + cw.y * 0.07);
            }
        }
        tEnter = tExit;
        if (tM.x < tM.y) {
            cell.x += stp.x;
            tM.x += tD.x;
        } else {
            cell.y += stp.y;
            tM.y += tD.y;
        }
        if (tEnter > 15.0) {
            break;
        }
    }

    float3 col = bg;
    float pw = 1.0 / f;   // размер пикселя в радианах: гало и рёбра держат ширину в пикселях без мерцания
    if (hit) {
        float3 p = ro + d * hitT;
        float2 cc = (hc + 0.5) * CS;
        float3 ctr = float3(cc.x, hgt - 0.5 * BHH, cc.y);
        float3 lp = p - ctr;
        float3 q = abs(lp) - bb;
        float3 qm = max(q, float3(0.0));
        float ql = length(qm);
        float3 nB = float3(0.0, 1.0, 0.0);
        if (ql > 0.0001) {
            nB = sign(lp) * (qm / ql);
        }
        float topM = smoothstep(0.55, 0.95, nB.y);

        // нормаль гладкой ленты: верхи кубиков чуть «наклоняются» вместе с волной, блик плывёт по склону
        float e = 0.08;
        float hp0 = H(p.xz);
        float gx = (H(p.xz + float2(e, 0.0)) - hp0) / e;
        float gz = (H(p.xz + float2(0.0, e)) - hp0) / e;
        float3 nS = normalize(float3(-gx, 1.0, -gz));
        float3 n = normalize(mix(nB, nS, 0.10 + 0.32 * topM));

        // гребень: 0 во впадине, 1 на пике
        float crest = clamp(hgt / (1.4 * max(iA.y, 0.2)) + 0.5, 0.0, 1.0);
        float hue = 0.5 * (cc.x * 0.13 + cc.y * 0.07) + iA.w + 0.14 * crest + 0.05 * gx;
        float3 neon = pal(hue);

        // сплошной непрозрачный корпус: глубокий тёмно-индиговый / графитово-синий, матово-глянцевый
        float hs = fract(sin(dot(hc, float2(12.9898, 78.233))) * 43758.5453);
        float3 body = mix(float3(0.030, 0.038, 0.115), float3(0.062, 0.078, 0.175), 0.55 * hs + 0.45 * crest);
        float3 L = normalize(float3(-0.40, 0.80, -0.45));
        float3 Hv = normalize(L - d);
        float lit = clamp(0.5 + 0.5 * dot(n, L), 0.0, 1.0);
        float ndv = clamp(dot(n, -d), 0.0, 1.0);
        col = body * (0.55 + 1.55 * lit * lit) + float3(0.012, 0.022, 0.075) * (0.5 + 0.5 * n.y);

        // глянец: мягкий широкий блик + острый, отражение «неба» по френелю
        float nh = clamp(dot(n, Hv), 0.0, 1.0);
        float spec = pow(nh, 26.0) * 0.16 + pow(nh, 150.0) * 0.85;
        col += float3(0.80, 0.90, 1.0) * spec * (0.30 + 0.70 * crest) * (0.70 + 0.50 * iA.z);
        float3 rf = reflect(d, n);
        float3 env = mix(float3(0.02, 0.03, 0.09), neon * 0.60, smoothstep(0.05, 0.85, rf.y));
        float fres = 0.05 + 0.95 * pow(1.0 - ndv, 4.0);
        col += env * fres * (0.40 + 0.40 * crest);

        // глянцевый перелив по верхней грани: полоса света бежит по кубику, вспыхивает на гребнях и в такт музыке
        float uu = (lp.x + lp.z) / (2.0 * BHX);
        float sp = sin(iA.x * 0.9 + cc.x * 2.0 + cc.y * 1.4 + hgt * 2.5);
        float sk = (uu - 0.8 * sp) * 2.2;
        float streak = exp(-sk * sk);
        float flare = crest * crest * (0.30 + 0.90 * iA.z);
        col += mix(float3(0.85, 0.95, 1.0), neon, 0.45) * topM * streak * flare;
        col += neon * topM * crest * 0.035;

        // неоновая окантовка по скруглённым рёбрам и углам (md = второй по величине компонент q: ноль у ребра)
        float qmx = max(q.x, max(q.y, q.z));
        float qmn = min(q.x, min(q.y, q.z));
        float qmd = q.x + q.y + q.z - qmx - qmn;
        float edge = smoothstep(0.002, 0.028, qmd);
        float corner = smoothstep(-0.012, 0.006, qmn);
        float eb = (0.70 + 0.95 * crest + 0.55 * iA.z) * (0.70 + 0.30 * smoothstep(0.0, 0.7, nB.y));
        col += neon * eb * edge * edge;
        col += float3(0.90, 0.97, 1.0) * corner * (0.10 + 0.30 * crest + 0.15 * iA.z);
        col += neon * smoothstep(-0.030, 0.004, qmd) * 0.07 * (0.5 + crest);

        float fog = exp(-hitT * 0.12);
        col = mix(bg, col, fog);
    } else {
        col = bg + float3(0.03, 0.02, 0.09) * exp(-6.0 * (d.y + 1.0));
    }

    // мягкое неоновое гало вокруг силуэтов ближних блоков (блум): ширина привязана к пикселю
    if (minD < 1.0) {
        float gw = 0.030 + 5.0 * pw * missT;
        float halo = exp(-minD / gw) * exp(-missT * 0.14);
        col += pal(missHue + iA.w) * halo * (0.16 + 0.22 * iA.z);
    }
    col = 1.0 - exp(-col * 1.35);

    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + float3(dn * (1.0 / 255.0)), float3(0.0), float3(1.0));
    return half4(half3(col), 1.0);
}
"""

/** Всё состояние эффекта: числа и один шейдер на всё время жизни экрана. В кадре ничего не создаётся (Zero-GC). */
private class CubesState {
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
                val s = RuntimeShader(CUBES_AGSL)
                shader = s
                brush = ShaderBrush(s)
            } catch (_: Throwable) {
                failed = true
            }
        }
    }
}

/**
 * Заставка «Неоновые кубики»: стена светящихся кубиков в перспективе, плавно изгибающаяся как гибкая лента: гребни волн
 * мягко поднимаются и опускаются, грани меняют наклон и свечение. Волны ускоряются и вздымаются в такт музыки ([MusicPulse]).
 * Идёт бесконечно, пока пользователь сам не выйдет: кнопкой «Выход» или жестом «Назад». Кнопка через 3 с плавно гаснет
 * и возвращается на 3 с от любого касания; невидимая кнопка не нажимается (первое касание её только показывает).
 * Параметр называется onTap, как раньше, чтобы не менять вызов в ScreensaverHost.
 */
@Composable
fun NeonCubesScreensaver(onTap: () -> Unit) {
    BackHandler { onTap() }
    val time = frameSeconds()
    val st = remember { CubesState() }
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(touchTick) {
        shown = true
        delay(CB_HIDE_MS)
        shown = false
    }
    val btnAlpha = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "cubesExitAlpha"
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
                // запасной вариант, если шейдер не поддержан: тёмный вертикальный градиент
                val fallback = Brush.verticalGradient(
                    listOf(Color(0xFF04060B), Color(0xFF0B1230), Color(0xFF04060B))
                )
                st.ensureShader()
                onDrawBehind {
                    drawCubes(st, time.value, w, h, fallback)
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
                    onTap()
                }
            }
        )
    }
}

private fun DrawScope.drawCubes(st: CubesState, t: Float, w: Float, h: Float, fallback: Brush) {
    // ---- время кадра
    val dt = if (st.lastT < 0f) 0.008f else (t - st.lastT).coerceIn(0f, 0.05f)
    st.lastT = t
    st.clock += dt
    val ck = st.clock

    // ---- музыка: нормируем и мягко сглаживаем; без разрешения на звук остаётся спокойное «дыхание»
    val raw = MusicPulse.pulse.floatValue
    st.peak = max(0.25f, max(st.peak - dt * 0.05f, raw))
    val tgt = (raw / st.peak).coerceIn(0f, 1f)
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 3.0f else 1.4f))
    val breath = 0.5f + 0.5f * sin(ck * 1.1f)
    val pulse = (st.beat + 0.20f * breath).coerceIn(0f, 1.2f)
    val amp = 0.74f + 0.42f * pulse               // размах ленты: глубина движения растёт в такт музыке
    val speed = 1f + 0.22f * pulse                // скорость волн
    // фазы копятся, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * CB_WAVE_SPEED * speed) % CB_TAU
    st.phA = (st.phA + dt * 0.45f) % CB_TAU
    st.phB = (st.phB + dt * 0.36f) % CB_TAU
    st.hueT += dt * 0.035f
    val hd = (st.hueT * 0.9f) % 1f                // медленный дрейф цвета (в шейдере fract)
    val sway = 0.20f * sin(ck * 0.12f) + 0.09f * sin(ck * 0.071f + 1f)   // камера плавно покачивается по курсу

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, amp, pulse, hd)
            sh.setFloatUniform("iB", st.phA, st.phB)
            sh.setFloatUniform("iC", sway)
            drawRect(brush = br)
            return
        } catch (_: Throwable) {
            st.failed = true
        }
    }
    drawRect(fallback)
}
