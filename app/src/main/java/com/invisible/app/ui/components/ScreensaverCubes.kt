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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val CB_TAU = (2.0 * PI).toFloat()
private const val CB_HIDE_MS = 3000L          // через сколько кнопка «Выход» скрывается
private const val CB_TWINKLE = 1.15f          // скорость мерцания звёзд (рад/с)
private const val CB_RES = 0.72f              // доля разрешения экрана, в которой считается шейдер (дальше растягивается)
private const val CB_MOOD_S = 45f             // сколько секунд длится одно «настроение» (палитра)
private const val CB_BLEND_S = 7f             // за сколько секунд в конце настроение плавно перетекает в следующее
private const val CB_CAM_H = 6.0f             // высота камеры над полом (должна совпадать с CAMH в шейдере)
private const val CB_FOCAL = 1.25f           // «зум» камеры в долях ширины экрана (должен совпадать с FOCAL в шейдере): в середине кадра ~24 куба в ряду
private const val CB_TCOS = 0.5299f          // cos наклона камеры вниз (58°; с TCOS/TSIN в шейдере): вид сверху-сбоку, горизонт вне кадра, кубы заполняют весь экран
private const val CB_TSIN = 0.8480f           // sin наклона камеры (58°)
private const val CB_TOUCH_Y = 0.03f          // уровень верха кубов в покое (REST в шейдере): на нём ищется точка касания
private const val CB_BAND_FLOOR = 0.5f        // нижняя граница «потолка» полосы: усиление тихих полос не больше 2x
private const val CB_BAND_UP = 12f            // скорость подъёма кубов за полосой (1/с): быстро
private const val CB_BAND_DOWN = 2.6f         // скорость опускания кубов (1/с): медленно, чтобы не дёргались
private const val CB_WAVES = 3                // сколько волн от касаний живёт одновременно (3 касания за ~3 с дают 3 волны)
private const val CB_WAVE_LIFE = 3.6f         // сколько секунд живёт одна волна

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
private val CB_SPD = floatArrayOf(0.85f, 1.30f, 1.00f, 0.80f)   // скорость мерцания по настроениям

/**
 * Шейдер «Неоновые кубики: эквалайзер на полу». Ровный тёмный пол (y = 0) и сетка длинных скруглённых кубов, которые уходят под пол.
 * В покое над полом виден только тонкий неоновый верх каждого куба (толщина REST), поэтому понятно, что это длинные столбы.
 * Музыка ([MusicPulse.bands], 8 полос): кубы выезжают из пола вверх, басы по краям экрана, высокие в центре
 * (полоса привязана к столбцу экрана, поэтому на любой глубине получается вертикальный «эквалайзер»).
 * У каждого куба свой порог и свой множитель высоты: тихий звук поднимает немногие, громкий почти все, но пол остаётся виден.
 * Цвет: в покое кубы тёмно-индиговые с тонкой неоновой кромкой; чем выше выехал куб, тем сильнее он заливается цветом палитры
 * (оттенок зависит от полосы: басы по краям, верха в центре; верх светится как светодиод эквалайзера).
 * Камера: высота 6, наклон 58° (вид сверху-сбоку: видны и верхи, и боковые грани), ~24 куба в ряду в середине кадра;
 * дальняя часть поля (верх экрана) уходит в дымку, чтобы глубина читалась и не считалась лишняя трассировка.
 * Касание: от пальца по полю бежит волна, кубы под кольцом выезжают и вспыхивают. До 3 волн одновременно: 3 касания за ~3 с.
 *
 * Производительность (Adreno 618, цель 90 FPS): луч идёт по сетке ячеек (DDA, до 60 шагов) и останавливается на полу;
 * sin и cos поворота камеры считаются на CPU раз за кадр и приходят uniform'ом iCS. Шейдер считается в пониженном
 * разрешении ([CB_RES]) и растягивается. Если шейдер не собрался, остаётся тёмный градиентный фон (заставка не падает).
 */
