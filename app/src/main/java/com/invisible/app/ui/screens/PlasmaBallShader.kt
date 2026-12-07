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
import com.invisible.app.audio.AudioEngine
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
 * Эталон: зернистая «звёздная пыль». Вся плазма (паруса, контур, вспышки, внешний шлейф) наложена процедурным glitter-шумом
 * в сферических 3D-координатах, которые плывут вместе с потоками; плотность зёрен следует за яркостью потока.
 * Центр сферы глубоко тёмный, вокруг него 3 широких закручивающихся паруса: острый ледяной край #00F0FF и широкий синий шлейф #0044FF.
 * Контур дымчатый, неравномерный по яркости и толщине, с мягкой короной. Снизу на 5–6 часах локальный взрывной HDR-пересвет
 * (бело-жёлтое ядро, красные и малиновые искры, дымка вниз); внутри по диагонали неоново-фиолетовая прожилка к пересвету,
 * малиновый отблеск на 4 часах, красный на 10; сверху на 11–12 часах ледяная корона и звёздный блик на 12.
 * Над верхней правой дугой (12–2 часа) полупрозрачный сине-голубой парус из пыли выходит за круг.
 * Альфа растворяется в 0 к радиусу 1,9, рамки clipRect не видно.
 * Если шейдер не собрался или упал при рисовании (экзотический драйвер), SplashScreen рисует прежний Canvas-вариант.
 *
 * Цвет и яркость считаются в half (fp16), фазы синусов и хэши зёрен остаются во float (время растёт без предела).
 * Без текстур и циклов; на uniform уходит 4 вызова за кадр.
 */
private const val BALL_SIZE = 0.43f   // радиус шара в долях ширины экрана (было 0.30; 0.43 -> диаметр ~86% ширины)
private const val PULSE_PERIOD_S = 3.6f
private const val PLASMA_FULL_S = 30f
private const val TWO_PI = (2.0 * PI).toFloat()

/** Должно совпадать с порогом `r > 1.9` в шейдере; к этому радиусу альфа шейдера уже затухла в 0. */
private const val CLIP_RADII = 1.9f

