package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import jp.co.cyberagent.android.gpuimage.GPUImage
import jp.co.cyberagent.android.gpuimage.filter.GPUImageFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageKuwaharaFilter

private const val HEAD = """
precision highp float;
varying highp vec2 textureCoordinate;
uniform sampler2D inputImageTexture;
vec3 tex(vec2 p) { return texture2D(inputImageTexture, p).rgb; }
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
float sobel(vec2 p, vec2 d) {
    float a = lum(tex(p + vec2(-d.x, -d.y))), b = lum(tex(p + vec2(0.0, -d.y))), c = lum(tex(p + vec2(d.x, -d.y)));
    float l = lum(tex(p + vec2(-d.x, 0.0))), r = lum(tex(p + vec2(d.x, 0.0)));
    float e = lum(tex(p + vec2(-d.x, d.y))), f = lum(tex(p + vec2(0.0, d.y))), g = lum(tex(p + vec2(d.x, d.y)));
    float gx = c + 2.0 * r + g - a - 2.0 * l - e;
    float gy = e + 2.0 * f + g - a - 2.0 * b - c;
    return sqrt(gx * gx + gy * gy);
}
"""

/** step — «один пиксель» эскиза, одинаковый на вид при любом размере фото. */
private fun custom(src: Bitmap, body: String): GPUImageFilter {
    val s = maxOf(src.width, src.height) / 720f
    val step = "const vec2 px = vec2(" + (s / src.width) + ", " + (s / src.height) + ");\n"
    return GPUImageFilter(GPUImageFilter.NO_FILTER_VERTEX_SHADER, HEAD + step + body)
}

/** Мульт: сглаживание с сохранением краёв, мягкие ступени света и тонкий контур. */
private const val CARTOON = """
void main() {
    vec2 p = textureCoordinate;
    vec3 c = tex(p);
    vec3 sum = c;
    float total = 1.0;
    for (int x = -4; x <= 4; x++) {
        for (int y = -4; y <= 4; y++) {
            vec3 s = tex(p + vec2(float(x), float(y)) * px * 1.6);
            vec3 d = s - c;
            float w = exp(-dot(d, d) * 28.0 - float(x * x + y * y) * 0.06);
            sum += s * w;
            total += w;
        }
    }
    vec3 col = sum / total;
    float l = lum(col);
    float n = l * 6.0;
    float q = (floor(n) + smoothstep(0.35, 0.65, fract(n))) / 6.0;
    col *= (q + 0.06) / (l + 0.06);
    col = mix(vec3(lum(col)), col, 1.25);
    float line = smoothstep(0.28, 0.62, sobel(p, px * 1.1));
    gl_FragColor = vec4(mix(col, vec3(0.08, 0.05, 0.05), line * 0.9), 1.0);
}
"""

/** Карандаш: «осветление основы» плюс штриховка в тенях. */
private const val PENCIL = """
void main() {
    vec2 p = textureCoordinate;
    float g = lum(tex(p));
    float blur = 0.0;
    float total = 0.0;
    for (int x = -4; x <= 4; x++) {
        for (int y = -4; y <= 4; y++) {
            float w = exp(-float(x * x + y * y) * 0.09);
            blur += lum(tex(p + vec2(float(x), float(y)) * px * 2.0)) * w;
            total += w;
        }
    }
    blur /= total;
    float k = pow(clamp((g + 0.01) / (blur + 0.02), 0.0, 1.0), 4.0);
    vec2 q = p / px;
    float hatch = smoothstep(0.55, 1.0, abs(sin((q.x + q.y) * 0.9)));
    k *= 1.0 - hatch * (1.0 - smoothstep(0.1, 0.55, g)) * 0.45;
    k *= 0.82 + 0.18 * smoothstep(0.0, 0.7, g);
    gl_FragColor = vec4(vec3(k) * vec3(0.99, 0.975, 0.95), 1.0);
}
"""

private const val NEON = """
void main() {
    vec2 p = textureCoordinate;
    float core = smoothstep(0.12, 0.7, sobel(p, px));
    float glow = smoothstep(0.1, 1.2, (sobel(p, px * 3.0) + sobel(p, px * 6.0)) * 0.5);
    vec3 tint = mix(vec3(1.0, 0.1, 0.85), vec3(0.0, 0.95, 1.0), smoothstep(0.15, 0.85, p.x));
    vec3 col = vec3(0.02, 0.025, 0.05) + tex(p) * 0.08 + tint * (core * 1.2 + glow * 0.6) + vec3(core * core * 0.5);
    gl_FragColor = vec4(col, 1.0);
}
"""

/** Номера стилей: 0 оригинал, 1 мульт, 2 масло, 3 карандаш, 4 неон. */
internal fun stylize(context: Context, src: Bitmap, style: Int): Bitmap {
    if (style == 0) return src
    return runCatching {
        GPUImage(context).apply {
            setFilter(when (style) {
                1 -> custom(src, CARTOON)
                2 -> GPUImageKuwaharaFilter(6)
                3 -> custom(src, PENCIL)
                else -> custom(src, NEON)
            })
        }.getBitmapWithFilterApplied(src)
    }.getOrDefault(src)
}

/** Смешивает стиль с оригиналом по силе и бережёт глаза и губы на найденных лицах. */
internal fun blendStyle(src: Bitmap, styled: Bitmap, style: Int, amount: Float, faces: List<FaceMap>): Bitmap {
    if (style == 0 || styled === src) return src
    val out = src.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(out)
    canvas.drawBitmap(styled, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (amount * 255).toInt().coerceIn(0, 255) })
    val keep = when (style) { 1 -> 0.55f; 2 -> 0.65f; 3 -> 0.3f; else -> 0f }
    if (keep == 0f) return out
    val photo = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    faces.forEach { f ->
        fun spot(x: Float, y: Float, r: Float) {
            // из выпрямленных координат обратно в пиксели фото
            val cx = x * f.tiltX - y * f.tiltY
            val cy = y * f.tiltX + x * f.tiltY
            val a = (keep * 255).toInt() shl 24
            val fade = RadialGradient(cx, cy, r.coerceAtLeast(1f), intArrayOf(a, a, 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            paint.shader = ComposeShader(photo, fade, PorterDuff.Mode.DST_IN)
            canvas.drawCircle(cx, cy, r, paint)
        }
        spot(f.leftEye.x, f.leftEye.y, f.leftEyeW * 1.1f)
        spot(f.rightEye.x, f.rightEye.y, f.rightEyeW * 1.1f)
        spot(f.mouth.x, f.mouth.y, (f.mouthRight.x - f.mouthLeft.x) * 0.75f)
    }
    return out
}
