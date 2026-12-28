package com.invisible.app.ui.screens

/** Шёлковые неоновые ленты с четырьмя эффектами: общие для IRadio и заставки. */
internal const val RIBBONS = """
uniform float2 mid;
uniform float2 ext;
uniform float ph;
uniform float amp;
uniform float glow;
uniform float fade;
uniform float t;

float3 hue(float h) {
    return clamp(abs(fract(h + float3(0.0, 0.6667, 0.3333)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
}

float3 silk(float2 uv) {
    if (abs(uv.x) >= 1.0) return float3(0.0);
    float env = pow(1.0 - uv.x * uv.x, 1.4);
    float3 col = float3(0.0);
    for (int i = 0; i < 2; i++) {
        float f = float(i);
        for (int j = 0; j < 3; j++) {
            float s = -ph * (0.8 + 0.17 * f) - float(j) * 0.32 + f * 2.1;
            float a = env * amp * (0.9 - 0.14 * f);
            float y1 = a * sin(uv.x * (4.2 + f * 1.4) - s);
            float y2 = a * 0.75 * sin(uv.x * (3.0 + f * 1.0) - s * 0.73 + 1.7);
            float lo = min(y1, y2);
            float hi = max(y1, y2);
            float soft = 0.03 + 0.07 * float(j);
            float body = smoothstep(lo - soft, lo + soft, uv.y) * (1.0 - smoothstep(hi - soft, hi + soft, uv.y));
            float d = min(abs(uv.y - y1), abs(uv.y - y2)) / soft;
            float deep = clamp((uv.y - lo) / (hi - lo + 0.001), 0.0, 1.0);
            float weight = j == 0 ? 1.0 : (j == 1 ? 0.35 : 0.18);
            float light = body * (0.12 + 0.42 * deep * deep) + exp(-d * d) * 0.38;
            col += hue(fract(uv.x * 0.45 + f * 0.5 + ph * 0.03 + deep * 0.1)) * light * weight * env;
        }
    }
    return col;
}

// торнадо: шесть широких шёлковых лент вокруг светящегося ствола
float3 funnel(float2 q) {
    float h = clamp((0.9 - q.y) / 1.8, 0.0, 1.0);
    float r = 0.04 + 0.46 * pow(h, 1.5);
    float x = (q.x - 0.09 * sin(q.y * 2.6 - t * 1.4) * (1.0 - h)) / r;
    float3 col = hue(fract(h * 0.5 + t * 0.03 + 0.5)) * exp(-x * x * 2.2) * 0.16;
    for (int i = 0; i < 6; i++) {
        float f = float(i);
        float a = q.y * 5.5 - t * 2.6 + f * 1.0472 + 0.35 * sin(q.y * 3.0 + t + f);
        float x1 = sin(a);
        float x2 = sin(a + 0.85);
        float lo = min(x1, x2);
        float hi = max(x1, x2);
        float body = smoothstep(lo - 0.1, lo + 0.1, x) * (1.0 - smoothstep(hi - 0.1, hi + 0.1, x));
        float e = min(abs(x - x1), abs(x - x2));
        float face = cos(a + 0.42);
        float depth = 0.3 + 0.7 * (0.5 + 0.5 * face);
        float3 tint = hue(fract(f / 6.0 + h * 0.35 + t * 0.04));
        col += tint * (body * 0.27 + exp(-e * e * 90.0) * 0.27) * depth;
        float sheen = max(face, 0.0);
        col += float3(body * sheen * sheen * sheen * sheen * 0.13);
    }
    return col * (1.0 - smoothstep(0.68, 1.0, abs(q.y)));
}

float hash(float2 v) {
    return fract(sin(dot(v, float2(127.1, 311.7))) * 43758.5453);
}

// звёздная пыль: волна из мерцающих искр
float3 dust(float2 uv) {
    float2 grid = uv * float2(60.0, 30.0) + float2(t * 1.3, sin(t * 0.4) * 3.0);
    float2 cell = floor(grid);
    float h = hash(cell);
    float2 jitter = (float2(fract(h * 7.3), fract(h * 13.7)) - 0.5) * 0.6;
    float spark = (1.0 - smoothstep(0.1, 0.5, length(fract(grid) - 0.5 - jitter))) * step(0.3, h);
    if (spark <= 0.0) return float3(0.0);
    float2 w = uv + float2(sin(h * 31.0 + t * 0.6) * 0.07, (fract(h * 3.1) - 0.5) * 0.32);
    return silk(w) * spark * (2.2 + 1.2 * sin(t * 4.0 + h * 40.0));
}

// северное сияние: при s = 0 это обычная волна, при s = 1 — занавеси света
float3 aurora(float2 uv, float s) {
    float2 w = float2(uv.x + 0.05 * sin(uv.y * 5.0 + t) * s, uv.y * (1.0 - 0.86 * s));
    float rays = 0.8 + 0.3 * sin(uv.x * 38.0 + t * 1.5 + 2.0 * sin(uv.x * 11.0 - t));
    return silk(w) * mix(1.0, rays * (1.0 - smoothstep(-0.2, 1.0, uv.y)) * 1.4, s);
}

half4 main(float2 p) {
    float2 d = p - mid;
    float2 q = d / ext;
    // наклон: правый край волны выше левого
    float2 uv = float2(q.x, (d.y + d.x * 0.14) / ext.y);
    // четыре эффекта по 30 секунд: волна, торнадо, пыль, сияние; последние 3 секунды — плавное превращение
    float m = smoothstep(27.0, 30.0, mod(t, 30.0));
    float kind = mod(floor(t / 30.0), 4.0);
    float ends = 1.0 - smoothstep(0.5, 0.97, abs(uv.x));
    float3 col = float3(0.0);
    if (kind < 0.5) {
        float a = m * 7.0 * (1.0 - min(length(uv), 1.0));
        float2 w = float2(uv.x * cos(a) - uv.y * sin(a), uv.x * sin(a) + uv.y * cos(a));
        w.x *= 1.0 + 3.0 * m;
        col = silk(w) * (1.0 - m * m) * ends;
        if (m > 0.0) col += funnel(q) * m;
    } else if (kind < 1.5) {
        col = funnel(q) * (1.0 - m);
        if (m > 0.0) col += dust(uv) * m * ends;
    } else if (kind < 2.5) {
        col = dust(uv) * (1.0 - m) * ends;
        if (m > 0.0) col += aurora(uv, m) * m * ends;
    } else {
        col = aurora(uv, 1.0 - m) * ends;
    }
    col *= 1.0 - smoothstep(0.85, 1.05, abs(uv.y));
    col = 1.0 - exp(-col * (1.5 + 0.5 * glow));
    col *= fade;
    return half4(col, max(col.r, max(col.g, col.b)));
}
"""
