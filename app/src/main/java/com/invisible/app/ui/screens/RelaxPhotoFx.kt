package com.invisible.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

internal val ALIVE = listOf("выкл", "живой портрет", "3D-поворот", "улыбка", "кинокамера", "всё вместе", "моргание")

/** Веса движения: дыхание и моргание, поворот, улыбка, камера. */
private val WEIGHTS = arrayOf(
    floatArrayOf(0f, 0f, 0f, 0f), floatArrayOf(1f, 0f, 0f, 0.35f), floatArrayOf(0.3f, 1f, 0f, 0.35f),
    floatArrayOf(0.3f, 0f, 1f, 0f), floatArrayOf(0f, 0f, 0f, 1f), floatArrayOf(1f, 0.7f, 0.5f, 0.8f), floatArrayOf(0f, 0f, 0f, 0f)
)

// Переходы по мотивам открытой коллекции gl-transitions (MIT), переписаны на AGSL
private const val PHOTO_AGSL = """
uniform shader fromImg;
uniform shader toImg;
uniform shader wearImg;
uniform float lids;
uniform float4 rect;
uniform float t;
uniform float pr;
uniform float kind;
uniform float dark;
uniform float busy;
uniform float4 move;
uniform float count;
uniform float4 head[4];
uniform float4 eyes[4];
uniform float4 mouth[4];
uniform float4 lid[4];

float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), f.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), f.x), f.y);
}
float soft(float d) { float k = max(0.0, 1.0 - d); return k * k; }
// веко опускается по форме глаза: кожа над ним растягивается вниз, остальное на месте
float closeLid(float2 d, float2 size, float b) {
    float x = d.x / max(size.x * 0.62, 1.0);
    if (b <= 0.0 || abs(x) >= 1.0) return d.y;
    float k = 1.0 - x * x;
    float a = size.y * 0.62 * k;
    float top = -a - size.x * 0.3 * k;
    float edge = -a + 2.0 * a * b;
    if (d.y <= top || d.y >= edge) return d.y;
    return top + (d.y - top) * (-a - top) / max(edge - top, 0.001);
}

half4 main(float2 xy) {
    float2 uv = (xy - rect.xy) / rect.zw;
    if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) return half4(0.0);
    float cam = move.w;
    float2 mid = rect.xy + rect.zw * 0.5;
    float zoom = 1.0 + cam * (0.08 + 0.06 * sin(t * 0.35));
    float2 p = mid + (xy - mid) / zoom + cam * float2(sin(t * 0.23), cos(t * 0.31)) * rect.z * 0.018;

    float ph = mod(t, 4.3);
    float blink = ph < 0.28 ? sin(ph / 0.28 * 3.14159) * min(move.x, 1.0) : 0.0;
    if (lids > 0.0) {
        // только моргание: чаще и с полным закрытием глаз, иногда дважды подряд
        float a = mod(t, 3.1);
        float b = mod(t, 9.3) - 0.45;
        blink = a < 0.34 ? sin(a / 0.34 * 3.14159) : (b > 0.0 && b < 0.34 ? sin(b / 0.34 * 3.14159) : 0.0);
        blink *= min(lids, 1.0);
    }
    float smile = move.z * (0.5 - 0.5 * cos(t * 1.4)) + move.x * 0.25 * smoothstep(0.6, 1.0, sin(t * 0.5));

    float2 wp = p;
    for (int i = 0; i < 4; i++) {
        if (float(i) < count) {
            float4 h = head[i];
            float w = h.z;
            float ca = cos(h.w);
            float sa = sin(h.w);
            float2 d = p - h.xy;
            float2 q = float2(d.x * ca + d.y * sa, d.y * ca - d.x * sa);
            float depth = smoothstep(1.35, 0.0, length(q / (float2(0.85, 1.1) * w)));
            q.x -= w * depth * (move.x * 0.018 * sin(t * 0.7) + move.y * 0.11 * depth * sin(t * 0.9));
            q.y -= w * depth * (move.x * 0.012 * sin(t * 1.6) + move.y * 0.04 * depth * sin(t * 0.6));
            // вещи двигаются вместе с головой, но не моргают и не улыбаются
            wp += float2(q.x * ca - q.y * sa, q.x * sa + q.y * ca) - d;
            for (int side = 0; side < 2; side++) {
                float2 ep = (side == 0 ? eyes[i].xy : eyes[i].zw) - h.xy;
                float2 e = float2(ep.x * ca + ep.y * sa, ep.y * ca - ep.x * sa);
                float2 size = side == 0 ? lid[i].xy : lid[i].zw;
                q.y = e.y + closeLid(q - e, size, blink);
                float2 mp = (side == 0 ? mouth[i].xy : mouth[i].zw) - h.xy;
                float2 m = float2(mp.x * ca + mp.y * sa, mp.y * ca - mp.x * sa);
                float f = soft(length(q - m) / (w * 0.26)) * smile * w;
                q.y += 0.09 * f;
                q.x -= (side == 0 ? -0.04 : 0.04) * f;
            }
            p = h.xy + float2(q.x * ca - q.y * sa, q.x * sa + q.y * ca);
        }
    }

    half4 col = toImg.eval(p);
    if (pr < 1.0) {
        half4 old = dark > 0.5 ? half4(0.02, 0.03, 0.05, 1.0) : fromImg.eval(p);
        float aspect = rect.w / rect.z;
        if (kind < 0.5) {
            float d = pr * 1.4 - 0.2 - uv.x - (uv.y - 0.5) * 0.18;
            float glow = exp(-abs(d) * 45.0);
            col = d > 0.0 ? col : old;
            col.r = mix(col.r, toImg.eval(p + float2(rect.z * 0.025 * glow, 0.0)).r, glow);
            col.rgb += half3(0.0, 0.95, 1.0) * glow;
            col.rgb += half3(0.0, 0.3, 0.4) * step(0.0, -d) * exp(d * 9.0) * step(0.7, fract(uv.y * 70.0));
        } else if (kind < 1.5) {
            float2 v = (uv - 0.5) * float2(1.0, aspect);
            float len = length(v);
            float d = pr * (length(float2(0.5, aspect * 0.5)) + 0.25) - len;
            float wave = exp(-d * d * 160.0);
            float2 bend = v / max(len, 0.001) * wave * rect.z * 0.05;
            col = d > 0.0 ? toImg.eval(p - bend) : (dark > 0.5 ? old : fromImg.eval(p - bend));
            col.rgb += half3(0.5, 0.7, 1.0) * wave * 0.55 * (1.0 - pr);
        } else if (kind < 2.5) {
            float2 v = uv * float2(5.0, 5.0 * aspect);
            float n = noise(v) * 0.65 + noise(v * 2.7 + t) * 0.35;
            float d = pr * 1.3 - 0.15 - n;
            col = d > 0.0 ? col : old;
            float glow = exp(-abs(d) * 28.0) * smoothstep(0.0, 0.1, pr) * (1.0 - smoothstep(0.9, 1.0, pr));
            col.rgb += mix(half3(1.0, 0.1, 0.55), half3(0.2, 0.7, 1.0), noise(v * 1.5)) * glow * 1.3;
        } else {
            float2 v = uv * float2(14.0, 14.0 * aspect);
            float2 cell = floor(v);
            float lp = clamp((pr * 1.6 - hash(cell) * 0.35 - (cell.y / (14.0 * aspect)) * 0.25) * 2.2, 0.0, 1.0);
            float2 f = abs(fract(v) - 0.5);
            float inside = step(max(f.x, f.y), lp * 0.5);
            col = inside > 0.5 ? col : old;
            col.rgb += half3(0.1, 0.9, 1.0) * inside * (1.0 - lp) * 0.9;
        }
    }

    half4 wear = wearImg.eval(wp);
    col.rgb = wear.rgb + col.rgb * (1.0 - wear.a);

    if (cam > 0.0) {
        float s = uv.x + uv.y * 0.4 - fract(t * 0.11) * 2.6 + 0.5;
        col.rgb += half3(1.0, 0.85, 0.65) * exp(-s * s * 22.0) * 0.16 * cam;
        for (int l = 0; l < 2; l++) {
            float n = 6.0 + float(l) * 5.0;
            float2 v = uv * float2(n, n * rect.w / rect.z) + float2(sin(t * 0.2) * 0.4, t * (0.12 + float(l) * 0.1));
            float2 cell = floor(v);
            float r = hash(cell + float(l) * 17.0);
            float d = length(fract(v) - 0.5 - (float2(r, fract(r * 7.3)) - 0.5) * 0.6);
            col.rgb += half3(1.0, 0.9, 0.75) * smoothstep(0.14, 0.0, d) * step(0.6, r) * (0.25 + 0.2 * sin(t * 2.0 + r * 30.0)) * cam;
        }
        col.rgb *= 1.0 - cam * 0.45 * smoothstep(0.35, 0.8, length(uv - 0.5));
    }
    if (busy > 0.5) {
        float d = uv.y - (0.5 - 0.5 * cos(t * 3.0));
        col.rgb = col.rgb * 0.6 + half3(0.0, 0.9, 1.0) * exp(-abs(d) * 35.0);
    }
    col.a = 1.0;
    return col;
}
"""

