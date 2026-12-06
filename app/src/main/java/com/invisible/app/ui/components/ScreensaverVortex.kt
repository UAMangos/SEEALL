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
import androidx.compose.ui.graphics.drawscope.clipRect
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

private const val VTAU = (2.0 * PI).toFloat()
private const val VHIDE_MS = 3000L             // через сколько кнопка «Выход» скрывается
private const val WAVE_SPEED = 1.5f            // скорость бега складок (рад/с)
private const val V_REACH = 1.6f               // шейдер рисуется только в квадрате ±1,6 радиуса вокруг сферы (дальше он прозрачен)

/**
 * Шейдер «Неонового 3D-вихря»: каждый пиксель лицевой полусферы считается на GPU, поэтому поверхность сплошная и гладкая:
 * ни дыр, ни «редких точек».
 *
 * 1. Точка сферы по пикселю (аналитически, z = sqrt(1 - r²)) переводится в систему координат вращающейся сферы.
 * 2. Рельеф: h = sin(y' * K + sin(x' * 3) * 1.8 - фаза), где (x', y') — координаты, повёрнутые на ~35° (S-образные параллельные складки).
 *    Силуэт почти круглый: на контур идёт лишь ~30% рельефа (без «пальцев» и зубцов).
 * 3. Нормаль считается конечными разностями h в двух касательных направлениях (а не угадывается), свет честно скользит по складкам.
 * 4. Цвет привязан к экрану: слева изумруд #00FF88, на гребнях ярко-розовый #FF44DD с бело-сиреневым бликом #FFE6FF,
 *    справа кобальт #2563EB. Минимальная яркость 0,18 — чёрной дыры в центре нет.
 * 5. Микро-текстура: тонкие волнистые полоски вдоль складок (0.65 + 0.35 * …), без чёрных дыр между ними;
 *    на краю затухает, чтобы не было муара.
 * 6. Край (z < 0.25) плавно уходит в расфокусированное свечение (боке), жёсткого круга нет.
 *
 * Геометрия (фазы, нормали) считается во float: в half синус больших аргументов и разности с eps дали бы ступеньки;
 * весь цвет и яркость считаются в half (fp16).
 */
