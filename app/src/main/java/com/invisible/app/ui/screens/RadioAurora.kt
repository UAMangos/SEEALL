package com.invisible.app.ui.screens

import android.graphics.RuntimeShader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Ореолы вокруг глобуса радио: три разных мягких эффекта на AGSL (minSdk 33).
 *
 *  - HOME ([drawSwirls]): широкий мягкий ореол над верхним краем, медленно «тянущиеся» доли и плывущий цвет;
 *  - FOCUS ([drawFlames]): тонкая неоновая лента по самому краю и две плавные «кометы» с длинными хвостами;
 *  - COUNTRY ([drawTongues], поверх ленты FOCUS): неоновые разноцветные языки пламени на горизонте Земли,
 *    поднимаются по очереди, плавно (sin^2), никогда больше трёх-четырёх сразу.
 *
 * Звук влияет очень медленно (постоянные 0.4 / 1.3 с) и только на яркость и высоту; вспышек и рывков нет.
 * Один и тот же [RuntimeShader] нельзя использовать дважды за кадр с разными параметрами, поэтому у каждого эффекта свой.
 * Если шейдер не соберётся на устройстве, эффект просто не рисуется, экран радио продолжает работать.
 */
private const val TONGUES = 8

private val HALO_AGSL = """
uniform float2 uCenter;
uniform float uRad;
uniform float uTime;
uniform float uExt;
uniform float uTop;
uniform float uGain;
uniform float uMode;

float3 pal(float x) {
    float s = fract(x) * 5.0;
    float i = floor(s);
    float f = smoothstep(0.0, 1.0, s - i);
    float3 a = float3(0.22, 0.94, 1.0);
    float3 b = float3(0.61, 0.48, 1.0);
    float3 c = float3(1.0, 0.37, 0.81);
    float3 d = float3(0.18, 0.89, 0.82);
    float3 e = float3(0.31, 0.55, 1.0);
    if (i < 1.0) return mix(a, b, f);
    if (i < 2.0) return mix(b, c, f);
    if (i < 3.0) return mix(c, d, f);
    if (i < 4.0) return mix(d, e, f);
    return mix(e, a, f);
}

half4 main(float2 fc) {
    float2 d = fc - uCenter;
    float r = length(d);
    float hgt = (r - uRad) / (uRad * uExt);
    if (hgt < -0.04 || hgt > 1.0) return half4(0.0);
    float up = clamp(-d.y / max(r, 1.0), -1.0, 1.0);
    float mask = mix(1.0, smoothstep(0.0, 0.55, up), uTop);
    if (mask < 0.003) return half4(0.0);

    float an = atan(d.y, d.x);
    float t = uTime;
    float h = max(hgt, 0.0);
    float rim = exp(-(hgt * 34.0) * (hgt * 34.0));
    float a = 0.0;
    float3 col = float3(0.0);

    if (uMode < 0.5) {
        // HOME: три медленные доли, глубина ореола плавно «дышит» и тянется по углу
        float l1 = 0.5 + 0.5 * sin(an * 2.0 + t * 0.30);
        float l2 = 0.5 + 0.5 * sin(an * 3.0 - t * 0.22 + 1.3);
        float swell = 0.50 + 0.32 * l1 + 0.18 * l2;
        float k = h / swell;
        float shell = exp(-k * k * 2.6);
        float haze = exp(-h * 2.2) * 0.35;
        col = pal(an * 0.159 + t * 0.020 + h * 0.45);
        a = (shell * 0.85 + haze + rim * 0.65) * uGain * mask;
    } else {
        // FOCUS: тонкая лента по краю и две кометы с длинными мягкими хвостами
        float tau = 6.2831853;
        float p1 = t * 0.22;
        float p2 = -t * 0.15 + 2.4;
        float d1 = mod(p1 - an, tau);
        float d2 = mod(p2 - an, tau);
        float tail1 = exp(-d1 * 1.5) * smoothstep(0.0, 0.10, d1);
        float tail2 = exp(-d2 * 1.8) * smoothstep(0.0, 0.10, d2);
        float comet = max(tail1, tail2 * 0.8);
        float kk = h / 0.30;
        float soft = exp(-kk * kk * 3.0);
        col = pal(an * 0.159 + t * 0.025);
        a = (rim * (0.50 + 0.60 * comet) + soft * (0.12 + 0.55 * comet)) * uGain;
    }
    a = clamp(a, 0.0, 1.0);
    return half4(half3(col * a), half(a));
}
"""

