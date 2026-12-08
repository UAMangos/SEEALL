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
 * Ручки яркости: HOT_K, AURA_K, RIM_K в начале шейдера.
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

const float HOT_K = 5.0;    // яркость перегретых складок (0 = выкл.)
const float AURA_K = 1.0;   // мягкое свечение вокруг складок
const float RIM_K = 1.0;    // яркость сплошного ободка по краю шара

const float3 cHot = float3(0.80, 0.97, 1.0);    // бело-голубой «перегрев» складок
const float3 cAura = float3(0.05, 0.50, 1.0);   // голубая аура складок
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
    p3 = fract(p3 * 0.1031);
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}

// «Звёздная пыль»: одна ячейка 3D-решётки = одно зерно со случайным смещением и своим мерцанием.
// n — точка в координатах потока (она плывёт вместе с парусами, поэтому зёрна плывут вместе с ними).
// dens 0..1 — доля ячеек, где зерно включено (плотность следует за плотностью облака).
float glit(float3 n, float sc, float dens, float t, float seed) {
    float3 q = n * sc + seed;
    float3 c = floor(q);
    float3 f = fract(q) - 0.5;
    float on = step(hash13(c), dens);
    float3 j = (float3(hash13(c + 3.7), hash13(c + 8.3), hash13(c + 13.1)) - 0.5) * 0.30;
    float h2 = hash13(c + 21.9);
    float tw = 0.50 + 0.50 * sin(t * (1.2 + 3.2 * h2) + h2 * 60.0);
    return on * (1.0 - smoothstep(0.10, 0.44, length(f - j))) * (0.45 + 0.55 * tw);
}

