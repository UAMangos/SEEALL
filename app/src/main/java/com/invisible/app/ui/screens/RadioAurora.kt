package com.invisible.app.ui.screens

import android.graphics.RuntimeShader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.exp

/**
 * Плазменное пламя вокруг глобуса одним AGSL-шейдером (minSdk 33). Языки из периодического шума (без шва по углу)
 * тянутся от ободка наружу, закручиваются по высоте и мерцают; цвет плывёт по палитре голубой - фиолетовый -
 * пурпурный - бирюзовый - синий, у основания языков горячее ядро. Один вызов отрисовки на кадр, внутри кольца
 * (глобус) пиксели отбрасываются сразу.
 */
private val AURORA_AGSL = """
uniform float2 uCenter;
uniform float uRad;
uniform float uTime;
uniform float uExt;
uniform float uTop;
uniform float uGain;
uniform float uBeat;
uniform float uRim;
uniform float uPer;

float hash(float2 p) {
    float3 p3 = fract(float3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float vnoise(float2 p, float per) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float x0 = mod(i.x, per);
    float x1 = mod(i.x + 1.0, per);
    float a = hash(float2(x0, i.y));
    float b = hash(float2(x1, i.y));
    float c = hash(float2(x0, i.y + 1.0));
    float d = hash(float2(x1, i.y + 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(float2 q, float per) {
    float v = 0.0;
    float amp = 0.55;
    float pr = per;
    float2 p = float2(q.x * per, q.y);
    for (int k = 0; k < 3; k++) {
        v += amp * vnoise(p, pr);
        p = float2(p.x * 2.0, p.y * 2.0 + 3.7);
        pr *= 2.0;
        amp *= 0.5;
    }
    return v;
}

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
    if (hgt < -0.05 || hgt > 1.0) return half4(0.0);
    float up = clamp(-d.y / max(r, 1.0), -1.0, 1.0);
    float mask = mix(1.0, smoothstep(0.02, 0.5, up), uTop);
    if (mask < 0.003) return half4(0.0);

    float an = atan(d.y, d.x) * 0.15915494 + 0.5;
    float h = max(hgt, 0.0);
    float t = uTime;

    // закрутка: с высотой язык сдвигается по углу, сдвиг колышется
    float curl = 0.11 * h + 0.05 * h * sin(t * 0.8 + an * 12.566) + 0.03 * h * sin(t * 0.45);
    float a2 = fract(an + curl);
    float n1 = fbm(float2(a2, h * 1.5 - t * 0.6), uPer);
    float n2 = fbm(float2(fract(a2 + 0.31 + 0.05 * sin(t * 0.9 + h * 4.0)), h * 2.2 - t * 0.9 + 5.0), uPer + 4.0);
    float n = mix(n1, n2, 0.4);

    float shape = n * 1.35 - h * (1.0 - 0.18 * uBeat);
    float dens = smoothstep(0.02, 0.62, shape);
    dens *= 1.0 - smoothstep(0.75, 1.0, h);
    float vein = smoothstep(0.0, 0.12, shape) * (1.0 - smoothstep(0.12, 0.30, shape));
    float rim = exp(-(hgt * 28.0) * (hgt * 28.0)) * uRim;

    float ph = a2 + h * 0.35 + t * 0.04 + n * 0.25;
    float3 col = pal(ph);
    float core = dens * dens * (1.0 - h);
    col = mix(col, float3(1.0, 0.92, 1.0), core * 0.35);

    float glow = dens * (0.5 + 0.9 * (1.0 - h)) + vein * 0.55 * dens + rim * 0.85;
    float a = clamp(glow * uGain * mask, 0.0, 1.0);
    return half4(half3(col * a), half(a));
}
"""

class RadioAurora {

    private var time = 0f
    private var live = 0f
    private var loud = 0f
    private var kick = 0f

    // два разных шейдера: один и тот же объект с разными параметрами дважды за кадр показал бы последние значения
    // если шейдер не соберётся на устройстве, пламя просто не рисуется, а экран радио продолжает работать
    private val fullShader: RuntimeShader? = runCatching { RuntimeShader(AURORA_AGSL) }.getOrNull()
    private val fullBrush: ShaderBrush? = fullShader?.let { ShaderBrush(it) }
    private val homeShader: RuntimeShader? = runCatching { RuntimeShader(AURORA_AGSL) }.getOrNull()
    private val homeBrush: ShaderBrush? = homeShader?.let { ShaderBrush(it) }

    /** [bass] 0..1 (0, если реакция на музыку выключена: пламя тогда живёт само). */
    fun update(dt: Float, playing: Boolean, bass: Float) {
        val b = bass.coerceIn(0f, 1f)
        live += ((if (playing) 1f else 0f) - live) * (1f - exp(-dt / 0.8f))
        loud += (b - loud) * (1f - exp(-dt / (if (b > loud) 0.30f else 1.0f)))
        kick += (b - kick) * (1f - exp(-dt / (if (b > kick) 0.05f else 0.22f)))
        time += dt * (1f + 0.6f * loud)
        if (time > 20000f) time -= 20000f
    }

    /** Лента по ободку теперь часть шейдера пламени ([drawFlames]); метод оставлен для совместимости вызовов. */
    @Suppress("UNUSED_PARAMETER")
    fun drawRim(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float) = Unit

    /** Пламя над верхним краем глобуса (главный экран). [topSpace] - свободная высота над глобусом. */
    @Suppress("UNUSED_PARAMETER")
    fun drawSwirls(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float, topSpace: Float) {
        if (alpha <= 0.01f || rad < 8f || topSpace < 20f) return
        val ext = minOf(0.55f * (1f + 0.25f * kick), topSpace * 0.95f / rad).coerceAtLeast(0.05f)
        val gain = alpha * (0.80f + 0.20f * live) * (1f + 0.5f * kick)
        paint(ds, homeShader, homeBrush, cx, cy, rad, ext, 1f, gain, 0f, 9f, cy)
    }

    /** Пламя по всему ободку (полноэкранный режим) вместе с тонкой неоновой лентой на самом краю. */
    @Suppress("UNUSED_PARAMETER")
    fun drawFlames(ds: DrawScope, cx: Float, cy: Float, rad: Float, u: Float, alpha: Float) {
        if (alpha <= 0.01f || rad < 8f) return
        val ext = 0.34f * (1f + 0.30f * kick)
        val gain = alpha * (0.80f + 0.20f * live) * (1f + 0.5f * kick)
        paint(ds, fullShader, fullBrush, cx, cy, rad, ext, 0f, gain, 1f, 8f, Float.MAX_VALUE)
    }

    private fun paint(
        ds: DrawScope, shader: RuntimeShader?, brush: ShaderBrush?,
        cx: Float, cy: Float, rad: Float, ext: Float, top: Float, gain: Float, rim: Float, per: Float,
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
        shader.setFloatUniform("uBeat", kick)
        shader.setFloatUniform("uRim", rim)
        shader.setFloatUniform("uPer", per)
        ds.drawRect(
            brush = brush,
            topLeft = Offset(l, t),
            size = Size(r - l, b - t),
            blendMode = BlendMode.Plus
        )
    }
}
