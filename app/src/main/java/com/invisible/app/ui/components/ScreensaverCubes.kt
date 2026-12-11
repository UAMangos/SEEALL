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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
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
import kotlin.math.sqrt
import kotlin.random.Random

private const val CB_TAU = (2.0 * PI).toFloat()
private const val CB_HIDE_MS = 3000L          // через сколько кнопка «Выход» скрывается
private const val CB_WAVE_SPEED = 1.15f       // скорость бега волны по ленте (рад/с)
private const val CB_RES = 0.72f              // доля разрешения экрана, в которой считается шейдер (дальше растягивается)
private const val CB_MOOD_S = 45f             // сколько секунд длится одно «настроение» (палитра + характер волн)
private const val CB_GLOSS_DUR = 2.8f        // сколько секунд блик едет по экрану
private const val CB_GLOSS_MIN = 8f          // пауза между бликами: от ... до ... секунд
private const val CB_GLOSS_MAX = 10f
private const val CB_BLEND_S = 7f             // за сколько секунд в конце настроение плавно перетекает в следующее

// палитры «настроений»: 5 цветов по кругу (цвета кубиков плывут вдоль них); жёсткой маджент нет — мягкая орхидея
private val CB_PALS = arrayOf(
    // 0 «Спектр»: циан, электрик, фиолет, орхидея, мята
    floatArrayOf(0.13f, 0.83f, 0.93f, 0.20f, 0.45f, 1.00f, 0.63f, 0.44f, 1.00f, 0.85f, 0.46f, 0.98f, 0.18f, 0.90f, 0.66f),
    // 1 «Лёд»: циан, небесный, синий, индиго, аква
    floatArrayOf(0.13f, 0.83f, 0.93f, 0.30f, 0.66f, 1.00f, 0.20f, 0.42f, 1.00f, 0.46f, 0.40f, 1.00f, 0.20f, 0.95f, 0.85f),
    // 2 «Аврора»: мята, циан, фиолет, орхидея, бирюза
    floatArrayOf(0.18f, 0.95f, 0.60f, 0.13f, 0.83f, 0.93f, 0.55f, 0.45f, 1.00f, 0.85f, 0.46f, 0.98f, 0.10f, 0.80f, 0.80f),
    // 3 «Закат»: фиолет, орхидея, коралл-розовый, тёплый янтарь, синий
    floatArrayOf(0.55f, 0.40f, 1.00f, 0.85f, 0.46f, 0.98f, 1.00f, 0.50f, 0.72f, 1.00f, 0.72f, 0.38f, 0.30f, 0.60f, 1.00f)
)
private val CB_AMP = floatArrayOf(0.85f, 1.20f, 1.00f, 0.80f)   // размах ленты по настроениям (спокойно / шторм / обычно / мягко)
private val CB_SPD = floatArrayOf(0.85f, 1.30f, 1.00f, 0.80f)   // скорость волн по настроениям

/**
 * Шейдер «Неоновые кубики 3D-лентой». Стена СПЛОШНЫХ непрозрачных кубиков со скруглёнными рёбрами стоит в перспективе; высота
 * каждого кубика берётся из гладкого поля-ленты (бегущие волны + медленная скрутка + «заворачивание» координат), поэтому вся стена
 * плавно изгибается, мягко поднимается гребнями и опускается, как гибкая пластичная лента. Попиксельно, на GPU: ни путей, ни аллокаций в кадре.
 *
 * 1. Луч камеры (высота ~3,2 с лёгким «дыханием», наклон вниз 36°, покачивание по курсу, медленный дрейф вперёд-назад) идёт по сетке
 *    ячеек (DDA, до 44 шагов).
 * 2. В каждой ячейке стоит скруглённый блок (SDF roundBox, радиус скругления ~17% ячейки; между блоками зазор): если луч проходит
 *    через его объём, 8 шагов трассировки по SDF находят точку на фаске. Передние блоки честно перекрывают задние.
 * 3. К высоте ленты добавляются: кольцевые волны от центра на бит музыки, рябь от касания и «подпрыгивание» части кубиков на бит.
 * 4. Материал: тёмно-индиговый глянцевый корпус с лёгким оттенком цвета кубика, блики, френель, перелив по верхней грани.
 * 5. Неоновая окантовка по скруглённым рёбрам (цвет кубика берётся из палитры настроения: у каждого кубика свой оттенок, вся стена
 *    разноцветная и плавно перетекает) + мягкое неоновое гало вокруг силуэтов. Вдали туман цвета горизонта, над горизонтом
 *    светящаяся полоса и редкие мерцающие звёзды.
 *
 * Шейдер считается в пониженном разрешении ([CB_RES]) и растягивается: заметно меньше нагрузка на GPU при том же виде.
 * Если шейдер не собрался, остаётся тёмный градиентный фон (заставка не падает).
 */
