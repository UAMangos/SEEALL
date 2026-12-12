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
private const val CB_RES = 0.85f              // доля разрешения экрана, в которой считается шейдер (дальше растягивается): поле маленькое, трассировка дешёвая
private const val CB_MOOD_S = 45f             // сколько секунд длится одно «настроение» (палитра)
private const val CB_BLEND_S = 7f             // за сколько секунд в конце настроение плавно перетекает в следующее
private const val CB_CAM_H = 21f              // высота камеры над полом, клеток (должна совпадать с CAMH в шейдере)
private const val CB_FOCAL = 1.85f           // «зум» камеры в долях ширины экрана (должен совпадать с FOCAL в шейдере): поле 10 x 14 клеток целиком в кадре
private const val CB_TCOS = 0.5299f          // cos наклона камеры вниз (58°; с TCOS/TSIN в шейдере): вид сверху-сбоку
private const val CB_TSIN = 0.8480f          // sin наклона камеры (58°)
private const val CB_TOUCH_Y = 0.10f          // уровень верха кубов в покое (REST в шейдере): на нём ищется точка касания
private const val CB_BAND_FLOOR = 0.5f        // нижняя граница «потолка» полосы: усиление тихих полос не больше 2x
private const val CB_ROWS = 14                // рядов кубов в глубину (ближний ряд = музыка сейчас, дальше всё старше)
private const val CB_GROUPS = 5               // групп колонок от центра к краям: колонки 10 штук, зеркально по 5 с каждой стороны
private const val CB_HIST_DT = 0.075f         // шаг «водопада»: каждый следующий ряд показывает музыку на столько секунд раньше
private const val CB_ROW_UP = 16f             // скорость подъёма кубов за целевой высотой (1/с): быстро
private const val CB_ROW_DOWN = 5f            // скорость опускания кубов (1/с): плавнее, чтобы ряды не дёргались
private const val CB_FIELD_X = 5.5f           // касание вне поля прижимается к полю: волна начинается у его края (полуширина + запас, клеток)
private const val CB_FIELD_Z0 = 5.5f          // ближняя граница поля по Z с запасом (CZ0 - 0.5 в шейдере)
private const val CB_FIELD_Z1 = 20.5f         // дальняя граница поля по Z с запасом (CZ0 + 14.5 в шейдере)
private const val CB_WAVES = 3                // сколько волн от касаний живёт одновременно (3 касания за ~3 с дают 3 волны)
private const val CB_WAVE_LIFE = 3.6f         // сколько секунд живёт одна волна

/** Имена uniform-ов iH0..iH27: по два float4 на ряд (пять высот групп колонок). */
private val CB_HN = Array(CB_ROWS * 2) { "iH$it" }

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
 * Шейдер «Неоновые кубики: арена». Поле 10 x 14 кубов (мир измеряется в клетках, один куб = клетка) на тёмной плите с неоновой рамкой;
 * камера смотрит сверху-сбоку (58°, высота 21 клетка) так, что всё поле целиком в кадре. Вокруг плиты только тусклая сетка и мягкое свечение.
 * Музыка ([MusicPulse.bands], 8 полос): 10 колонок это 5 групп полос, зеркально от центра: басы в середине, высокие по краям, поэтому центр
 * всегда живой. Ряды работают как «водопад»: ближний ряд показывает музыку прямо сейчас, каждый следующий на [CB_HIST_DT] секунд раньше,
 * и удары катятся от зрителя вглубь поля. Громкость слегка приподнимает всё поле сразу.
 * Цвет: в покое кубы тёмно-индиговые, но верх тихо переливается волной цвета, бегущей от центра; чем выше выехал куб, тем сильнее он
 * заливается цветом палитры. Оттенок зависит от колонки и от расстояния до центра, верх куба переливается поперёк грани.
 * Удар баса: от центра по полю бежит светлое кольцо, и всё поле коротко вспыхивает.
 * Касание: от пальца по полю бежит волна, кубы под кольцом выезжают и вспыхивают. До 3 волн одновременно: 3 касания за ~3 с.
 *
 * Производительность (Adreno 618, цель 90 FPS): луч сначала проверяет коробку поля и идёт по клеткам (DDA, до 28 шагов) только внутри неё,
 * мимо поля это один дешёвый тест; высоты 14 x 5 приходят с CPU как 28 uniform-ов float4. sin и cos поворота камеры считаются на CPU раз за кадр
 * (iCS). Шейдер считается в пониженном разрешении ([CB_RES]) и растягивается. Если шейдер не собрался, остаётся тёмный градиентный фон.
 */
