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
 * Каждый пиксель считается на GPU: тёмно-синее стекло, светящееся везде (ярче к краю), внутри тонкие яркие нити электрик-синего и
 * циана с мягким свечением вокруг и бело-голубыми пересечениями (как в эталоне iStock), без широкого дыма и без зерна.
 * Ободок: тонкая яркая сине-белая линия по всей окружности. Снизу на 5–6 часах белое HDR-ядро, оранжевая зона и розово-красный край,
 * красные искры; слабые отблески на 10 и 4 часах. На 1–2 часах из ободка растёт одна прозрачная синяя лента с резкой кромкой.
 * Альфа растворяется в 0 к радиусу 1,9, рамки clipRect не видно.
 * Если шейдер не собрался или упал при рисовании (экзотический драйвер), SplashScreen рисует прежний Canvas-вариант.
 *
 * Цвет и яркость считаются в half (fp16), фазы синусов остаются во float (время растёт без предела, в half они бы дрожали).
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

// Два поля шёлковых лент. Domain warping из синусов: координата сначала изгибается тремя октавами волн, и только потом по ней
// считаются два широких плавных поля (для двух потоков).
float2 ribbonField(float3 n, float t) {
    float3 q = n * 1.30;
    q += 0.62 * sin(q.yzx * 1.7 + float3(t * 0.31, -t * 0.27, t * 0.23));
    q += 0.34 * sin(q.zxy * 2.6 + float3(-t * 0.21, t * 0.25, -t * 0.19));
    q += 0.14 * sin(q.yzx * 3.6 + float3(t * 0.17, t * 0.13, -t * 0.15));
    return float2(
        sin(q.x * 2.0 + q.y * 1.2 + q.z * 0.8 + t * 0.14),
        sin(q.y * 2.7 - q.z * 1.6 + q.x * 1.3 - t * 0.11)
    );
}

