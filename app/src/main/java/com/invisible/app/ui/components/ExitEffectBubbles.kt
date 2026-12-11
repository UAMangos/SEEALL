package com.invisible.app.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import com.invisible.app.audio.AudioEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Полная длительность эффекта, мс. Звук AudioEngine.playExit() рассчитан на те же моменты:
 * дрожь 0-0,58 с, мелкие пиксели 0,58-1,66 с, крупные 1,66-2,69 с, спираль 2,69-4,86 с,
 * сжатие ядра 4,86-5,18 с, ударная волна 5,18-6,21 с, гашение 6,08-6,4 с.
 */
private const val PLASMA_MS = 6400

/** Конец дрожи экрана, доля p. */
private const val TREMBLE_END = 0.09f

/** Начало и конец «лестницы» размеров пикселей (мелкие -> крупные), доля p. */
private const val PIX_START = 0.09f
private const val PIX_END = 0.42f

/** Размеры блоков по ступеням, px на экране 1080 по короткой стороне (масштабируются под экран). */
private val PIX_STEPS = floatArrayOf(2f, 3f, 4f, 6f, 8f, 12f, 16f, 24f, 32f, 40f)

/** Начало спирали (мозаика начинает закручиваться и втягиваться), доля p. */
private const val COLLAPSE_START = 0.42f

/** Конец коллапса (содержимое экрана полностью втянуто в ядро), доля p. */
private const val COLLAPSE_END = 0.76f

/** Начало ударной волны, доля p (сразу после короткого сжатия ядра). */
private const val WAVE_START = 0.81f

/** Конец движения ударной волны, доля p. */
private const val WAVE_END = 0.97f

/** Начало финального гашения в чёрный, доля p. */
private const val FADE_START = 0.95f

/** Максимальный оборот закрутки в центре, радиан (около двух витков). */
private const val TWIST_MAX = 12.5f

/** Максимальный размах дрожи экрана, px (на экране 1080). */
private const val SHAKE_PX = 8f

/** Максимальный разброс цветовых каналов при дрожи, px (на экране 1080). */
private const val CHROMA_PX = 5.5f

/** Снимок экрана не больше этой стороны, px (на 1080x2400 снимок идёт в полном разрешении). */
private const val PLASMA_MAX_SIDE = 2400f

/** Сколько ждём снимок экрана, мс; не дождались, коллапс идёт без картинки (тёмная пустота и ядро). */
private const val PLASMA_CAPTURE_TIMEOUT_MS = 400L

/**
 * AGSL: один полноэкранный проход.
 *
 * Сценарий: дрожь экрана (смещение и лёгкий разброс цветов) -> распад на пиксели (блоки растут ступенями от
 * мелких к крупным, у крупных тонкая неоновая кромка и мерцание) -> мозаика закручивается и втягивается к центру
 * (обратное отображение с масштабом m 1 -> 0 и закруткой; три отсчёта с чуть разным углом дают вращательное
 * размытие) -> плазменное ядро: белое горячее пятно, голубое гало и спиральные «рукава» -> одна ударная волна ->
 * гашение (uB.w). Картинка по мере втягивания окрашивается в голубой неон.
 *
 * uRes — размер экрана, px; uK — пикселей снимка на пиксель экрана; uA = (m, закрутка рад, радиус ядра px, энергия ядра);
 * uB = (время с, радиус волны px, яркость волны, затемнение); uP = (размер блока px, яркость кромки блоков,
 * разброс цветов px, зерно мерцания); uShake — смещение дрожи, px; uSm — размах вращательного размытия;
 * uHas — есть ли снимок.
 *
 * Выборка дорогая только там, где нужна: блоков меньше 8 px — одна точка, крупнее — четыре; разброс цветов
 * (три выборки) только в начале; вне кадра выборки пропускаются.
 */