private const val CUBES_AGSL = """
uniform float2 iR;    // размер буфера в пикселях
uniform float4 iA;    // x = зарезервировано, y = «дыхание» 0..1, z = пульс музыки 0..1.2, w = дрейф палитры (0..1)
uniform float3 iC;    // x = покачивание камеры по курсу (рад), y = смещение высоты камеры, z = дрейф камеры по Z
uniform float2 iCS;   // x = cos(iC.x), y = sin(iC.x): поворот камеры по курсу, считается на CPU раз за кадр
uniform float3 iE0;   // волна от касания 1: xy = точка запуска в мире (x, z), z = возраст (<0 — волны нет)
uniform float3 iE1;   // волна 2
uniform float3 iE2;   // волна 3
uniform float iF;     // время в секундах
uniform float4 iK;    // x = возраст последнего удара баса, с (большой — удара нет), y = сила удара 0..1
uniform float3 iP0;   // палитра настроения: 5 цветов по кругу
uniform float3 iP1;
uniform float3 iP2;
uniform float3 iP3;
uniform float3 iP4;
uniform float4 iH0;
uniform float4 iH1;
uniform float4 iH2;
uniform float4 iH3;
uniform float4 iH4;
uniform float4 iH5;
uniform float4 iH6;
uniform float4 iH7;
uniform float4 iH8;
uniform float4 iH9;
uniform float4 iH10;
uniform float4 iH11;
uniform float4 iH12;
uniform float4 iH13;
uniform float4 iH14;
uniform float4 iH15;
uniform float4 iH16;
uniform float4 iH17;
uniform float4 iH18;
uniform float4 iH19;
uniform float4 iH20;
uniform float4 iH21;
uniform float4 iH22;
uniform float4 iH23;
uniform float4 iH24;
uniform float4 iH25;
uniform float4 iH26;
uniform float4 iH27;

// мир измеряется в клетках: один куб = 1 клетка. Поле 10 x 14 клеток, камера смотрит на него сверху-сбоку
const float BR = 0.16;     // радиус скругления рёбер и углов
const float BHX = 0.43;    // полуразмер куба по X и Z (вместе со скруглением; между кубами остаётся зазор)
const float BHH = 12.0;    // длина куба вниз от верха: куб уходит под пол и растёт из него без скачков
const float CAMH = 21.0;   // высота камеры над полом (пол лежит на y = 0)
const float FOCAL = 1.85;  // «зум» камеры в долях ширины экрана
const float TCOS = 0.5299; // cos наклона камеры вниз (58°)
const float TSIN = 0.8480; // sin наклона камеры
const float CX0 = -5.0;    // левая граница поля, клеток
const float CZ0 = 6.0;     // ближняя к камере граница поля по Z, клеток
const float REST = 0.10;   // насколько верх куба торчит над полом в покое
const float MAXH = 2.8;    // на сколько клеток выезжает куб при полной громкости своей полосы
const float YTOP = 5.6;    // выше этой высоты кубы не поднимаются (граница коробки для луча)
const float3 BG = float3(0.014, 0.020, 0.048);

float sq2(float x) {
    return x * x;
}

float hash21(float2 p) {
    return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453);
}

const float WV1 = 6.0;     // скорость первого гребня волны, клеток/с
const float WV2 = 3.6;     // скорость второго гребня

// одна волна от касания: e = (x, z, возраст), возраст < 0 — волны нет; два гребня бегут наружу и затухают
float waveLift(float2 c0, float3 e) {
    if (e.z < 0.0) {
        return 0.0;
    }
    float rt = length(c0 - e.xy);
    float a = rt - WV1 * e.z;
    float b = rt - WV2 * e.z;
    float r = 0.0;
    if (abs(a) < 3.4) {
        r += 1.10 * exp(-sq2(a / 1.25)) * exp(-0.7 * e.z);
    }
    if (abs(b) < 4.2) {
        r += 0.50 * exp(-sq2(b / 1.60)) * exp(-1.0 * e.z);
    }
    return r;
}

// первый гребень волны (кольцо) для подсветки кубов под ним
float waveRing(float2 c0, float3 e) {
    if (e.z < 0.0) {
        return 0.0;
    }
    float a = length(c0 - e.xy) - WV1 * e.z;
    if (abs(a) > 3.4) {
        return 0.0;
    }
    return exp(-sq2(a / 1.25)) * exp(-0.7 * e.z);
}

// на сколько волны приподнимают куб (в клетках над покоем); три волны складываются, но не выше 2
float lift(float2 c0) {
    return min(waveLift(c0, iE0) + waveLift(c0, iE1) + waveLift(c0, iE2), 2.0);
}

// «выдавливание» под кольцами от касаний: 0..1
float touchW(float2 c0) {
    return min(waveRing(c0, iE0) + waveRing(c0, iE1) + waveRing(c0, iE2), 1.0);
}

// высота (0..1) куба в ряду row (0 = ближний к зрителю) и группе колонок g (0 = центр, 4 = край): «водопад» музыки
float hv(float row, float g) {
    float4 a = iH0;
    float4 b = iH1;
    if (row > 0.5) {
        a = iH2;
        b = iH3;
    }
    if (row > 1.5) {
        a = iH4;
        b = iH5;
    }
    if (row > 2.5) {
        a = iH6;
        b = iH7;
    }
    if (row > 3.5) {
        a = iH8;
        b = iH9;
    }
    if (row > 4.5) {
        a = iH10;
        b = iH11;
    }
    if (row > 5.5) {
        a = iH12;
        b = iH13;
    }
    if (row > 6.5) {
        a = iH14;
        b = iH15;
    }
    if (row > 7.5) {
        a = iH16;
        b = iH17;
    }
    if (row > 8.5) {
        a = iH18;
        b = iH19;
    }
    if (row > 9.5) {
        a = iH20;
        b = iH21;
    }
    if (row > 10.5) {
        a = iH22;
        b = iH23;
    }
    if (row > 11.5) {
        a = iH24;
        b = iH25;
    }
    if (row > 12.5) {
        a = iH26;
        b = iH27;
    }
    return g < 3.5 ? (g < 1.5 ? (g < 0.5 ? a.x : a.y) : (g < 2.5 ? a.z : a.w)) : b.x;
}

// насколько куб выехал из пола от музыки (в клетках). cell = номер клетки; вне поля кубов нет
float rise(float2 cell) {
    float ix = cell.x - CX0;
    float iz = cell.y - CZ0;
    if (ix < -0.5 || ix > 9.5 || iz < -0.5 || iz > 13.5) {
        return 0.0;
    }
    float g = abs(ix - 4.5) - 0.5;
    float h = hv(iz, g);
    float h1 = hash21(cell);
    float h2 = hash21(cell + 17.3);
    float thr = 0.10 * h1;
    float r = clamp((h - thr) / (1.0 - thr), 0.0, 1.0);
    float swell = 0.20 * iA.z * (0.6 + 0.4 * h2);   // общее «дыхание» всего поля в такт громкости
    return r * MAXH * (0.90 + 0.20 * h2) + swell;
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

half4 finish(float3 col, float2 fc) {
    col = 1.0 - exp(-col * 1.35);
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + float3(dn * (1.0 / 255.0)), float3(0.0), float3(1.0));
    return half4(half3(col), 1.0);
}

// цвет кубов и пола: оттенок зависит от колонки (центр -> края), бегущей от центра цветовой волны и дрейфа палитры
float hueAt(float2 c, float gg, float hs) {
    float rr = length(c - float2(0.0, CZ0 + 7.0));
    return iA.w + 0.40 * (gg / 4.0) + 0.30 * sin(rr * 0.45 - iF * 1.1) + 0.10 * (hs - 0.5);
}

half4 main(float2 fc) {
    float3 tint = pal(iA.w + 0.35);
    float f = FOCAL * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    float3 d = normalize(float3(u, v * TCOS - TSIN, v * TSIN + TCOS));   // наклон камеры вниз
    float cyw = iCS.x;
    float syw = iCS.y;
    d = float3(d.x * cyw - d.z * syw, d.y, d.x * syw + d.z * cyw);
    if (d.y > -0.02) {
        return finish(BG, fc);
    }
    float3 ro = float3(0.0, CAMH + iC.y, iC.z);
    float3 bb = float3(BHX - BR, 0.5 * BHH - BR, BHX - BR);

    float tFloor = (0.0 - ro.y) / d.y;   // где луч встречает ровный пол (y = 0)
    float2 dxz = float2(abs(d.x) < 0.0001 ? 0.0001 : d.x, abs(d.z) < 0.0001 ? 0.0001 : d.z);
    float2 stp = sign(dxz);
    float2 tD = abs(float2(1.0, 1.0) / dxz);

    // коробка поля: луч идёт по клеткам только внутри неё, мимо поля это один дешёвый тест
    float3 dv = float3(dxz.x, d.y, dxz.y);
    float3 ta = (float3(CX0, 0.0, CZ0) - ro) / dv;
    float3 tb = (float3(CX0 + 10.0, YTOP, CZ0 + 14.0) - ro) / dv;
    float3 tmn = min(ta, tb);
    float3 tmx = max(ta, tb);
    float tIn = max(max(tmn.x, tmn.y), max(tmn.z, 0.0));
    float tEnd = min(min(min(tmx.x, tmx.y), tmx.z), tFloor);

    bool hit = false;
    float hitT = 0.0;
    float2 hc = float2(0.0);
    float hgt = 0.0;
    if (tIn < tEnd) {
        float3 ps = ro + d * (tIn + 0.0005);
        float2 cell = clamp(floor(ps.xz), float2(CX0, CZ0), float2(CX0 + 9.0, CZ0 + 13.0));
        float2 tM = ((cell + max(stp, float2(0.0))) - ro.xz) / dxz;
        float tEnter = tIn;
        for (int i = 0; i < 28; i++) {
            if (tEnter >= tEnd) {
                break;
            }
            float2 cw = cell + 0.5;
            float hg = min(REST + rise(cell) + lift(cw), YTOP - 0.1);
            float tExit = min(tM.x, tM.y);
            float tyTop = (hg - ro.y) / d.y;
            float t0 = max(tEnter, tyTop);
            float t1 = min(tExit, tEnd);
            float3 ctr = float3(cw.x, hg - 0.5 * BHH, cw.y);
            if (t0 < t1) {
                // луч проходит через объём ячейки: короткая трассировка скруглённого куба
                float t = t0;
                for (int k = 0; k < 10; k++) {
                    float dd = sdBox(ro + d * t - ctr, bb, BR);
                    if (dd < 0.003 + 0.0006 * t) {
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
            if (cell.x < CX0 || cell.x > CX0 + 9.0 || cell.y < CZ0 || cell.y > CZ0 + 13.0) {
                break;
            }
        }
    }

    float kAge = iK.x;
    float kPow = iK.y;
    float3 col = BG;
    if (hit) {
        float3 p = ro + d * hitT;
        float2 cc = hc + 0.5;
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
        float crest = clamp((hgt - REST) / 3.0, 0.0, 1.0);
        float hs = hash21(hc);
        float gg = abs(hc.x - CX0 - 4.5) - 0.5;
        float rr = length(cc - float2(0.0, CZ0 + 7.0));
        // удар баса: от центра по полю бежит светлое кольцо, и всё поле коротко вспыхивает
        float kr = exp(-sq2((rr - 10.0 * kAge) / 1.9)) * exp(-kAge * 1.6) * kPow;
        float kg = exp(-kAge * 7.0) * kPow;
        float hue = hueAt(cc, gg, hs) + 0.10 * crest + 0.12 * kr;
        float3 neon = pal(hue);
        float3 neonT = pal(hue + 0.10 * (lp.x - lp.z) / BHX);   // верх переливается по грани: цвет «перетекает» поперёк куба
        float ao = mix(0.30, 1.0, smoothstep(0.0, 0.90, p.y));   // тёмный контактный шов у пола: куб стоит на полу
        float tg = touchW(cc);                                   // кольца от касаний: кубы под ними ярче
        float pop = 1.4 * tg;

        // заливка цветом растёт с высотой: в покое корпус тёмно-индиговый, выехавший куб светится цветом палитры
        float fillK = smoothstep(0.05, 1.8, hgt - REST) * (0.80 + 0.20 * iA.z);
        fillK = min(fillK + 0.35 * tg + 0.50 * kr + 0.15 * kg, 1.0);
        float3 bodyDark = mix(float3(0.030, 0.038, 0.115), float3(0.062, 0.078, 0.175), 0.55 * hs + 0.45 * crest) + neon * 0.05;
        float3 body = mix(bodyDark, neon * 0.55 + bodyDark * 0.30, fillK);
        float3 L = normalize(float3(-0.40, 0.80, -0.45));
        float lit = clamp(0.5 + 0.5 * dot(n, L), 0.0, 1.0);
        col = (body * (0.55 + 1.55 * lit * lit) + float3(0.012, 0.022, 0.075) * (0.5 + 0.5 * n.y)) * ao;

        // верх светится как светодиод эквалайзера и в покое тихо переливается волной цвета; бока ярче у верха и гаснут к полу
        float vert = clamp(p.y / max(hgt, 0.05), 0.0, 1.0);
        float shimmer = 0.085 + 0.045 * sin(rr * 0.45 - iF * 1.1 + hs * 3.0);
        col += neonT * topM * (shimmer + 0.035 * crest + 0.45 * fillK);
        col += neon * (1.0 - topM) * fillK * (0.04 + 0.34 * vert * vert);

        // неоновая окантовка по скруглённым рёбрам и углам (qmd = второй по величине компонент q: ноль у ребра)
        float qmx = max(q.x, max(q.y, q.z));
        float qmn = min(q.x, min(q.y, q.z));
        float qmd = q.x + q.y + q.z - qmx - qmn;
        float edge = smoothstep(0.002, 0.17, qmd);
        float corner = smoothstep(-0.08, 0.025, qmn);
        float idle = 0.5 + 0.5 * sin(iF * 0.9 + hs * 6.2831);   // у каждого куба своё тихое «дыхание» окантовки
        float eb = (0.55 + 0.95 * crest + 0.55 * iA.z) * (0.70 + 0.30 * smoothstep(0.0, 0.7, n.y));
        eb *= 0.80 + 0.14 * idle + 0.06 * iA.y;
        eb = (min(eb, 1.45) + 0.60 * pop + 0.80 * kr) * (0.55 + 0.45 * ao);
        col += neon * eb * edge * edge;
        col += float3(0.90, 0.97, 1.0) * corner * (0.08 + 0.26 * crest + 0.12 * iA.z + 0.20 * pop + 0.30 * kr);
        col += neon * smoothstep(-0.125, 0.017, qmd) * 0.07 * (0.5 + crest);
        col += neon * tg * (0.16 + 0.40 * topM);
        col += neon * kr * (0.20 + 0.35 * topM);

        // окна на боковых гранях (видны, когда куб выехал): сетка привязана к миру, часть окон тихо мерцает
        float sideM = (1.0 - smoothstep(0.15, 0.55, abs(n.y))) * smoothstep(0.15, 0.90, p.y);
        if (sideM > 0.01) {
            float fu = abs(n.x) > abs(n.z) ? lp.z : lp.x;
            float2 wc = float2(fu * 4.8, p.y * 2.4);
            float2 wi = floor(wc);
            float2 wq = fract(wc) - 0.5;
            float wm = step(abs(wq.x), 0.30) * step(abs(wq.y), 0.34);
            float wr = hash21(wi + hc * 1.73 + floor(iF * 0.12 + hs * 7.0));
            col += mix(float3(1.0, 0.86, 0.58), neon, 0.45) * wm * step(0.58, wr) * sideM * (1.0 - edge) * 0.50;
        }
        col = mix(BG, col, exp(-hitT * 0.006));   // едва заметная дымка с расстоянием
    } else {
        // пол: клетки поля со светящимися швами (ярче под выехавшими кубами), тёмная плита с неоновой рамкой и еле видная сетка вокруг
        float3 pf = ro + d * tFloor;
        float2 rel = pf.xz - float2(0.0, CZ0 + 7.0);
        float2 dq = abs(rel) - float2(5.0, 7.0);
        float outside = length(max(dq, float2(0.0))) + min(max(dq.x, dq.y), 0.0);   // < 0 внутри поля
        float2 fcell = floor(pf.xz);
        float2 fl = fract(pf.xz) - 0.5;
        float seam = smoothstep(0.30, 0.50, max(abs(fl.x), abs(fl.y)));
        float inside = 1.0 - smoothstep(-0.04, 0.04, outside);
        float fj = clamp(rise(fcell) / MAXH, 0.0, 1.0);
        float fgg = clamp(abs(fcell.x - CX0 - 4.5) - 0.5, 0.0, 4.0);
        float3 fneon = pal(hueAt(fcell + 0.5, fgg, 0.5));
        float3 floorC = float3(0.010, 0.014, 0.040) + fneon * seam * inside * (0.10 + 0.60 * fj + 0.12 * iA.z);
        // плита и рамка вокруг поля
        float plate = 1.0 - smoothstep(0.55, 0.75, outside);
        floorC += float3(0.006, 0.009, 0.026) * plate * (1.0 - inside);
        float ang = atan(rel.y, rel.x);
        float3 rim = pal(iA.w + 0.5 + 0.35 * sin(iF * 0.7 + ang * 2.0));
        float frameLine = exp(-sq2((outside - 0.64) / 0.07));
        floorC += rim * frameLine * (0.55 + 0.45 * iA.z + 0.50 * kPow * exp(-kAge * 4.0));
        // слабое свечение вокруг и тусклая сетка за пределами плиты
        float away = max(outside, 0.0);
        floorC += tint * 0.07 * exp(-away * 0.35) * (1.0 - inside);
        floorC += tint * seam * 0.030 * exp(-away * 0.10) * (1.0 - plate);
        col = floorC;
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
    val bpk = FloatArray(MusicPulse.BAND_COUNT) { 1f }   // медленный «потолок» каждой полосы для подгонки усиления

    // «водопад»: уровни 5 групп колонок сейчас, кольцевой буфер их снимков и сглаженные высоты всех рядов (0..1)
    val grp = FloatArray(CB_GROUPS)
    val hist = FloatArray(CB_ROWS * CB_GROUPS)
    var histHead = 0
    var histAcc = 0f
    val cellH = FloatArray(CB_ROWS * CB_GROUPS)

    // удар баса: возраст последнего удара (большой — ударов нет) и его сила
    var bassAvg = 0f
    var kickAge = 99f
    var kickPow = 0f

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
 * Заставка «Неоновые кубики: арена»: поле 10 x 14 неоновых кубов на тёмной плите, целиком в кадре (вид сверху-сбоку).
 * Музыка ([MusicPulse]): колонки играют 5 групп полос зеркально от центра (басы в середине, высокие по краям), а ряды показывают «водопад»:
 * ближний ряд это музыка сейчас, каждый следующий на 0,075 с раньше. Удар баса пускает от центра светлое кольцо и вспышку по всему полю.
 * Каждые ~45 с меняется «настроение» (палитра), цвета непрерывно переливаются, камера чуть дышит.
 * Касание в любом месте пускает волну от пальца: кубы под кольцом выезжают и вспыхивают; одновременно живут до 3 волн (3 касания за ~3 с). Идёт бесконечно, пока пользователь сам не выйдет: кнопкой «Выход» или жестом «Назад».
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

    // ---- 8 полос: у каждой свой медленный «потолок», чтобы тихие верха были так же видны, как бас (усиление не больше 2x)
    val src = MusicPulse.bands
    for (i in 0 until MusicPulse.BAND_COUNT) {
        val v = src[i].coerceIn(0f, 1f)
        st.bpk[i] = max(CB_BAND_FLOOR, max(st.bpk[i] - dt * 0.04f, v))
        st.bn[i] = (v / st.bpk[i]).coerceIn(0f, 1f)
    }

    // ---- 10 колонок = 5 групп от центра к краям: центр берёт басы, края высокие (между полосами интерполяция)
    for (g in 0 until CB_GROUPS) {
        val pos = g * 7f / (CB_GROUPS - 1)
        val i0 = min(pos.toInt(), MusicPulse.BAND_COUNT - 2)
        val fr = pos - i0
        st.grp[g] = st.bn[i0] * (1f - fr) + st.bn[i0 + 1] * fr
    }

    // ---- «водопад»: каждые CB_HIST_DT секунд запоминаем снимок групп; ряд j показывает снимок давностью j шагов, ближний ряд (0) живой
    st.histAcc += dt
    while (st.histAcc >= CB_HIST_DT) {
        st.histAcc -= CB_HIST_DT
        st.histHead = (st.histHead + 1) % CB_ROWS
        System.arraycopy(st.grp, 0, st.hist, st.histHead * CB_GROUPS, CB_GROUPS)
    }
    for (j in 0 until CB_ROWS) {
        val base = if (j == 0) 0 else ((st.histHead - (j - 1) + CB_ROWS * 2) % CB_ROWS) * CB_GROUPS
        val from = if (j == 0) st.grp else st.hist
        for (g in 0 until CB_GROUPS) {
            val idx = j * CB_GROUPS + g
            val tgt = from[base + g]
            val cur = st.cellH[idx]
            val k = if (tgt > cur) CB_ROW_UP else CB_ROW_DOWN
            st.cellH[idx] = cur + (tgt - cur) * min(1f, dt * k)
        }
    }

    // ---- удар баса: резкий скачок самой низкой полосы над её медленным средним (не чаще раза в 0,28 с)
    val bass = st.bn[0]
    st.bassAvg += (bass - st.bassAvg) * min(1f, dt * 2.5f)
    st.kickAge = min(st.kickAge + dt, 99f)
    if (bass > st.bassAvg + 0.18f && bass > 0.45f && st.kickAge > 0.28f) {
        st.kickAge = 0f
        st.kickPow = ((bass - st.bassAvg) * 2f).coerceIn(0.5f, 1f)
    }

    // фаза мерцания звёзд копится, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * CB_TWINKLE * moodSpd) % CB_TAU
    st.hueT += dt * (0.05f + 0.10f * pulse)   // палитра перетекает быстрее, чем раньше, и ещё быстрее на громкой музыке
    val hd = (st.hueT * 0.9f) % 1f                // медленный дрейф цвета (в шейдере fract)

    // ---- камера: покачивание по курсу, «дыхание» по высоте и медленный дрейф вперёд-назад;
    // cos и sin поворота считаются здесь один раз за кадр и уходят в шейдер uniform'ом iCS
    st.sway = 0.012f * sin(ck * 0.12f) + 0.006f * sin(ck * 0.071f + 1f)   // поле целиком в кадре с узкими полями: покачивание совсем лёгкое
    st.camY = 0.35f * sin(ck * 0.09f)
    st.drift = 0.25f * sin(ck * 0.047f)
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
            st.wX[slot] = (rx * tt).coerceIn(-CB_FIELD_X, CB_FIELD_X)
            st.wZ[slot] = (st.drift + rz * tt).coerceIn(CB_FIELD_Z0, CB_FIELD_Z1)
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
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, breath, pulse, hd)
            sh.setFloatUniform("iC", st.sway, st.camY, st.drift)
            sh.setFloatUniform("iCS", cyw, syw)
            sh.setFloatUniform("iE0", st.wX[0], st.wZ[0], st.wAge[0])
            sh.setFloatUniform("iE1", st.wX[1], st.wZ[1], st.wAge[1])
            sh.setFloatUniform("iE2", st.wX[2], st.wZ[2], st.wAge[2])
            sh.setFloatUniform("iF", ck % 1000f)
            sh.setFloatUniform("iK", st.kickAge, st.kickPow, 0f, 0f)
            val ch = st.cellH
            for (r in 0 until CB_ROWS) {
                val o = r * CB_GROUPS
                sh.setFloatUniform(CB_HN[2 * r], ch[o], ch[o + 1], ch[o + 2], ch[o + 3])
                sh.setFloatUniform(CB_HN[2 * r + 1], ch[o + 4], 0f, 0f, 0f)
            }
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
