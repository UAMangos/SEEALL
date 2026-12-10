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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.screens.VolumeButton
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val VTAU = (2.0 * PI).toFloat()
private const val VHIDE_MS = 3000L             // через сколько кнопка «Выход» скрывается
private const val WAVE_SPEED = 2.8f            // скорость бега складок (рад/с; было 2.3)
private const val LORENZ_SPEED = 0.32f         // скорость «странной» траектории центра вихря (аттрактор Лоренца)
private const val V_SIZE = 0.45f               // радиус сферы в долях ширины экрана (было 0.36; 0.45 -> диаметр ~90% ширины)
private const val V_EXTRA_CM = 1.0f              // на сколько сантиметров вихрь выше круга (всего; по половине сверху и снизу)
private const val SPLASH_DIM = 0.16f               // лёгкое затемнение фона под вихрем на экране загрузки (0 — выключить)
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
 * 5. Микро-текстуры (полосок) нет: поверхность гладкая. Лёгкий дизеринг ±0.5/255 убирает ступеньки градиента.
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
uniform float iS;     // растяжение сферы по высоте (1 = круг; >1 = овал, ширина прежняя)
uniform float4 iE;    // x = «вдох» от баса 0..1, y = радиус кольца-ударной волны (<0 = нет), z = сила кольца, w = аберрация 0..1
uniform float iT;     // время искр 0..64 (кратно периоду скоростей, без скачка при обороте)

// высота рельефа: диагональные (~35°) S-образные параллельные складки + крупные медленные вмятины,
// которые плавно уходят внутрь и возвращаются (фаза pb)
float hf(float3 o, float ph, float pb) {
    float a = o.x * 0.8192 - o.y * 0.5736;
    float b = o.x * 0.5736 + o.y * 0.8192;
    float folds = sin(b * 13.0 + sin(a * 3.0) * 1.8 - ph);
    float dents = sin(o.x * 1.8 + pb) * sin(o.y * 1.6 - pb + 1.0) * sin(o.z * 1.5 + 2.0 * pb + 2.0);
    return folds * 1.0 + dents * 3.1;   // вмятины: ещё глубже внутрь и наружу (было 0.85 → 1.49 → 1.85 → 2.45 → 3.1)
}

// палитра по экрану: изумруд → бирюза → розовый → фиолет → кобальт
half3 pal(float x) {
    half3 c0 = half3(0.0, 0.85, 0.46);      // изумруд (чуть темнее #00FF88)
    half3 c1 = half3(0.04, 0.72, 0.74);     // бирюза
    half3 c2 = half3(0.10, 0.44, 0.92);     // синий
    half3 c3 = half3(0.42, 0.28, 0.92);     // фиолет
    half3 c4 = half3(0.145, 0.388, 0.922);  // кобальт #2563EB
    x = clamp(x, 0.0, 1.0);
    half3 c = mix(c0, c1, half(smoothstep(0.0, 0.26, x)));
    c = mix(c, c2, half(smoothstep(0.26, 0.52, x)));
    c = mix(c, c3, half(smoothstep(0.52, 0.76, x)));
    c = mix(c, c4, half(smoothstep(0.76, 1.0, x)));
    return c;
}