private const val PLASMA_AGSL = """
uniform shader uTex;
uniform float2 uRes;
uniform float2 uK;
uniform float4 uA;
uniform float4 uB;
uniform float4 uP;
uniform float2 uShake;
uniform float uSm;
uniform float uHas;

half3 tx(float2 s) {
    return uTex.eval(clamp(s, float2(0.0), uRes - 1.0) * uK).rgb;
}

// цвет блока: среднее по четырём точкам (у крупных), мерцание и неоновая кромка
half3 blk(float2 s) {
    float b = uP.x;
    if (b < 1.5) {
        return tx(s);
    }
    float2 id = floor(s / b);
    float2 ctr = (id + 0.5) * b;
    half3 col;
    if (b < 8.0) {
        col = tx(ctr);
    } else {
        float o = b * 0.25;
        col = (tx(ctr + float2(-o, -o)) + tx(ctr + float2(o, -o)) + tx(ctr + float2(-o, o)) + tx(ctr + float2(o, o))) * 0.25;
    }
    float h = fract(sin(dot(id, float2(12.9898, 78.233)) + uP.w * 3.17) * 43758.5453);
    col *= half(1.0 + (h - 0.5) * 0.22);
    float2 f = fract(s / b);
    float2 e = min(f, 1.0 - f);
    float d = min(e.x, e.y) * b;
    float edge = smoothstep(1.6, 0.0, d) * uP.y;
    float lum = float(dot(col, half3(0.30, 0.59, 0.11)));
    col += half3(0.0, 0.953, 1.0) * half(edge * (0.10 + 0.9 * lum));
    return col;
}

half4 main(float2 fc) {
    float2 c = uRes * 0.5;
    float2 p = fc - c;
    float r = length(p);
    float r0 = length(c);
    float m = uA.x;
    float mm = max(m, 0.02);
    float rn = r / (r0 * mm);
    float inv = 1.0 - clamp(rn, 0.0, 1.0);
    float tw = uA.y * inv * inv;
    float2 q = p / mm;

    // содержимое экрана: дрожь, пиксели, закрутка и втягивание
    half3 acc = half3(0.0);
    float cov = 0.0;
    if (uHas > 0.5 && m > 0.02) {
        float fade = smoothstep(0.02, 0.12, m);
        if (uA.y < 0.001) {
            // до спирали: одна выборка (при разбросе цветов три)
            float2 s = c + q + uShake;
            float2 e = min(s, uRes - s);
            float cv = clamp(min(e.x, e.y), 0.0, 1.0);
            if (cv > 0.0) {
                half3 col;
                if (uP.z > 0.3) {
                    col = half3(blk(s + float2(uP.z, 0.0)).r, blk(s).g, blk(s - float2(uP.z, 0.0)).b);
                } else {
                    col = blk(s);
                }
                acc = col * half(cv * fade);
                cov = cv * fade;
            }
        } else {
            // спираль: три отсчёта с разным углом дают вращательное размытие
            fade *= 0.33333334;
            for (int i = 0; i < 3; i++) {
                float a = tw * (1.0 + (float(i) - 1.0) * uSm);
                float cs = cos(a);
                float sn = sin(a);
                float2 s = c + float2(q.x * cs - q.y * sn, q.x * sn + q.y * cs) + uShake;
                float2 e = min(s, uRes - s);
                float cv = clamp(min(e.x, e.y), 0.0, 1.0);
                if (cv > 0.0) {
                    acc += blk(s) * half(cv * fade);
                    cov += cv * fade;
                }
            }
        }
    }

    // поглощение: чем ближе к ядру и чем дальше коллапс, тем сильнее картинка уходит в голубой неон
    float k = 1.0 - m;
    float tint = clamp(0.50 * k * k + 0.55 * inv * inv * k, 0.0, 1.0);
    half3 cy = half3(0.0, 0.953, 1.0);
    float lum = float(dot(acc, half3(0.30, 0.59, 0.11)));
    half3 content = mix(acc, cy * half(cov * (0.30 + 1.2 * lum)), half(tint));

    half3 col = half3(0.010, 0.016, 0.034) * half(1.0 - cov) + content;

    // плазменное ядро
    float cr = max(uA.z, 1.0);
    float en = uA.w;
    float pulse = 1.0 + 0.07 * sin(uB.x * 11.0);
    float hot = exp(-(r * r) / (cr * cr * 0.9)) * pulse;
    float halo = exp(-r / (cr * 2.6)) * 0.55;
    float ang = atan(p.y, p.x);
    float arms = (0.5 + 0.5 * sin(ang * 3.0 - log(r + 1.0) * 6.0 + uB.x * 8.0)) * exp(-r / (cr * 5.0)) * 0.45;
    half3 white = half3(1.0);
    half3 add = cy * half((halo + arms) * en) + mix(cy, white, half(0.75)) * half(hot * en * 1.6);

    // одна ударная волна
    float wa = uB.z;
    if (wa > 0.001) {
        float wr = uB.y;
        float dd = r - wr;
        float th = 2.5 + wr * 0.012;
        float thin = exp(-(dd * dd) / (th * th));
        float wide = exp(-(dd * dd) / (th * th * 60.0));
        float trail = exp(-max(wr - r, 0.0) / (wr * 0.18 + 1.0)) * step(r, wr);
        add += (mix(cy, white, half(0.85)) * half(thin * 1.5) + cy * half(wide * 0.55 + trail * 0.10)) * half(wa);
    }

    col = (col + add) * half(1.0 - uB.w);
    return half4(clamp(col, half3(0.0), half3(1.0)), 1.0);
}
"""