private const val CUBES_AGSL = """
uniform float2 iR;    // размер буфера в пикселях
uniform float4 iA;    // x = фаза бегущих волн (0..2π), y = размах ленты, z = пульс музыки 0..1.2, w = дрейф палитры (0..1)
uniform float2 iB;    // фазы медленной скрутки (0..2π)
uniform float3 iC;    // x = покачивание камеры по курсу (рад), y = смещение высоты камеры, z = дрейф камеры по Z
uniform float4 iD;    // xyz = возраст трёх кольцевых волн (сек, <0 — нет), w = огибающая «подпрыгивания» кубиков на бит
uniform float4 iE;    // xy = точка касания в мире (x, z), z = возраст ряби (<0 — нет), w = зерно выбора подпрыгивающих кубиков
uniform float2 iF;    // x = время для импульсов по швам (сек), y = положение глянцевого блика (диагональная координата; -9 — блика нет)
uniform float3 iP0;   // палитра настроения: 5 цветов по кругу
uniform float3 iP1;
uniform float3 iP2;
uniform float3 iP3;
uniform float3 iP4;

const float CS = 0.24;     // шаг сетки кубиков в мире
const float BR = 0.042;    // радиус скругления рёбер и углов
const float BHX = 0.102;   // полуразмер блока по X и Z (вместе со скруглением; между блоками остаётся зазор)
const float BHH = 0.64;    // высота блока (верх = высота ленты в ячейке)
const float3 BG = float3(0.014, 0.020, 0.048);

float sq2(float x) {
    return x * x;
}

float hash21(float2 p) {
    return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453);
}

// «заворачивание» ленты: координаты плавно сдвигаются бегущей скруткой, гребни скручиваются в пространстве
float2 warp(float2 c) {
    return c + 0.30 * float2(sin(c.y * 0.75 + iB.x), sin(c.x * 0.65 - iB.y + 1.3));
}

// кольцевая волна от центра: гребень бежит наружу и затухает
float ringW(float r, float age) {
    if (age < 0.0) {
        return 0.0;
    }
    return exp(-sq2((r - 2.6 * age) / 0.60)) * exp(-0.40 * age);
}

// добавка к высоте: кольца на бит музыки и рябь от касания
float lift(float2 c0) {
    float r = length(c0 - float2(0.0, 4.3 + iC.z));
    float s = 0.34 * (ringW(r, iD.x) + ringW(r, iD.y) + ringW(r, iD.z));
    if (iE.z >= 0.0) {
        float rt = length(c0 - iE.xy);
        s += 0.50 * exp(-sq2((rt - 2.0 * iE.z) / 0.42)) * exp(-1.0 * iE.z);
        s += 0.22 * exp(-sq2((rt - 1.2 * iE.z) / 0.55)) * exp(-1.5 * iE.z);
    }
    return s;
}

// «выдавливание» под кольцом от касания: 0..1, гребень кольца бежит наружу и затухает
float touchW(float2 c0) {
    if (iE.z < 0.0) {
        return 0.0;
    }
    return exp(-sq2((length(c0 - iE.xy) - 2.0 * iE.z) / 0.42)) * exp(-1.0 * iE.z);
}

// световой импульс, бегущий вдоль одной линии кубиков (id = номер ряда/колонки, pos = координата ячейки вдоль линии):
// у ~14% линий бежит точка с хвостом, скорость и направление у каждой линии свои
float pulseLine(float id, float pos, float t, float L, float off) {
    float h = hash21(float2(id, 3.7));
    if (h < 0.86) {
        return 0.0;
    }
    float dir = hash21(float2(id, 9.1)) < 0.5 ? -1.0 : 1.0;
    float sp = 3.0 + 5.0 * hash21(float2(id, 5.3));
    float head = fract((t * sp * dir) / L + h * 7.0) * L + off;
    float d = (head - pos) * dir;
    return d > 0.0 ? exp(-d * 0.40) : exp(-d * d * 5.0);
}

// высота ленты в точке мира (x, z): три бегущие волны + скрутка по диагонали + кольца и рябь
float H(float2 c0) {
    float2 c = warp(c0);
    float w1 = sin(c.x * 0.90 + c.y * 0.55 - iA.x);
    float w2 = sin(c.y * 1.10 - c.x * 0.40 + iA.x * 0.7 + 1.7 * sin(c.x * 0.60 + iB.x));
    float w3 = sin(length(c - float2(0.0, 4.0)) * 1.20 - iA.x * 1.1);
    float tw = sin(c.y * 0.35 - iB.y) * sin(c.x * 0.50 + iB.x * 0.6);
    return iA.y * (0.55 * w1 + 0.45 * w2 + 0.35 * w3 + 0.40 * tw) + lift(c0);
}

// подпрыгивание части кубиков на бит (какие именно — решает зерно iE.w, оно меняется с каждым битом)
float hop(float2 cl) {
    if (iD.w < 0.01) {
        return 0.0;
    }
    return iD.w * step(0.84, hash21(cl + iE.w)) * 0.36;
}

// расстояние до скруглённого блока (b = полуразмеры «внутренней» коробки, r = радиус скругления)
float sdBox(float3 p, float3 b, float r) {
    float3 q = abs(p) - b;
    return length(max(q, float3(0.0))) + min(max(q.x, max(q.y, q.z)), 0.0) - r;
}

float3 pal(float x) {
    float f = fract(x) * 5.0;
    float3 c = mix(iP0, iP1, smoothstep(0.0, 1.0, f));
    c = mix(c, iP2, smoothstep(1.0, 2.0, f));
    c = mix(c, iP3, smoothstep(2.0, 3.0, f));
    c = mix(c, iP4, smoothstep(3.0, 4.0, f));
    c = mix(c, iP0, smoothstep(4.0, 5.0, f));
    return c;
}

// цвет горизонта: фон + светящаяся полоса цвета палитры (туман вдали сходится к нему)
float3 fogAt(float dy, float3 tint) {
    return BG + float3(0.020, 0.015, 0.060) + tint * 0.11 * exp(-abs(dy + 0.02) * 6.0);
}

half4 finish(float3 col, float2 fc) {
    col = 1.0 - exp(-col * 1.35);
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + float3(dn * (1.0 / 255.0)), float3(0.0), float3(1.0));
    return half4(half3(col), 1.0);
}

half4 main(float2 fc) {
    float3 bg = BG;
    float3 tint = pal(iA.w + 0.35);
    float f = 1.15 * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    float3 d = normalize(float3(u, v * 0.809 - 0.588, v * 0.588 + 0.809));   // наклон камеры 36° вниз
    float cyw = cos(iC.x);
    float syw = sin(iC.x);
    d = float3(d.x * cyw - d.z * syw, d.y, d.x * syw + d.z * cyw);
    if (d.y > -0.02) {
        // небо: полоса света у горизонта и редкие мерцающие звёзды
        float3 sky = fogAt(d.y, tint);
        float2 sp = float2(atan(d.x, d.z), d.y) * 12.0;
        float2 sc = floor(sp);
        float2 sf = fract(sp) - 0.5;
        float sh = hash21(sc);
        float2 off = (float2(hash21(sc + 7.1), hash21(sc + 3.7)) - 0.5) * 0.5;
        float dd = length(sf - off);
        float tw = 0.55 + 0.45 * sin(iA.x * 2.0 + sh * 40.0);
        float st = step(0.94, sh) * smoothstep(0.040, 0.0, dd) * tw * smoothstep(0.0, 0.22, d.y);
        sky += mix(float3(1.0), tint, 0.40) * st * 0.9;
        return finish(sky, fc);
    }
    float3 ro = float3(0.0, 3.2 + iC.y, iC.z);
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
    for (int i = 0; i < 44; i++) {
        float2 cw = (cell + 0.5) * CS;
        float hg = H(cw) + hop(cell);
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
        if (i < 14 && tEnter < 9.0) {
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
        if (tEnter > 14.0) {
            break;
        }
    }

    float3 fogC = fogAt(d.y, tint);
    float3 col = fogC;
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
        float tg = touchW(cc);                       // кольцо от касания: кубики под ним ярче
        float pop = hop(hc) * (1.0 / 0.36) + 1.4 * tg;

        // сплошной непрозрачный корпус: глубокий тёмно-индиговый, матово-глянцевый, с лёгким оттенком цвета кубика
        float hs = fract(sin(dot(hc, float2(12.9898, 78.233))) * 43758.5453);
        float3 body = mix(float3(0.030, 0.038, 0.115), float3(0.062, 0.078, 0.175), 0.55 * hs + 0.45 * crest) + neon * 0.05;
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

        // неоновая окантовка по скруглённым рёбрам и углам (md = второй по величине компонент q: ноль у ребра);
        // яркость окантовки ограничена сверху, подпрыгнувшие кубики вспыхивают поверх
        float qmx = max(q.x, max(q.y, q.z));
        float qmn = min(q.x, min(q.y, q.z));
        float qmd = q.x + q.y + q.z - qmx - qmn;
        float edge = smoothstep(0.002, 0.028, qmd);
        float corner = smoothstep(-0.012, 0.006, qmn);
        float eb = (0.70 + 0.95 * crest + 0.55 * iA.z) * (0.70 + 0.30 * smoothstep(0.0, 0.7, nB.y));
        eb = min(eb, 1.45) + 0.60 * pop;
        col += neon * eb * edge * edge;
        col += float3(0.90, 0.97, 1.0) * corner * (0.08 + 0.26 * crest + 0.12 * iA.z + 0.20 * pop);
        col += neon * smoothstep(-0.030, 0.004, qmd) * 0.07 * (0.5 + crest);
        col += neon * tg * (0.10 + 0.25 * topM);

        // бегущие импульсы по швам: светящаяся точка с хвостом пробегает по неоновым рёбрам ряда или колонки
        float pr = max(pulseLine(hc.y, hc.x, iF.x, 44.0, -22.0), pulseLine(hc.x + 500.0, hc.y, iF.x, 80.0, 0.0));
        col += mix(float3(0.90, 0.97, 1.0), neon, 0.45) * pr * (edge * edge * 1.9 + corner * 0.7 + 0.03);

        // глянцевый проход: широкий блик скользит по диагонали экрана, «обсидиановые» грани на секунду отражают его
        float gb = exp(-sq2((fc.x / iR.x - 0.55 * fc.y / iR.y - iF.y) / 0.17));
        col += mix(float3(0.85, 0.95, 1.0), neon, 0.25) * gb * (0.10 + 0.45 * topM + 0.35 * fres + 0.15 * lit);
        col += neon * gb * edge * edge * 0.8;

        float fog = exp(-hitT * 0.12);
        col = mix(fogC, col, fog);
    } else {
        col = fogC + float3(0.03, 0.02, 0.09) * exp(-6.0 * (d.y + 1.0));
    }

    // мягкое неоновое гало вокруг силуэтов ближних блоков (блум): ширина привязана к пикселю
    if (minD < 1.0) {
        float gw = 0.030 + 5.0 * pw * missT;
        float halo = exp(-minD / gw) * exp(-missT * 0.14);
        col += pal(missHue + iA.w) * halo * (0.13 + 0.16 * iA.z);
    }
    return finish(col, fc);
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
    var glossT = 6f              // время с последнего блика (первый проход через ~3 с после старта)
    var glossWait = 9f           // пауза до следующего блика

    // музыка
    var peak = 0.3f
    var beat = 0f
    var avg = 0f                 // медленное среднее уровня: бит = резкий выброс над ним
    var sinceBeat = 1f
    var hopT = 9f                // время с последнего бита (для огибающей «подпрыгивания»)
    var seed = 0f
    val ring = floatArrayOf(-1f, -1f, -1f)   // возраст кольцевых волн, -1 = свободно

    // камера
    var sway = 0f
    var camY = 0f
    var drift = 0f

    // касание: положение в долях экрана и результат пересчёта в мир
    var tPending = false
    var tNx = 0f
    var tNy = 0f
    var tX = 0f
    var tZ = 0f
    var tAge = -1f

    val pal = FloatArray(15)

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
 * Заставка «Неоновые кубики»: стена светящихся кубиков в перспективе, плавно изгибающаяся как гибкая лента.
 * Музыка ([MusicPulse]): на сильный бит от центра бежит кольцевая волна и часть кубиков подпрыгивает вспышкой; без звука — спокойное дыхание.
 * Каждые ~45 с меняется «настроение» (палитра и характер волн), камера медленно дышит и дрейфует.
 * Касание в любом месте пускает рябь от пальца (кубики под кольцом ещё и вспыхивают).
 * По швам иногда бегут световые импульсы, а раз в 8-10 с по экрану скользит глянцевый блик. Идёт бесконечно, пока пользователь сам не выйдет: кнопкой «Выход» или жестом «Назад».
 * Кнопка через 3 с плавно гаснет и возвращается на 3 с от любого касания; невидимая кнопка не нажимается (первое касание её только показывает).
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
                    // касание показывает кнопку «Выход» и пускает рябь; смотрим первыми и ничего не поглощаем, кнопка под пальцем остаётся рабочей
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    st.armed = btnAlpha.value > 0.6f
                    if (size.width > 0 && size.height > 0) {
                        st.tNx = down.position.x / size.width
                        st.tNy = down.position.y / size.height
                        st.tPending = true
                    }
                    touchTick++
                }
            }
    ) {
        // сам слой рисуется в уменьшенном буфере (CB_RES) и растягивается на весь экран: GPU считает на ~half пикселей меньше
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val fw = constraints.maxWidth
                    val fh = constraints.maxHeight
                    val lw = max(1, (fw * CB_RES).toInt())
                    val lh = max(1, (fh * CB_RES).toInt())
                    val placeable = measurable.measure(Constraints.fixed(lw, lh))
                    val sx = fw.toFloat() / lw
                    val sy = fh.toFloat() / lh
                    layout(fw, fh) {
                        placeable.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = sx
                            scaleY = sy
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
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
        )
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

    // ---- «настроение»: палитра и характер волн плавно перетекают из одного в другое каждые CB_MOOD_S секунд
    val mf = ck / CB_MOOD_S
    val mi = mf.toInt()
    val bw = CB_BLEND_S / CB_MOOD_S
    val bx = ((mf - mi - (1f - bw)) / bw).coerceIn(0f, 1f)
    val kb = bx * bx * (3f - 2f * bx)
    val ia = mi % CB_PALS.size
    val ib = (mi + 1) % CB_PALS.size
    val pa = CB_PALS[ia]
    val pb = CB_PALS[ib]
    for (j in 0 until 15) {
        st.pal[j] = pa[j] + (pb[j] - pa[j]) * kb
    }
    val moodAmp = CB_AMP[ia] + (CB_AMP[ib] - CB_AMP[ia]) * kb
    val moodSpd = CB_SPD[ia] + (CB_SPD[ib] - CB_SPD[ia]) * kb

    // ---- музыка: нормируем и мягко сглаживаем; без разрешения на звук остаётся спокойное «дыхание»
    val raw = MusicPulse.pulse.floatValue
    st.peak = max(0.25f, max(st.peak - dt * 0.05f, raw))
    val tgt = (raw / st.peak).coerceIn(0f, 1f)
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 3.0f else 1.4f))
    val breath = 0.5f + 0.5f * sin(ck * 1.1f)
    val pulse = (st.beat + 0.20f * breath).coerceIn(0f, 1.2f)

    // ---- бит: резкий выброс уровня над медленным средним (не чаще раза в ~0.34 с) запускает кольцо и подпрыгивание кубиков
    st.avg += (tgt - st.avg) * min(1f, dt * 2.2f)
    st.sinceBeat += dt
    st.hopT += dt
    if (tgt > 0.50f && tgt > st.avg + 0.20f && st.sinceBeat > 0.34f) {
        st.sinceBeat = 0f
        st.hopT = 0f
        st.seed = (st.seed + 7.31f) % 100f
        var slot = 0
        var best = -2f
        for (i in 0..2) {
            // свободное кольцо важнее всего, иначе берём самое старое
            val a = if (st.ring[i] < 0f) 1000f else st.ring[i]
            if (a > best) {
                best = a
                slot = i
            }
        }
        st.ring[slot] = 0f
    }
    for (i in 0..2) {
        if (st.ring[i] >= 0f) {
            st.ring[i] += dt
            if (st.ring[i] > 6f) st.ring[i] = -1f
        }
    }
    val hopEnv = ((1f - exp(-st.hopT * 45f)) * exp(-st.hopT * 5.5f) * 1.45f).coerceIn(0f, 1f)

    val amp = (0.74f + 0.42f * pulse) * moodAmp   // размах ленты: глубина движения растёт в такт музыке
    val speed = (1f + 0.22f * pulse) * moodSpd    // скорость волн
    // фазы копятся, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * CB_WAVE_SPEED * speed) % CB_TAU
    st.phA = (st.phA + dt * 0.45f) % CB_TAU
    st.phB = (st.phB + dt * 0.36f) % CB_TAU
    st.hueT += dt * 0.035f
    val hd = (st.hueT * 0.9f) % 1f                // медленный дрейф цвета (в шейдере fract)

    // ---- камера: покачивание по курсу, «дыхание» по высоте и медленный дрейф вперёд-назад
    st.sway = 0.20f * sin(ck * 0.12f) + 0.09f * sin(ck * 0.071f + 1f)
    st.camY = 0.22f * sin(ck * 0.09f)
    st.drift = 1.1f * sin(ck * 0.047f)

    // ---- касание: пересчитываем точку экрана в точку мира (пересечение луча камеры с уровнем ленты) и запускаем рябь
    if (st.tPending) {
        st.tPending = false
        val f = 1.15f * w
        val uu = (st.tNx * w - 0.5f * w) / f
        val vv = (0.5f * h - st.tNy * h) / f
        var dx = uu
        var dy = vv * 0.809f - 0.588f
        var dz = vv * 0.588f + 0.809f
        val inv = 1f / sqrt(dx * dx + dy * dy + dz * dz)
        dx *= inv
        dy *= inv
        dz *= inv
        if (dy < -0.05f) {
            val cy = cos(st.sway)
            val sy = sin(st.sway)
            val rx = dx * cy - dz * sy
            val rz = dx * sy + dz * cy
            val tt = -(3.2f + st.camY) / dy
            st.tX = rx * tt
            st.tZ = st.drift + rz * tt
            st.tAge = 0f
        }
    }
    if (st.tAge >= 0f) {
        st.tAge += dt
        if (st.tAge > 4.5f) st.tAge = -1f
    }

    // ---- глянцевый проход: раз в 8-10 с блик плавно едет по диагонали экрана
    st.glossT += dt
    if (st.glossT >= st.glossWait) {
        st.glossT = 0f
        st.glossWait = CB_GLOSS_MIN + (CB_GLOSS_MAX - CB_GLOSS_MIN) * Random.nextFloat()
    }
    val gp = st.glossT / CB_GLOSS_DUR
    val glossPos = if (gp < 1f) -0.80f + 2.05f * (gp * gp * (3f - 2f * gp)) else -9f

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, amp, pulse, hd)
            sh.setFloatUniform("iB", st.phA, st.phB)
            sh.setFloatUniform("iC", st.sway, st.camY, st.drift)
            sh.setFloatUniform("iD", st.ring[0], st.ring[1], st.ring[2], hopEnv)
            sh.setFloatUniform("iE", st.tX, st.tZ, st.tAge, st.seed)
            val p = st.pal
            sh.setFloatUniform("iF", ck % 1000f, glossPos)
            sh.setFloatUniform("iP0", p[0], p[1], p[2])
            sh.setFloatUniform("iP1", p[3], p[4], p[5])
            sh.setFloatUniform("iP2", p[6], p[7], p[8])
            sh.setFloatUniform("iP3", p[9], p[10], p[11])
            sh.setFloatUniform("iP4", p[12], p[13], p[14])
            drawRect(brush = br)
            return
        } catch (_: Throwable) {
            st.failed = true
        }
    }
    drawRect(fallback)
}