private val TONGUE_AGSL = """
uniform float2 uCenter;
uniform float uRad;
uniform float uTime;
uniform float uExt;
uniform float uGain;
uniform float uH[8];

float3 pal(float x) {
    float s = fract(x) * 5.0;
    float i = floor(s);
    float f = smoothstep(0.0, 1.0, s - i);
    float3 a = float3(0.22, 0.94, 1.0);
    float3 b = float3(0.61, 0.48, 1.0);
    float3 c = float3(1.0, 0.37, 0.81);
    float3 d = float3(0.18, 0.89, 0.82);
    float3 e = float3(0.31, 0.55, 1.0);
    if (i < 1.0) return mix(a, b, f);
    if (i < 2.0) return mix(b, c, f);
    if (i < 3.0) return mix(c, d, f);
    if (i < 4.0) return mix(d, e, f);
    return mix(e, a, f);
}

half4 main(float2 fc) {
    float2 d = fc - uCenter;
    float r = length(d);
    float hgt = (r - uRad) / (uRad * uExt);
    if (hgt < -0.03 || hgt > 1.0) return half4(0.0);
    float an = atan(-d.y, d.x);
    float t = uTime;
    float y = max(hgt, 0.0);
    float3 acc = float3(0.0);
    float aa = 0.0;
    for (int k = 0; k < 8; k++) {
        float hk = uH[k];
        if (hk > 0.01) {
            float c = mix(2.62, 0.52, float(k) / 7.0);
            float dx = (an - c) * uRad;
            float wk = uRad * 0.15;
            if (abs(dx) < wk * 2.2 && y < hk) {
                float s = y / hk;
                float sway = sin(t * 1.1 + float(k) * 1.7 + y * 3.2) * 0.22 * wk * s;
                float hw = wk * pow(1.0 - s, 0.75) * (0.45 + 0.55 * (1.0 - s));
                float dd = abs(dx - sway) / max(hw, 1.0);
                float body = 1.0 - smoothstep(0.30, 1.0, dd);
                float fade = pow(1.0 - s, 0.55) * smoothstep(0.0, 0.06, y + 0.03);
                float v = body * fade * smoothstep(0.0, 0.25, hk);
                float3 col = pal(float(k) / 8.0 + y * 0.30 + t * 0.03);
                col = mix(col, float3(1.0, 0.95, 1.0), (1.0 - s) * body * 0.30);
                acc += col * v;
                aa += v;
            }
        }
    }
    float a = clamp(aa * uGain, 0.0, 1.0);
    if (a < 0.002) return half4(0.0);
    float3 outc = acc / max(aa, 0.001);
    return half4(half3(outc * a), half(a));
}
"""

class RadioAurora {

    private var time = 0f
    private var live = 0f
    private var loud = 0f
    private var countryK = 0f
    private var countryGoal = 0f
    private var seqT = 0f
    private val heights = FloatArray(TONGUES)

    private val homeShader: RuntimeShader? = runCatching { RuntimeShader(HALO_AGSL) }.getOrNull()
    private val homeBrush: ShaderBrush? = homeShader?.let { ShaderBrush(it) }
    private val focusShader: RuntimeShader? = runCatching { RuntimeShader(HALO_AGSL) }.getOrNull()
    private val focusBrush: ShaderBrush? = focusShader?.let { ShaderBrush(it) }
    private val tongueShader: RuntimeShader? = runCatching { RuntimeShader(TONGUE_AGSL) }.getOrNull()
    private val tongueBrush: ShaderBrush? = tongueShader?.let { ShaderBrush(it) }

    /** COUNTRY включён: языки пламени плавно вырастают (0.8 с) и так же уходят. */
    fun setCountry(on: Boolean) {
        countryGoal = if (on) 1f else 0f
    }

    /** [bass] 0..1 (0, если реакция на музыку выключена: эффекты тогда живут сами). */
    fun update(dt: Float, playing: Boolean, bass: Float) {
        val b = bass.coerceIn(0f, 1f)
        live += ((if (playing) 1f else 0f) - live) * (1f - exp(-dt / 0.8f))
        loud += (b - loud) * (1f - exp(-dt / (if (b > loud) 0.40f else 1.3f)))
        countryK += (countryGoal - countryK) * (1f - exp(-dt / 0.8f))
        if (countryGoal == 0f && countryK < 0.002f) countryK = 0f
        time += dt
        if (time > 20000f) time -= 20000f
        // очередь языков: один оборот ~11 с, каждый язык поднимается и опускается за ~45% оборота (sin^2), без рывков
        seqT += dt * (1f / TONGUE_CYCLE_S) * (1f + 0.25f * loud)
        if (seqT > 1000f) seqT -= 1000f
        for (k in 0 until TONGUES) {
            var ph = seqT - k.toFloat() / TONGUES
            ph -= kotlin.math.floor(ph)
            val u = ph / TONGUE_ACTIVE
            heights[k] = if (u < 1f) {
                val s = sin((PI * u).toFloat())
                s * s * (0.80f + 0.30f * loud)
            } else {
                0f
            }
        }
    }