half4 main(float2 fc) {
    float2 d0 = fc - iCR.xy;
    float2 p = float2(d0.x, d0.y / iS) / iCR.z;   // координаты считаются в растянутой системе: складки не сплющиваются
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
    half bodyA = half(0.0);   // непрозрачность тела сферы (для прозрачного фона под вихрем)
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
        float tone = min(0.12 + 0.88 * shade * (0.55 + 0.45 * (0.5 + 0.5 * h)) * (1.0 + 0.35 * max(0.0, sxn)), 1.0);

        // оттенок привязан к экрану: слева изумруд, по центру розовый, справа кобальт
        float hp = 0.5 + 0.47 * sxn + 0.05 * h + iA.w;
        half3 base = pal(hp);
        // немного разных цветов по логике рельефа (а не вертикальной полосой): холодный второй оттенок по глубине складок
        float hp2 = hp + 0.20 * sin(h * 1.4 + iA.w * 10.0);
        half3 cool = mix(half3(0.30, 0.32, 0.95), half3(0.10, 0.86, 0.92), half(smoothstep(0.35, 0.75, hp2)));
        cool = mix(cool, half3(0.45, 0.92, 0.50), half(smoothstep(0.80, 1.05, hp2) * 0.6));
        base = mix(base, cool, half(0.30));
        // тёплые акценты (жёлтый, розовый, пурпур) на самых пиках гребней, по минимуму
        float wm = shade * shade * smoothstep(0.62, 1.0, 0.5 + 0.5 * sin(h * 1.7 + hp * 6.0 + iA.w * 18.0)) * 0.20;
        float wk = 0.5 + 0.5 * sin(hp * 5.0 + h * 0.9 + iA.w * 12.0);
        half3 warm = mix(half3(1.0, 0.78, 0.26), half3(1.0, 0.34, 0.68), half(smoothstep(0.0, 0.5, wk)));
        warm = mix(warm, half3(0.72, 0.30, 0.95), half(smoothstep(0.5, 1.0, wk)));
        base = mix(base, warm, half(wm));
        half tn = half(tone);
        half bright = half(1.05 + 0.20 * iA.z + 0.18 * iE.x);   // приглушено: глубокие тона как в видео
        half3 c = base * (tn * bright);
        // бело-сиреневый блик #FFE6FF на самых пиках розовых гребней
        float ci = max(0.0, 1.0 - abs(hp - 0.5) / 0.28);
        half hl = half(0.42 * ci * shade * shade * shade);
        half3 hc = mix(half3(0.80, 0.92, 1.0), half3(0.70, 0.95, 0.90), half(0.5 + 0.5 * sin(hp * 11.0 + iA.w * 20.0)));   // ледяной блик, без розового
        c = mix(c, hc * tn * bright, hl);
        // яркость выше 1 нормируем по максимальному каналу: оттенок (изумруд, розовый, кобальт) не выгорает
        half mx = max(c.r, max(c.g, c.b));
        if (mx > 1.0) {
            c = c / mx;
        }
        // тёмно-синяя подсветка в тенях (шелковистый объём)
        half sb = half((1.0 - shade) * (1.0 - shade));
        c += half3(0.02, 0.06, 0.24) * sb * half(0.45);

        // ударная волна: светящееся кольцо бежит от центра к краю, на гребнях складок ярче, чем в ложбинах
        float rk = (r - iE.y) / 0.065;
        half ringI = half(exp(-rk * rk) * iE.z);
        c += half3(0.45, 0.95, 1.0) * ringI * half(0.35 + 0.95 * shade);

        // неоновая аберрация: на ударе края складок расходятся на красный и синий (по наклону к экрану), потом сходятся
        float3 gv = amp * 1.6 * (g1 * t1 + g2 * t2);
        float2 sg = float2(dot(iM0, gv), dot(iM1, gv));
        float ed = smoothstep(0.35, 1.3, length(sg)) * iE.w;
        float sx = clamp(sg.x * 0.8, -1.0, 1.0);
        c += half3(half(max(sx, 0.0)), half(0.35 * (1.0 - abs(sx))), half(max(-sx, 0.0))) * half(ed * 0.75);

        // микро-текстуры нет: поверхность гладкая, без полосок; плавность даёт только свет на складках

        // у края слой толще и мягче: синий френель и расфокус
        half fres = half((1.0 - zr) * (1.0 - zr) * (1.0 - zr));
        c = mix(c, c * half(0.55) + half3(0.05, 0.13, 0.50) * fres, half(1.0 - smoothstep(0.0, 0.55, zr)) * half(0.6));
        col = c * half(mask);
        bodyA = half(mask);
    }

    // ---- горизонт событий: тёмная дыра в центре с яркой неоновой каймой; на вдохе (бас) кайма ярче, дыра чуть уже
    float inh = iE.x;
    float rh = 0.15 * (1.0 - 0.18 * inh) * (1.0 + 0.025 * h0);
    float holeM = 1.0 - smoothstep(rh * 0.90, rh, r0);
    col *= half(1.0 - holeM);
    float ab = iE.w;
    float wd = 0.030 + 0.010 * inh;
    float kR = (r0 - rh * (1.0 + 0.12 * ab)) / wd;   // аберрация кайма: красный уходит наружу, синий внутрь
    float kG = (r0 - rh) / wd;
    float kB = (r0 - rh * (1.0 - 0.12 * ab)) / wd;
    float ang = atan(p.y, p.x);
    half3 rimBase = mix(half3(0.15, 0.95, 1.0), half3(1.0, 0.25, 0.85), half(0.5 + 0.5 * sin(ang * 2.0 + iA.x)));
    half3 rim = rimBase * half3(half(exp(-kR * kR)), half(exp(-kG * kG)), half(exp(-kB * kB))) * half(1.25 + 0.80 * inh);
    half3 glowH = rimBase * half(exp(-max(r0 - rh, 0.0) * 8.0) * (1.0 - holeM) * (0.22 + 0.30 * inh));
    col += rim + glowH;

    // искры, затягиваемые в дыру: по спирали, чем ближе, тем быстрее; считаются «обратно» от пикселя (без тригонометрии на искру)
    if (r0 > rh && r0 < 0.97) {
        float w = clamp((r0 - rh) / (0.97 - rh), 0.0, 1.0);
        float up = sqrt(max(1.0 - w, 0.0));   // положение вдоль пути: 0 снаружи, 1 у каймы (радиус = rh + (0.97 - rh) * (1 - up²))
        float ap = ang * 0.15915494;
        float fadeS = smoothstep(0.0, 0.08, up) * (1.0 - smoothstep(0.90, 1.0, up));
        float sw = 0.0075 + 0.004 * up;
        half3 sp = half3(0.0);
        for (int i = 0; i < 12; i++) {
            float fi = float(i);
            float sd = fract(fi * 0.7548776 + 0.13);
            float spd = (3.0 + floor(fract(fi * 0.5698403 + 0.31) * 5.0)) / 16.0;
            float tr = fract(sd + iT * spd) - up;   // >0: пиксель лежит позади головы искры, т.е. на её хвосте
            if (tr > 0.0) {
                float aS = fract(fi * 0.618034) + up * up * 0.42;
                float da = fract(ap - aS + 0.5) - 0.5;
                float dd = da * 6.2831853 * r0 / sw;
                float b = exp(-tr * 14.0 - dd * dd) * fadeS;
                half3 tc = mix(half3(0.25, 0.95, 1.0), half3(1.0, 0.35, 0.9), half(fract(fi * 0.381966 + 0.2)));
                sp += tc * half(b);
            }
        }
        col += sp * half(1.3);
    }

    // расфокусированное боке-свечение за краем: цвет по экрану, быстро затухает
    float ro = max(r - 1.0, 0.0);
    float bk = exp(-ro * 8.0) * (1.0 - smoothstep(0.0, 0.25, zr)) * step(0.9, r);
    half3 bokeh = pal(0.5 + 0.47 * p.x + iA.w) * half(bk * (0.16 + 0.06 * iA.z));
    // широкое слабое гало вокруг всей сферы
    float outer = exp(-max(r0 - 0.85, 0.0) * 6.0) * 0.04;
    half3 halo = pal(0.5 + 0.47 * p.x + iA.w) * half(outer);

    half3 rgb = col + bokeh + halo;
    // плавное растворение к краю области рисования
    half fade = half(1.0 - smoothstep(1.15, 1.6, r0));
    rgb = clamp(rgb, half3(0.0), half3(1.0)) * fade;
    // дизеринг ±0.5/255: убирает ступеньки 8-бит градиента, как зерно не виден (поставь 0.0 чтобы отключить)
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    rgb = clamp(rgb + half3(half(dn * (1.0 / 255.0))) * fade, half3(0.0), half3(1.0));
    // альфа: тело сферы непрозрачно, свечение и боке «аддитивны» (альфа = max канала, цвет премультиплицирован);
    // раньше возвращалась альфа 1.0, и вне сферы рисовался сплошной чёрный овал (на чёрном фоне заставки не виден)
    half al = clamp(max(bodyA * fade, max(rgb.r, max(rgb.g, rgb.b))), half(0.0), half(1.0));
    rgb = min(rgb, half3(al));
    return half4(rgb, al);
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
    var bPeak = 0.3f        // пик баса (для нормировки «вдоха»)
    var lPeak = 0.3f        // пик общей громкости
    var inhale = 0f         // сглажённый бас 0..1: вдох воронки
    var loud = 0f           // сглаженная громкость 0..1: скорость вращения
    var bAvg = 0f           // медленное среднее баса: удар = резкий скачок над ним
    var cool = 0f           // пауза между ударами, с
    var shock = -1f         // ход кольца-ударной волны 0..1 (-1 = нет)
    var shockStr = 0f
    var aber = 0f           // аберрация 0..1, затухает после удара
    var rotT = 0f           // время вращения (ускоряется громкостью)
    var sparkT = 0f         // время искр, по модулю 64

    // центр вихря: аттрактор Лоренца + сглаживание
    var lx = 1f
    var ly = 1f
    var lz = 20f
    var ox = 0f
    var oy = 0f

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
    PulseDriver(active = true)
    val time = frameSeconds()
    val st = remember { VortexState() }
    val ydpi = LocalContext.current.resources.displayMetrics.ydpi   // физические пиксели на дюйм: для точного «сантиметра»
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
                val rad = min(w, h) * V_SIZE          // радиус по ширине
                // вихрь выше на V_EXTRA_CM сантиметров (поровну вверх и вниз); ширина прежняя
                val ys = 1f + (V_EXTRA_CM * 0.5f * ydpi / 2.54f) / rad
                val fog = Brush.radialGradient(
                    listOf(Color(0x28103CFF), Color(0x0C081C80), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = rad * 1.9f
                )
                st.ensureShader()
                onDrawBehind {
                    drawVortex(st, time.value, cx, cy, rad, ys, fog)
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

/**
 * Неоновый 3D-вихрь как центральный элемент экрана загрузки: без кнопки «Выход», без BackHandler, без касаний и музыки.
 * Масштаб и вытягивание считаются от пропорций экрана: в портрете вихрь шире и слегка вытянут по высоте, в альбоме —
 * круглый и вписан по высоте. Под ним лежит мягкое затемнение (кэшированная кисть), приглушающее свечение фона,
 * чтобы ленты читались контрастно. [time] читается только на этапе рисования: рекомпозиций нет.
 */
@Composable
fun NeonVortexSplashLayer(time: () -> Float, modifier: Modifier = Modifier) {
    val st = remember { VortexState() }
    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val w = size.width
                val h = size.height
                val portrait = h >= w
                val aspect = h / w
                // вытягивание по высоте растёт с «длиной» экрана и затухает к квадрату/альбому
                val ys = 1f + ((aspect - 1f) * 0.22f).coerceIn(0f, 0.32f)
                val cx = w * 0.5f
                val cy = h * (if (portrait) 0.42f else 0.46f)
                // радиус: по ширине, но так, чтобы вытянутая сфера целиком помещалась по высоте
                val rad = min(w * V_SIZE, h * 0.36f / ys)
                val dimR = rad * 2.1f
                val dim = Brush.radialGradient(
                    0f to Color.Black.copy(alpha = SPLASH_DIM),
                    0.55f to Color.Black.copy(alpha = SPLASH_DIM * 0.55f),
                    1f to Color.Transparent,
                    center = Offset(cx, cy),
                    radius = dimR
                )
                st.ensureShader()
                onDrawBehind {
                    scale(1f, ys, Offset(cx, cy)) {
                        drawCircle(dim, dimR, Offset(cx, cy))
                    }
                    drawVortex(st, time(), cx, cy, rad, ys, null)
                }
            }
    )
}

