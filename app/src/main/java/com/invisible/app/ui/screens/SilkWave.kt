package com.invisible.app.ui.screens

/** Шёлковые неоновые ленты с пятью переходами: общие для IRadio и заставки. */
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

float hash(float2 v) {
    return fract(sin(dot(v, float2(127.1, 311.7))) * 43758.5453);
}

half4 main(float2 p) {
    float2 d = p - mid;
    float2 q = d / ext;
    // наклон: правый край волны выше левого
    float2 uv = float2(q.x, (d.y + d.x * 0.14) / ext.y);
    // 25 секунд волна спокойно течёт, 4 секунды уходит и возвращается; каждый раз по-новому
    float c = mod(t, 29.0);
    float m = smoothstep(25.0, 26.9, c) - smoothstep(27.1, 29.0, c);
    float kind = mod(floor(t / 29.0) * 3.0, 5.0);
    float2 w = uv;
    float gain = 1.0;
    float3 extra = float3(0.0);
    if (kind < 0.5) {            // торнадо
        float a = m * 7.0 * (1.0 - min(length(uv), 1.0));
        w = float2(uv.x * cos(a) - uv.y * sin(a), uv.x * sin(a) + uv.y * cos(a));
        w.x *= 1.0 + 3.0 * m;
        gain = 1.0 - m * m;
        extra = funnel(q) * m;
    } else if (kind < 1.5) {     // рассвет: нить уходит вниз к глобусу и распускается из него
        float y = uv.y - m * 0.8;
        w.y = y / max(1.0 - m, 0.05);
        gain = 1.0 - smoothstep(0.75, 1.0, m);
        float line = exp(-y * y * 1500.0) * m * (1.0 - smoothstep(0.85, 1.0, m));
        extra = float3(1.0, 0.82, 0.5) * line * (1.0 - smoothstep(0.3, 0.95, abs(uv.x)));
    } else if (kind < 2.5) {     // звёздная пыль: лента рассыпается на искры и собирается
        float2 grid = uv * float2(60.0, 30.0) + float2(0.0, m * 9.0);
        float h = hash(floor(grid));
        float spark = (1.0 - smoothstep(0.1, 0.5, length(fract(grid) - 0.5 - (float2(fract(h * 7.3), fract(h * 13.7)) - 0.5) * 0.6))) * step(0.35, h);
        w += float2(sin(h * 31.0) * 0.12, (h - 0.2) * 0.55) * m;
        gain = mix(1.0, spark * (2.0 + sin(t * 9.0 + h * 40.0)), smoothstep(0.0, 0.35, m))
             * (1.0 - smoothstep(0.75, 1.0, m));
    } else if (kind < 3.5) {     // радиоимпульс: волна сходится в точку и разбегается от центра
        float r = 1.2 * (1.0 - m);
        gain = 1.0 - smoothstep(r - 0.2, r + 0.001, abs(uv.x));
        float2 o = float2(uv.x * ext.x / ext.y, uv.y - smoothstep(0.75, 1.0, m) * 0.8);
        float flash = smoothstep(0.55, 0.9, m);
        extra = float3(0.6, 0.95, 1.0) * flash * (exp(-dot(o, o) * 220.0) + 0.25 * exp(-dot(o, o) * 18.0));
        float ring = abs(abs(uv.x) - r);
        extra += float3(0.4, 0.8, 1.0) * exp(-ring * ring * 900.0 - uv.y * uv.y * 30.0) * m * (1.0 - flash);
    } else {                     // северное сияние: ленты вытягиваются в занавеси света
        w.x += 0.05 * sin(uv.y * 5.0 + t) * m;
        w.y *= 1.0 - 0.86 * m;
        float rays = 0.8 + 0.3 * sin(uv.x * 38.0 + t * 1.5 + 2.0 * sin(uv.x * 11.0 - t));
        gain = mix(1.0, max(rays, 0.0) * (1.0 - smoothstep(-0.2, 1.0, uv.y)) * 1.4, m);
    }
    // концы растворяются в темноте
    float ends = 1.0 - smoothstep(0.5, 0.97, abs(uv.x));
    float edge = 1.0 - smoothstep(0.85, 1.05, abs(uv.y));
    float3 col = (silk(w) * gain * ends + extra) * edge;
    col = 1.0 - exp(-col * (1.5 + 0.5 * glow));
    col *= fade;
    return half4(col, max(col.r, max(col.g, col.b)));
}
"""