private const val VORTEX_AGSL = """
uniform float3 iCR;   // xy = центр сферы в пикселях, z = радиус
uniform float4 iA;    // x = фаза волны (0..2π), y = амплитуда рельефа, z = пульс музыки 0..1.2, w = дрейф палитры
uniform float3 iM0;   // строки матрицы поворота сферы (объект → экран)
uniform float3 iM1;
uniform float3 iM2;
uniform float iB;     // медленная фаза «дыхательных» вмятин (0..2π)

// высота рельефа: диагональные (~35°) S-образные параллельные складки + крупные медленные вмятины,
// которые плавно уходят внутрь и возвращаются (фаза pb)
float hf(float3 o, float ph, float pb) {
    float a = o.x * 0.8192 - o.y * 0.5736;
    float b = o.x * 0.5736 + o.y * 0.8192;
    float folds = sin(b * 13.0 + sin(a * 3.0) * 1.8 - ph);
    float dents = sin(o.x * 1.8 + pb) * sin(o.y * 1.6 - pb + 1.0) * sin(o.z * 1.5 + 2.0 * pb + 2.0);
    return folds * 0.62 + dents * 1.35;
}

// палитра по экрану: изумруд → бирюза → розовый → фиолет → кобальт
half3 pal(float x) {
    half3 c0 = half3(0.0, 1.0, 0.533);      // изумруд #00FF88
    half3 c1 = half3(0.05, 0.85, 0.85);     // бирюза
    half3 c2 = half3(0.10, 0.55, 1.0);      // небесно-синий
    half3 c3 = half3(1.0, 0.267, 0.867);    // розовый #FF44DD (узкая зона)
    half3 c4 = half3(0.54, 0.235, 1.0);     // фиолет
    half3 c5 = half3(0.145, 0.388, 0.922);  // кобальт #2563EB
    x = clamp(x, 0.0, 1.0);
    half3 c = mix(c0, c1, half(smoothstep(0.0, 0.18, x)));
    c = mix(c, c2, half(smoothstep(0.18, 0.38, x)));
    c = mix(c, c3, half(smoothstep(0.42, 0.52, x)));
    c = mix(c, c4, half(smoothstep(0.55, 0.70, x)));
    c = mix(c, c5, half(smoothstep(0.72, 1.0, x)));
    return c;
}

half4 main(float2 fc) {
    float2 p = (fc - iCR.xy) / iCR.z;
    float r0 = length(p);
    if (r0 > 1.6) {
        return half4(0.0);
    }
    float ph = iA.x;
    float amp = iA.y;

    // первый проход: направление на сфере без рельефа, высота в этой точке
    float z0 = sqrt(max(1.0 - min(r0 * r0, 1.0), 0.0));
    float3 v0 = float3(p.x, p.y, z0);
    float3 o0 = normalize(iM0 * v0.x + iM1 * v0.y + iM2 * v0.z);   // единичный вектор: без скачка высоты на контуре (нет «колючек»)
    float h0 = hf(o0, ph, iB);
    // почти круглый силуэт: на контур идёт лишь ~30% рельефа, складки видны в основном светом
    float2 p1 = p / (1.0 + 0.30 * amp * h0);   // контур остаётся мягко-округлым: ~30% рельефа
    float r = length(p1);

    // софт-маска сферы: z < 0.25 плавно уходит в расфокус (боке)
    float zr = sqrt(max(1.0 - min(r * r, 1.0), 0.0));
    float mask = smoothstep(0.0, 0.32, zr);

    half3 col = half3(0.0);
    if (r < 1.0) {
        float3 v = float3(p1.x, p1.y, zr);
        float3 o = normalize(iM0 * v.x + iM1 * v.y + iM2 * v.z);
        float h = hf(o, ph, iB);

        // 3D-нормаль по конечным разностям h вдоль двух касательных
        float3 ax = abs(o.y) < 0.9 ? float3(0.0, 1.0, 0.0) : float3(1.0, 0.0, 0.0);
        float3 t1 = normalize(cross(ax, o));
        float3 t2 = cross(o, t1);
        float e = 0.012;
        float g1 = (hf(normalize(o + e * t1), ph, iB) - h) / e;
        float g2 = (hf(normalize(o + e * t2), ph, iB) - h) / e;
        float3 n = normalize(o - amp * 1.6 * (g1 * t1 + g2 * t2));   // нормаль берёт полный (усиленный) рельеф: гребни чётче
        float3 nv = float3(dot(iM0, n), dot(iM1, n), dot(iM2, n));

        // свет спереди-сверху-слева: ложбины темнее, гребни ярче, но тени не чёрные
        float ls = clamp(0.5 + 0.5 * dot(nv, normalize(float3(-0.25, -0.35, 0.90))), 0.0, 1.0);
        float crest = clamp((ls - 0.35) / 0.65, 0.0, 1.0);
        float shade = crest * crest * (3.0 - 2.0 * crest);
        float sxn = p1.x;
        float tone = min(0.18 + 0.82 * shade * (0.55 + 0.45 * (0.5 + 0.5 * h)) * (1.0 + 0.35 * max(0.0, sxn)), 1.0);

        // оттенок привязан к экрану: слева изумруд, по центру розовый, справа кобальт
        float hp = 0.5 + 0.47 * sxn + 0.05 * h + iA.w;
        half3 base = pal(hp);
        half tn = half(tone);
        half bright = half(1.9 + 0.5 * iA.z);
        half3 c = base * (tn * bright);
        // бело-сиреневый блик #FFE6FF на самых пиках розовых гребней
        float ci = max(0.0, 1.0 - abs(hp - 0.5) / 0.28);
        half hl = half(0.70 * ci * shade * shade * shade);
        half3 hc = mix(half3(1.0, 0.902, 1.0), half3(1.0, 0.78, 0.45), half(0.5 + 0.5 * sin(hp * 11.0 + iA.w * 20.0)));
        c = mix(c, hc * tn * bright, hl);
        // яркость выше 1 нормируем по максимальному каналу: оттенок (изумруд, розовый, кобальт) не выгорает
        half mx = max(c.r, max(c.g, c.b));
        if (mx > 1.0) {
            c = c / mx;
        }
        // тёмно-синяя подсветка в тенях (шелковистый объём)
        half sb = half((1.0 - shade) * (1.0 - shade));
        c += half3(0.02, 0.07, 0.30) * sb * half(0.55);

        // микро-текстура: тонкие волнистые полоски вдоль складок (как в видео) + лёгкая поперечная чешуя; без чёрных дыр,
        // минимум 0.65; на краю и у полюсов затухает (нет муара)
        float ta = o.x * 0.8192 - o.y * 0.5736;
        float tb = o.x * 0.5736 + o.y * 0.8192;
        float fold = tb * 13.0 + sin(ta * 3.0) * 1.8;
        float stripes = 0.5 + 0.5 * cos(fold * 9.0 + sin(ta * 12.0) * 0.8);
        float tsm = smoothstep(0.0, 1.0, stripes);
        float tfade = smoothstep(0.25, 0.65, zr);
        half tex = half(1.0 - tfade * (1.0 - (0.82 + 0.18 * tsm)));
        c = c * tex;

        // у края слой толще и мягче: синий френель и расфокус
        half fres = half((1.0 - zr) * (1.0 - zr) * (1.0 - zr));
        c = mix(c, c * half(0.55) + half3(0.05, 0.13, 0.50) * fres, half(1.0 - smoothstep(0.0, 0.55, zr)) * half(0.6));
        col = c * half(mask);
    }

    // расфокусированное боке-свечение за краем: цвет по экрану, быстро затухает
    float ro = max(r - 1.0, 0.0);
    float bk = exp(-ro * 8.0) * (1.0 - smoothstep(0.0, 0.25, zr)) * step(0.9, r);
    half3 bokeh = pal(0.5 + 0.47 * p.x + iA.w) * half(bk * (0.30 + 0.10 * iA.z));
    // широкое слабое гало вокруг всей сферы
    float outer = exp(-max(r0 - 0.85, 0.0) * 6.0) * 0.07;
    half3 halo = pal(0.5 + 0.47 * p.x + iA.w) * half(outer);

    half3 rgb = col + bokeh + halo;
    // плавное растворение к краю области рисования
    half fade = half(1.0 - smoothstep(1.15, 1.6, r0));
    rgb = clamp(rgb, half3(0.0), half3(1.0)) * fade;
    return half4(rgb, 1.0);
}
"""