@Composable
internal fun PhotoStage(bmp: Bitmap, faces: List<FaceMap>, alive: Int, strength: Float, busy: Boolean, wear: Bitmap?, modifier: Modifier) {
    val time = rememberRelaxTime()
    val shader = remember { RuntimeShader(PHOTO_AGSL) }
    val paint = remember { Paint().apply { this.shader = shader } }
    val progress = remember { Animatable(0f) }
    var shown by remember { mutableStateOf<Pair<Bitmap?, Bitmap>>(null to bmp) }
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(bmp) {
        if (shown.second !== bmp) {
            turn++
            progress.snapTo(0f)
            shown = shown.second to bmp
        }
        progress.animateTo(1f, tween(1600, easing = LinearEasing))
    }
    val (old, new) = shown
    fun clamp(b: Bitmap) = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    val sameSize = old != null && old.width == new.width && old.height == new.height
    val toShader = remember(new) { clamp(new) }
    val fromShader = remember(shown) { clamp(if (sameSize) old!! else new) }
    val empty = remember { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }
    val wearShader = remember(wear) {
        BitmapShader(wear ?: empty, Shader.TileMode.DECAL, Shader.TileMode.DECAL).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }
    val matrix = remember { Matrix() }
    val head = remember { FloatArray(16) }
    val eyes = remember { FloatArray(16) }
    val mouth = remember { FloatArray(16) }
    val lid = remember { FloatArray(16) }

    Canvas(modifier) {
        val t = time.value
        val k = minOf(size.width / new.width, size.height / new.height)
        val w = new.width * k
        val h = new.height * k
        val left = (size.width - w) / 2f
        val top = (size.height - h) / 2f
        matrix.setScale(k, k)
        matrix.postTranslate(left, top)
        toShader.setLocalMatrix(matrix)
        fromShader.setLocalMatrix(matrix)
        wearShader.setLocalMatrix(matrix)
        shader.setScene(faces, alive, strength, t, left, top, w, h, k, head, eyes, mouth, lid)
        shader.setFloatUniform("pr", progress.value)
        shader.setFloatUniform("kind", (turn % 4).toFloat())
        shader.setFloatUniform("dark", if (sameSize) 0f else 1f)
        shader.setFloatUniform("busy", if (busy) 1f else 0f)
        shader.setInputShader("fromImg", fromShader)
        shader.setInputShader("toImg", toShader)
        shader.setInputShader("wearImg", wearShader)
        drawIntoCanvas { it.nativeCanvas.drawRect(left, top, left + w, top + h, paint) }
    }
}