// Три поля «листов»: domain warping из двух октав. qo — искажённые координаты потока (в них живут зёрна).
float3 ribbonField(float3 n, float t, out float3 qo) {
    float3 q = n * 1.45;
    q += 0.55 * sin(q.yzx * 1.5 + float3(t * 0.31, -t * 0.27, t * 0.23));
    q += 0.26 * sin(q.zxy * 2.3 + float3(-t * 0.21, t * 0.25, -t * 0.19));
    qo = q;
    return float3(
        sin(q.x * 1.6 + q.y * 1.0 + q.z * 0.7 + t * 0.14),
        sin(q.y * 1.8 - q.z * 1.2 + q.x * 1.0 - t * 0.11 + 1.0),
        sin(q.z * 1.7 + q.x * 1.1 - q.y * 0.8 + t * 0.09 + 2.2)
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
                  out float dens, out float3 qc, out float hot, out float aura) {
    float3 acc = float3(0.0);
    float hotS = 0.0;
    float auraS = 0.0;
    float3 qs = float3(0.0);
    float dsum = 0.0;
    float dz = abs(z1 - z0) / 7.0;
    float3 H6 = float3(0.27, 0.96, 0.25);   // 5–6 часов: бело-жёлтый пересвет
    float3 H4 = float3(0.86, 0.51, 0.35);          // 4 часа: малиновый/фиолетовый отблеск
    float3 H10 = float3(-0.86, -0.51, 0.30);       // 10 часов: красный
    for (int i = 0; i < 7; i++) {
        float z = mix(z0, z1, (float(i) + jit) / 7.0);
        float3 xv = float3(xy, z * sgn);
        float rho = length(xv);
        float3 q;
        float3 F = ribbonField(rotY(xv), t, q);

        float3 e = float3(sailEdge(F.x, 0.10), sailEdge(F.y, 0.10), sailEdge(F.z, 0.10)) * shd * float3(1.0, 1.0, 0.8);
        float3 tr = float3(sailTrail(F.x, 2.3), sailTrail(F.y, 2.3), sailTrail(F.z, 2.6)) * shd * float3(1.0, 0.85, 0.55);
        float eS = e.x + e.y + e.z;
        // перегретое ядро ребра (e^3 * shade: уже и ярче основного края) и широкая аура вокруг него
        float3 e0 = float3(sailEdge(F.x, 0.10), sailEdge(F.y, 0.10), sailEdge(F.z, 0.10));
        float3 e3 = e0 * e0 * e0 * shd * float3(1.0, 1.0, 0.8);
        float3 eA = float3(sailEdge(F.x, 0.30), sailEdge(F.y, 0.30), sailEdge(F.z, 0.30)) * shd * float3(1.0, 1.0, 0.8);
        float tS = tr.x + tr.y + tr.z;

        // облако живёт в оболочке: тёмный центр, мягкое растворение за радиусом 1
        float env = smoothstep(0.30, 0.85, rho) * (1.0 - smoothstep(0.96, 1.06, rho));
        // тонкая пылевая «кожа» у поверхности шара: даёт контур за счёт длины пути вдоль края, неровная по яркости
        float sk = (rho - 0.985) / 0.045;
        float skin = exp(-sk * sk) * (0.05 * nmk + 0.50 * clamp(eS + tS * 0.5, 0.0, 1.5));

        // малиновая прожилка: один из листов окрашивается в маджента вдоль диагонали
        float2 vr = xy - float2(-0.62, -0.30);
        float al = dot(vr, float2(0.608, 0.794)) / 1.512;
        float off = dot(vr, float2(-0.794, 0.608));
        float mag = smoothstep(0.05, 0.70, al) * exp(-off * off * 4.0);

        float3 dir = xv / max(rho, 0.001);
        float h6 = exp((dot(dir, H6) - 1.0) * 14.0);
        float h4 = exp((dot(dir, H4) / 1.06 - 1.0) * 36.0);
        float h10 = exp((dot(dir, H10) - 1.0) * 28.0) * 0.65;

        float d = env * (eS * 1.6 + tS * 0.70 + 0.035) + skin;
        float3 col = env * ((e.x + e.y) * mix(cB * 1.5, cE, 0.50) * 2.6 + e.z * mix(mix(cB * 1.5, cE, 0.50), cM, mag) * 2.6 + tS * 0.70 * cB + 0.035 * cB)
                   + skin * mix(cC, cWB, 0.30);
        col += (skin + env * eS * 1.6) * (cO * (h6 * 0.9) + cY * (h6 * h6 * 1.2) + cW * (h6 * h6 * h6 * h6 * 1.5) + cCr * (h6 * 0.5)
                   + cM * (h4 * 0.45) + cCr * (h4 * 0.1 + h10 * 0.6));

        acc += col * dz;
        hotS += env * (e3.x + e3.y + e3.z) * dz;
        auraS += env * (eA.x + eA.y + eA.z) * dz;
        dsum += d * dz;
        qs += q * (d * dz);
    }
    dens = dsum;
    hot = hotS;
    aura = auraS;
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

    // угловые акценты (ось y экрана вниз): 5–6 ч — взрывной пересвет, 4 ч — малиновый отблеск, 10 ч — красный, 11–12 ч — ледяная корона
    float cb = 0.5 + 0.5 * cos(th - 1.30);
    float wb = pow(cb, 36.0);
    float wbw = pow(cb, 7.0);
    float w4 = pow(0.5 + 0.5 * cos(th - 0.52), 20.0);
    float w10 = pow(0.5 + 0.5 * cos(th - 3.67), 22.0) * 0.65;
    float wtop = pow(0.5 + 0.5 * cos(th + 1.85), 5.0);
    float nm = 0.5 + 0.5 * sin(th * 5.0 + t * 0.45 + 1.7 * sin(th * 2.0 + t * 0.30));
    float fk = gain * (0.85 + 0.25 * dr + 0.20 * pu);

    // сплошной светящийся ободок по всему краю: неровный по яркости, ярче сверху, холоднее справа к фиолетовому, у 5–6 ч уступает пересвету
    float nm2 = 0.5 + 0.5 * sin(th * 3.0 - t * 0.33 + 1.3 * sin(th * 2.0 + t * 0.21 + 0.7));
    float rimK = RIM_K * (0.55 + 0.45 * nm2) * (1.0 + 0.5 * wtop) * (1.0 - 0.7 * wb) * (0.6 + 0.4 * iP.z) * (0.9 + 0.2 * pu + 0.15 * dr);
    float3 rimCol = mix(mix(cC, cWB, 0.55), cM, 0.35 * (0.5 + 0.5 * cos(th - 0.2)));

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

        // ОБЪЁМ: луч идёт сквозь шар; передняя и задняя половины оболочки считаются отдельно
        float zh = sqrt(max(1.2544 - rp * rp, 0.0));
        float z1 = sqrt(max(0.09 - rp * rp, 0.0));
        float zm = 0.5 * (z1 + zh);
        float jit = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715))));
        float3 shF = shades(rotY(float3(ps, zm)), t);
        float3 shB = shades(rotY(float3(ps, -zm)), t);

        float dF;
        float3 qF;
        float hF;
        float auF;
        float3 aF = layerMarch(ps, z1, zh, 1.0, jit, t, shF, nm, dF, qF, hF, auF);
        float dB;
        float3 qB;
        float hB;
        float auB;
        float3 aB = layerMarch(ps, z1, zh, -1.0, fract(jit + 0.41), t, shB, nm, dB, qB, hB, auB);

        // ЗЁРНА: облако превращается в мелкую звёздную пыль; плотность зёрен следует за плотностью облака
        float sF = glit(qF, 150.0, clamp(dF * 1.2, 0.0, 0.97), t, 0.0);
        float sB = glit(qB, 150.0, clamp(dB * 1.2, 0.0, 0.97), t * 1.1, 57.0);
        float3 colF = min(aF / max(dF, 0.001), float3(1.6));
        float3 colB = min(aB / max(dB, 0.001), float3(1.6));
        float3 vol = (aF * 0.30 + colF * (sF * 1.35)) + 0.75 * (aB * 0.30 + colB * (sB * 1.35));
        // свет складок: гладкая горячая линия + искрящиеся зёрна на ней + мягкая аура вокруг
        vol += cHot * (HOT_K * (hF * (0.55 + 1.3 * sF) + 0.55 * hB * (0.55 + 1.3 * sB)))
             + cAura * (AURA_K * (auF * (0.35 + 0.8 * sF) + 0.55 * auB * (0.35 + 0.8 * sB)));
        vol *= gain * (0.92 + 0.18 * pu + 0.20 * dr);
        // пик яркости доходит до 1.0; пыль не выходит за круг (подрезаны «горбы» на левом краю)
        float clipOut = 1.0 - smoothstep(1.0, 1.045, r);
        mapped = (float3(1.0) - exp(-vol * 1.9)) * clipOut;

        // стекло: глубокий тёмный центр, мягкое свечение к краю
        float rr = min(r, 0.999);
        float zr = sqrt(1.0 - rr * rr);
        float omz = 1.0 - zr;
        float dpx = max((1.0 - r) * iCR.z, 0.0);
        float3 glass = float3(0.006, 0.018, 0.062) + cB * (0.04 * omz * omz);
        float rimSoft = exp(-dpx / 70.0);

        // нижний пересвет 5–6 ч: локальный взрыв — бело-жёлтое ядро, огненно-красные и малиновые искры
        float hdrWide = exp(-dpx / 45.0);
        float hdrCore = exp(-dpx * dpx / 110.0);
        float hdrWhite = exp(-dpx * dpx / 30.0);
        float3 hdr = (cCr * (hdrWide * 0.55) + cP * (hdrWide * 0.25) + cO * (hdrCore * 1.2) + cY * (hdrCore * 0.9)
                + cW * (hdrWhite * 2.0)) * (wb * fk)
            + cCr * (hdrWide * 0.35) * (wbw * 0.5 * fk)
            + (cM * (hdrWide * 0.70) + cCr * (hdrWide * 0.30)) * (w4 * fk)
            + (cCr * (hdrWide * 0.60) + cO * (hdrCore * 0.35)) * (w10 * fk);
        float3 nS = rotY(float3(ps, sqrt(max(1.0 - min(dot(ps, ps), 0.998), 0.0))));
        float fl = glit(nS, 170.0, clamp(wbw * exp(-dpx / 70.0) * 1.4, 0.0, 1.0), t * 1.5, 123.0);
        hdr += mix(cR, cY, 0.40) * (fl * 1.3 * fk);

        float3 touchGlow = mix(cB, cC, 0.5 + 0.5 * sin(t * 1.4)) * (g * 0.30 * gain);
        float dnI = max(1.0 - r, 0.0) * 464.0;   // глубина от края в «пикселях» шара при радиусе 464
        float3 rimIn = rimCol * ((exp(-dnI * dnI / 11.5) * 1.25 + exp(-dnI / 26.0) * 0.22) * rimK);
        bodyIn = glass + hdr * 0.85 + cB * (rimSoft * 0.10 + omz * omz * omz * 0.18) + touchGlow + rimIn;
    }

    // снаружи: дымчатая корона из пыли, верхний правый парус, ледяная корона сверху и HDR-дымка снизу
    float3 outCol = float3(0.0);
    if (r > 0.96) {
        float ro = max(r - 1.0, 0.0);
        float coronaD = exp(-ro * 10.0) * (0.15 + 0.30 * nm);

        // верхний правый парус: от 12 до 2 часов, выходит за круг широким полупрозрачным шлейфом из звёздной пыли
        float ang = th + 1.05;
        float wa = exp(-ang * ang / 0.26);
        float reach = 0.10 + 0.36 * wa + 0.05 * sin(th * 6.0 + t * 0.35);
        float pd = wa * (1.0 - smoothstep(reach * 0.30, reach, ro)) * smoothstep(0.0, 0.05, ro) * (0.75 + 0.25 * sin(ro * 11.0 + th * 4.0 - t * 0.50));
        float dd = clamp(max(pd, coronaD), 0.0, 1.0);
        float gp = glit(float3(p + float2(0.03 * sin(t * 0.23), 0.03 * cos(t * 0.19)), 0.37), 190.0, dd * 0.85, t, 5.0);
        float3 plumeCol = mix(cB, cC, 0.30 + 0.40 * pd);
        float3 plume = plumeCol * (dd * 0.14 * gain) + mix(plumeCol, cWB, 0.25) * (gp * 0.8 * gain);

        // ровное голубое гало (размытое) и ледяная корона на 11–12 часах
        float3 halo = mix(cB, cC, 0.6) * (exp(-ro * 12.0) * 0.18 * gain) + cE * (exp(-ro * 14.0) * wtop * 0.50 * gain);

        // нижний пересвет снаружи: ядро, дымка вниз и искры
        float3 hdrOut = (cCr * (exp(-ro * 9.0) * 0.70) + cO * (exp(-ro * 18.0) * 0.65) + cY * (exp(-ro * 26.0) * 0.50)
                + cW * (exp(-ro * 40.0) * 0.80)) * (wb * fk)
            + (cCr * 0.50 + cP * 0.30) * (exp(-ro * 4.5) * wbw * 0.45 * fk)
            + (cM * (exp(-ro * 12.0) * 0.60) + cCr * (exp(-ro * 24.0) * 0.30)) * (w4 * fk)
            + (cCr * (exp(-ro * 12.0) * 0.50) + cO * (exp(-ro * 24.0) * 0.30)) * (w10 * fk);
        float fo = glit(float3(p + float2(0.02 * sin(t * 0.3), 0.02 * cos(t * 0.27)), 0.91), 170.0, clamp(wbw * exp(-ro * 5.0) * 1.2, 0.0, 1.0), t * 1.5, 7.0);
        hdrOut += mix(cR, cY, 0.35) * (fo * 1.2 * fk);

        float dnO = ro * 464.0;
        float3 rimOut = rimCol * ((exp(-dnO * dnO / 11.5) * 1.25 + exp(-dnO / 26.0) * 0.22) * rimK);
        outCol = plume + halo + hdrOut + rimOut;
    }

    float3 rgb = clamp(bodyIn * inside + mapped + outCol * (1.0 - inside), float3(0.0), float3(1.0));
    float3 spill = mapped + outCol * (1.0 - inside);
    float ga = clamp(max(spill.r, max(spill.g, spill.b)), 0.0, 1.0);
    float outA = clamp(inside + ga * (1.0 - inside), 0.0, 1.0);
    // плавное растворение: к радиусу 1,75 альфа ровно 0, границы квадрата и круга не видно
    float edgeFade = 1.0 - smoothstep(1.0, 1.75, rawR);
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
             radius: Float, touchX: Float, touchY: Float, touchK: Float) {
        if (failed) return
        try {
            shader.setFloatUniform("iCR", cx, cy, radius)
            shader.setFloatUniform("iP", t, pulse, plasma, flame)
            shader.setFloatUniform("iT", touchX, touchY, touchK)
            shader.setFloatUniform("iRot", cos(t * 0.11f), sin(t * 0.11f))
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

        ball.draw(this, t, plasma, pulse, fs.v.coerceIn(0f, 1f), cx, cy, radius, tkx, tky, fs.ta)

        if (idle) return@Canvas

        // --- полоса загрузки у низа экрана (рисование и кэш кисти в GraphicsKit.kt) ---
        drawSplashLoadingBar(barCache, t, skipAfterS, core, shell, cy, radius)
    }
}