private const val CUBES_AGSL = """
uniform float2 iR;    // размер буфера в пикселях
uniform float4 iA;    // x = фаза мерцания звёзд (0..2π), y = «дыхание» 0..1, z = пульс музыки 0..1.2, w = дрейф палитры (0..1)
uniform float3 iC;    // x = покачивание камеры по курсу (рад), y = смещение высоты камеры, z = дрейф камеры по Z
uniform float2 iCS;   // x = cos(iC.x), y = sin(iC.x): поворот камеры по курсу, считается на CPU раз за кадр
uniform float3 iE0;   // волна от касания 1: xy = точка запуска в мире (x, z), z = возраст (<0 — волны нет)
uniform float3 iE1;   // волна 2
uniform float3 iE2;   // волна 3
uniform float iF;     // время в секундах (для мерцания окон и «дыхания» окантовки)
uniform float4 iBa;   // уровни частотных полос 0..3 (бас -> низкая середина), уже сглаженные
uniform float4 iBb;   // уровни частотных полос 4..7 (середина -> верха)
uniform float3 iP0;   // палитра настроения: 5 цветов по кругу
uniform float3 iP1;
uniform float3 iP2;
uniform float3 iP3;
uniform float3 iP4;

const float CS = 0.24;     // шаг сетки кубов в мире
const float BR = 0.042;    // радиус скругления рёбер и углов
const float BHX = 0.102;   // полуразмер куба по X и Z (вместе со скруглением; между кубами остаётся зазор)
const float BHH = 5.0;     // длина куба вниз от верха: куб уходит глубоко под пол и растёт из него без скачков
const float CAMH = 6.0;    // высота камеры над полом (пол лежит на y = 0)
const float FOCAL = 1.25;  // «зум» камеры в долях ширины экрана
const float TCOS = 0.5299; // cos наклона камеры вниз (58°)
const float TSIN = 0.8480; // sin наклона камеры
const float TTAN = 1.6003; // tan наклона камеры
const float UB = 0.432;    // полуширина кадра в долях глубины с небольшим запасом (0.54 / FOCAL): по ней кубы привязаны к полосам
const float FAR0 = 10.0;   // с какого расстояния по сетке (|dx| + |dz| от камеры) начинается дымка вдали
const float FAR1 = 16.5;   // где она полностью скрывает поле (чуть раньше предела трассировки: 72 шага по 0.24)
// наклон крутой, а поле широкое: горизонт и небо не попадают в кадр, кубы заполняют весь экран
const float REST = 0.025;  // насколько верх куба торчит над полом в покое
const float3 BG = float3(0.014, 0.020, 0.048);

float sq2(float x) {
    return x * x;
}

float hash21(float2 p) {
    return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453);
}

const float WV1 = 2.8;     // скорость первого гребня волны, ед./с
const float WV2 = 1.7;     // скорость второго гребня

// одна волна от касания: e = (x, z, возраст), возраст < 0 — волны нет; два гребня бегут наружу и затухают
float waveLift(float2 c0, float3 e) {
    if (e.z < 0.0) {
        return 0.0;
    }
    float rt = length(c0 - e.xy);
    float a = rt - WV1 * e.z;
    float b = rt - WV2 * e.z;
    float r = 0.0;
    if (abs(a) < 1.6) {
        r += 0.90 * exp(-sq2(a / 0.45)) * exp(-0.9 * e.z);
    }
    if (abs(b) < 1.9) {
        r += 0.40 * exp(-sq2(b / 0.58)) * exp(-1.3 * e.z);
    }
    return r;
}

// первый гребень волны (кольцо) для подсветки кубов под ним
float waveRing(float2 c0, float3 e) {
    if (e.z < 0.0) {
        return 0.0;
    }
    float a = length(c0 - e.xy) - WV1 * e.z;
    if (abs(a) > 1.6) {
        return 0.0;
    }
    return exp(-sq2(a / 0.45)) * exp(-0.9 * e.z);
}

// на сколько волны приподнимают куб (в единицах высоты над покоем); три волны складываются, но не выше 1.8
float lift(float2 c0) {
    return min(waveLift(c0, iE0) + waveLift(c0, iE1) + waveLift(c0, iE2), 1.8);
}

// «выдавливание» под кольцами от касаний: 0..1
float touchW(float2 c0) {
    return min(waveRing(c0, iE0) + waveRing(c0, iE1) + waveRing(c0, iE2), 1.0);
}

// уровень полосы по номеру
float bv(float i) {
    return i < 0.5 ? iBa.x : (i < 1.5 ? iBa.y : (i < 2.5 ? iBa.z : (i < 3.5 ? iBa.w :
          (i < 4.5 ? iBb.x : (i < 5.5 ? iBb.y : (i < 6.5 ? iBb.z : iBb.w))))));
}

// уровень между соседними полосами (f = 0..7)
float bandAt(float f) {
    float i0 = floor(f);
    return mix(bv(i0), bv(min(i0 + 1.0, 7.0)), f - i0);
}

// насколько куб выехал из покоя от музыки: у каждого куба свой порог (h1) и свой множитель высоты (h2)
float bandPos(float2 cw) {
    float dep = cw.y - iC.z + CAMH * TTAN;   // глубина точки вдоль взгляда (с точностью до множителя TCOS)
    return 7.0 - clamp(abs(cw.x) / dep * (7.0 / (UB * TCOS)), 0.0, 7.0);   // край экрана = полоса 0 (бас), центр = полоса 7 (верха)
}

float rise(float2 cw, float2 cl) {
    float h1 = hash21(cl);
    float h2 = hash21(cl + 17.3);
    float b = bandAt(bandPos(cw));
    float thr = 0.50 * h1;
    float r = clamp((b - thr) / (1.0 - thr), 0.0, 1.0);
    return min(r * (0.60 + 1.70 * h2), 2.4);
}

// расстояние до скруглённого куба (b = полуразмеры «внутренней» коробки, r = радиус скругления)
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
    float3 tint = pal(iA.w + 0.35);
    float f = FOCAL * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    float3 d = normalize(float3(u, v * TCOS - TSIN, v * TSIN + TCOS));   // наклон камеры 60° вниз
    float cyw = iCS.x;
    float syw = iCS.y;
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
    float3 ro = float3(0.0, CAMH + iC.y, iC.z);
    float3 bb = float3(BHX - BR, 0.5 * BHH - BR, BHX - BR);

    float tFloor = (0.0 - ro.y) / d.y;   // где луч встречает ровный пол (y = 0)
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
    for (int i = 0; i < 72; i++) {
        if (tEnter >= tFloor) {
            break;   // луч уже дошёл до пола раньше, чем до следующей клетки
        }
        float2 cw = (cell + 0.5) * CS;
        float hg = REST + rise(cw, cell) + lift(cw);
        float tExit = min(tM.x, tM.y);
        float tyTop = (hg - ro.y) / d.y;
        float t0 = max(tEnter, tyTop);
        float t1 = min(tExit, tFloor);   // видна только часть куба выше пола
        float3 ctr = float3(cw.x, hg - 0.5 * BHH, cw.y);
        if (t0 < t1) {
            // луч проходит через объём ячейки: короткая трассировка скруглённого куба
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
        tEnter = tExit;
        if (tM.x < tM.y) {
            cell.x += stp.x;
            tM.x += tD.x;
        } else {
            cell.y += stp.y;
            tM.y += tD.y;
        }
        if (tEnter > 20.0) {
            break;
        }
    }

    float3 fogC = fogAt(d.y, tint);
    float3 col = fogC;
    if (hit) {
        float3 p = ro + d * hitT;
        float2 cc = (hc + 0.5) * CS;
        float3 ctr = float3(cc.x, hgt - 0.5 * BHH, cc.y);
        float3 lp = p - ctr;
        float3 q = abs(lp) - bb;
        float3 qm = max(q, float3(0.0));
        float ql = length(qm);
        float3 n = float3(0.0, 1.0, 0.0);
        if (ql > 0.0001) {
            n = sign(lp) * (qm / ql);
        }
        float topM = smoothstep(0.55, 0.95, n.y);

        // выше куб, ярче оттенок
        float crest = clamp((hgt - REST) / 2.2, 0.0, 1.0);
        float hs = hash21(hc);
        // цвет зависит от полосы (басы по краям, верха в центре) и медленно плывёт по палитре настроения
        float hue = iA.w + 0.55 * (1.0 - bandPos(cc) / 7.0) + 0.10 * (hs - 0.5) + 0.10 * crest;
        float3 neon = pal(hue);
        float ao = mix(0.30, 1.0, smoothstep(0.0, 0.40, p.y));   // тёмный контактный шов у пола: куб стоит на полу
        float tg = touchW(cc);                                   // кольца от касаний: кубы под ними ярче
        float pop = 1.4 * tg;

        // заливка цветом растёт с высотой: в покое корпус тёмно-индиговый, выехавший куб светится цветом палитры
        float fillK = smoothstep(0.03, 1.3, hgt - REST) * (0.80 + 0.20 * iA.z);
        fillK = min(fillK + 0.35 * tg, 1.0);
        float3 bodyDark = mix(float3(0.030, 0.038, 0.115), float3(0.062, 0.078, 0.175), 0.55 * hs + 0.45 * crest) + neon * 0.05;
        float3 body = mix(bodyDark, neon * 0.55 + bodyDark * 0.30, fillK);
        float3 L = normalize(float3(-0.40, 0.80, -0.45));
        float lit = clamp(0.5 + 0.5 * dot(n, L), 0.0, 1.0);
        col = (body * (0.55 + 1.55 * lit * lit) + float3(0.012, 0.022, 0.075) * (0.5 + 0.5 * n.y)) * ao;

        // верх светится как светодиод эквалайзера; бока ярче у верха и гаснут к полу
        float vert = clamp(p.y / max(hgt, 0.05), 0.0, 1.0);
        col += neon * topM * (0.030 + 0.035 * crest + 0.45 * fillK);
        col += neon * (1.0 - topM) * fillK * (0.04 + 0.34 * vert * vert);

        // неоновая окантовка по скруглённым рёбрам и углам (qmd = второй по величине компонент q: ноль у ребра)
        float qmx = max(q.x, max(q.y, q.z));
        float qmn = min(q.x, min(q.y, q.z));
        float qmd = q.x + q.y + q.z - qmx - qmn;
        float edge = smoothstep(0.002, 0.040, qmd);
        float corner = smoothstep(-0.020, 0.006, qmn);
        float idle = 0.5 + 0.5 * sin(iF * 0.9 + hs * 6.2831);   // у каждого куба своё тихое «дыхание» окантовки
        float eb = (0.55 + 0.95 * crest + 0.55 * iA.z) * (0.70 + 0.30 * smoothstep(0.0, 0.7, n.y));
        eb *= 0.80 + 0.14 * idle + 0.06 * iA.y;
        eb = (min(eb, 1.45) + 0.60 * pop) * (0.55 + 0.45 * ao);
        col += neon * eb * edge * edge;
        col += float3(0.90, 0.97, 1.0) * corner * (0.08 + 0.26 * crest + 0.12 * iA.z + 0.20 * pop);
        col += neon * smoothstep(-0.030, 0.004, qmd) * 0.07 * (0.5 + crest);
        col += neon * tg * (0.16 + 0.40 * topM);

        // окна на боковых гранях (видны, когда куб выехал): сетка привязана к миру, часть окон тихо мерцает
        float sideM = (1.0 - smoothstep(0.15, 0.55, abs(n.y))) * smoothstep(0.04, 0.30, p.y);
        if (sideM > 0.01) {
            float fu = abs(n.x) > abs(n.z) ? lp.z : lp.x;
            float2 wc = float2(fu * 20.0, p.y * 9.0);
            float2 wi = floor(wc);
            float2 wq = fract(wc) - 0.5;
            float wm = step(abs(wq.x), 0.30) * step(abs(wq.y), 0.34);
            float wr = hash21(wi + hc * 1.73 + floor(iF * 0.12 + hs * 7.0));
            col += mix(float3(1.0, 0.86, 0.58), neon, 0.45) * wm * step(0.58, wr) * sideM * (1.0 - edge) * 0.50;
        }

        float fog = exp(-hitT * 0.04);   // лёгкая дымка: дальние кубы у верха экрана остаются видны
        col = mix(fogC, col, fog);
        col = mix(col, fogC, smoothstep(FAR0, FAR1, abs(p.x - ro.x) + abs(p.z - ro.z)));   // вдали поле плавно тонет в дымке
    } else {
        // ровный пол: тёмный, со светящимися швами клеток; шов горит ярче под выехавшими кубами (свет «из-под» них)
        float3 pf = ro + d * tFloor;
        float2 fcell = floor(pf.xz / CS);
        float2 fl = fract(pf.xz / CS) - 0.5;
        float seam = smoothstep(0.30, 0.50, max(abs(fl.x), abs(fl.y)));
        float2 fcw = (fcell + 0.5) * CS;
        float fj = rise(fcw, fcell);
        float3 fneon = pal(iA.w + 0.55 * (1.0 - bandPos(fcw) / 7.0));
        float3 floorC = float3(0.010, 0.014, 0.040) + fneon * seam * (0.10 + 0.55 * fj + 0.12 * iA.z);
        col = mix(fogC, floorC, exp(-tFloor * 0.04));
        col = mix(col, fogC, smoothstep(FAR0, FAR1, abs(pf.x - ro.x) + abs(pf.z - ro.z)));
    }
    return finish(col, fc);
}
"""

