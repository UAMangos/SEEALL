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
 * Шейдер считает каждый пиксель на GPU: глубокое тёмное стекло #02050E, внутри широкие шёлковые вуали из
 * трёхслойного domain warping (электрик-синий #0066FF и ледяной циан #00F3FF, внизу слева розово-пурпурный #FF1E8A)
 * с мелкой искрящейся зернистостью. По ободку Френеля идёт розово-бело-голубая HDR-вспышка, сверху и снизу контура
 * мягкими полупрозрачными выбросами уходит плазма (никаких тонких «ниточек» и полосатых лучей).
 * Выбросы мягко дышат в такт музыки (сглаженный пульс, без рывков), сам шар пульсирует медленно (3,6 с).
 * Если шейдер не собрался или упал при рисовании (экзотический драйвер), SplashScreen рисует прежний Canvas-вариант.
 *
 * Оптимизация под Adreno 618 (Mi 11 Lite): цвет и яркость считаются в half (fp16), фазы синусов остаются во float
 * (время растёт без предела, в half они бы дрожали), atan считается один раз, поля вуалей — только синусы
 * (без текстур и циклов), шейдер рисуется только в квадрате 1,7 радиуса вокруг шара (clipRect),
 * на uniform уходит 4 вызова за кадр.
 */
private const val PULSE_PERIOD_S = 3.6f
private const val PLASMA_FULL_S = 30f
private const val TWO_PI = (2.0 * PI).toFloat()

/** Должно совпадать с порогом `r > 1.7` в шейдере. */
private const val CLIP_RADII = 1.7f

private const val AGSL = """
uniform float3 iCR;   // xy = центр шара в пикселях, z = радиус
uniform float4 iP;    // x = время (с), y = пульс, z = плазма (созревание), w = ритм музыки
uniform float3 iT;    // касание: xy = точка в единицах радиуса шара, z = сила 0..1
uniform float2 iRot;  // cos и sin медленного поворота шара вокруг вертикали

float hash21(float2 p) {
    return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453);
}

// Три поля шёлковых вуалей. Трёхслойный domain warping (FBM из синусов): координата сначала «изгибается»
// тремя октавами всё более мелких волн, и только потом по ней считаются широкие плавные поля.
float3 veilField(float3 n, float t) {
    float3 q = n * 1.35;
    q += 0.62 * sin(q.yzx * 1.7 + float3(t * 0.31, -t * 0.27, t * 0.23));
    q += 0.34 * sin(q.zxy * 2.6 + float3(-t * 0.21, t * 0.25, -t * 0.19));
    q += 0.16 * sin(q.yzx * 4.1 + float3(t * 0.17, t * 0.13, -t * 0.15));
    return float3(
        sin(q.x * 2.0 + q.y * 1.2 + q.z * 0.8 + t * 0.14),
        sin(q.y * 2.9 - q.z * 1.7 + q.x * 1.3 - t * 0.11),
        sin(q.z * 3.8 + q.x * 2.6 - q.y * 1.5 + t * 0.09)
    );
}

// Яркая вспышка на ободке: горячее ядро, короткий мягкий луч вдоль касательной и широкое гало
float3 rimFlare(float2 p, float ang, float3 c, float k) {
    float2 c0 = float2(cos(ang), sin(ang));
    float2 v = p - c0;
    float vt = dot(v, float2(-c0.y, c0.x));
    float vr = dot(v, c0);
    float d2 = vt * vt + vr * vr;
    float core = exp(-d2 / 0.0014);
    float streak = exp(-abs(vt) / 0.060 - abs(vr) / 0.016);
    float halo = exp(-d2 / 0.020) * 0.26;
    return (c * (core * 1.5 + streak * 0.55 + halo) + float3(core * 0.9)) * k;
}

half4 main(float2 fc) {
    float2 p = (fc - iCR.xy) / iCR.z;
    float r = length(p);
    if (r > 1.7) {
        return half4(0.0);
    }

    // время и фазы остаются во float (оно растёт без предела), весь цвет считается в half (fp16)
    float t = iP.x;
    half pu = half(iP.y);
    half dr = half(iP.w);
    half gain = half(0.35 + 0.65 * iP.z);
    half3 cB = half3(0.0, 0.4, 1.0);      // электрик-синий #0066FF
    half3 cC = half3(0.0, 0.953, 1.0);    // ледяной циан #00F3FF
    half3 cP = half3(1.0, 0.118, 0.541);  // розово-пурпурный #FF1E8A
    half3 cW = half3(0.80, 0.93, 1.0);    // бело-голубой HDR-блик

    float th = atan(p.y, p.x);
    half inside = half(1.0 - smoothstep(1.0 - 1.5 / iCR.z, 1.0, r));

    // «низ и левая кромка»: вес 1 в направлении вниз-влево (th ≈ 2,4 рад), плавно спадает к остальному контуру
    float wbf = 0.5 + 0.5 * cos(th - 2.4);
    half wBL = half(wbf * wbf * wbf);

    // вспышки на ободке: розово-белая внизу слева, холодные сверху справа и справа внизу; мерцают и ползут по контуру
    float fa = -0.95 + 0.30 * sin(t * 0.21);
    float fb = 2.40 + 0.28 * sin(t * 0.17 + 1.0);
    float fcA = 0.95 + 0.35 * sin(t * 0.13 + 2.0);
    float ka = 0.50 + 0.50 * sin(t * 1.7) * sin(t * 1.7);
    float kb = 0.70 + 0.30 * sin(t * 1.3 + 2.1) * sin(t * 1.3 + 2.1);
    float kc = 0.40 + 0.60 * sin(t * 1.1 + 4.2) * sin(t * 1.1 + 4.2);
    float fk = float(gain) * (0.75 + 0.35 * float(dr) + 0.25 * float(pu));
    half3 flares = half3(
        rimFlare(p, fa, float3(0.45, 0.90, 1.0), ka * fk) +
        rimFlare(p, fb, float3(1.0, 0.55, 0.85), kb * fk) +
        rimFlare(p, fcA, float3(0.0, 0.95, 1.0), kc * fk)
    );

    half3 body = half3(0.0);
    if (r < 1.02) {
        float rr = min(r, 0.999);
        float zr = sqrt(1.0 - rr * rr);
        half omz = half(1.0 - zr);

        // палец: потоки притягиваются к точке касания и закручиваются вокруг неё
        float2 dT = p - iT.xy;
        float g = exp(-dot(dT, dT) * 2.2) * iT.z;
        float ca = cos(g * 1.7);
        float sa = sin(g * 1.7);
        float2 ps = iT.xy + float2(ca * dT.x - sa * dT.y, sa * dT.x + ca * dT.y) * (1.0 - 0.30 * g);
        float r2s = min(dot(ps, ps), 0.998);
        float zs = sqrt(1.0 - r2s);
        // точка на ближней и дальней стенке объёма (шар медленно поворачивается)
        float3 nf = float3(ps.x * iRot.x + zs * iRot.y, ps.y, -ps.x * iRot.y + zs * iRot.x);
        float3 nbk = float3(ps.x * iRot.x - zs * iRot.y, ps.y, -ps.x * iRot.y - zs * iRot.x);
        float3 F = veilField(nf, t);
        float3 Bk = veilField(nbk, t + 7.0);

        // широкие вуали: гауссовы пояса у нуля поля (ширина пояса ~ 0,15 радиуса шара), три разных ширины, без тонких линий
        half v1 = half(exp(-F.x * F.x * 5.0));
        half v2 = half(exp(-F.y * F.y * 8.0));
        half v3 = half(exp(-F.z * F.z * 15.0));
        half veil = v1 * 0.80 + v2 * 0.55 + v3 * 0.30;
        half b1 = half(exp(-Bk.x * Bk.x * 5.0));
        half b2 = half(exp(-Bk.y * Bk.y * 8.0));
        half bveil = b1 * 0.80 + b2 * 0.50;

        // шёлковый перелив яркости вдоль вуалей: прозрачные и плотные участки
        half sheen = half(0.65 + 0.35 * sin(nf.x * 3.1 - nf.y * 2.2 + nf.z * 1.6 + t * 0.23));

        // цвет вуали течёт между электрик-синим и ледяным цианом; внизу слева уходит в розово-пурпурный
        half s = half(0.5 + 0.5 * sin(nf.x * 2.3 + nf.y * 1.7 - nf.z * 1.9 + t * 0.20));
        half3 tint = mix(cB, cC, smoothstep(0.25, 0.75, s));
        half pz = half(smoothstep(0.10, 1.10, 0.70 * p.y - 0.55 * p.x));
        tint = mix(tint, cP, pz * 0.65);

        // мелкая искрящаяся зернистость внутри вуалей и редкие звёздочки
        float h1 = hash21(floor(fc) + floor(t * 6.0) * float2(13.0, 57.0));
        half dust = half(0.28 + 1.55 * h1 * h1 * h1);
        half spark = half(step(0.9985, hash21(floor(fc * 0.7) + floor(t * 3.0) * float2(31.0, 7.0))));

        half edgeW = half(0.55 + 0.80 * float(omz));              // у края слой ближе к лучу зрения: вуали гуще
        // гладкая основа 35% + зерно 65%: шёлк с искрящейся пылью, а не сплошная «каша»
        half3 front = tint * veil * sheen * (0.35 + 0.65 * dust) * edgeW * 1.4;
        half3 back = mix(cB, tint, 0.5) * bveil * dust * 0.40;
        half3 veils = (front + back) * gain * half(0.9 + 0.2 * float(pu) + 0.25 * float(dr));
        // мягкое насыщение вместо пересвета: цвет сохраняется
        half3 mapped = half3(1.0) - exp(-veils * 1.6);

        // глубокое тёмное стекло #02050E и лёгкий синий объём у края
        half3 glass = half3(0.008, 0.020, 0.055) + cB * (0.07 * omz * omz);

        // ободок Френеля: тонкая сияющая линия, мягкий внутренний спад, розовая кромка и бело-голубая HDR-вспышка внизу слева
        float dpx = (1.0 - r) * iCR.z;
        half rl = half(exp(-(dpx - 1.4) * (dpx - 1.4) / 2.4));
        half rim = half(exp(-dpx / 14.0)) * 0.24;
        half3 rimCol = mix(cC, cP, wBL * 0.90);
        half3 rimLit = rimCol * (rl * 1.35 + rim) * half(0.78 + 0.22 * float(pu)) * gain
            + cW * (rl * wBL * 0.95) * gain
            + cP * (wBL * omz * omz * 0.45) * gain
            + cB * (omz * omz * omz * 0.55);

        half3 touchGlow = mix(cC, cP, half(0.5 + 0.5 * sin(t * 1.4))) * half(g * 0.30) * gain;
        half3 sparks = half3(spark) * cC * gain * (0.25 + 0.75 * veil);

        half3 lit = glass + mapped + rimLit + flares * 0.85 + touchGlow + sparks;
        body = clamp(lit, half3(0.0), half3(1.0));
    }

    // снаружи: тонкое свечение и мягкий полупрозрачный выброс плазмы сверху и снизу контура (низкие частоты, без полос)
    half3 outCol = half3(0.0);
    if (r > 0.98) {
        float ro = max(r - 1.0, 0.0);
        float ax = sin(th + 0.45 * sin(th * 2.0 - t * 0.23) + t * 0.07);
        float lobe = ax * ax;
        lobe = lobe * lobe;                                       // два широких выброса: сверху и снизу
        float swirl = 0.5 + 0.5 * sin(th * 3.0 + ro * 4.0 + t * 0.31 + 1.7 * sin(th * 2.0 - t * 0.17));
        float hgt = 0.04 + 0.26 * lobe * (0.60 + 0.50 * float(dr)) * (0.55 + 0.60 * swirl);
        float fall = exp(-ro / hgt);
        half wisp = half(fall * (0.35 + 0.65 * swirl));
        half wk = half(smoothstep(0.0, 1.0, ro / (hgt * 2.2)));
        half3 wc = mix(mix(cC, cB, wk), cP, wBL * wk * 0.8);
        outCol = wc * wisp * 0.50 * gain;
        outCol += mix(cB, cP, wBL * 0.7) * half(exp(-ro * 14.0)) * 0.30 * gain;
        outCol += flares * 0.8;
    }

    half3 outc = body * inside + outCol * (1.0 - inside);
    half ga = clamp(max(outCol.r, max(outCol.g, outCol.b)), 0.0, 1.0);
    half outA = clamp(inside + ga * (1.0 - inside), 0.0, 1.0);
    return half4(outc, outA);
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