    /** Лента по ободку входит в [drawFlames]; метод оставлен для совместимости вызовов. */
    @Suppress("UNUSED_PARAMETER")
    fun drawRim(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float) = Unit

    /** HOME: мягкий ореол над верхним краем глобуса. [topSpace] - свободная высота над глобусом. */
    @Suppress("UNUSED_PARAMETER")
    fun drawSwirls(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float, topSpace: Float) {
        if (alpha <= 0.01f || rad < 8f || topSpace < 20f) return
        val ext = minOf(0.50f, topSpace * 0.95f / rad).coerceAtLeast(0.05f)
        val gain = alpha * (0.70f + 0.15f * live + 0.20f * loud)
        paintHalo(ds, homeShader, homeBrush, cx, cy, rad, ext, 1f, gain, 0f, cy)
    }

    /** FOCUS и COUNTRY: тонкая неоновая лента по краю глобуса и две плавные кометы. */
    @Suppress("UNUSED_PARAMETER")
    fun drawFlames(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float) {
        if (alpha <= 0.01f || rad < 8f) return
        val gain = alpha * (0.75f + 0.15f * live + 0.15f * loud)
        paintHalo(ds, focusShader, focusBrush, cx, cy, rad, 0.30f, 0f, gain, 1f, Float.MAX_VALUE)
    }

    /** Только COUNTRY: языки пламени на горизонте Земли, поднимаются по очереди. */
    @Suppress("UNUSED_PARAMETER")
    fun drawTongues(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float) {
        val a = alpha * countryK
        val shader = tongueShader
        val brush = tongueBrush
        if (a <= 0.01f || rad < 8f || shader == null || brush == null) return
        val ext = 0.42f
        val reach = rad * (1f + ext) + 3f
        val w = ds.size.width
        val h = ds.size.height
        val l = (cx - reach).coerceAtLeast(0f)
        val t = (cy - reach).coerceAtLeast(0f)
        val r = (cx + reach).coerceAtMost(w)
        val b = minOf(cy + rad * 0.15f, h)
        if (r <= l || b <= t) return
        shader.setFloatUniform("uCenter", cx, cy)
        shader.setFloatUniform("uRad", rad)
        shader.setFloatUniform("uTime", time)
        shader.setFloatUniform("uExt", ext)
        shader.setFloatUniform("uGain", a * (0.85f + 0.25f * loud))
        shader.setFloatUniform("uH", heights)
        ds.drawRect(
            brush = brush,
            topLeft = Offset(l, t),
            size = Size(r - l, b - t),
            blendMode = BlendMode.Plus
        )
    }

    private fun paintHalo(
        ds: DrawScope, shader: RuntimeShader?, brush: ShaderBrush?,
        cx: Float, cy: Float, rad: Float, ext: Float, top: Float, gain: Float, mode: Float,
        bottomLimit: Float
    ) {
        if (shader == null || brush == null) return
        val reach = rad * (1f + ext) + 3f
        val w = ds.size.width
        val h = ds.size.height
        val l = (cx - reach).coerceAtLeast(0f)
        val t = (cy - reach).coerceAtLeast(0f)
        val r = (cx + reach).coerceAtMost(w)
        val b = minOf(bottomLimit, cy + reach, h)
        if (r <= l || b <= t) return
        shader.setFloatUniform("uCenter", cx, cy)
        shader.setFloatUniform("uRad", rad)
        shader.setFloatUniform("uTime", time)
        shader.setFloatUniform("uExt", ext)
        shader.setFloatUniform("uTop", top)
        shader.setFloatUniform("uGain", gain)
        shader.setFloatUniform("uMode", mode)
        ds.drawRect(
            brush = brush,
            topLeft = Offset(l, t),
            size = Size(r - l, b - t),
            blendMode = BlendMode.Plus
        )
    }
}

/** Полный оборот очереди языков, с. */
private const val TONGUE_CYCLE_S = 11f

/** Доля оборота, пока один язык поднят (поднимается и опускается плавно). */
private const val TONGUE_ACTIVE = 0.34f