/** Всё состояние эффекта: числа и один шейдер на всё время жизни экрана. В кадре ничего не создаётся (Zero-GC). */
private class CubesState {
    var lastT = -1f
    var clock = 0f
    var ph1 = 0f
    var hueT = 0f

    // музыка
    var peak = 0.3f
    var beat = 0f
    val bn = FloatArray(MusicPulse.BAND_COUNT)   // уровни 8 полос после лёгкой подгонки усиления
    val bs = FloatArray(MusicPulse.BAND_COUNT)   // те же уровни после сглаживания: быстрый подъём, медленный спад
    val bpk = FloatArray(MusicPulse.BAND_COUNT) { 1f }   // медленный «потолок» каждой полосы для подгонки усиления

    // камера
    var sway = 0f
    var camY = 0f
    var drift = 0f

    // касание: положение в долях экрана и результат пересчёта в мир
    var tPending = false
    var tNx = 0f
    var tNy = 0f

    // до CB_WAVES волн одновременно: у каждой точка запуска в мире и возраст (< 0 — слот свободен)
    val wX = FloatArray(CB_WAVES)
    val wZ = FloatArray(CB_WAVES)
    val wAge = FloatArray(CB_WAVES) { -1f }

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
 * Заставка «Неоновые кубики: эквалайзер на полу»: ровный пол и сетка длинных неоновых кубов, в покое торчащих над ним тонкими плитками.
 * Музыка ([MusicPulse]): кубы выезжают из пола по 8 частотным полосам, басы по краям экрана, высокие в центре; быстро вверх, медленно вниз.
 * Каждые ~45 с меняется «настроение» (палитра), камера медленно дышит и дрейфует.
 * Касание в любом месте пускает волну от пальца: кубы под кольцом выезжают и вспыхивают; одновременно живут до 3 волн (3 касания за ~3 с). Выехавшие кубы заливаются цветом палитры. Идёт бесконечно, пока пользователь сам не выйдет: кнопкой «Выход» или жестом «Назад».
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
        // сам слой рисуется в уменьшенном буфере (CB_RES) и растягивается на весь экран: GPU считает заметно меньше пикселей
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