/** Лица и движение для кадра в момент t: общее для экрана и для GIF. */
private fun RuntimeShader.setScene(
    faces: List<FaceMap>, alive: Int, strength: Float, t: Float, left: Float, top: Float, w: Float, h: Float, k: Float,
    head: FloatArray, eyes: FloatArray, mouth: FloatArray, lid: FloatArray
) {
    val shader = this
        val count = minOf(4, faces.size)
        for (i in 0 until count) {
            val f = faces[i]
            fun put(a: FloatArray, at: Int, p: PointF) {
                a[at] = left + (p.x * f.tiltX - p.y * f.tiltY) * k
                a[at + 1] = top + (p.y * f.tiltX + p.x * f.tiltY) * k
            }
            put(head, i * 4, f.center)
            head[i * 4 + 2] = f.width * k
            head[i * 4 + 3] = kotlin.math.atan2(f.tiltY, f.tiltX)
            put(eyes, i * 4, f.leftEye)
            put(eyes, i * 4 + 2, f.rightEye)
            put(mouth, i * 4, f.mouthLeft)
            put(mouth, i * 4 + 2, f.mouthRight)
            lid[i * 4] = f.leftEyeW * k
            lid[i * 4 + 1] = f.leftEyeH * k
            lid[i * 4 + 2] = f.rightEyeW * k
            lid[i * 4 + 3] = f.rightEyeH * k
        }
        val m = WEIGHTS[alive]
        shader.setFloatUniform("lids", if (alive == ALIVE.lastIndex) minOf(strength, 1.3f) else 0f)
        shader.setFloatUniform("rect", left, top, w, h)
        shader.setFloatUniform("t", t)
        shader.setFloatUniform("move", m[0] * strength, m[1] * strength, m[2] * strength, m[3] * minOf(strength, 1.3f))
        shader.setFloatUniform("count", count.toFloat())
        shader.setFloatUniform("head", head)
        shader.setFloatUniform("eyes", eyes)
        shader.setFloatUniform("mouth", mouth)
        shader.setFloatUniform("lid", lid)
}

