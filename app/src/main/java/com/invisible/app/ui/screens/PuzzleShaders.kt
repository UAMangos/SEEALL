package com.invisible.app.ui.screens

/** AGSL-фоны «Живой картины». size — сторона квадратной сцены в px, t — секунды. */

private const val NOISE = """
uniform float size;
uniform float t;
float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float noise(float2 p) {
    float2 i = floor(p); float2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x), mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}
float fbm(float2 p) {
    float v = 0.0; float a = 0.5;
    for (int i = 0; i < 4; i++) { v += a * noise(p); p = p * 2.03 + float2(1.7, 9.2); a *= 0.5; }
    return v;
}
"""

internal const val FIRE_AGSL = NOISE + """
float3 ramp(float v) {
    float3 c = mix(float3(0.0), float3(0.55, 0.03, 0.0), smoothstep(0.02, 0.28, v));
    c = mix(c, float3(1.0, 0.36, 0.0), smoothstep(0.25, 0.55, v));
    c = mix(c, float3(1.0, 0.78, 0.18), smoothstep(0.55, 0.82, v));
    return mix(c, float3(1.0, 0.97, 0.82), smoothstep(0.82, 1.1, v));
}
half4 main(float2 xy) {
    float2 uv = xy / size;
    float flicker = 0.75 + 0.5 * noise(float2(t * 7.0, 3.0));
    // кирпичная кладка, освещённая пламенем
    float2 b = uv * float2(6.0, 11.0);
    b.x += mod(floor(b.y), 2.0) * 0.5;
    float2 cell = fract(b);
    float brick = step(0.04, cell.x) * step(0.08, cell.y);
    float3 wall = mix(float3(0.10, 0.08, 0.07), float3(0.34, 0.12, 0.07) * (0.6 + 0.6 * hash(floor(b))), brick);
    wall *= 0.75 + 0.45 * noise(uv * 60.0);
    float arch = smoothstep(0.37, 0.39, length(float2(uv.x - 0.5, min(uv.y - 0.55, 0.0) * 1.15)));
    wall = mix(float3(0.035, 0.015, 0.01), wall, arch);
    float light = flicker / (1.0 + 9.0 * dot(uv - float2(0.5, 0.75), uv - float2(0.5, 0.75)));
    float3 col = wall * (0.18 + 1.5 * light * float3(1.0, 0.62, 0.35));
    // пламя: шум поднимается вверх и сам себя искажает
    float h = 0.88 - uv.y;
    float2 q = float2(uv.x * 6.0, uv.y * 3.6 + t * 2.3);
    float warp = fbm(q * 1.4 + float2(0.0, t * 1.1));
    float n = fbm(q + warp * 1.3);
    float x = uv.x - 0.5 + (warp - 0.47) * 0.32 * clamp(h * 2.2, 0.0, 1.0);
    float width = 0.31 * clamp(1.0 - h / 0.8, 0.0, 1.0) + 0.01;
    float body = 1.0 - smoothstep(0.15, 1.25, abs(x) / width);
    float heat = body * (1.25 - h * 1.45) + (n - 0.5) * (0.7 + h * 2.2) * body;
    heat *= smoothstep(-0.02, 0.11, h - 0.6 * x * x + (n - 0.5) * 0.1);
    float3 fire = ramp(clamp(heat, 0.0, 1.2));
    col = col * (1.0 - 0.7 * clamp(heat, 0.0, 1.0)) + fire;
    col += float3(0.35, 0.10, 0.0) * flicker * exp(-14.0 * (x * x + (h - 0.12) * (h - 0.12)));
    return half4(half3(min(col, float3(1.0))), 1.0);
}
"""