// Односторонняя лента: мягко нарастающий край у изолинии f = 0 и длинное растворение в прозрачность при f > 0
// (при f < 0 ленты нет: там тёмные «окна» космоса)
float silk(float f, float k) {
    return smoothstep(0.0, 0.16, f) * exp(-f * k);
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

    half3 cB = half3(0.0, 0.267, 1.0);     // электрик-синий #0044FF
    half3 cC = half3(0.0, 0.898, 1.0);     // ледяной циан #00E5FF
    half3 cP = half3(1.0, 0.165, 0.522);   // огненно-розовый #FF2A85
    half3 cO = half3(1.0, 0.420, 0.290);   // красно-оранжевый #FF6B4A
    half3 cR = half3(1.0, 0.130, 0.220);   // красный край вспышки и искр
    half3 cW = half3(1.0, 0.94, 0.92);     // белый центр вспышки
    half3 cWB = half3(0.72, 0.93, 1.0);    // бело-голубой: сердцевина ободка и пересечений нитей

    half inside = half(1.0 - smoothstep(1.0 - 1.5 / iCR.z, 1.0, r));

    // HDR-вспышка снизу, на 5–6 часах (угол th ≈ 1,35 рад, ось y экрана вниз); слабые красно-розовые отблески на 10 и 4 часах
    float wb = pow(0.5 + 0.5 * cos(th - 1.35), 5.0);
    float w10 = pow(0.5 + 0.5 * cos(th - 3.67), 18.0) * 0.70;
    float w4 = pow(0.5 + 0.5 * cos(th - 0.52), 18.0) * 0.55;
    half wBot = half(wb);
    half wSide = half(w10 + w4);
    half wAll = half(min(wb + w10 + w4, 1.0));
    float fk = float(gain) * (0.85 + 0.25 * float(dr) + 0.20 * float(pu));

    half3 body = half3(0.0);
    if (r < 1.02) {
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
        // вихрь: ближе к краю нити закручиваются спиралью вокруг оси взгляда
        float tw = 0.85 * r * r + 0.30 * sin(t * 0.19);
        float ct = cos(tw);
        float st = sin(tw);
        ps = float2(ct * ps.x - st * ps.y, st * ps.x + ct * ps.y);
        float3 nf = float3(ps.x * iRot.x + zs * iRot.y, ps.y, -ps.x * iRot.y + zs * iRot.x);
        float3 nbk = float3(ps.x * iRot.x - zs * iRot.y, ps.y, -ps.x * iRot.y - zs * iRot.x);

        float2 F = ribbonField(nf, t);
        float2 Bk = ribbonField(nbk, t + 7.0);

        // ТОНКИЕ ЯРКИЕ НИТИ (как в оригинале): острые жилы там, где sin(поле) пересекает ноль, плюс мягкое голубое свечение вокруг них
        float g1 = sin(F.x * 3.0 + 0.4);
        float g2 = sin(F.y * 3.0 - 0.3);
        float shim = 0.86 + 0.14 * sin(F.x * 19.0 + F.y * 13.0 + t * 1.9);   // очень мягкое мерцание света внутри нитей, без точек
        half sh1 = half(0.30 + 0.70 * (0.5 + 0.5 * sin(nf.x * 2.2 - nf.z * 1.5 + t * 0.21)));
        half sh2 = half(0.30 + 0.70 * (0.5 + 0.5 * sin(nf.y * 2.0 + nf.x * 1.4 - t * 0.19 + 1.7)));
        half l1 = half(exp(-g1 * g1 * 260.0) * shim) * sh1;
        half l2 = half(exp(-g2 * g2 * 260.0) * shim) * sh2;
        half h1 = half(exp(-g1 * g1 * 22.0)) * sh1;
        half h2 = half(exp(-g2 * g2 * 22.0)) * sh2;
        // объёмная дымка: мягкий свет рядом с нитями, тёмные «окна» остаются, но не чёрные
        half haze = half(smoothstep(-0.2, 0.9, F.x) * 0.50 + smoothstep(-0.2, 0.9, F.y) * 0.40);
        // задняя стенка шара: те же нити, но слабее
        float bg1 = sin(Bk.x * 3.0 + 0.4);
        float bg2 = sin(Bk.y * 3.0 - 0.3);
        half bl = half(exp(-bg1 * bg1 * 200.0) + exp(-bg2 * bg2 * 200.0));

        half edgeW = half(0.65 + 0.80 * float(omz));    // у края слой ближе к лучу зрения: нити плотнее
        half3 front = cC * (l1 * 0.95 + l2 * 0.85) + cB * (h1 * 0.30 + h2 * 0.26) + cB * (haze * 0.12) + cWB * (l1 * l2 * 0.9);
        half3 back = mix(cB, cC, half(0.3)) * bl * 0.20;
        half3 veils = (front * edgeW + back) * gain * half(0.92 + 0.18 * float(pu) + 0.20 * float(dr));
        half3 mapped = (half3(1.0) - exp(-veils * 1.5)) * 0.90;

        // стекло с объёмом: тёмно-синее, но светится везде, ярче у края (рассеяние света внутри)
        half3 glass = half3(0.012, 0.034, 0.105) + cB * (0.10 * omz * omz);

        // ободок: тонкая яркая сине-белая линия по всей окружности + мягкий слой внутри; снизу HDR-пересвет
        float dpx = (1.0 - r) * iCR.z;
        half3 cRim = mix(half3(0.10, 0.60, 1.0), cC, half(0.5 + 0.5 * sin(th * 2.0 + t * 0.30)));
        half3 cRimX = mix(cRim, cP, wAll * 0.75);
        half rimCore = half(exp(-dpx / 2.6));
        half rimMid = half(exp(-dpx / 14.0));
        half rimSoft = half(exp(-dpx / 50.0));
        half rk = 0.60 + 0.40 * gain;
        half3 rimBase = (mix(cRimX, cWB, half(0.45)) * (rimCore * 1.25) + cRimX * (rimMid * 0.50) + cB * (rimSoft * 0.26)) * rk * half(0.85 + 0.15 * float(pu));

        // нижняя вспышка: белое ядро, оранжевая зона, розово-красный край
        half hdrWide = half(exp(-dpx / 55.0));
        half hdrCore = half(exp(-dpx * dpx / 160.0));
        half hdrWhite = half(exp(-dpx * dpx / 42.0));
        half3 hdr = (cP * (hdrWide * 0.85) + cR * (hdrWide * 0.35) + cO * (hdrCore * 1.6) + cW * (hdrWhite * 2.1 + hdrCore * 0.5)) * wBot * half(fk)
            + (cR * (hdrWide * 0.60) + cO * (hdrCore * 0.50)) * wSide * half(fk);

        half3 rimLit = rimBase + hdr + cB * (omz * omz * omz * 0.50);

        // тонкие красные искры внизу внутри шара (два набора, чуть шире, чем раньше)
        float s1 = sin(nf.x * 9.0 + nf.y * 5.0 + t * 0.4);
        float s2 = sin(nf.x * 14.0 - nf.y * 8.0 - t * 0.33 + 1.7);
        float sy = smoothstep(0.15, 0.80, p.y) * (1.0 - smoothstep(0.88, 1.0, r));
        half spark = half((exp(-s1 * s1 * 90.0) + 0.7 * exp(-s2 * s2 * 110.0)) * sy);
        rimLit += mix(cR, cO, half(0.35)) * spark * 0.60 * gain;

        half3 touchGlow = mix(cB, cC, half(0.5 + 0.5 * sin(t * 1.4))) * half(g * 0.30) * gain;

        half3 lit = glass + mapped + rimLit + touchGlow;
        body = clamp(lit, half3(0.0), half3(1.0));
    }

    // снаружи: циановое гало, ОДНА прозрачная синяя лента, растущая из ободка на 1–2 часах, и HDR-свечение внизу
    half3 outCol = half3(0.0);
    if (r > 0.98) {
        float ro = max(r - 1.0, 0.0);
        // центр ленты по углу: уходит от ободка и медленно изгибается наружу
        float thc = -0.90 + 0.80 * ro + 0.12 * sin(t * 0.30 + ro * 2.5);
        float d = th - thc;
        float wid = 0.06 + 0.26 * exp(-ro * 1.6);      // широкая у корня, сужается к концу
        float ac = d / wid;
        float ac2 = ac * ac;
        float lbody = exp(-ac2 * ac2);                  // плоская середина и резкий край ленты
        float ae = abs(ac) - 0.92;
        float edgeLine = exp(-ae * ae * 70.0) * lbody;  // тонкая яркая кромка
        float along = exp(-ro * 2.4);                   // растворяется в прозрачность вдали от шара
        float flow = 0.70 + 0.30 * sin(ro * 8.0 - t * 0.8 + ac * 1.5);   // мягкое течение света вдоль ленты
        half pl = half(along * (0.50 * lbody * flow + 0.60 * edgeLine));
        half3 plume = mix(cC, cB, half(smoothstep(0.0, 0.5, ro))) * pl * 1.35 * gain;
        // корень ленты: плотное свечение прямо из ободка, чтобы не было разрыва
        plume += mix(cC, cB, half(0.3)) * half(exp(-ro * 22.0) * exp(-(d / 0.38) * (d / 0.38))) * 0.70 * gain;

        // ровное голубое гало контура (затухает задолго до края области)
        half3 halo = mix(cB, cC, half(0.6)) * half(exp(-ro * 12.0)) * 0.34 * gain;

        // розово-красное / оранжевое / белое свечение за контуром снизу и слабое на 10 и 4 часах
        half3 hdrOut = (cP * half(exp(-ro * 9.0)) * 0.85 + cO * half(exp(-ro * 18.0)) * 0.65 + cW * half(exp(-ro * 40.0)) * 0.80) * wBot * half(fk)
            + (cR * half(exp(-ro * 12.0)) * 0.50 + cO * half(exp(-ro * 24.0)) * 0.30) * wSide * half(fk);
        outCol = plume + halo + hdrOut;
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