    // ---- «настроение»: палитра плавно перетекает из одной в другую каждые CB_MOOD_S секунд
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
    val moodSpd = CB_SPD[ia] + (CB_SPD[ib] - CB_SPD[ia]) * kb

    // ---- музыка: общий пульс нормируем и мягко сглаживаем; без звука остаётся спокойное «дыхание»
    val raw = MusicPulse.pulse.floatValue
    st.peak = max(0.25f, max(st.peak - dt * 0.05f, raw))
    val tgt = (raw / st.peak).coerceIn(0f, 1f)
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 3.0f else 1.4f))
    val breath = 0.5f + 0.5f * sin(ck * 1.1f)
    val pulse = (st.beat + 0.20f * breath).coerceIn(0f, 1.2f)

    // ---- 8 полос: у каждой свой медленный «потолок», чтобы тихие верха были так же видны, как бас (усиление не больше 2x);
    // затем сглаживание: кубы быстро выезжают за звуком и медленно опускаются
    val src = MusicPulse.bands
    for (i in 0 until MusicPulse.BAND_COUNT) {
        val v = src[i].coerceIn(0f, 1f)
        st.bpk[i] = max(CB_BAND_FLOOR, max(st.bpk[i] - dt * 0.04f, v))
        st.bn[i] = (v / st.bpk[i]).coerceIn(0f, 1f)
        val k = if (st.bn[i] > st.bs[i]) CB_BAND_UP else CB_BAND_DOWN
        st.bs[i] += (st.bn[i] - st.bs[i]) * min(1f, dt * k)
    }

    // фаза мерцания звёзд копится, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * CB_TWINKLE * moodSpd) % CB_TAU
    st.hueT += dt * 0.035f
    val hd = (st.hueT * 0.9f) % 1f                // медленный дрейф цвета (в шейдере fract)

    // ---- камера: покачивание по курсу, «дыхание» по высоте и медленный дрейф вперёд-назад;
    // cos и sin поворота считаются здесь один раз за кадр и уходят в шейдер uniform'ом iCS
    st.sway = 0.20f * sin(ck * 0.12f) + 0.09f * sin(ck * 0.071f + 1f)
    st.camY = 0.22f * sin(ck * 0.09f)
    st.drift = 1.1f * sin(ck * 0.047f)
    val cyw = cos(st.sway)
    val syw = sin(st.sway)

    // ---- касание: пересчитываем точку экрана в точку мира (пересечение луча камеры с уровнем верха кубов в покое) и запускаем рябь
    if (st.tPending) {
        st.tPending = false
        val f = CB_FOCAL * w
        val uu = (st.tNx * w - 0.5f * w) / f
        val vv = (0.5f * h - st.tNy * h) / f
        var dx = uu
        var dy = vv * CB_TCOS - CB_TSIN
        var dz = vv * CB_TSIN + CB_TCOS
        val inv = 1f / sqrt(dx * dx + dy * dy + dz * dz)
        dx *= inv
        dy *= inv
        dz *= inv
        if (dy < -0.05f) {
            val rx = dx * cyw - dz * syw
            val rz = dx * syw + dz * cyw
            val tt = -(CB_CAM_H + st.camY - CB_TOUCH_Y) / dy
            // свободный слот, а если заняты все три, заменяем самую старую волну
            var slot = -1
            for (i in 0 until CB_WAVES) {
                if (st.wAge[i] < 0f) {
                    slot = i
                    break
                }
            }
            if (slot < 0) {
                slot = 0
                for (i in 1 until CB_WAVES) {
                    if (st.wAge[i] > st.wAge[slot]) slot = i
                }
            }
            st.wX[slot] = rx * tt
            st.wZ[slot] = st.drift + rz * tt
            st.wAge[slot] = 0f
        }
    }
    for (i in 0 until CB_WAVES) {
        if (st.wAge[i] >= 0f) {
            st.wAge[i] += dt
            if (st.wAge[i] > CB_WAVE_LIFE) st.wAge[i] = -1f
        }
    }

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            val p = st.pal
            val bs = st.bs
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, breath, pulse, hd)
            sh.setFloatUniform("iC", st.sway, st.camY, st.drift)
            sh.setFloatUniform("iCS", cyw, syw)
            sh.setFloatUniform("iE0", st.wX[0], st.wZ[0], st.wAge[0])
            sh.setFloatUniform("iE1", st.wX[1], st.wZ[1], st.wAge[1])
            sh.setFloatUniform("iE2", st.wX[2], st.wZ[2], st.wAge[2])
            sh.setFloatUniform("iF", ck % 1000f)
            sh.setFloatUniform("iBa", bs[0], bs[1], bs[2], bs[3])
            sh.setFloatUniform("iBb", bs[4], bs[5], bs[6], bs[7])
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