private fun plasmaSmooth(x: Float): Float {
    val t = if (x < 0f) 0f else if (x > 1f) 1f else x
    return t * t * (3f - 2f * t)
}

private tailrec fun Context.plasmaActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.plasmaActivity()
    else -> null
}

/**
 * Всё, что нужно эффекту и создаётся один раз: шейдер с кистью и снимок экрана. В кадре выделений памяти нет:
 * меняются только uniform-ы одного шейдера, снимок делается один раз до старта анимации.
 */
@SuppressLint("NewApi")
private class PlasmaGfx {
    val shader = RuntimeShader(PLASMA_AGSL)
    val brush = ShaderBrush(shader)

    /** Снимок сделан (или признан невозможным): можно рисовать. */
    var ready = false
    var hasTex = false
    var texW = 1
    var texH = 1

    init {
        // заглушка 1x1: у RuntimeShader все дочерние шейдеры обязаны быть заданы
        shader.setInputShader("uTex", linear(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
        shader.setFloatUniform("uHas", 0f)
        shader.setFloatUniform("uK", 1f, 1f)
        shader.setFloatUniform("uP", 1f, 0f, 0f, 0f)
        shader.setFloatUniform("uShake", 0f, 0f)
    }

    private fun linear(b: Bitmap): BitmapShader {
        val s = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        s.filterMode = BitmapShader.FILTER_MODE_LINEAR
        return s
    }

    /** Один раз снимает окно (PixelCopy) до начала эффекта, чтобы закручивать настоящее содержимое экрана. */
    suspend fun capture(view: View) {
        try {
            val act = view.context.plasmaActivity()
            val w = view.rootView.width
            val h = view.rootView.height
            if (act != null && w > 0 && h > 0) {
                val s = min(1f, PLASMA_MAX_SIDE / max(w, h).toFloat())
                val bw = max(1, (w * s).roundToInt())
                val bh = max(1, (h * s).roundToInt())
                val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                val code = withTimeoutOrNull(PLASMA_CAPTURE_TIMEOUT_MS) {
                    suspendCancellableCoroutine<Int> { cont ->
                        try {
                            PixelCopy.request(
                                act.window, bmp,
                                { c -> if (cont.isActive) cont.resume(c) },
                                Handler(Looper.getMainLooper())
                            )
                        } catch (e: IllegalArgumentException) {
                            if (cont.isActive) cont.resume(-1)
                        }
                    }
                }
                if (code == PixelCopy.SUCCESS) {
                    shader.setInputShader("uTex", linear(bmp))
                    shader.setFloatUniform("uHas", 1f)
                    texW = bw
                    texH = bh
                    hasTex = true
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            hasTex = false
        }
        ready = true
    }
}

/**
 * Эффект «Плазменный коллапс», 6,4 секунды: дрожь экрана, распад на пиксели (мелкие -> крупные), мозаика
 * закручивается в спираль и втягивается в голубое неоновое ядро, короткое сжатие ядра, одна неоновая
 * ударная волна от центра за край экрана и гашение в чёрный. Один полноэкранный шейдер.
 * Время дрожи, ядра и волны идёт от единого кадрового таймера frameSeconds(); ход эффекта p — от Animatable.
 * Имя и сигнатура прежние, вызывающий код не меняется.
 */
@Composable
fun ExitOverlayBubbles(onDone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val clock = frameSeconds()
    val view = LocalView.current
    val gfx = remember { PlasmaGfx() }
    LaunchedEffect(Unit) {
        gfx.capture(view)
        AudioEngine.playExit()
        progress.animateTo(1f, tween(PLASMA_MS, easing = LinearEasing))
        delay(250)
        onDone()
    }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { } }
            .drawBehind { drawPlasmaExit(progress.value, clock.value, gfx) }
    )
}
/**
 * Один кадр эффекта. p — ход 0..1; time — кадровое время, с (для дрожи, ядра и мерцания блоков).
 * Фазы: дрожь (0..TREMBLE_END), «лестница» пикселей (PIX_START..PIX_END), спираль (COLLAPSE_START..COLLAPSE_END),
 * сжатие ядра, ударная волна (WAVE_START..WAVE_END) и гашение (FADE_START..1).
 */
private fun DrawScope.drawPlasmaExit(p: Float, time: Float, g: PlasmaGfx) {
    if (!g.ready) return
    val w = size.width
    val h = size.height
    val u = density
    val r0 = sqrt(w * w + h * h) * 0.5f
    val sc = min(w, h) / 1080f

    // дрожь: нарастает до конца TREMBLE_END, затем затухает к началу крупных блоков
    val shakeRamp = plasmaSmooth(p / TREMBLE_END) * (1f - plasmaSmooth((p - TREMBLE_END) / 0.21f))
    val shakeA = SHAKE_PX * sc * shakeRamp
    val shx = shakeA * (sin(time * 52f) * 0.6f + sin(time * 97f + 1.3f) * 0.4f)
    val shy = shakeA * (sin(time * 61f + 0.7f) * 0.6f + sin(time * 113f) * 0.4f)

    // разброс цветовых каналов: только в начале, пока блоки мелкие
    val chromaRamp = plasmaSmooth(p / TREMBLE_END) * (1f - plasmaSmooth((p - TREMBLE_END) / 0.17f))
    val chroma = CHROMA_PX * sc * chromaRamp

    // «лестница» пикселей: размер блока меняется скачками, а не плавно
    val steps = PIX_STEPS.size
    val stepIdx = if (p < PIX_START) -1 else min(steps - 1, ((p - PIX_START) / (PIX_END - PIX_START) * steps).toInt())
    val block = if (stepIdx < 0) 1f else max(2f, PIX_STEPS[stepIdx] * sc)
    val seed = (max(stepIdx, 0) * 7 + (time * 10f).toInt() % 97).toFloat()

    // неоновая кромка блоков растёт вместе с размером и слабеет к концу спирали
    val kc = ((p - COLLAPSE_START) / (COLLAPSE_END - COLLAPSE_START)).coerceIn(0f, 1f)
    val edgeSize = if (stepIdx < 0) 0f else plasmaSmooth((PIX_STEPS[stepIdx] - 6f) / 34f)
    val edge = 0.9f * edgeSize * (1f - 0.5f * kc)

    // коллапс: медленный старт и всё более сильное втягивание
    val kk = kc.pow(2.2f)
    val m = 1f - kk
    val twist = TWIST_MAX * kc.pow(1.4f)
    val smear = 0.03f + 0.10f * kc

    // ядро: загорается вместе со спиралью, растёт, коротко сжимается и после волны гаснет
    val coreR: Float
    val energy: Float
    if (p < COLLAPSE_END) {
        coreR = u * (3f + 30f * kk.pow(1.1f))
        energy = (0.20f + 0.80f * kk) * plasmaSmooth(kc / 0.15f)
    } else if (p < WAVE_START) {
        val s = plasmaSmooth((p - COLLAPSE_END) / (WAVE_START - COLLAPSE_END))
        coreR = u * (33f - 20f * s)
        energy = 1f + 0.5f * s
    } else {
        val wv = ((p - WAVE_START) / (WAVE_END - WAVE_START)).coerceIn(0f, 1f)
        val inv = 1f - wv
        coreR = u * 13f * (1f - 0.6f * plasmaSmooth(wv))
        energy = 1.5f * inv * inv
    }

    // одна ударная волна: быстро выходит из центра за край экрана, истончаясь и тускнея
    var waveR = 0f
    var waveA = 0f
    if (p >= WAVE_START && p < WAVE_END) {
        val wv = (p - WAVE_START) / (WAVE_END - WAVE_START)
        val inv = 1f - wv
        waveR = u * 13f + r0 * 1.15f * (1f - inv * inv * inv)
        waveA = inv.pow(1.2f)
    }

    val fade = plasmaSmooth((p - FADE_START) / (1f - FADE_START))

    val sh = g.shader
    sh.setFloatUniform("uRes", w, h)
    sh.setFloatUniform("uK", g.texW / w, g.texH / h)
    sh.setFloatUniform("uA", m, twist, coreR, energy)
    sh.setFloatUniform("uB", time, waveR, waveA, fade)
    sh.setFloatUniform("uP", block, edge, if (chroma < 0.3f) 0f else chroma, seed)
    sh.setFloatUniform("uShake", shx, shy)
    sh.setFloatUniform("uSm", smear)
    drawRect(g.brush)
}
