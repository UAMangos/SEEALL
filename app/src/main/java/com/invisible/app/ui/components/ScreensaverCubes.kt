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
 * Шейдер «Неоновые кубики 3D-лентой». Стена кубиков-столбиков стоит в перспективе; высота каждого кубика берётся из гладкого
 * поля-ленты (несколько бегущих волн + медленная скрутка), поэтому вся стена плавно изгибается, мягко поднимается гребнями
 * и опускается, как гибкая светящаяся лента. Попиксельно, на GPU: ни путей, ни аллокаций в кадре.
 *
 * 1. Луч камеры (высота 3,2, наклон вниз 36°, лёгкое покачивание по курсу) идёт по сетке ячеек (DDA, до 56 шагов).
 * 2. В каждой ячейке столбик высотой H(центр ячейки); луч находит верхнюю грань или боковую.
 * 3. Грани освещаются по нормали ГЛАДКОЙ ленты (а не плоской крышки): на склонах волны верх кубика «наклоняется»,
 *    на гребнях грани ярче и теплее блик, во впадинах темнее.
 * 4. Неоновые рёбра: у границы ячейки, у верхнего края и у стыка с соседним столбиком, ширина рёбер привязана к размеру пикселя (без мерцания).
 * 5. Цвет: циан, синий, фиолет, розовый, мята: плывут по ленте и по времени; вдали туман в тёмно-синий.
 *
 * Если шейдер не собрался, остаётся тёмный градиентный фон (заставка не падает).
 */
