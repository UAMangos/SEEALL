package com.invisible.app.ui.screens

import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.components.HGradientCache
import com.invisible.app.ui.components.drawSplashLoadingBar
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Плазменный шар, нарисованный AGSL-шейдером (проект работает только на Android 13+).
 *
 * v5: шар считается как ОБЪЁМ, а не как узор на поверхности. Для каждого пикселя луч проходит сквозь шар (7 шагов в передней
 * и 7 в задней половине оболочки) через 3D-поле из трёх закручивающихся «листов»: у каждого острый ледяной край и широкий
 * синий шлейф. Яркие складки на силуэте, просвечивающий задний слой и тёмный центр получаются сами из длины пути луча.
 * Облако превращается в мелкую звёздную пыль (зерно ~2 px): ячейки зёрен лежат в координатах потока, поэтому плывут вместе
 * с листами; передний и задний слой дают зёрнам параллакс. Тонкая пылевая «кожа» на радиусе 1 даёт неровный дымчатый контур.
 * Акценты по-прежнему на своих местах: 5–6 часов бело-жёлтый пересвет, 4 часа малиновый, 10 часов красный, 11–12 часов ледяная
 * корона (звёздного блика на 12 часах нет); малиновая прожилка теперь окраска одного из листов вдоль диагонали (а не прямая линия).
 * Над верхней правой дугой (12–2 часа) полупрозрачный сине-голубой парус из пыли выходит за круг.
 * Альфа растворяется в 0 к радиусу 1,75, рамки clipRect не видно.
 * Если шейдер не собрался или упал при рисовании (экзотический драйвер), SplashScreen рисует прежний Canvas-вариант.
 *
 * v6 (свет): перегретые бело-голубые складки (узкое «горячее» ядро ребра листа + мягкая аура вокруг него), сплошной неровный
 * светящийся ободок по всему краю (включая верхнюю правую дугу), выступы пыли за кругом на левом краю подрезаны.
 *
 * v7: глубокий электрик-синий (#0044FF) в теле шлейфов, ледяной циан только узкой горящей линией на острых гребнях (HOT_K = 2),
 * тёмный центр без белёсого тумана. Привязка розового/красного к часам убрана: малиново-пурпурное (#FF00AA) и рубиновое (#FF2A4B)
 * течения дрейфуют в 3D-объёме (flows), окутывают шар дымкой с той же звёздной пылью, вспыхивают тёплым пересветом на складках и у края
 * и растворяются в синей плазме. Ободок слабее (RIM_K = 0.55), пушистый и неровный: светится там, где подходят складки и течения.
 * Верхний правый парус сильнее и выходит дальше (SAIL_K).
 *
 * v8: цветные течения стали уже и реже (синяя плазма снова главная), цвета смягчены до «пыльного неона»; пыль снаружи (парус, корона, искры)
 * считается функцией glitO без ровной решётки: ячейки повёрнуты, поле искажено, зёрна разбросаны.
 *
 * v9: течения мельче (доли шара, а не пол-шара), малиновый и рубин живут вдоль складок и у поверхности, а не сплошной заливкой объёма:
 * нет молочно-сиреневого тумана, тёмный центр держится при любой фазе. Вспышки ободка приглушены и ограничены (без белых «шипов» и пересвета).
 *
 * v10: резкие складки (узкий профиль листов, короткие шлейфы), S-кривая тона: глубокие чёрные просветы и чистый ледяной циан на гребнях;
 * малина и рубин только тонкими прожилками на рёбрах и у края; снаружи цветная пыль берётся по изогнутому углу и рвётся модуляцией
 * по расстоянию (нет радиальных клиньев); ободок широкий, мягкий, с разрывами; новый хэш и повёрнутая решётка зёрен (нет муара).
 *
 * v11: тело синей пыли ярче на ~20% при мягкой S-кривой (чёрный центр и просветы остаются); плавный неоновый перелив
 * циан -> электрик -> фиолет -> маджента вдоль гребней и ободка (neon, neonG, общая палитра в 3D, дрейф во времени);
 * пиксельный дизеринг точки выборки зёрен убирает остаток «тканевой» сетки; пересвет ограничен: белый только крошечным ядром.
 *
 * v12: снаружи шара нет ни одной отдельной точки: парус, корона и цветная дымка — только гладкие градиенты (функция glitO удалена);
 * внутри пыль в 3–4 раза мельче (ячейки около 1 px) и мягче: гладкий туман + тонкий шёлковый шум (silk) + редкие мелкие искры;
 * волны ярче и окрашены палитрой циан -> электрик -> фиолет -> маджента; ободок мягкий, без белого ядра и резких засветов.
 *
 * v13: тёмный прозрачный центр гарантирован радиальной маской (cmask: радиус ~1/3 шара, мягкая граница) при любой фазе потока;
 * глубокий сапфировый пол (почти чёрный -> сапфир -> электрик), яркость поднимается только на волнах и гребнях; стеклянная стенка:
 * тёмное кольцо под ободком и преломление у края (ленты загибаются вдоль сферы); «капроновая сетка» убрана (silk — гладкий шум,
 * зёрна редкие, ячейки ~2 px, решётка сильно искажена и не образует рядов); белые пересветы срезаны (мягкий потолок яркости с
 * сохранением цвета, HOT_K 1.8), тонкая круговая линия по краю расширена в мягкий ободок.
 *
 * v14: центр не «чёрная дыра»: маска тела 0.30, гребней 0.75, лёгкая синяя вуаль, палитра центра сдвинута к циану/электрику;
 * сдвиг точек луча (jit) — хаотичный хэш вместо interleaved gradient noise, независимый для переднего и заднего слоя
 * (убирает диагональную «тканевую» сетку).
 *
 * v15: многоцветная плазма: каждый из трёх листов красится своим потоком палитры (лайм #88FF00 -> зелёный #00FF88 -> циан -> голубой ->
 * сирень -> фиолет -> малина #FF007F -> рубин #FF1E42, функции spec и gField), листы вращаются вокруг разных осей с разной скоростью
 * и в разные стороны; тело волн (гладкая дымка) вдвое ярче, пыль — лишь напыление поверх; на гребнях и в точках пересечения листов
 * горячие белые вспышки (HOTW_K), потолок яркости убран; аура и ободок окрашены тем же спектром.
 * Ручки: HOT_K, AURA_K, RIM_K, WARM_K, SAIL_K, HOTW_K в начале шейдера.
 *
 * Все вычисления во float (время растёт без предела, хэши зёрен требуют точности). Без текстур; на uniform уходит 4 вызова за кадр.
 * Нагрузка регулируется числом шагов луча (константа 7 в layerMarch, в трёх местах: цикл, деление и dz): 5 шагов дешевле, 9 мягче.
 */
private const val BALL_SIZE = 0.43f   // радиус шара в долях ширины экрана (было 0.30; 0.43 -> диаметр ~86% ширины)
private const val PULSE_PERIOD_S = 3.6f
private const val PLASMA_FULL_S = 30f
private const val TWO_PI = (2.0 * PI).toFloat()

/** Должно совпадать с порогом `rawR > 1.75` в шейдере; к этому радиусу альфа шейдера уже затухла в 0. */
private const val CLIP_RADII = 1.75f

private const val AGSL = """
uniform float3 iCR;   // xy = центр шара в пикселях, z = радиус
uniform float4 iP;    // x = время (с), y = пульс, z = плазма (созревание), w = ритм музыки
uniform float3 iT;    // касание: xy = точка в единицах радиуса шара, z = сила 0..1
uniform float2 iRot;  // cos и sin медленного поворота шара вокруг вертикали
uniform float iBf;    // beatFlash из MusicPulse: вспышка реального удара 0..1 (быстрый подъём, спад ~150 мс); 0 = нет музыки

const float HOT_K = 1.8;    // яркость горящей линии на острых гребнях складок (0 = выкл.)
const float AURA_K = 0.30;  // мягкое свечение вокруг складок
const float RIM_K = 0.65;   // яркость широкого мягкого ободка
const float WARM_K = 1.0;   // сила малиновых и рубиновых течений (0 = выкл.)
const float SAIL_K = 1.0;   // сила верхнего правого паруса
const float HOTW_K = 1.3;   // горячие белые вспышки на гребнях и в точках пересечения потоков (0 = выкл.)

// v15: полный неоновый спектр без «грязи»: лайм -> зелёный -> циан -> голубой -> сирень -> фиолет -> малина -> рубин
const float3 sLime = float3(0.533, 1.0, 0.0);   // #88FF00
const float3 sGrn = float3(0.0, 1.0, 0.533);    // #00FF88
const float3 sCy = float3(0.0, 0.92, 1.0);      // ледяной циан
const float3 sBl = float3(0.10, 0.38, 1.0);     // яркий голубой / электрик
const float3 sLil = float3(0.72, 0.52, 1.0);    // нежный сиреневый
const float3 sVio = float3(0.48, 0.16, 0.95);   // глубокий фиолет
const float3 sMag = float3(1.0, 0.0, 0.50);     // малиновый #FF007F
const float3 sRub = float3(1.0, 0.12, 0.26);    // рубиново-красный #FF1E42

const float3 cHot = float3(0.04, 0.94, 1.0);    // насыщенный ледяной циан #00F0FF, без белого, только на гребнях
const float3 cEl = float3(0.10, 0.35, 1.0);     // электрик
const float3 cVi = float3(0.55, 0.22, 1.0);     // фиолет
const float3 cAura = float3(0.0, 0.28, 1.0);    // глубокая синяя аура складок
const float3 cMg = float3(0.92, 0.17, 0.76);    // пыльный неон: малиново-пурпурное течение (от #FF00AA, смягчено)
const float3 cRb = float3(0.95, 0.22, 0.36);    // пыльный неон: рубиново-красное течение (от #FF2A4B, смягчено)
const float3 cWarm = float3(1.0, 0.62, 0.50);   // тёплый пересвет
const float3 cB = float3(0.0, 0.267, 1.0);      // синий шлейф #0044FF
const float3 cC = float3(0.0, 0.898, 1.0);      // ледяной циан #00E5FF
const float3 cE = float3(0.0, 0.941, 1.0);      // ледяной край парусов #00F0FF
const float3 cP = float3(1.0, 0.165, 0.522);    // огненно-розовый
const float3 cO = float3(1.0, 0.420, 0.290);    // красно-оранжевый
const float3 cR = float3(1.0, 0.130, 0.220);    // красные искры
const float3 cCr = float3(0.95, 0.08, 0.38);    // малиновый
const float3 cM = float3(0.90, 0.16, 1.0);      // неоново-фиолетовый / маджента
const float3 cY = float3(1.0, 0.88, 0.45);      // бело-жёлтое ядро вспышки
const float3 cW = float3(1.0, 0.94, 0.92);      // белый центр вспышки
const float3 cWB = float3(0.72, 0.93, 1.0);     // бело-голубой

float hash13(float3 p3) {
    p3 = fract(p3 * float3(0.1031, 0.11369, 0.13787));
    p3 += dot(p3, p3.yzx + 19.19);
    return fract((p3.x + p3.y) * p3.z);
}

// «Звёздная пыль»: одна ячейка 3D-решётки = одно зерно со случайным смещением и своим мерцанием.
// n — точка в координатах потока (она плывёт вместе с парусами, поэтому зёрна плывут вместе с ними).
// dens 0..1 — доля ячеек, где зерно включено (плотность следует за плотностью облака).
float glit(float3 n, float sc, float dens, float t, float seed) {
    // решётка ячеек повёрнута относительно осей потока и слегка искажена, а зёрна разбросаны сильнее:
    // нет муара от совпадения ячеек с пикселями (диагональной штриховки)
    float3 q0 = n * sc + seed;
    float3 q = float3(dot(q0, float3(0.80, 0.36, -0.48)), dot(q0, float3(-0.30, 0.93, 0.21)), dot(q0, float3(0.52, 0.0, 0.85)));
    q += 0.85 * sin(q.yzx * 0.91 + float3(1.3, 2.9, 4.1)) + 0.40 * sin(q.zxy * 1.73 + float3(4.7, 0.6, 2.2));
    float3 c = floor(q);
    float3 f = fract(q) - 0.5;
    float on = step(hash13(c), dens);
    float3 j = (float3(hash13(c + float3(17.1, 5.3, 29.7)), hash13(c + float3(41.9, 23.7, 7.1)), hash13(c + float3(3.3, 53.1, 31.9))) - 0.5) * 0.64;
    float h2 = hash13(c + float3(61.7, 11.3, 37.9));
    float tw = 0.50 + 0.50 * sin(t * (1.2 + 3.2 * h2) + h2 * 60.0);
    return on * (1.0 - smoothstep(0.06, 0.34, length(f - j))) * (0.45 + 0.55 * tw);
}

// Мягкий шёлковый шум: хэш одной ячейки очень мелкой повёрнутой решётки (~1 px), ячейки лежат в координатах потока.
// Даёт тонкую живую фактуру тумана без отдельных крупных зёрен.
float silk(float3 n, float sc, float seed) {
    // v13: никакой пиксельной решётки — только плавная волновая модуляция в координатах потока
    float3 q = n * 7.0 + seed;
    return 0.5 + 0.25 * sin(q.x * 1.3 + q.y * 0.9 + sin(q.z * 1.7)) + 0.25 * sin(q.y * 1.9 - q.z * 1.1 + sin(q.x * 2.3));
}

// поворот 2D-вектора на угол a (нужен ribbonField: объявлен до него, AGSL не допускает вызов функции раньше её объявления)
float2 rot2(float2 v, float a) {
    float c = cos(a);
    float s = sin(a);
    return float2(c * v.x - s * v.y, s * v.x + c * v.y);
}

// Три поля «листов»: domain warping из двух октав. qo — искажённые координаты потока (в них живут зёрна).
float3 ribbonField(float3 n, float t, out float3 qo) {
    float3 q = n * 1.45;
    q += 0.55 * sin(q.yzx * 1.5 + float3(t * 0.31, -t * 0.27, t * 0.23));
    q += 0.26 * sin(q.zxy * 2.3 + float3(-t * 0.21, t * 0.25, -t * 0.19));
    qo = q;
    // v15: каждый лист закручивается вокруг своей оси со своей скоростью и в свою сторону — хаотичные перетекающие вихри
    float3 qa = q;
    float3 qb = q;
    float3 qc = q;
    float2 ra2 = rot2(q.xy, t * 0.10);
    float2 rb2 = rot2(q.yz, -t * 0.075);
    float2 rc2 = rot2(q.zx, t * 0.055);
    qa = float3(ra2.x, ra2.y, q.z);
    qb = float3(q.x, rb2.x, rb2.y);
    qc = float3(rc2.y, q.y, rc2.x);
    return float3(
        sin(qa.x * 1.6 + qa.y * 1.0 + qa.z * 0.7 + t * 0.14),
        sin(qb.y * 1.8 - qb.z * 1.2 + qb.x * 1.0 - t * 0.11 + 1.0),
        sin(qc.z * 1.7 + qc.x * 1.1 - qc.y * 0.8 + t * 0.09 + 2.2)
    );
}

// Лист: острый ледяной край у поверхности f = 0 и широкий шлейф, длинно растворяющийся при f > 0
float sailEdge(float f, float w) {
    float x = f / w;
    return exp(-x * x);
}
float sailTrail(float f, float k) {
    return smoothstep(-0.03, 0.05, f) * exp(-max(f, 0.0) * k);
}

// Два медленно дрейфующих 3D-течения: x = малиново-пурпурное, y = рубиновое (0..1). Точка x — в координатах шара (после rotY).
float2 flows(float3 x, float t) {
    float3 w = x * 1.9 + 0.50 * sin(x.yzx * 2.2 + float3(t * 0.07, -t * 0.06, t * 0.05));
    float a = 0.5 + 0.5 * sin(w.x * 1.9 + w.y * 1.2 - w.z * 0.8 + t * 0.08);
    float b = 0.5 + 0.5 * sin(w.y * 1.7 - w.x * 1.1 + w.z * 1.3 - t * 0.065 + 2.0);
    float fM = smoothstep(0.80, 0.99, a);
    float fR = smoothstep(0.86, 0.995, b) * (1.0 - 0.6 * fM);
    return float2(fM, fR) * WARM_K;
}

// Неоновый перелив: циан -> электрик -> фиолет -> маджента (g = 0..1). Без белого: гребни и ободок остаются цветными.
float3 neon(float g) {
    float3 a = mix(cE, cEl, smoothstep(0.0, 0.33, g));
    float3 b = mix(a, cVi, smoothstep(0.33, 0.66, g));
    return mix(b, cMg, smoothstep(0.66, 1.0, g));
}
// Положение на палитре: плавно меняется по шару и медленно дрейфует во времени (x — точка в координатах шара)
float neonG(float3 x, float t) {
    return 0.5 - 0.5 * cos(dot(x, float3(1.7, 1.1, 1.4)) + 0.9 * sin(dot(x, float3(-0.8, 1.5, 0.6)) + t * 0.11) + t * 0.09);
}

// Палитра по g = 0..1: соседние цвета переходят друг в друга по кругу оттенков, без серых смесей
float3 spec(float g) {
    float x = clamp(g, 0.0, 1.0) * 7.0;
    float3 c = mix(sLime, sGrn, smoothstep(0.0, 1.0, x));
    c = mix(c, sCy, smoothstep(1.0, 2.0, x));
    c = mix(c, sBl, smoothstep(2.0, 3.0, x));
    c = mix(c, sLil, smoothstep(3.0, 4.0, x));
    c = mix(c, sVio, smoothstep(4.0, 5.0, x));
    c = mix(c, sMag, smoothstep(5.0, 6.0, x));
    return mix(c, sRub, smoothstep(6.0, 7.0, x));
}
// Положение на палитре для одного из потоков (off — свой сдвиг и своя скорость у каждого потока):
// два разнонаправленных течения, из них плато цвета с быстрыми переходами — потоки читаются как отдельные цвета
float gField(float3 x, float t, float off) {
    float a = sin(dot(x, float3(1.3, 0.9, -1.1)) + 1.1 * sin(dot(x, float3(-0.7, 1.4, 0.8)) + t * 0.13 + off) + t * 0.11 + off * 1.7);
    float b = sin(dot(x, float3(-1.0, 1.2, 0.7)) + 0.9 * sin(dot(x, float3(1.2, -0.6, 1.3)) - t * 0.17 - off) - t * 0.09 + off * 0.9);
    return smoothstep(0.18, 0.82, 0.5 + 0.5 * (0.6 * a + 0.4 * b));
}

float3 rotY(float3 v) {
    return float3(v.x * iRot.x + v.z * iRot.y, v.y, -v.x * iRot.y + v.z * iRot.x);
}

// медленное «дыхание» яркости каждого из трёх листов
float3 shades(float3 x, float t) {
    return float3(
        0.55 + 0.45 * sin(x.x * 2.0 - x.z * 1.4 + t * 0.21),
        0.55 + 0.45 * sin(x.y * 2.0 + x.x * 1.4 - t * 0.19 + 1.7),
        0.55 + 0.45 * sin(x.z * 1.8 + x.y * 1.2 + t * 0.17 + 3.1));
}

// Один слой объёма (передняя или задняя половина шара): 7 шагов луча вглубь.
// Возвращает свет (цвет * плотность * длина шага); dens — накопленная плотность, qc — центр облака в координатах потока.
float3 layerMarch(float2 xy, float z0, float z1, float sgn, float jit, float t, float3 shd, float nmk,
                  out float dens, out float3 qc, out float3 hot, out float aura, out float whiteOut) {
    float3 acc = float3(0.0);
    float3 hotS = float3(0.0);
    float auraS = 0.0;
    float whS = 0.0;
    float3 qs = float3(0.0);
    float dsum = 0.0;
    float dz = abs(z1 - z0) / 7.0;
    for (int i = 0; i < 7; i++) {
        float z = mix(z0, z1, (float(i) + jit) / 7.0);
        float3 xv = float3(xy, z * sgn);
        float rho = length(xv);
        float3 q;
        float3 F = ribbonField(rotY(xv), t, q);

        float3 e = float3(sailEdge(F.x, 0.07), sailEdge(F.y, 0.07), sailEdge(F.z, 0.07)) * shd * float3(1.0, 1.0, 0.8);
        float3 tr = float3(sailTrail(F.x, 3.0), sailTrail(F.y, 3.0), sailTrail(F.z, 3.4)) * shd * float3(0.90, 0.78, 0.50);
        float eS = e.x + e.y + e.z;
        // горящая линия только на самых острых гребнях (e^3 * shade) и широкая аура вокруг него
        float3 e0 = float3(sailEdge(F.x, 0.07), sailEdge(F.y, 0.07), sailEdge(F.z, 0.07));
        float3 e3 = e0 * e0 * e0 * shd * float3(1.0, 1.0, 0.8);
        float3 eA = float3(sailEdge(F.x, 0.30), sailEdge(F.y, 0.30), sailEdge(F.z, 0.30)) * shd * float3(1.0, 1.0, 0.8);
        float tS = tr.x + tr.y + tr.z;

        // облако живёт в оболочке: тёмный центр, мягкое растворение за радиусом 1
        float env = smoothstep(0.16, 0.72, rho) * (1.0 - smoothstep(0.96, 1.06, rho));
        // тонкая пылевая «кожа» у поверхности шара: даёт контур за счёт длины пути вдоль края, неровная по яркости
        float sk = (rho - 0.985) / 0.045;
        float skin = exp(-sk * sk) * (0.01 * nmk + 0.40 * clamp(eS + tS * 0.5, 0.0, 1.5));

        // течения малиново-пурпурного и рубинового: дрейфуют в 3D-объёме, окутывают дымкой,
        // вспыхивают тёплым пересветом на складках и у края сферы, дальше растворяются в синей плазме
        float2 fl2 = flows(rotY(xv), t);
        float fW = fl2.x + fl2.y;
        float3 warmC = cMg * fl2.x + cRb * fl2.y;
        float e3S = e3.x + e3.y + e3.z;
        float ep = (rho - 0.985) / 0.07;
        float edgeP = exp(-ep * ep);

        float d = env * (eS * 1.6 + tS * 0.70 + 0.015 + fW * eS * 0.60) + skin * (1.0 + fW * 0.5);
        // тело шлейфов: глубокий электрик-синий #0044FF, циан только в коже у края
        // v15: у каждого из трёх листов свой цвет из полного спектра (свои течения палитры), гладкое светящееся тело + узкие гребни
        float3 xr = rotY(xv);
        float3 sx = spec(gField(xr, t, 0.0));
        float3 sy = spec(gField(xr, t, 2.1));
        float3 sz = spec(gField(xr, t, 4.3));
        float3 skinC = mix(mix(cB * 1.4, cC, 0.30), (sx + sy + sz) * 0.40, 0.60);
        float3 col = env * ((e.x * sx + e.y * sy + e.z * sz) * 3.4 + (tr.x * sx + tr.y * sy + tr.z * sz) * 1.25 + 0.03 * cB)
                   + skin * skinC;
        col += env * warmC * (4.2 * eS + 2.0 * edgeP) * 0.40
             + skin * warmC * 0.9
             + env * cWarm * (fW * (e3S * 3.0 + edgeP * 0.3));

        acc += col * dz;
        hotS += (sx * e3.x + sy * e3.y + sz * e3.z) * (env * dz);
        // горячие белые вспышки: на самых острых гребнях и особенно в точках пересечения двух листов
        whS += env * (1.8 * (e0.x * e0.y + e0.y * e0.z + e0.x * e0.z) + 0.35 * e3S) * dz;
        auraS += env * (eA.x + eA.y + eA.z) * dz;
        dsum += d * dz;
        qs += q * (d * dz);
    }
    dens = dsum;
    hot = hotS;
    aura = auraS;
    whiteOut = whS;
    qc = qs / max(dsum, 0.0001);
    return acc;
}

half4 main(float2 fc) {
    float2 p = (fc - iCR.xy) / iCR.z;
    float th = atan(p.y, p.x);
    float t = iP.x;
    float pu = iP.y;
    float dr = iP.w;
    float gain = 0.35 + 0.65 * iP.z;

    // почти круглый край: лёгкое дыхание радиуса (до ~1%) и пульс
    float edgeWave = 0.005 * sin(th * 3.0 + t * 0.40) + 0.003 * sin(th * 5.0 - t * 0.55 + 1.3) + 0.0015 * sin(th * 8.0 + t * 0.80 + 2.1)
        + 0.008 * pu;
    float rawR = length(p);
    float r = rawR / (1.0 + edgeWave);
    if (rawR > 1.75) {
        return half4(0.0);
    }

    // мягкая граница шара (несколько пикселей)
    float inside = 1.0 - smoothstep(1.0 - 3.0 / iCR.z, 1.0 + 4.0 / iCR.z, r);

    // ледяная корона на 11–12 ч и неровность края (ось y экрана вниз); розовое и красное больше не привязаны к часам
    float wtop = pow(0.5 + 0.5 * cos(th + 1.85), 5.0);
    float nm = 0.5 + 0.5 * sin(th * 5.0 + t * 0.45 + 1.7 * sin(th * 2.0 + t * 0.30));
    float fk = gain * (0.85 + 0.25 * dr + 0.20 * pu);

    // что происходит в объёме на самом краю: точка силуэта в координатах потока (с учётом вихря tw при rc = 1);
    // там считаем, подходит ли складка и есть ли малиновое/рубиновое течение — от этого зависит свет ободка снаружи и внутри
    float twE = 0.85 + 0.30 * sin(t * 0.19);
    // снаружи угол выборки изгибается с расстоянием от края, поэтому цветные клинья не радиальные, а кривые и неровные
    float roW = max(r - 1.0, 0.0);
    float thE = th + 0.55 * sin(roW * 6.0 + th * 3.0 + t * 0.12) * min(roW * 5.0, 1.0);
    float3 xE = rotY(float3(cos(thE + twE), sin(thE + twE), 0.0));
    float3 qE;
    float3 FE = ribbonField(xE, t, qE);
    float foldE = clamp(sailEdge(FE.x, 0.22) + sailEdge(FE.y, 0.22) + sailEdge(FE.z, 0.22), 0.0, 1.0);
    float2 flE = flows(xE, t);
    float warmE = clamp(flE.x + flE.y, 0.0, 1.0);
    float3 warmCol = (cMg * flE.x + cRb * flE.y) / max(flE.x + flE.y, 0.001);

    // ободок: пушистый и неровный — светится там, где подходят складки и цветные течения, между ними гаснет
    float nm2 = 0.5 + 0.5 * sin(th * 3.0 - t * 0.33 + 1.3 * sin(th * 2.0 + t * 0.21 + 0.7));
    float fz = 0.80 + 0.20 * sin(th * 41.0 + t * 1.7) * sin(th * 27.0 - t * 1.1);
    float gate = 0.20 + 0.80 * smoothstep(0.20, 0.60, 0.5 + 0.5 * sin(th * 4.0 + t * 0.21 + 1.5 * sin(th * 7.0 - t * 0.17)));
    float rimK = min(0.85, RIM_K * gate * (0.25 + 0.35 * nm2 + 1.00 * foldE + 0.90 * warmE) * (1.0 + 0.4 * wtop) * fz
        * (0.6 + 0.4 * iP.z) * (0.9 + 0.2 * pu + 0.15 * dr) * (1.0 + 0.45 * iBf));
    float3 rimCol = mix(spec(gField(xE, t, 0.0)), warmCol, warmE * 0.60) + cWarm * (warmE * foldE * 0.15);

    float3 bodyIn = float3(0.0);
    float3 mapped = float3(0.0);
    if (r < 1.12) {
        float2 pp = p / (1.0 + edgeWave);
        float rp = length(pp);

        // палец: поле мягко притягивается и закручивается вокруг точки касания
        float2 dT = pp - iT.xy;
        float g = exp(-dot(dT, dT) * 2.2) * iT.z;
        float ca = cos(g * 1.7);
        float sa = sin(g * 1.7);
        float2 ps = iT.xy + float2(ca * dT.x - sa * dT.y, sa * dT.x + ca * dT.y) * (1.0 - 0.30 * g);
        // вихрь: ближе к краю потоки закручиваются спиралью вокруг оси взгляда
        float rc = min(rp, 1.0);
        float tw = 0.85 * rc * rc + 0.30 * sin(t * 0.19);
        float ct = cos(tw);
        float st = sin(tw);
        ps = float2(ct * ps.x - st * ps.y, st * ps.x + ct * ps.y);
        // v13: стеклянная стенка — у края координаты потока слегка сжимаются и скручиваются (преломление), ленты изгибаются вдоль сферы
        float se = smoothstep(0.62, 1.0, rc);
        se = se * se;
        float ra = se * (0.34 + 0.10 * sin(th * 2.0 + t * 0.15));
        float cr = cos(ra);
        float sr = sin(ra);
        ps = float2(cr * ps.x - sr * ps.y, sr * ps.x + cr * ps.y) * (1.0 - 0.10 * se);

        // ОБЪЁМ: луч идёт сквозь шар; передняя и задняя половины оболочки считаются отдельно
        float zh = sqrt(max(1.2544 - rp * rp, 0.0));
        float z1 = sqrt(max(0.09 - rp * rp, 0.0));
        float zm = 0.5 * (z1 + zh);
        // v14: обычный хаотичный хэш вместо interleaved gradient noise (тот давал диагональное «плетение»); у слоёв независимый сдвиг
        float jit = hash13(float3(fc, 7.7));
        float jitB = hash13(float3(fc, 19.3));
        float3 shF = shades(rotY(float3(ps, zm)), t);
        float3 shB = shades(rotY(float3(ps, -zm)), t);

        float dF;
        float3 qF;
        float3 hF;
        float auF;
        float whF;
        float3 aF = layerMarch(ps, z1, zh, 1.0, jit, t, shF, nm, dF, qF, hF, auF, whF);
        float dB;
        float3 qB;
        float3 hB;
        float auB;
        float whB;
        float3 aB = layerMarch(ps, z1, zh, -1.0, jitB, t, shB, nm, dB, qB, hB, auB, whB);

        // ЗЁРНА: облако превращается в мелкую звёздную пыль; плотность зёрен следует за плотностью облака
        // пиксельный дизеринг: случайный сдвиг точки выборки на долю ячейки ломает совпадение решётки зёрен с сеткой пикселей
        float3 dth = (float3(hash13(float3(fc, 1.7)), hash13(float3(fc, 5.3)), hash13(float3(fc, 9.1))) - 0.5) * 0.12;
        float sF = glit(qF + dth / 190.0, 190.0, clamp(dF * 0.50, 0.0, 0.65), t, 0.0);
        float sB = glit(qB - dth / 190.0, 190.0, clamp(dB * 0.50, 0.0, 0.65), t * 1.1, 57.0);
        float nzF = silk(qF, 420.0, 0.0);
        float nzB = silk(qB, 420.0, 57.0);
        float3 colF = min(aF / max(dF, 0.001), float3(1.6));
        float3 colB = min(aB / max(dB, 0.001), float3(1.6));
        // тело волн вдвое ярче (гладкая светящаяся дымка), звёздная пыль — тонкое искрящееся напыление поверх
        float3 vol = (aF * (0.80 + 0.25 * nzF) + colF * (sF * 0.55)) + 0.70 * (aB * (0.80 + 0.25 * nzB) + colB * (sB * 0.55));
        // свет складок: гладкая горячая линия + искрящиеся зёрна на ней + мягкая аура вокруг
        // на удар (iBf): горящие линии гребней и аура вспыхивают, а белые «разряды» в точках пересечения листов бьют сильнее всего
        float3 volH = (HOT_K * (1.0 + 0.55 * iBf)) * (hF * (0.85 + 0.9 * sF) + 0.55 * hB * (0.85 + 0.9 * sB))
             + cAura * ((AURA_K * (1.0 + 1.2 * iBf)) * (auF * (0.55 + 0.5 * sF) + 0.55 * auB * (0.55 + 0.5 * sB)))
             + cW * ((HOTW_K * (1.0 + 2.4 * iBf)) * (whF * (0.80 + 0.6 * sF) + 0.55 * whB * (0.80 + 0.6 * sB)));
        // v14: радиальная маска смягчена: тело в центре ~30%, гребни ~75% (светящиеся циановые линии проходят через центр)
        float cmask = mix(0.35, 1.0, smoothstep(0.12, 0.60, rp));
        float cmaskH = mix(0.75, 1.0, smoothstep(0.10, 0.50, rp));
        vol = vol * cmask + volH * cmaskH;
        vol *= gain * (0.92 + 0.18 * pu + 0.20 * dr) * (1.0 + 0.30 * iBf);   // на удар вся плазма коротко ярче
        // пик яркости доходит до 1.0; пыль не выходит за круг (подрезаны «горбы» на левом краю)
        float clipOut = 1.0 - smoothstep(1.0, 1.045, r);
        float3 m0 = float3(1.0) - exp(-vol * 2.4);
        // белое остаётся только там, где вспышка реально сильная (гребни, пересечения потоков); общий серый налёт вычитаем
        float core = smoothstep(1.5, 3.4, max(vol.r, max(vol.g, vol.b)));
        m0 -= min(m0.r, min(m0.g, m0.b)) * (0.75 * (1.0 - core));
        mapped = mix(m0, m0 * m0 * (float3(3.0) - 2.0 * m0), 0.30) * clipOut;   // потолка яркости нет: плазма сияет
        // тёмное кольцо под ободком (затенение стекла у края)
        float rd = (r - 0.925) / 0.05;
        mapped *= 1.0 - 0.50 * exp(-rd * rd);   // очень мягкая S-кривая: светлее внутри, но глубина сохраняется

        // стекло: глубокий тёмный центр, мягкое свечение к краю
        float rr = min(r, 0.999);
        float zr = sqrt(1.0 - rr * rr);
        float omz = 1.0 - zr;
        float dpx = max((1.0 - r) * iCR.z, 0.0);
        float3 glass = float3(0.003, 0.010, 0.045) + cB * (0.04 * omz * omz);
        float rimSoft = exp(-dpx / 70.0);

        // цветные течения у края: дымка малиново-пурпурного и рубинового там, где течение подходит к поверхности,
        // тёплый пересвет — где оно встречает складку; всё плывёт вместе с шаром
        float hdrWide = exp(-dpx / 45.0);
        float hdrCore = exp(-dpx * dpx / 110.0);
        float hdrWhite = exp(-dpx * dpx / 30.0);
        float3 nS = rotY(float3(ps, sqrt(max(1.0 - min(dot(ps, ps), 0.998), 0.0))));
        float2 flS = flows(nS, t);
        float fWs = flS.x + flS.y;
        float3 warmS = cMg * flS.x + cRb * flS.y;
        float3 hdr = (warmS * (hdrWide * 0.55 + hdrCore * 0.50) + cWarm * (fWs * (hdrWhite * 0.55 + foldE * hdrCore * 0.90))) * fk;
        float fl = glit(nS, 220.0, clamp(fWs * exp(-dpx / 70.0) * 1.0, 0.0, 0.9), t * 1.5, 123.0);
        hdr += mix(cRb, cWarm, 0.40) * (fl * 1.1 * fk);

        float3 touchGlow = mix(cB, cC, 0.5 + 0.5 * sin(t * 1.4)) * (g * 0.30 * gain);
        float dnI = max(1.0 - r, 0.0) * 464.0;   // глубина от края в «пикселях» шара при радиусе 464
        float3 rimIn = rimCol * ((exp(-dnI * dnI / 300.0) * 0.28 + exp(-dnI / 16.0) * 0.40 + exp(-dnI / 50.0) * 0.22) * rimK);
        bodyIn = glass + cEl * (0.035 * (1.0 - smoothstep(0.0, 0.8, rp)) * gain * (0.7 + 0.3 * sin(t * 0.3 + rp * 4.0))) + hdr * 0.85 + cB * (rimSoft * 0.06 + omz * omz * omz * 0.12) + touchGlow + rimIn;
    }

    // снаружи: дымчатая корона из пыли, верхний правый парус, ледяная корона сверху и HDR-дымка снизу
    float3 outCol = float3(0.0);
    if (r > 0.96) {
        float ro = max(r - 1.0, 0.0);
        float coronaD = exp(-ro * 8.0) * (0.22 + 0.40 * nm) * (0.6 + 0.8 * foldE) * (0.65 + 0.35 * sin(th * 7.0 - ro * 11.0 + t * 0.2));

        // верхний правый парус: от 12 до 2 часов, выходит за круг широким полупрозрачным шлейфом из звёздной пыли
        float ang = th + 1.05;
        float wa = exp(-ang * ang / 0.34);
        float reach = 0.12 + 0.50 * wa * SAIL_K + 0.05 * sin(th * 6.0 + t * 0.35);
        float pd = wa * min(SAIL_K, 1.3) * (1.0 - smoothstep(reach * 0.30, reach, ro)) * smoothstep(0.0, 0.05, ro) * (0.75 + 0.25 * sin(ro * 11.0 + th * 4.0 - t * 0.50));
        float dd = clamp(max(pd, coronaD), 0.0, 1.0);
        float3 auraC = spec(0.5 + 0.5 * sin(th + t * 0.13 + 1.2 * sin(th * 2.0 - t * 0.09)));
        float3 plumeCol = mix(mix(cB, cC, 0.30 + 0.40 * pd), auraC, 0.65);
        plumeCol = mix(plumeCol, warmCol, warmE * 0.5 * (1.0 - wa) * exp(-ro * 8.0));
        // только гладкий воздушный градиент: ни одной отдельной точки снаружи шара
        float3 plume = mix(plumeCol, cWB, 0.10) * (dd * 0.45 * gain * (0.85 + 0.15 * sin(ro * 17.0 + th * 6.0 - t * 0.30)));

        // ровное голубое гало (размытое) и ледяная корона на 11–12 часах
        float3 halo = mix(mix(cB, cC, 0.35), auraC, 0.70) * (exp(-ro * 10.0) * 0.20 * gain) + cE * (exp(-ro * 14.0) * wtop * 0.50 * gain);

        // цветные течения снаружи: дымка и тёплый пересвет у края там, где течение выходит к поверхности, плюс искры
        // неровная модуляция по расстоянию и углу: пыль цвета рвётся на пряди и пятна
        float m2 = 0.35 + 0.65 * smoothstep(0.15, 0.85, 0.5 + 0.5 * sin(th * 9.0 - ro * 14.0 + t * 0.25 + 1.7 * sin(ro * 9.0 + th * 4.0 - t * 0.15)));
        float3 hdrOut = m2 * (warmCol * (exp(-ro * 9.0) * 0.45 + exp(-ro * 18.0) * 0.35) * warmE * (0.5 + 0.8 * foldE)
                + cWarm * (exp(-ro * 30.0) * warmE * foldE * 0.30)) * fk;

        float dnO = ro * 464.0;
        float3 rimOut = rimCol * ((exp(-dnO * dnO / 300.0) * 0.28 + exp(-dnO / 16.0) * 0.40 + exp(-dnO / 50.0) * 0.22) * rimK);
        outCol = plume + halo + hdrOut + rimOut;
    }

    float3 rgb = clamp(bodyIn * inside + mapped + outCol * (1.0 - inside) + (hash13(float3(fc, 3.1)) - 0.5) * (1.5 / 255.0), float3(0.0), float3(1.0));
    float3 spill = mapped + outCol * (1.0 - inside);
    float ga = clamp(max(spill.r, max(spill.g, spill.b)), 0.0, 1.0);
    float outA = clamp(inside + ga * (1.0 - inside), 0.0, 1.0);
    // плавное растворение: к радиусу 1,75 альфа ровно 0, границы квадрата и круга не видно
    float edgeFade = 1.0 - smoothstep(1.25, 1.75, rawR);
    edgeFade = edgeFade * edgeFade;
    return half4(rgb.r * edgeFade, rgb.g * edgeFade, rgb.b * edgeFade, outA * edgeFade);
}
"""

private val TRI = arrayOf(Color(0xFFFF5CDD), Color(0xFF9B5CFF), Color(0xFF3DD9FF))

private fun triColor(x: Float): Color {
    val v = (x - floor(x)) * 3f
    val i = v.toInt().coerceIn(0, 2)
    val f = v - i
    val sm = f * f * (3f - 2f * f)
    return lerp(TRI[i], TRI[(i + 1) % 3], sm)
}

/**
 * Обёртка над шейдером. [RuntimeShader] и [ShaderBrush] создаются один раз; каждый кадр обновляются только uniform.
 * [createOrNull] возвращает null, если шейдер не скомпилировался.
 */
class PlasmaBallHandle private constructor(
    private val brush: ShaderBrush,
    private val shader: RuntimeShader
) {
    /** true, если шейдер упал при рисовании: тогда SplashScreen переключается на Canvas-вариант. */
    var failed by mutableStateOf(false)
        private set

    fun draw(scope: DrawScope, t: Float, plasma: Float, pulse: Float, flame: Float, cx: Float, cy: Float,
             radius: Float, touchX: Float, touchY: Float, touchK: Float, beatFlash: Float = 0f) {
        if (failed) return
        try {
            shader.setFloatUniform("iCR", cx, cy, radius)
            shader.setFloatUniform("iP", t, pulse, plasma, flame)
            shader.setFloatUniform("iT", touchX, touchY, touchK)
            shader.setFloatUniform("iRot", cos(t * 0.11f), sin(t * 0.11f))
            shader.setFloatUniform("iBf", beatFlash)
            // дальше 1,75 радиуса шейдер всё равно возвращает прозрачность: не гоняем GPU по остальному экрану
            val reach = radius * CLIP_RADII
            with(scope) {
                clipRect(cx - reach, cy - reach, cx + reach, cy + reach) {
                    drawRect(brush = brush)
                }
            }
        } catch (_: Throwable) {
            failed = true
        }
    }

    companion object {
        fun createOrNull(): PlasmaBallHandle? = try {
            val sh = RuntimeShader(AGSL)
            PlasmaBallHandle(ShaderBrush(sh), sh)
        } catch (_: Throwable) {
            null
        }
    }
}

/** Сглаженный «ритм музыки» для языков пламени: 0..1, меняется плавно (без рывков). */
private class FlameState {
    var v = 0.3f
    var lastT = -1f
    // сглаженное касание: позиция в пикселях и сила 0..1
    var tx = 0f
    var ty = 0f
    var ta = 0f
}

/**
 * Экран шара на шейдере: сам шар + тонкая полоса загрузки внизу (в режиме заставки по бездействию полосы нет).
 * [time] читается только на этапе рисования, поэтому рекомпозиций каждый кадр нет.
 */
@Composable
fun PlasmaBallLayer(ball: PlasmaBallHandle, time: () -> Float, idle: Boolean, skipAfterS: Float, touch: FloatArray? = null) {
    val ctx = LocalContext.current
    val fs = remember { FlameState() }
    val barCache = remember { HGradientCache() }

    // на заставке по бездействию играет музыка главного экрана: подключаем анализатор и считаем пульс
    // (если разрешения на звук нет, пульс идёт ровным «дыханием»)
    if (idle) {
        LaunchedEffect(Unit) {
            var n = 0
            while (true) {
                if (n % 45 == 0) MusicPulse.tryAttach(ctx)
                MusicPulse.tick()
                n++
                withFrameNanos { }
            }
        }
    }

    Canvas(Modifier.fillMaxSize()) {
        val t = time()

        // ритм для огня: из музыки главного экрана (idle) или собственное дыхание шара (экран загрузки)
        val dtF = if (fs.lastT < 0f) 0f else (t - fs.lastT).coerceIn(0f, 0.1f)
        fs.lastT = t
        val drive = if (idle) {
            MusicPulse.pulse.floatValue
        } else {
            // экран загрузки бесшумный: шар дышит сам, без привязки к звуку
            0.25f + 0.15f * (0.5f - 0.5f * cos(t / PULSE_PERIOD_S * TWO_PI))
        }
        fs.v += (drive - fs.v) * (1f - exp(-dtF / 0.14f))

        // шар созревает до полной плазмы за 30 с; на заставке по бездействию сразу полный
        val lin = if (idle) 1f else (t / PLASMA_FULL_S).coerceIn(0f, 1f)
        val plasma = lin * lin * (3f - 2f * lin)
        // мягкий пульс: один вдох-выдох за 3,6 с
        val pulse = 0.5f - 0.5f * cos(t / PULSE_PERIOD_S * TWO_PI)
        val triT = t / 12f
        val core = triColor(triT + 0.05f)
        val shell = triColor(triT + 0.55f)
        val third = triColor(triT + 0.30f)

        val cx = size.width / 2f + size.width * 0.014f * sin(t * 0.50f)
        val cy = size.height * 0.40f + size.height * 0.011f * sin(t * 0.80f + 1f)
        val radius = min(size.width, size.height) * BALL_SIZE * (1f + 0.035f * pulse)

        // палец: сила плавно растёт и спадает, точка догоняет палец мягко (потоки притягиваются и закручиваются без рывков)
        var tkx = 0f
        var tky = 0f
        if (touch != null) {
            if (touch[2] > 0.5f) {
                if (fs.ta < 0.02f) { fs.tx = touch[0]; fs.ty = touch[1] }
                val kp = 1f - exp(-dtF / 0.07f)
                fs.tx += (touch[0] - fs.tx) * kp
                fs.ty += (touch[1] - fs.ty) * kp
            }
            fs.ta += ((if (touch[2] > 0.5f) 1f else 0f) - fs.ta) * (1f - exp(-dtF / (if (touch[2] > 0.5f) 0.15f else 0.45f)))
            if (fs.ta < 0.003f) fs.ta = 0f
            tkx = (fs.tx - cx) / radius
            tky = (fs.ty - cy) / radius
        }

        // вспышка удара из MusicPulse (только на заставке по бездействию, где играет музыка главного экрана)
        val bf = if (idle) MusicPulse.beatFlash.floatValue else 0f
        ball.draw(this, t, plasma, pulse, fs.v.coerceIn(0f, 1f), cx, cy, radius, tkx, tky, fs.ta, bf)

        if (idle) return@Canvas

        // --- полоса загрузки у низа экрана (рисование и кэш кисти в GraphicsKit.kt) ---
        drawSplashLoadingBar(barCache, t, skipAfterS, core, shell, cy, radius)
    }
}
