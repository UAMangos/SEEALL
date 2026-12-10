package com.invisible.app.ui.components

import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import kotlin.math.min

/**
 * Шейдер «Радужная волна»: мягкая шёлковая лента с шлейфом, как в wave_widget.py (режим "idle").
 *
 * В оригинале шлейф делает «обратная связь»: прошлый кадр чуть расширяется от центра, тускнеет и размывается.
 * Здесь тот же результат считается без буфера: для каждого пикселя складываются [N] прошлых положений волны
 * (каждое: сдвинутая фаза, чуть большая высота, мягче и слабее предыдущего). Две волны с разными фазами
 * образуют «ленту». Шагов 12: на большой волне этого хватает, а считать легче. Считается только в полосе вокруг волны, поэтому лёгкий для GPU.
 */
private const val RAINBOW_AGSL = """
uniform float2 iR;    // x = ширина, y = высота полосы (px)
uniform float4 iA;    // x = фаза, y = сдвиг оттенка 0..1, z = пульсация 0..1, w = опорная высота волны (px)
uniform float iOY;    // смещение полосы по вертикали (px), чтобы координаты волны были локальными

const float TAU = 6.2831853;
const int N = 12;

float3 hsv(float h, float s, float v) {
    float3 k = fract(float3(h) + float3(1.0, 0.6666667, 0.3333333));
    float3 p = abs(k * 6.0 - 3.0);
    float3 rgb = clamp(p - 1.0, 0.0, 1.0);
    return v * mix(float3(1.0), rgb, s);
}

half4 main(float2 fc) {
    float2 q = float2(fc.x, fc.y - iOY);
    float W = iR.x;
    float H = iA.w;
    float cy = iR.y * 0.5;
    float t = q.x / W;
    float env = pow(max(sin(3.1415927 * t), 0.0), 0.6);
    float sk = 0.5 * (H / 340.0 + W / 1000.0);   // масштаб профиля: среднее по высоте и ширине (эталон: окно 1000x340)

    // цвет зависит только от положения по x: считаем один раз (сдвиг оттенка шлейфа за 1,3 с ничтожен)
    float3 col1 = hsv(iA.y + t * 0.98, 0.90, 0.75);
    float3 col2 = hsv(iA.y + 0.5 + t * 0.95, 0.75, 0.55);

    float3 acc = float3(0.0);
    for (int n = 0; n < N; n++) {
        float fn = float(n);
        float pn = iA.x - fn * 0.077;
        float c = 2.0 + 0.3 * sin(pn * 0.06);
        float br = (1.0 + 0.08 * sin(pn * 0.18)) * (1.0 + iA.z * 0.3);
        float sc = exp(0.0333 * fn);              // шлейф «расходится» от центра, как в оригинале
        float wgt = 1.33 * exp(-0.165 * fn) / (1.0 + 0.133 * fn);
        float sgC = 5.0 * sk * (1.0 + 0.133 * fn);
        float sgG = 16.0 * sk * (1.0 + 0.133 * fn);

        float y1 = (sin(TAU * c * t + pn) + 0.25 * sin(TAU * c * 2.3 * t - pn * 1.4)) / 1.35 * 0.20;
        float y2 = sin(TAU * c * t - pn * 0.5 + 1.2) * 0.13;
        float d1 = abs(q.y - (cy + y1 * env * H * br * sc));
        float d2 = abs(q.y - (cy + y2 * env * H * br * sc));
        float a1 = 0.7 * exp(-(d1 / sgC) * (d1 / sgC)) + 0.55 * exp(-(d1 / sgG) * (d1 / sgG));
        float a2 = 0.7 * exp(-(d2 / sgC) * (d2 / sgC)) + 0.55 * exp(-(d2 / sgG) * (d2 / sgG));
        acc += (wgt * 0.7 * a1) * col1;
        acc += (wgt * 0.56 * a2) * col2;
    }

    // тональная компрессия, оттенок сохраняется
    float m = max(acc.r, max(acc.g, acc.b)) + 1e-4;
    float3 col = acc * ((1.0 - exp(-1.5 * m)) / m);

    // растворение у краёв (скруглённый прямоугольник)
    float u = t * 2.0 - 1.0;
    float v = (q.y - cy) / (0.5 * H);
    float dd = pow(pow(abs(u), 4.0) + pow(abs(v), 4.0), 0.25);
    float tt = clamp((1.0 - dd) / 0.4, 0.0, 1.0);
    col *= tt * tt * (3.0 - 2.0 * tt);

    // дизеринг: убирает ступеньки в мягких градиентах
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + float3(dn * (1.0 / 255.0)), float3(0.0), float3(1.0));

    // на чёрном фоне: альфа = яркость (premultiplied)
    float a = max(col.r, max(col.g, col.b));
    return half4(half3(col), half(a));
}
"""

private class RainbowShaderHolder {
    var shader: RuntimeShader? = null
    var brush: ShaderBrush? = null
    var failed = false
    var smooth = 0f

    fun ensure() {
        if (shader == null && !failed) {
            try {
                val s = RuntimeShader(RAINBOW_AGSL)
                shader = s
                brush = ShaderBrush(s)
            } catch (_: Throwable) {
                failed = true
            }
        }
    }
}

/**
 * Радужная волна. Время берётся из общего frameSeconds() (GraphicsKit.kt) и читается только в draw,
 * поэтому рекомпозиции на каждом кадре нет. Частота кадров = частота экрана.
 *
 * [heightScale] - во сколько раз увеличить высоту волны относительно оригинала (на телефоне в портрете ~2).
 * [pulse] - необязательная пульсация 0..1 (например, уровень музыки); 0 = спокойная волна.
 * Рассчитано на тёмный фон.
 */
@Composable
fun RainbowWaveScreen(
    modifier: Modifier = Modifier,
    heightScale: Float = 1f,
    pulse: () -> Float = { 0f },
) {
    val clock = frameSeconds()          // общий кадровый таймер из GraphicsKit.kt
    val holder = remember { RainbowShaderHolder() }
    holder.ensure()
    val fallback = remember {
        Brush.horizontalGradient(listOf(Color(0xFFFF2D95), Color(0xFF7B3CFF), Color(0xFF18D6FF)))
    }

    Canvas(modifier) {
        val timeSec = clock.value       // читается только в draw: без рекомпозиции
        val w = size.width
        val h = size.height
        val ref = min(h, w * 0.34f * heightScale)           // опорная высота: форма как в оригинале (1000x340)
        val band = min(h, ref)                       // рисуем только полосу вокруг волны
        val top = (h - band) / 2f

        val target = pulse().coerceIn(0f, 1f)
        holder.smooth += (target - holder.smooth) * (if (target > holder.smooth) 0.35f else 0.06f)

        val phase = (timeSec * 0.70f) % (2f * Math.PI.toFloat() * 50f)
        val hue = (0.52f + timeSec * 0.024f) % 1f

        val sh = holder.shader
        val br = holder.brush
        if (sh != null && br != null && !holder.failed) {
            try {
                sh.setFloatUniform("iR", w, band)
                sh.setFloatUniform("iA", phase, hue, holder.smooth, ref)
                sh.setFloatUniform("iOY", top)
                drawRect(brush = br, topLeft = Offset(0f, top), size = Size(w, band))
                return@Canvas
            } catch (_: Throwable) {
                holder.failed = true
            }
        }
        drawRect(brush = fallback, topLeft = Offset(0f, top + band * 0.45f), size = Size(w, band * 0.1f), alpha = 0.6f)
    }
}