private const val AGSL = """
uniform float3 iCR;   // xy = центр шара в пикселях, z = радиус
uniform float4 iP;    // x = время (с), y = пульс, z = плазма (созревание), w = ритм музыки
uniform float3 iT;    // касание: xy = точка в единицах радиуса шара, z = сила 0..1
uniform float2 iRot;  // cos и sin медленного поворота шара вокруг вертикали

float hash13(float3 p3) {
    p3 = fract(p3 * 0.1031);
    p3 += dot(p3, p3.zyx + 31.32);
    return fract((p3.x + p3.y) * p3.z);
}

// «Звёздная пыль»: одна ячейка 3D-решётки = одно зерно с случайным смещением и своим мерцанием.
// n — точка на сфере (или экранная точка), которая движется вместе с потоками, поэтому зёрна плывут вместе с плазмой.
// dens 0..1 — доля ячеек, где зерно включено (плотность следует за яркостью потока).
float glit(float3 n, float sc, float dens, float t, float seed) {
    float3 q = n * sc + seed;
    float3 c = floor(q);
    float3 f = fract(q) - 0.5;
    float on = step(hash13(c), dens);
    float3 j = (float3(hash13(c + 3.7), hash13(c + 8.3), hash13(c + 13.1)) - 0.5) * 0.30;
    float h2 = hash13(c + 21.9);
    float tw = 0.50 + 0.50 * sin(t * (1.2 + 3.2 * h2) + h2 * 60.0);
    return on * smoothstep(0.44, 0.10, length(f - j)) * (0.45 + 0.55 * tw);
}

// Три широких поля «парусов»: domain warping из двух октав (без мелкой третьей октавы, чтобы не рождалась паутина).
float3 ribbonField(float3 n, float t) {
    float3 q = n * 1.15;
    q += 0.55 * sin(q.yzx * 1.5 + float3(t * 0.31, -t * 0.27, t * 0.23));
    q += 0.26 * sin(q.zxy * 2.3 + float3(-t * 0.21, t * 0.25, -t * 0.19));
    return float3(
        sin(q.x * 1.6 + q.y * 1.0 + q.z * 0.7 + t * 0.14),
        sin(q.y * 1.8 - q.z * 1.2 + q.x * 1.0 - t * 0.11 + 1.0),
        sin(q.z * 1.7 + q.x * 1.1 - q.y * 0.8 + t * 0.09 + 2.2)
    );
}

// Парус: острый ледяной край у изолинии f = 0 и широкий шлейф, длинно растворяющийся при f > 0
float sailEdge(float f, float w) {
    float x = f / w;
    return exp(-x * x);
}
float sailTrail(float f, float k) {
    return smoothstep(-0.03, 0.05, f) * exp(-max(f, 0.0) * k);
}

half4 main(float2 fc) {
    float2 p = (fc - iCR.xy) / iCR.z;
    float th = atan(p.y, p.x);
    float t = iP.x;
    half pu = half(iP.y);
    half dr = half(iP.w);
    half gain = half(0.35 + 0.65 * iP.z);

    // почти круглый край: лёгкое дыхание радиуса (до ~1%) и пульс
    float edgeWave = 0.005 * sin(th * 3.0 + t * 0.40) + 0.003 * sin(th * 5.0 - t * 0.55 + 1.3) + 0.0015 * sin(th * 8.0 + t * 0.80 + 2.1)
        + 0.008 * iP.y;
    float rawR = length(p);
    float r = rawR / (1.0 + edgeWave);
    if (rawR > 1.9) {
        return half4(0.0);
    }

    half3 cB = half3(0.0, 0.267, 1.0);      // синий шлейф #0044FF
    half3 cC = half3(0.0, 0.898, 1.0);      // ледяной циан #00E5FF
    half3 cE = half3(0.0, 0.941, 1.0);      // ледяной край парусов #00F0FF
    half3 cP = half3(1.0, 0.165, 0.522);    // огненно-розовый
    half3 cO = half3(1.0, 0.420, 0.290);    // красно-оранжевый
    half3 cR = half3(1.0, 0.130, 0.220);    // красные искры
    half3 cCr = half3(0.95, 0.08, 0.38);    // малиновый
    half3 cM = half3(0.90, 0.16, 1.0);      // неоново-фиолетовый / маджента
    half3 cY = half3(1.0, 0.88, 0.45);      // бело-жёлтое ядро вспышки
    half3 cW = half3(1.0, 0.94, 0.92);      // белый центр вспышки
    half3 cWB = half3(0.72, 0.93, 1.0);     // бело-голубой

    // мягкая граница шара (несколько пикселей): контур дымчатый, без жёсткой кромки
    half inside = half(1.0 - smoothstep(1.0 - 3.0 / iCR.z, 1.0 + 4.0 / iCR.z, r));

    // угловые акценты (ось y экрана вниз): 5–6 ч — взрывной пересвет, 4 ч — малиновый отблеск, 10 ч — красный, 11–12 ч — ледяная корона
    float cb = 0.5 + 0.5 * cos(th - 1.30);
    float wb = pow(cb, 36.0);
    float wbw = pow(cb, 7.0);
    float w4 = pow(0.5 + 0.5 * cos(th - 0.52), 20.0);
    float w10 = pow(0.5 + 0.5 * cos(th - 3.67), 22.0) * 0.65;
    float wtop = pow(0.5 + 0.5 * cos(th + 1.85), 5.0);
    // неравномерность контура по яркости и толщине
    float nm = 0.5 + 0.5 * sin(th * 5.0 + t * 0.45 + 1.7 * sin(th * 2.0 + t * 0.30));
    float nm2 = 0.5 + 0.5 * sin(th * 9.0 - t * 0.60 + 2.0);
    float fk = float(gain) * (0.85 + 0.25 * float(dr) + 0.20 * float(pu));

    // звёздный блик на 12 часах: точка + короткие лучи
    float2 gd = p - float2(0.100, -0.995);
    float gl = exp(-dot(gd, gd) * 1800.0) * 1.6 + exp(-dot(gd, gd) * 160.0) * 0.35
        + exp(-abs(gd.y) * 70.0 - abs(gd.x) * 5.0) * 0.55 + exp(-abs(gd.x) * 90.0 - abs(gd.y) * 9.0) * 0.35;
    half3 glint = mix(cE, cW, half(0.65)) * half(gl * (0.80 + 0.20 * iP.y)) * gain;

    half3 body = half3(0.0);
    if (r < 1.03) {
        float rr = min(r, 0.999);
        float zr = sqrt(1.0 - rr * rr);
        half omz = half(1.0 - zr);

        // палец: поле мягко притягивается и закручивается вокруг точки касания
        float2 dT = p - iT.xy;
        float g = exp(-dot(dT, dT) * 2.2) * iT.z;
        float ca = cos(g * 1.7);
        float sa = sin(g * 1.7);
        float2 ps = iT.xy + float2(ca * dT.x - sa * dT.y, sa * dT.x + ca * dT.y) * (1.0 - 0.30 * g);
        float r2s = min(dot(ps, ps), 0.998);
        float zs = sqrt(1.0 - r2s);
        // вихрь: ближе к краю потоки закручиваются спиралью вокруг оси взгляда
        float tw = 0.85 * r * r + 0.30 * sin(t * 0.19);
        float ct = cos(tw);
        float st = sin(tw);
        ps = float2(ct * ps.x - st * ps.y, st * ps.x + ct * ps.y);
        float3 nf = float3(ps.x * iRot.x + zs * iRot.y, ps.y, -ps.x * iRot.y + zs * iRot.x);
        float3 nbk = float3(ps.x * iRot.x - zs * iRot.y, ps.y, -ps.x * iRot.y - zs * iRot.x);

        float3 F = ribbonField(nf, t);
        float3 Bk = ribbonField(nbk, t + 7.0);

        // ПАРУСА: 3 широких закручивающихся паруса; центр сферы остаётся глубоко тёмным
        float cm = 0.05 + 0.95 * smoothstep(0.16, 0.80, r);
        float shA = 0.55 + 0.45 * sin(nf.x * 2.0 - nf.z * 1.4 + t * 0.21);
        float shB = 0.55 + 0.45 * sin(nf.y * 2.0 + nf.x * 1.4 - t * 0.19 + 1.7);
        float shC = 0.55 + 0.45 * sin(nf.z * 1.8 + nf.y * 1.2 + t * 0.17 + 3.1);
        float E = (sailEdge(F.x, 0.05) * shA + sailEdge(F.y, 0.05) * shB + sailEdge(F.z, 0.05) * shC * 0.7) * cm;
        float T = (sailTrail(F.x, 2.3) * shA + sailTrail(F.y, 2.3) * shB * 0.85 + sailTrail(F.z, 2.6) * shC * 0.55) * cm;
        float S = clamp(T * 0.85 + E * 1.1, 0.0, 1.0);

        // ЗВЁЗДНАЯ ПЫЛЬ в 3D-координатах потока: плотнее у краёв парусов, тонкая россыпь и в тёмном центре
        float gF = glit(nf, 125.0, S * 0.90, t, 0.0);
        float gC = glit(nf, 66.0, S * 0.55, t * 0.8, 31.0);
        float gB = glit(nf, 125.0, 0.05, t * 1.3, 57.0);
        half dust = half(gF * 0.95 + gC * 1.25);
        half3 dustCol = mix(cB, cE, half(clamp(E * 1.3, 0.0, 1.0)));

        // неоново-фиолетовая прожилка по диагонали к нижнему пересвету
        float2 va = float2(-0.62, -0.30);
        float2 vd = float2(0.30, 0.90) - va;
        float vl = length(vd);
        float2 vdir = vd / vl;
        float al = dot(p - va, vdir) / vl;
        float off = dot(p - va, float2(-vdir.y, vdir.x)) - 0.08 * sin(al * 3.2 + 0.8 + t * 0.2);
        float vEnd = smoothstep(0.0, 0.2, al) * (1.0 - smoothstep(0.80, 1.0, al));
        float vein = exp(-off * off * 3000.0) * vEnd * (0.65 + 0.35 * sin(al * 16.0 - t * 1.6));
        float veinS = exp(-off * off * 160.0) * vEnd;
        float gV = glit(nf, 125.0, clamp(veinS * 1.5, 0.0, 1.0), t, 90.0);
        half3 veinCol = cM * half(vein * 0.90 + veinS * 0.20 + gV * 0.90) + cWB * half(vein * 0.25);

        half edgeW = half(0.65 + 0.80 * float(omz));    // у края слой ближе к лучу зрения: плотнее
        half3 front = cE * half(E * 0.60) + cB * half(T * 0.30) + dustCol * (dust * half(1.15)) + cB * half(gB * 0.45);
        half3 back = cB * half((sailTrail(Bk.x, 2.5) + 0.6 * sailTrail(Bk.y, 2.5)) * 0.10 + sailEdge(Bk.x, 0.06) * 0.10);
        half3 veils = (front * edgeW + back) * gain * half(0.92 + 0.18 * float(pu) + 0.20 * float(dr));
        half3 mapped = (half3(1.0) - exp(-veils * 1.5)) * 0.90;

        // стекло: глубокий тёмный центр, свечение только к краю
        half3 glass = half3(0.006, 0.018, 0.062) + cB * (0.09 * omz * omz);

        // ДЫМЧАТЫЙ КОНТУР: расфокусированный, неравномерный по толщине и яркости, с зернистой пылью
        float dpx = max((1.0 - r) * iCR.z, 0.0);
        half3 cRim = mix(half3(0.10, 0.60, 1.0), cC, half(0.5 + 0.5 * sin(th * 2.0 + t * 0.30)));
        half3 cRimX = mix(cRim, cE, half(wtop * 0.80));
        cRimX = mix(cRimX, cM, half(min(w4 * 0.75, 1.0)));
        cRimX = mix(cRimX, cCr, half(min(w10 * 0.60, 1.0)));
        float wv = 0.55 + 0.95 * nm;
        float br = 0.60 + 0.55 * nm2;
        half rimCore = half(exp(-dpx / (5.5 * wv)));
        half rimMid = half(exp(-dpx / (20.0 * wv)));
        half rimSoft = half(exp(-dpx / 70.0));
        float rgl = glit(nf, 125.0, clamp(float(rimMid) * 1.2, 0.0, 1.0), t, 70.0);
        half rk = 0.60 + 0.40 * gain;
        half3 rimBase = (mix(cRimX, cWB, half(0.35)) * (rimCore * half(0.80 * br)) + cRimX * (rimMid * half(0.42 * br))
            + cB * (rimSoft * half(0.28)) + mix(cRimX, cWB, half(0.5)) * half(rgl * 0.90 * float(rimMid))
            + cE * ((rimMid * half(0.55) + rimCore * half(0.35)) * half(wtop))) * rk * half(0.85 + 0.15 * float(pu));

        // нижний пересвет 5–6 ч: локальный взрыв — бело-жёлтое ядро, огненно-красные и малиновые искры
        half hdrWide = half(exp(-dpx / 45.0));
        half hdrCore = half(exp(-dpx * dpx / 110.0));
        half hdrWhite = half(exp(-dpx * dpx / 30.0));
        half3 hdr = (cCr * (hdrWide * half(0.55)) + cP * (hdrWide * half(0.25)) + cO * (hdrCore * half(1.2)) + cY * (hdrCore * half(0.9))
                + cW * (hdrWhite * half(2.0))) * half(wb * fk)
            + cCr * (hdrWide * half(0.35)) * half(wbw * 0.5 * fk)
            + cW * (rimCore * half(wbw * 0.5 * fk))
            + (cM * (hdrWide * half(0.70)) + cCr * (hdrWide * half(0.30))) * half(w4 * fk)
            + (cCr * (hdrWide * half(0.60)) + cO * (hdrCore * half(0.35))) * half(w10 * fk);
        float fl = glit(nf, 95.0, clamp(wbw * exp(-dpx / 70.0) * 1.4, 0.0, 1.0), t * 1.5, 123.0);
        hdr += mix(cR, cY, half(0.40)) * half(fl * 1.3 * fk);

        half3 rimLit = rimBase + hdr + veinCol * gain + cB * (omz * omz * omz * half(0.50)) + glint;

        half3 touchGlow = mix(cB, cC, half(0.5 + 0.5 * sin(t * 1.4))) * half(g * 0.30) * gain;

        half3 lit = glass + mapped + rimLit + touchGlow;
        body = clamp(lit, half3(0.0), half3(1.0));
    }

    // снаружи: дымчатая корона из пыли, верхний правый парус, ледяная корона сверху и HDR-дымка снизу
    half3 outCol = half3(0.0);
    if (r > 0.96) {
        float ro = max(r - 1.0, 0.0);
        float coronaD = exp(-ro * 9.0) * (0.35 + 0.50 * nm);

        // верхний правый парус: от 12 до 2 часов, выходит за круг широким полупрозрачным шлейфом из звёздной пыли
        float ang = th + 1.05;
        float wa = exp(-ang * ang / 0.26);
        float reach = 0.10 + 0.36 * wa + 0.05 * sin(th * 6.0 + t * 0.35);
        float pd = wa * smoothstep(reach, reach * 0.30, ro) * smoothstep(0.0, 0.05, ro) * (0.75 + 0.25 * sin(ro * 11.0 + th * 4.0 - t * 0.50));
        float dd = clamp(max(pd, coronaD), 0.0, 1.0);
        float gp = glit(float3(p + float2(0.03 * sin(t * 0.23), 0.03 * cos(t * 0.19)), 0.37), 105.0, dd * 0.85, t, 5.0);
        half3 plumeCol = mix(cB, cC, half(0.30 + 0.40 * pd));
        half3 plume = plumeCol * half(dd * 0.16) * gain + mix(plumeCol, cWB, half(0.25)) * half(gp * 1.1) * gain;

        // ровное голубое гало (размытое) и ледяная корона на 11–12 часах
        half3 halo = mix(cB, cC, half(0.6)) * half(exp(-ro * 12.0)) * half(0.22) * gain + cE * half(exp(-ro * 14.0) * wtop * 0.50) * gain;

        // нижний пересвет снаружи: ядро, дымка вниз и искры
        half3 hdrOut = (cCr * half(exp(-ro * 9.0)) * half(0.70) + cO * half(exp(-ro * 18.0)) * half(0.65) + cY * half(exp(-ro * 26.0)) * half(0.50)
                + cW * half(exp(-ro * 40.0)) * half(0.80)) * half(wb * fk)
            + (cCr * half(0.50) + cP * half(0.30)) * half(exp(-ro * 4.5) * wbw * 0.45 * fk)
            + (cM * half(exp(-ro * 12.0)) * half(0.60) + cCr * half(exp(-ro * 24.0)) * half(0.30)) * half(w4 * fk)
            + (cCr * half(exp(-ro * 12.0)) * half(0.50) + cO * half(exp(-ro * 24.0)) * half(0.30)) * half(w10 * fk);
        float fo = glit(float3(p + float2(0.02 * sin(t * 0.3), 0.02 * cos(t * 0.27)), 0.91), 95.0, clamp(wbw * exp(-ro * 5.0) * 1.2, 0.0, 1.0), t * 1.5, 7.0);
        hdrOut += mix(cR, cY, half(0.35)) * half(fo * 1.2 * fk);

        outCol = clamp(plume + halo + hdrOut + glint, half3(0.0), half3(1.0));
    }

    half3 outc = body * inside + outCol * (1.0 - inside);
    half ga = clamp(max(outCol.r, max(outCol.g, outCol.b)), 0.0, 1.0);
    half outA = clamp(inside + ga * (1.0 - inside), 0.0, 1.0);
    // плавное растворение: к радиусу 1,9 альфа ровно 0, границы квадрата и круга не видно
    half edgeFade = half(1.0 - smoothstep(1.0, 1.9, rawR));
    edgeFade = edgeFade * edgeFade;
    return half4(outc * edgeFade, outA * edgeFade);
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
            // дальше 1,7 радиуса шейдер всё равно возвращает прозрачность: не гоняем GPU по остальному экрану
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

private fun kick(phase: Float, center: Float, width: Float): Float {
    val d = (phase - center) / width
    return exp(-d * d)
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

        // ритм для огня: из музыки главного экрана (idle) или из долей музыки запуска (доля 0,6 с)
        val dtF = if (fs.lastT < 0f) 0f else (t - fs.lastT).coerceIn(0f, 0.1f)
        fs.lastT = t
        val drive = if (idle) {
            MusicPulse.pulse.floatValue
        } else if (AudioEngine.isMusicPlaying()) {
            val ph = (t / 0.6f) % 1f
            0.30f + 0.55f * kick(ph, 0.20f, 0.10f) + 0.20f * kick(ph, 0.70f, 0.08f)
        } else {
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