private fun DrawScope.drawVortex(st: VortexState, t: Float, cx: Float, cy: Float, rad: Float, ys: Float, fog: Brush?) {
    // ---- время кадра
    val dt = if (st.lastT < 0f) 0.008f else (t - st.lastT).coerceIn(0f, 0.05f)
    st.lastT = t
    st.clock += dt
    val ck = st.clock

    // ---- центр ведёт плавная «странная» траектория (аттрактор Лоренца): непредсказуемо, но без рывков
    val hs = dt * LORENZ_SPEED / 3f
    repeat(3) {
        val dx = 10f * (st.ly - st.lx)
        val dy = st.lx * (28f - st.lz) - st.ly
        val dz = st.lx * st.ly - 2.6667f * st.lz
        st.lx += dx * hs
        st.ly += dy * hs
        st.lz += dz * hs
    }
    val kf = min(1f, dt * 3f)
    st.ox += ((st.lx / 20f).coerceIn(-1f, 1f) - st.ox) * kf
    st.oy += (((st.lz - 25f) / 25f).coerceIn(-1f, 1f) - st.oy) * kf

    // ---- музыка: нормируем и мягко сглаживаем; без звука остаётся спокойное «дыхание»
    val raw = MusicPulse.bass.floatValue * 0.7f + MusicPulse.mid.floatValue * 0.3f
    st.peak = max(0.25f, max(st.peak - dt * 0.05f, raw))
    val tgt = (raw / st.peak).coerceIn(0f, 1f)
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 3.5f else 1.6f))
    val breath = 0.5f + 0.5f * sin(ck * 1.1f)
    val pulse = (st.beat + 0.20f * breath + MusicPulse.treb.floatValue * 0.2f).coerceIn(0f, 1.2f)

    // 1) бас: вихрь «вдыхает» (быстро набирает, медленно отпускает)
    val bassRaw = MusicPulse.bass.floatValue
    st.bPeak = max(0.25f, max(st.bPeak - dt * 0.05f, bassRaw))
    val bn = (bassRaw / st.bPeak).coerceIn(0f, 1f)
    st.inhale += (bn - st.inhale) * min(1f, dt * (if (bn > st.inhale) 9f else 2.6f))
    // 2) громкость ускоряет вращение
    val loudRaw = bassRaw * 0.5f + MusicPulse.mid.floatValue * 0.35f + MusicPulse.treb.floatValue * 0.15f
    st.lPeak = max(0.25f, max(st.lPeak - dt * 0.05f, loudRaw))
    st.loud += ((loudRaw / st.lPeak).coerceIn(0f, 1f) - st.loud) * min(1f, dt * 2.2f)
    st.rotT += dt * (1f + 0.9f * st.loud)
    // 3) сильный удар: резкий скачок баса над его медленным средним пускает кольцо по складкам и вспышку аберрации
    st.bAvg += (bn - st.bAvg) * min(1f, dt * 1.3f)
    st.cool = max(0f, st.cool - dt)
    if (bn > 0.62f && bn - st.bAvg > 0.26f && st.cool <= 0f) {
        st.shock = 0f
        st.shockStr = (0.6f + 0.6f * bn).coerceAtMost(1.1f)
        st.aber = 1f
        st.cool = 0.28f
    }
    if (st.shock >= 0f) {
        st.shock += dt * 1.15f
        if (st.shock > 1f) st.shock = -1f
    }
    st.aber *= exp(-dt * 5f)
    val ringPos = if (st.shock >= 0f) 0.10f + 1.0f * (1f - (1f - st.shock) * (1f - st.shock)) else -5f
    val ringStr = if (st.shock >= 0f) (1f - st.shock) * (1f - st.shock) * st.shockStr else 0f
    st.sparkT = (st.sparkT + dt * (0.9f + 0.9f * st.loud + 0.5f * st.inhale)) % 64f

    val amp = 0.105f + 0.030f * pulse              // размах складок
    val speed = 1f + 0.22f * pulse                 // скорость волн
    // фаза копится, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * WAVE_SPEED * speed) % VTAU
    st.ph2 = (st.ph2 + dt * 0.62f) % VTAU          // дыхание вмятин
    st.hueT += dt * 0.035f
    val hd = 0.20f * sin(st.hueT * 8f)             // медленный дрейф цветов вдоль экрана

    // ---- автономное 3D-вращение сразу по трём осям: плавные синусоиды с разным периодом (время вращения ускоряет громкость)
    val rt = st.rotT
    val yaw = 0.40f * rt + 0.55f * sin(rt * 0.13f)
    val pitch = 0.50f * sin(rt * 0.11f + 1.0f) + 0.22f * sin(rt * 0.071f)
    val roll = 0.38f * sin(rt * 0.087f + 2.0f)
    val cy0 = cos(yaw); val sy0 = sin(yaw)
    val cp = cos(pitch); val sp = sin(pitch)
    val cr = cos(roll); val sr = sin(roll)

    // ---- положение и размер вихря: центр плывёт по Лоренцу, на вдохе сфера чуть сжимается
    val px = cx + st.ox * rad * 0.07f
    val py = cy + st.oy * rad * ys * 0.08f
    val radE = rad * (1f - 0.05f * st.inhale)

    // ---- фон: едва заметный тёмно-синий туман за сферой, дышит в такт музыке
    if (fog != null) drawCircle(fog, radius = rad * 1.9f, center = Offset(cx, cy), alpha = 0.35f + 0.25f * pulse)

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            sh.setFloatUniform("iCR", px, py, radE)
            sh.setFloatUniform("iA", st.ph1, amp, pulse, hd)
            sh.setFloatUniform("iM0", cr * cy0 - sr * sp * sy0, -sr * cp, cr * sy0 + sr * sp * cy0)
            sh.setFloatUniform("iM1", sr * cy0 + cr * sp * sy0, cr * cp, sr * sy0 - cr * sp * cy0)
            sh.setFloatUniform("iB", st.ph2)
            sh.setFloatUniform("iS", ys)
            sh.setFloatUniform("iM2", -cp * sy0, sp, cp * cy0)
            sh.setFloatUniform("iE", st.inhale, ringPos, ringStr, st.aber)
            sh.setFloatUniform("iT", st.sparkT)
            val reach = rad * V_REACH
            val reachY = reach * ys
            clipRect(px - reach, py - reachY, px + reach, py + reachY) {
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
            center = Offset(px, py),
            radius = radE * 1.15f
        ),
        radius = radE * 1.15f,
        center = Offset(px, py)
    )
}
