package com.invisible.app.ui.screens

/** Шёлковые неоновые ленты с торнадо: общие для IRadio и заставки. */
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

// торнадо: пять светящихся нитей, широких сверху и узких внизу
float3 funnel(float2 q) {
    float h = clamp((1.0 - q.y) * 0.5, 0.0, 1.0);
    float w = 0.03 + 0.38 * h * h;
    float cx = 0.08 * sin(q.y * 3.0 - t * 2.0) * (1.0 - h);
    float3 col = float3(0.0);
    for (int i = 0; i < 5; i++) {
        float f = float(i);
        float a = q.y * 9.0 - t * 7.0 + f * 1.2566;
        float d = q.x - cx - w * sin(a);
        float depth = 0.65 + 0.35 * cos(a);
        col += hue(fract(f * 0.2 + h * 0.4 + t * 0.05)) * (exp(-d * d * 2500.0) + 0.18 * exp(-d * d * 120.0)) * depth;
    }
    return col * (1.0 - smoothstep(0.7, 1.0, abs(q.y)));
}

half4 main(float2 p) {
    float2 d = p - mid;
    float2 q = d / ext;
    // наклон: правый край волны выше левого
    float2 uv = float2(q.x, (d.y + d.x * 0.14) / ext.y);
    // каждые 18 секунд волна скручивается в спираль, уходит в торнадо и разворачивается из него
    float c = mod(t, 18.0);
    float m = smoothstep(10.5, 12.8, c) - smoothstep(14.5, 17.2, c);
    float a = m * 7.0 * (1.0 - min(length(uv), 1.0));
    float2 w = float2(uv.x * cos(a) - uv.y * sin(a), uv.x * sin(a) + uv.y * cos(a));
    w.x *= 1.0 + 3.0 * m;
    float3 col = silk(w) * (1.0 - m * m) + funnel(q) * m;
    col = 1.0 - exp(-col * (1.5 + 0.5 * glow));
    col *= fade;
    return half4(col, max(col.r, max(col.g, col.b)));
}
"""