/** Рисует кадры эффекта вне экрана на GPU и отдаёт их по одному. */
internal fun renderFrames(
    photo: Bitmap, faces: List<FaceMap>, alive: Int, strength: Float, wear: Bitmap?,
    maxSide: Int, count: Int, fps: Float, frame: (Int, Bitmap) -> Unit
) {
    val k = minOf(1f, maxSide.toFloat() / maxOf(photo.width, photo.height))
    val w = (photo.width * k).toInt().coerceAtLeast(1)
    val h = (photo.height * k).toInt().coerceAtLeast(1)
    val matrix = Matrix().apply { setScale(w / photo.width.toFloat(), h / photo.height.toFloat()) }
    fun input(b: Bitmap, mode: Shader.TileMode) = BitmapShader(b, mode, mode).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
        setLocalMatrix(matrix)
    }
    val shader = RuntimeShader(PHOTO_AGSL)
    val image = input(photo, Shader.TileMode.CLAMP)
    shader.setInputShader("fromImg", image)
    shader.setInputShader("toImg", image)
    shader.setInputShader("wearImg", input(wear ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888), Shader.TileMode.DECAL))
    shader.setFloatUniform("pr", 1f)
    shader.setFloatUniform("kind", 0f)
    shader.setFloatUniform("dark", 0f)
    shader.setFloatUniform("busy", 0f)
    val head = FloatArray(16)
    val eyes = FloatArray(16)
    val mouth = FloatArray(16)
    val lid = FloatArray(16)
    val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 1,
        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
    val node = RenderNode("gif").apply { setPosition(0, 0, w, h) }
    val renderer = HardwareRenderer()
    try {
        renderer.setSurface(reader.surface)
        renderer.setContentRoot(node)
        val paint = Paint()
        for (i in 0 until count) {
            shader.setScene(faces, alive, strength, i / fps, 0f, 0f, w.toFloat(), h.toFloat(), w / photo.width.toFloat(), head, eyes, mouth, lid)
            paint.shader = shader
            node.beginRecording().drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            node.endRecording()
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            reader.acquireNextImage().use { img ->
                val buffer = img.hardwareBuffer!!
                frame(i, Bitmap.wrapHardwareBuffer(buffer, null)!!.copy(Bitmap.Config.ARGB_8888, false))
                buffer.close()
            }
        }
    } finally {
        renderer.destroy()
        reader.close()
    }
}