internal const val WATER_AGSL = NOISE + """
float caustic(float2 p) {
    float a = noise(p + float2(t * 0.45, t * 0.2));
    float c = noise(p * 1.3 - float2(t * 0.3, t * 0.38) + a);
    return pow(1.0 - abs(a - c), 9.0);
}
half4 main(float2 xy) {
    float2 uv = xy / size;
    float3 col = mix(float3(0.20, 0.72, 0.85), float3(0.01, 0.09, 0.24), smoothstep(0.0, 0.95, uv.y));
    // лучи сверху
    float a = (uv.x - 0.45) / (uv.y + 0.55);
    float ray = noise(float2(a * 14.0 + t * 0.35, 1.0)) * noise(float2(a * 27.0 - t * 0.5, 5.0));
    col += float3(0.35, 0.65, 0.6) * ray * (1.0 - smoothstep(0.0, 0.95, uv.y));
    col += float3(0.18, 0.35, 0.35) * caustic(uv * float2(9.0, 16.0)) * (1.0 - smoothstep(0.0, 0.35, uv.y));
    // дальние камни
    float rock = 0.80 - 0.14 * fbm(float2(uv.x * 4.0, 2.0));
    col = mix(col, float3(0.02, 0.14, 0.22), smoothstep(rock, rock + 0.015, uv.y) * 0.8);
    // песок с бликами в перспективе
    float floorY = 0.87 + 0.025 * sin(uv.x * 9.0) + 0.015 * noise(float2(uv.x * 14.0, 0.0));
    if (uv.y > floorY) {
        float depth = uv.y - floorY;
        float3 sand = float3(0.62, 0.50, 0.30) * (0.7 + 0.35 * noise(uv * 130.0) + depth);
        float2 p = float2((uv.x - 0.5) / (depth + 0.12), 1.0 / (depth + 0.09));
        sand += float3(0.55, 0.75, 0.6) * caustic(p * float2(3.0, 1.2)) * 0.55;
        col = sand;
    }
    return half4(half3(min(col, float3(1.0))), 1.0);
}
"""

internal const val SPACE_AGSL = NOISE + """
half4 main(float2 xy) {
    float2 uv = xy / size;
    float3 col = mix(float3(0.01, 0.02, 0.10), float3(0.08, 0.02, 0.20), uv.y);
    float2 q = uv * 3.0 + float2(t * 0.02, 0.0);
    float w = fbm(q * 1.6 - t * 0.015);
    float n = fbm(q + w * 1.6);
    float3 cloud = mix(float3(0.55, 0.12, 0.70), float3(0.05, 0.55, 0.80), smoothstep(0.3, 0.7, w));
    col += cloud * pow(n, 3.0) * 2.2;
    // два слоя мерцающих звёзд
    for (int k = 0; k < 2; k++) {
        float2 g = uv * (k == 0 ? 24.0 : 55.0);
        float2 id = floor(g);
        float r = hash(id + float(k) * 7.0);
        if (r > 0.86) {
            float2 d = fract(g) - 0.5 - (float2(hash(id + 1.3), hash(id + 2.9)) - 0.5) * 0.6;
            float tw = 0.6 + 0.4 * sin(t * (1.0 + 4.0 * hash(id + 5.0)) + r * 40.0);
            col += float3(0.9, 0.93, 1.0) * exp(-dot(d, d) * (k == 0 ? 90.0 : 120.0)) * tw;
        }
    }
    // планета с освещением, полосами, атмосферой и кольцом
    float2 p = uv - float2(0.32, 0.37);
    float2 rp = float2(p.x * 0.95 + p.y * 0.31, -p.x * 0.31 + p.y * 0.95);
    float R = 0.17;
    float len = length(p);
    col += float3(1.0, 0.45, 0.3) * exp(-max(len - R, 0.0) * 38.0) * 0.45 * step(R, len);
    if (len < R) {
        float z = sqrt(R * R - len * len);
        float3 normal = float3(p, z) / R;
        float band = fbm(float2(rp.y * 34.0 + 2.0 * fbm(float2(rp.x * 9.0 + t * 0.05, rp.y * 9.0)), 3.0));
        float3 surface = mix(float3(0.62, 0.20, 0.16), float3(1.0, 0.72, 0.45), band);
        float sun = clamp(dot(normal, normalize(float3(-0.55, -0.55, 0.62))), 0.0, 1.0);
        col = surface * (0.08 + 1.1 * sun);
    }
    float ring = length(float2(rp.x, rp.y * 4.2));
    float inRing = smoothstep(0.21, 0.225, ring) * (1.0 - smoothstep(0.29, 0.305, ring));
    if (inRing > 0.0 && (rp.y > 0.0 || len > R)) {
        col = mix(col, float3(0.95, 0.82, 0.62) * (0.5 + 0.6 * noise(float2(ring * 190.0, 0.0))), inRing * 0.85);
    }
    return half4(half3(min(col, float3(1.0))), 1.0);
}
"""