/** Всё состояние эффекта: числа и один шейдер на всё время жизни экрана. В кадре ничего не создаётся (Zero-GC). */
private class VortexState {
    // время и фазы
    var lastT = -1f
    var clock = 0f
    var ph1 = 0f
    var ph2 = 0f
    var hueT = 0f

    // музыка
    var peak = 0.3f
    var beat = 0f

    /** Кнопка «Выход» была видна в момент касания: только такое касание может её нажать. */
    var armed = false

    // шейдер создаётся один раз; если не собрался или упал при рисовании, остаётся простой градиентный шар
    var shader: RuntimeShader? = null
    var brush: ShaderBrush? = null
    var failed = false

    fun ensureShader() {
        if (shader == null && !failed) {
            try {
                val s = RuntimeShader(VORTEX_AGSL)
                shader = s
                brush = ShaderBrush(s)
            } catch (_: Throwable) {
                failed = true
            }
        }
    }
}

/**
 * Заставка «Неоновый 3D-вихрь»: сплошная светящаяся 3D-ткань с глубокими параллельными складками, нарисованная
 * попиксельным AGSL-шейдером. Идёт бесконечно, пока пользователь сам не выйдет:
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
                val cx = w * 0.5f
                val cy = h * 0.5f
                val rad = min(w, h) * 0.36f          // строгий круг 1:1 в центре экрана
                val fog = Brush.radialGradient(
                    listOf(Color(0x28103CFF), Color(0x0C081C80), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = rad * 1.9f
                )
                st.ensureShader()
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
    val amp = 0.095f + 0.030f * pulse              // размах складок
    val speed = 1f + 0.22f * pulse                 // скорость волн
    // фаза копится, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * WAVE_SPEED * speed) % VTAU
    st.ph2 = (st.ph2 + dt * 0.42f) % VTAU          // медленное дыхание вмятин
    st.hueT += dt * 0.035f
    val hd = 0.16f * sin(st.hueT * 8f)             // медленный дрейф цветов вдоль экрана

    // ---- автономное 3D-вращение сразу по трём осям: плавные синусоиды с разным периодом
    val yaw = 0.40f * ck + 0.55f * sin(ck * 0.13f)
    val pitch = 0.50f * sin(ck * 0.11f + 1.0f) + 0.22f * sin(ck * 0.071f)
    val roll = 0.38f * sin(ck * 0.087f + 2.0f)
    val cy0 = cos(yaw); val sy0 = sin(yaw)
    val cp = cos(pitch); val sp = sin(pitch)
    val cr = cos(roll); val sr = sin(roll)

    // ---- фон: едва заметный тёмно-синий туман за сферой, дышит в такт музыке
    drawCircle(fog, radius = rad * 1.9f, center = Offset(cx, cy), alpha = 0.35f + 0.25f * pulse)

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            sh.setFloatUniform("iCR", cx, cy, rad)
            sh.setFloatUniform("iA", st.ph1, amp, pulse, hd)
            sh.setFloatUniform("iM0", cr * cy0 - sr * sp * sy0, -sr * cp, cr * sy0 + sr * sp * cy0)
            sh.setFloatUniform("iM1", sr * cy0 + cr * sp * sy0, cr * cp, sr * sy0 - cr * sp * cy0)
            sh.setFloatUniform("iB", st.ph2)
            sh.setFloatUniform("iM2", -cp * sy0, sp, cp * cy0)
            val reach = rad * V_REACH
            clipRect(cx - reach, cy - reach, cx + reach, cy + reach) {
                drawRect(brush = br)
            }
            return
        } catch (_: Throwable) {
            st.failed = true
        }
    }
    // запасной вариант (шейдер не поддержан драйвером): простой светящийся шар без частиц
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFFFF44DD), Color(0xFF7A3CFF), Color(0xFF2563EB), Color.Transparent),
            center = Offset(cx, cy),
            radius = rad * 1.15f
        ),
        radius = rad * 1.15f,
        center = Offset(cx, cy)
    )
}