private const val CUBES_AGSL = """
uniform float2 iR;    // размер экрана в пикселях
uniform float4 iA;    // x = фаза бегущих волн (0..2π), y = размах ленты, z = пульс музыки 0..1.2, w = дрейф палитры (0..1)
uniform float2 iB;    // фазы медленной скрутки (0..2π)
uniform float iC;     // покачивание камеры по курсу (рад)

const float CS = 0.24;   // размер ячейки в мире

// высота ленты в точке мира (x, z): три бегущие волны + скрутка по диагонали
float H(float2 c) {
    float w1 = sin(c.x * 0.90 + c.y * 0.55 - iA.x);
    float w2 = sin(c.y * 1.10 - c.x * 0.40 + iA.x * 0.7 + 1.7 * sin(c.x * 0.60 + iB.x));
    float w3 = sin(length(c - float2(0.0, 4.0)) * 1.20 - iA.x * 1.1);
    float tw = sin(c.y * 0.35 - iB.y) * sin(c.x * 0.50 + iB.x * 0.6);
    return iA.y * (0.55 * w1 + 0.45 * w2 + 0.35 * w3 + 0.40 * tw);
}

float3 pal(float x) {
    float3 c0 = float3(0.13, 0.83, 0.93);   // циан
    float3 c1 = float3(0.36, 0.55, 1.00);   // синий
    float3 c2 = float3(0.63, 0.44, 1.00);   // фиолет
    float3 c3 = float3(1.00, 0.36, 0.78);   // розовый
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
    float3 bg = float3(0.016, 0.024, 0.050);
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

    float2 dxz = float2(abs(d.x) < 0.0001 ? 0.0001 : d.x, abs(d.z) < 0.0001 ? 0.0001 : d.z);
    float2 stp = sign(dxz);
    float2 tD = abs(float2(CS, CS) / dxz);
    float2 cell = floor(ro.xz / CS);
    float2 tM = ((cell + max(stp, float2(0.0))) * CS - ro.xz) / dxz;

    float tEnter = 0.0;
    int axis = 1;
    float hitT = -1.0;
    int kind = 0;           // 0 = верх, 1 = бок
    float2 hc = cell;
    float hgt = 0.0;
    for (int i = 0; i < 56; i++) {
        hgt = H((cell + 0.5) * CS);
        float tExit = min(tM.x, tM.y);
        float yE = ro.y + d.y * tEnter;
        if (yE < hgt) {
            hitT = tEnter;
            kind = 1;
            hc = cell;
            break;
        }
        float yX = ro.y + d.y * tExit;
        if (yX < hgt) {
            hitT = (hgt - ro.y) / d.y;
            kind = 0;
            hc = cell;
            break;
        }
        tEnter = tExit;
        if (tM.x < tM.y) {
            cell.x += stp.x;
            tM.x += tD.x;
            axis = 0;
        } else {
            cell.y += stp.y;
            tM.y += tD.y;
            axis = 1;
        }
        if (tEnter > 15.0) {
            break;
        }
    }
    if (hitT < 0.0) {
        return half4(half3(bg), 1.0);
    }

    float3 p = ro + d * hitT;
    float2 cc = (hc + 0.5) * CS;
    float hcH = hgt;
    float2 q = p.xz / CS - hc;
    float pw = hitT / f / CS;                 // размер пикселя в долях ячейки
    float ew = max(0.05, 1.3 * pw);           // полуширина ребра

    // расстояние до ближайшего ребра (в долях ячейки)
    float de;
    float3 nFace;
    if (kind == 0) {
        de = min(min(q.x, 1.0 - q.x), min(q.y, 1.0 - q.y));
        nFace = float3(0.0, 1.0, 0.0);
    } else {
        float along = axis == 0 ? min(q.y, 1.0 - q.y) : min(q.x, 1.0 - q.x);
        float2 nb = axis == 0 ? float2(-stp.x * CS, 0.0) : float2(0.0, -stp.y * CS);
        float hn = H(cc + nb);
        de = min(along, min((hcH - p.y) / CS, (p.y - hn) / CS));
        nFace = axis == 0 ? float3(-stp.x, 0.0, 0.0) : float3(0.0, 0.0, -stp.y);
    }
    de = max(de, 0.0);

    // нормаль гладкой ленты в точке: верхи кубиков «наклоняются» вместе с волной
    float e = 0.08;
    float hp0 = H(p.xz);
    float gx = (H(p.xz + float2(e, 0.0)) - hp0) / e;
    float gz = (H(p.xz + float2(0.0, e)) - hp0) / e;
    float3 nS = normalize(float3(-gx, 1.0, -gz));
    float3 n = kind == 0 ? nS : normalize(mix(nFace, nS, 0.22));
    float3 L = normalize(float3(-0.40, 0.80, -0.45));
    float lit = clamp(dot(n, L), 0.0, 1.0);
    float3 Hv = normalize(L - d);
    float spec = pow(clamp(dot(nS, Hv), 0.0, 1.0), 48.0);

    // гребень: 0 во впадине, 1 на пике
    float crest = clamp(hcH / (1.4 * max(iA.y, 0.2)) + 0.5, 0.0, 1.0);
    float3 base = pal(0.5 * (cc.x * 0.13 + cc.y * 0.07) + iA.w + 0.14 * crest + 0.05 * gx);

    float tone = 0.10 + 0.62 * lit * (0.45 + 0.75 * crest) + 0.22 * iA.z * crest;
    if (kind == 1) {
        tone *= 0.62;
    }
    float3 col = base * tone * 0.60;
    col += float3(0.90, 0.95, 1.0) * spec * crest * (0.18 + 0.20 * iA.z) * (kind == 0 ? 1.0 : 0.3);

    // неоновое ребро + мягкое свечение вокруг него
    float edge = 1.0 - smoothstep(0.0, ew, de);
    float glow = exp(-de / (ew * 3.0));
    float eb = 0.75 + 0.65 * crest + 0.45 * iA.z;
    col += base * eb * edge;
    col += base * glow * 0.20 * (0.5 + crest);
    col += float3(0.85, 0.95, 1.0) * edge * crest * 0.22;

    float fog = exp(-hitT * 0.14);
    col = mix(bg, col, fog);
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
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 3.5f else 1.6f))
    val breath = 0.5f + 0.5f * sin(ck * 1.1f)
    val pulse = (st.beat + 0.20f * breath).coerceIn(0f, 1.2f)
    val amp = 0.80f + 0.34f * pulse               // размах ленты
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
