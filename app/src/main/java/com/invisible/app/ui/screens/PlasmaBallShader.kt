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
 * Каждый пиксель считается на GPU: глубокое тёмное стекло #02050E, внутри только два широких гладких полупрозрачных потока
 * (электрик-синий #0044FF и ледяной циан #00E5FF), пересекающих центр; по бокам тёмные «окна» космоса, без розового внутри,
 * без мелкой сетки и зерна. Ободок Френеля голубо-циановый, радиус слегка «дышит». Огненно-розовый #FF2A85, красно-оранжевый
 * #FF6B4A и белый HDR-пересвет сидят снизу на 5–6 часах, слабые красно-розовые отблески на 10 и 4 часах. Вверху справа
 * (1–2 часа) уходит вытянутый полупрозрачный синий шлейф плазмы. Альфа растворяется в 0 к радиусу 1,9, рамки clipRect не видно.
 * Если шейдер не собрался или упал при рисовании (экзотический драйвер), SplashScreen рисует прежний Canvas-вариант.
 *
 * Цвет и яркость считаются в half (fp16), фазы синусов остаются во float (время растёт без предела, в half они бы дрожали).
 * Без текстур и циклов; на uniform уходит 4 вызова за кадр.
 */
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

// Расстояние до оси широкой вуали: наклонная плоскость на единичной сфере, изогнутая двумя медленными волнами.
// Вуаль = гауссов пояс вокруг d = 0: очень гладкая, без изломов и мелких деталей.
float bandD(float3 n, float t, float ang, float off, float ph) {
    float ca = cos(ang);
    float sa = sin(ang);
    float d = n.y * ca - n.x * sa + off;
    d += 0.24 * sin(n.x * 2.1 + n.z * 1.6 + t * 0.23 + ph);
    d += 0.09 * sin(n.y * 3.3 - n.z * 2.0 - t * 0.17 + ph * 1.7);
    return d;
}

half4 main(float2 fc) {
    float2 p = (fc - iCR.xy) / iCR.z;
    float th = atan(p.y, p.x);
    float t = iP.x;
    half pu = half(iP.y);
    half dr = half(iP.w);
    half gain = half(0.35 + 0.65 * iP.z);

    // живой неровный край: радиус «дышит» по углу тремя медленными волнами (до ~3,5%) и вместе с пульсом
    float edgeWave = 0.018 * sin(th * 3.0 + t * 0.40) + 0.012 * sin(th * 5.0 - t * 0.55 + 1.3) + 0.007 * sin(th * 8.0 + t * 0.80 + 2.1)
        + 0.010 * iP.y;
    float rawR = length(p);
    float r = rawR / (1.0 + edgeWave);
    if (rawR > 1.9) {
        return half4(0.0);
    }

    half3 cB = half3(0.0, 0.267, 1.0);     // электрик-синий #0044FF
    half3 cC = half3(0.0, 0.898, 1.0);     // ледяной циан #00E5FF
    half3 cP = half3(1.0, 0.165, 0.522);   // огненно-розовый #FF2A85
    half3 cO = half3(1.0, 0.420, 0.290);   // красно-оранжевый #FF6B4A
    half3 cW = half3(1.0, 0.94, 0.92);     // белый центр вспышки

    half inside = half(1.0 - smoothstep(1.0 - 1.5 / iCR.z, 1.0, r));

    // HDR-вспышка строго снизу, на 5–6 часах (угол th ≈ 1,35 рад, ось y экрана вниз); слабые красно-розовые отблески на 10 и 4 часах
    float wb = pow(0.5 + 0.5 * cos(th - 1.35), 7.0);
    float w10 = pow(0.5 + 0.5 * cos(th - 3.67), 22.0) * 0.42;
    float w4 = pow(0.5 + 0.5 * cos(th - 0.52), 22.0) * 0.32;
    half wBot = half(wb);
    half wSide = half(w10 + w4);
    half wAll = half(min(wb + w10 + w4, 1.0));
    float fk = float(gain) * (0.85 + 0.25 * float(dr) + 0.20 * float(pu));

    half3 body = half3(0.0);
    if (r < 1.02) {
        float rr = min(r, 0.999);
        float zr = sqrt(1.0 - rr * rr);
        half omz = half(1.0 - zr);

        // палец: потоки мягко притягиваются и закручиваются вокруг точки касания
        float2 dT = p - iT.xy;
        float g = exp(-dot(dT, dT) * 2.2) * iT.z;
        float ca = cos(g * 1.7);
        float sa = sin(g * 1.7);
        float2 ps = iT.xy + float2(ca * dT.x - sa * dT.y, sa * dT.x + ca * dT.y) * (1.0 - 0.30 * g);
        float r2s = min(dot(ps, ps), 0.998);
        float zs = sqrt(1.0 - r2s);
        float3 nf = float3(ps.x * iRot.x + zs * iRot.y, ps.y, -ps.x * iRot.y + zs * iRot.x);
        float3 nbk = float3(ps.x * iRot.x - zs * iRot.y, ps.y, -ps.x * iRot.y - zs * iRot.x);

        // ДВА широких потока (синий и циан), пересекающих центр; по бокам остаются тёмные «окна» космоса
        float d1 = bandD(nf, t, 0.55 + 0.18 * sin(t * 0.13), 0.04, 0.0);
        float d2 = bandD(nf, t, -0.75 + 0.18 * sin(t * 0.11 + 1.0), -0.06, 2.4);
        half v1 = half(exp(-d1 * d1 * 5.0));
        half v2 = half(exp(-d2 * d2 * 5.0));
        // дальняя стенка объёма: те же два потока, но тусклее и в другой фазе (глубина)
        float e1 = bandD(nbk, t + 5.0, 0.55 + 0.18 * sin(t * 0.13), 0.04, 0.0);
        float e2 = bandD(nbk, t + 5.0, -0.75 + 0.18 * sin(t * 0.11 + 1.0), -0.06, 2.4);
        half b1 = half(exp(-e1 * e1 * 5.0));
        half b2 = half(exp(-e2 * e2 * 5.0));

        // шёлковый перелив яркости вдоль потоков (очень плавный, без мелких деталей)
        half sh1 = half(0.62 + 0.38 * sin(nf.x * 2.2 - nf.z * 1.5 + t * 0.21));
        half sh2 = half(0.62 + 0.38 * sin(nf.y * 2.0 + nf.x * 1.4 - t * 0.19 + 1.7));
        half edgeW = half(0.65 + 0.70 * float(omz));    // у края слой ближе к лучу зрения: вуали плотнее

        // центр потока светлее: края глубокий синий, ось ледяной циан; поток 1 тянется к синему, поток 2 к циану
        half3 col1 = mix(cB, cC, v1 * v1 * 0.85);
        half3 col2 = mix(mix(cB, cC, half(0.45)), cC, v2 * v2 * 0.6);
        half3 front = col1 * (v1 * sh1) * 1.05 + col2 * (v2 * sh2) * 0.95;
        half3 back = mix(cB, cC, half(0.25)) * (b1 * 0.55 + b2 * 0.45) * 0.30;
        half3 veils = (front * edgeW + back) * gain * half(0.92 + 0.18 * float(pu) + 0.20 * float(dr));
        // мягкое насыщение вместо пересвета: прозрачная вуаль, потолок 0,86
        half3 mapped = (half3(1.0) - exp(-veils * 1.5)) * 0.86;

        // глубокое тёмное стекло #02050E и лёгкий синий объём у края
        half3 glass = half3(0.008, 0.020, 0.055) + cB * (0.06 * omz * omz);

        // ободок Френеля: яркий голубо-циановый, снизу HDR-пересвет (розовый #FF2A85 + красно-оранжевый #FF6B4A + белый центр)
        float dpx = (1.0 - r) * iCR.z;
        half3 cRim = mix(half3(0.0, 0.635, 1.0), cC, half(0.5 + 0.5 * sin(th * 2.0 + t * 0.30)));
        half rim = half(exp(-dpx / 16.0)) * 0.24 + half(exp(-dpx / 3.0)) * 0.62;
        half hdrWide = half(exp(-dpx / 38.0));
        half hdrCore = half(exp(-dpx * dpx / 70.0));
        half hdrWhite = half(exp(-dpx * dpx / 16.0));
        half3 rimLit = mix(cRim, cP, wAll * 0.85) * rim * half(0.80 + 0.20 * float(pu)) * gain
            + (cP * (hdrWide * 1.30) + cO * (hdrCore * 1.15) + cW * (hdrWhite * 1.5 + hdrCore * 0.30)) * wBot * half(fk)
            + (cP * hdrWide * 0.55 + cO * hdrCore * 0.45) * wSide * half(fk)
            + cB * (omz * omz * omz * 0.50);

        half3 touchGlow = mix(cB, cC, half(0.5 + 0.5 * sin(t * 1.4))) * half(g * 0.30) * gain;

        half3 lit = glass + mapped + rimLit + touchGlow;
        body = clamp(lit, half3(0.0), half3(1.0));
    }

    // снаружи: циановое гало, вытянутый синий шлейф плазмы вверху справа (1–2 часа) и HDR-свечение внизу
    half3 outCol = half3(0.0);
    if (r > 0.98) {
        float ro = max(r - 1.0, 0.0);
        // шлейф изгибается наружу: угол смещается с расстоянием от края
        float lobeAng = th + 0.80 + 1.10 * ro + 0.16 * sin(t * 0.30 + ro * 3.0);
        float lobe = pow(0.5 + 0.5 * cos(lobeAng), 6.0);
        float hgt = 0.05 + 0.50 * lobe * (0.70 + 0.35 * float(dr));
        float fall = exp(-ro / hgt);
        float swirl = 0.5 + 0.5 * sin(ro * 7.0 - th * 2.0 + t * 0.45);
        half wisp = half(fall * lobe * (0.45 + 0.55 * swirl));
        half wk = half(smoothstep(0.0, 1.0, ro / (hgt * 2.2)));
        half3 plume = mix(cC, cB, wk) * wisp * 0.80 * gain;

        // ровное голубое гало контура (затухает задолго до края области)
        half3 halo = mix(cB, cC, half(0.5)) * half(exp(-ro * 13.0)) * 0.30 * gain;

        // огненно-розовое / красно-оранжевое / белое свечение за контуром снизу и слабое на 10 и 4 часах
        half3 hdrOut = (cP * half(exp(-ro * 9.0)) * 0.85 + cO * half(exp(-ro * 18.0)) * 0.55 + cW * half(exp(-ro * 40.0)) * 0.70) * wBot * half(fk)
            + (cP * half(exp(-ro * 12.0)) * 0.50 + cO * half(exp(-ro * 24.0)) * 0.30) * wSide * half(fk);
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
        val radius = min(size.width, size.height) * 0.30f * (1f + 0.035f * pulse)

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
