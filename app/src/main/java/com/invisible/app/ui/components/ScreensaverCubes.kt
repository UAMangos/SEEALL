package com.invisible.app.ui.components

import android.graphics.RuntimeShader
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.screens.VolumeButton
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val CB_TAU = (2.0 * PI).toFloat()
private const val CB_HIDE_MS = 3000L          // через сколько кнопка «Выход» скрывается
private const val CB_WAVE_SPEED = 0.70f       // скорость мягкого дыхания в тишине (рад/с)
private const val CB_RES = 0.75f              // доля разрешения экрана для рендера шейдера
private const val CB_MOOD_S = 45f             // длительность одной палитры (сек)
private const val CB_BLEND_S = 7f             // плавный переход между палитрами (сек)
private const val CB_MAX_WAVES = 3            // одновременно не более 3 мягких волн от касаний/свайпов
private const val CB_WAVE_LIFE_S = 4.8f       // время жизни одной мягкой волны (сек)

// Приятные насыщенные 5-цветные неоновые палитры (без резкого выжигания глаз)
private val CB_PALS = arrayOf(
    // 0 «Гармония»: бирюза, небесный неон, сирень, нежная роза, мята
    floatArrayOf(0.10f, 0.88f, 0.96f, 0.22f, 0.56f, 1.00f, 0.58f, 0.36f, 0.98f, 0.96f, 0.32f, 0.72f, 0.16f, 0.92f, 0.68f),
    // 1 «Глубокий океан»: аква, голубой, ультрамарин, фиолет, изумруд
    floatArrayOf(0.08f, 0.92f, 0.92f, 0.24f, 0.68f, 1.00f, 0.22f, 0.40f, 0.98f, 0.50f, 0.34f, 0.96f, 0.14f, 0.88f, 0.74f),
    // 2 «Северное сияние»: мята, циан, фиолет, розовая орхидея, лазурь
    floatArrayOf(0.18f, 0.96f, 0.62f, 0.08f, 0.86f, 0.98f, 0.54f, 0.38f, 0.96f, 0.94f, 0.34f, 0.76f, 0.18f, 0.72f, 0.98f),
    // 3 «Тёплый неон»: фиолет, маджента, коралл, мягкое золото, циан
    floatArrayOf(0.52f, 0.34f, 0.98f, 0.94f, 0.30f, 0.72f, 1.00f, 0.48f, 0.52f, 0.98f, 0.74f, 0.32f, 0.14f, 0.80f, 0.96f)
)

/**
 * Шейдер «Неоновые кубики» (120 FPS, Zero-GC):
 *
 * 1. Камера наклонена под 55° вниз — разноцветная 3D-матрица кубиков закрывает практически 100% экрана,
 *    без пустого неба; у самой верхней кромки края мягко растворяются в лёгкой неоновой дымке.
 * 2. Вариант А («живая мозаика»): каждый кубик закреплён за одной из 8 частотных полос музыки
 *    ([iB0], [iB1]: от суб-баса/бочки до верхов/тарелок) и плавно поднимается/опускается на своей частоте.
 * 3. Приятная неоновая заливка: светящаяся изнутри матово-глянцевая верхняя грань, цветные боковые
 *    стенки для объёмного 3D-разделения и мягкое усиление свечения при подъёме кубика.
 * 4. Не более 3 одновременных мягких, плавных волн от тапов и проведения пальцем ([iW0]..[iW2]).
 */
private const val CUBES_AGSL = """
uniform float2 iR;    // размер буфера в пикселях
uniform float4 iA;    // x = фаза спокойного дыхания, y = живой пульс музыки 0..1, z = дрейф палитры 0..1, w = резерв
uniform float3 iC;    // x = курс камеры (рад), y = высота камеры, z = дрейф по Z
uniform float4 iB0;   // 4 низкие/средние частотные полосы музыки (0..1)
uniform float4 iB1;   // 4 средне-высокие/высокие частотные полосы музыки (0..1)
uniform float4 iW0;   // мягкие волны от пальца (максимум 3): xy = центр, z = возраст (<0 выкл), w = сила
uniform float4 iW1;
uniform float4 iW2;
uniform float3 iP0;   // палитра настроения: 5 цветов
uniform float3 iP1;
uniform float3 iP2;
uniform float3 iP3;
uniform float3 iP4;

const float CS = 0.26;     // шаг сетки кубиков
const float BHX = 0.114;   // полуширина колонны (крупные приятные кубики с аккуратным зазором)
const float BHH = 1.90;    // глубина колонн, чтобы нижние края не отрывались даже на максимуме хода
const float MAX_T = 10.5;  // дистанция полного растворения у верхнего края
const float3 BG = float3(0.014, 0.018, 0.048);

float hash21(float2 p) {
    return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453);
}

// Безопасная безветвящаяся выборка уровня одной из 8 частотных полос
float bandVal(float idx) {
    float w0 = step(idx, 0.5);
    float w1 = step(0.5, idx) * step(idx, 1.5);
    float w2 = step(1.5, idx) * step(idx, 2.5);
    float w3 = step(2.5, idx) * step(idx, 3.5);
    float w4 = step(3.5, idx) * step(idx, 4.5);
    float w5 = step(4.5, idx) * step(idx, 5.5);
    float w6 = step(5.5, idx) * step(idx, 6.5);
    float w7 = step(6.5, idx);
    return iB0.x * w0 + iB0.y * w1 + iB0.z * w2 + iB0.w * w3
         + iB1.x * w4 + iB1.y * w5 + iB1.z * w6 + iB1.w * w7;
}

// Вариант А: гармоничное распределение 8 «инструментов» в живой мозаике по всему экрану
float cubeBandIndex(float2 cell, float2 cw) {
    float h = hash21(cell + float2(3.1, 7.7));
    float b = fract(h + 0.14 * sin(cw.x * 1.15) + 0.10 * cos(cw.y * 0.95));
    return clamp(floor(b * 8.0), 0.0, 7.0);
}

// Мягкая, приятная волна от касания или свайпа (плавный гребень и мягкая впадина без резких пиков)
float wave1(float2 c, float4 w) {
    if (w.z < 0.0) {
        return 0.0;
    }
    float d = length(c - w.xy);
    float front = 2.10 * w.z;
    float dr = d - front;
    float birth = smoothstep(0.0, 0.24, w.z);
    float env = exp(-dr * dr * 0.45) * exp(-w.z * 0.42) * birth;
    return cos(dr * 2.7) * env * w.w;
}

float3 pal(float x) {
    float f = fract(x) * 5.0;
    float3 c = mix(iP0, iP1, smoothstep(0.0, 1.0, f));
    c = mix(c, iP2, smoothstep(1.0, 2.0, f));
    c = mix(c, iP3, smoothstep(2.0, 3.0, f));
    c = mix(c, iP4, smoothstep(3.0, 4.0, f));
    c = mix(c, iP0, smoothstep(4.0, 5.0, f));
    return c;
}

float3 skyCol(float dy, float3 tint) {
    float hor = exp(-abs(dy + 0.05) * 5.5);
    return BG + float3(0.018, 0.016, 0.052) + tint * (0.16 * hor);
}

half4 finish(float3 col, float2 fc) {
    col = 1.0 - exp(-col * 1.32);
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + float3(dn * (1.0 / 255.0)), float3(0.0), float3(1.0));
    return half4(half3(col), 1.0);
}

half4 main(float2 fc) {
    float3 tint = pal(iA.z + 0.35);
    float f = 1.25 * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    // Наклон камеры 55° вниз (cos 55° = 0.5736, sin 55° = 0.8192): кубики заполняют весь экран
    float3 d = normalize(float3(u, v * 0.5736 - 0.8192, v * 0.8192 + 0.5736));
    float cyw = cos(iC.x);
    float syw = sin(iC.x);
    d = float3(d.x * cyw - d.z * syw, d.y, d.x * syw + d.z * cyw);

    float3 fogC = skyCol(d.y, tint);
    if (d.y > -0.05) {
        return finish(fogC, fc);
    }

    float3 ro = float3(0.0, 2.40 + iC.y, iC.z);
    float2 dxz = float2(abs(d.x) < 0.0001 ? 0.0001 : d.x, abs(d.z) < 0.0001 ? 0.0001 : d.z);
    float2 invD = 1.0 / dxz;
    float2 stp = sign(dxz);
    float2 tD = abs(float2(CS, CS) * invD);
    float2 cell = floor(ro.xz / CS);
    float2 tM = ((cell + max(stp, float2(0.0))) * CS - ro.xz) * invD;

    float tEnter = 0.0;
    bool hit = false;
    float hitT = 0.0;
    float2 hc = cell;
    float hgt = 0.0;
    float hBandIdx = 0.0;
    float hBandAmp = 0.0;
    float3 hitN = float3(0.0, 1.0, 0.0);

    for (int i = 0; i < 42; i++) {
        float2 cw = (cell + 0.5) * CS;
        float bIdx = cubeBandIndex(cell, cw);
        float bAmp = bandVal(bIdx);

        // В тишине — спокойное лёгкое дыхание; при музыке — каждый кубик поднимается по своей частоте;
        // от пальца — не более 3 мягких, плавных волн
        float calm = 0.025 * sin(cw.x * 0.85 + cw.y * 0.70 - iA.x);
        float s = wave1(cw, iW0) + wave1(cw, iW1) + wave1(cw, iW2);
        float touchWave = 0.36 * s / (1.0 + 0.35 * abs(s));
        float hg = calm + 0.56 * bAmp + touchWave;

        float tExit = min(tM.x, tM.y);

        float bx0 = (cw.x - BHX - ro.x) * invD.x;
        float bx1 = (cw.x + BHX - ro.x) * invD.x;
        float bz0 = (cw.y - BHX - ro.z) * invD.y;
        float bz1 = (cw.y + BHX - ro.z) * invD.y;
        float txMin = min(bx0, bx1);
        float tzMin = min(bz0, bz1);
        float tMinXZ = max(txMin, tzMin);
        float tMaxXZ = min(max(bx0, bx1), max(bz0, bz1));

        float tyTop = (hg - ro.y) / d.y;
        float tyBot = (hg - BHH - ro.y) / d.y;

        float t0 = max(max(tEnter, tMinXZ), tyTop);
        float t1 = min(min(tExit, tMaxXZ), tyBot);

        if (t0 < t1 && t0 >= 0.0) {
            hit = true;
            hitT = t0;
            hc = cell;
            hgt = hg;
            hBandIdx = bIdx;
            hBandAmp = bAmp;
            if (tyTop >= tMinXZ && tyTop >= tEnter) {
                hitN = float3(0.0, 1.0, 0.0);
            } else if (txMin >= tzMin) {
                hitN = float3(-stp.x, 0.0, 0.0);
            } else {
                hitN = float3(0.0, 0.0, -stp.y);
            }
            break;
        }

        tEnter = tExit;
        if (tEnter > MAX_T) {
            break;
        }
        if (tM.x < tM.y) {
            cell.x += stp.x;
            tM.x += tD.x;
        } else {
            cell.y += stp.y;
            tM.y += tD.y;
        }
    }

    float3 col = fogC;
    if (hit && hitT < MAX_T) {
        float3 p = ro + d * hitT;
        float2 cc = (hc + 0.5) * CS;
        float3 lp = float3(p.x - cc.x, p.y - hgt, p.z - cc.y);

        float dyTop = max(-lp.y, 0.0);
        float dxEdge = max(BHX - abs(lp.x), 0.0);
        float dzEdge = max(BHX - abs(lp.z), 0.0);
        float topMin = min(dxEdge, dzEdge);
        float sideEdge = max(dxEdge, dzEdge);

        float isTop = step(0.5, hitN.y);
        float3 edgeOut = normalize(float3(sign(lp.x) * step(dxEdge, dzEdge), 0.8, sign(lp.z) * step(dzEdge, dxEdge)));
        float bevelW = 1.0 - smoothstep(0.0, 0.020, isTop > 0.5 ? topMin : dyTop);
        float3 n = normalize(mix(hitN, edgeOut, bevelW * 0.42));

        // Разноцветная раскраска: у каждой из 8 частот свой оттенок + плавный перелив по полю и высоте
        float lift = clamp((hgt + 0.25) / 0.85, 0.0, 1.0);
        float hue = hBandIdx * 0.115 + cc.x * 0.11 + cc.y * 0.08 + iA.z + 0.10 * hBandAmp;
        float3 neon = pal(hue);

        float3 L = normalize(float3(-0.35, 0.85, -0.38));
        float3 Hv = normalize(L - d);
        float lit = clamp(0.5 + 0.5 * dot(n, L), 0.0, 1.0);
        float ndv = clamp(dot(n, -d), 0.0, 1.0);

        // Приятная светящаяся неоновая заливка верхней грани (как матовое подсвеченное стекло)
        float centerDist = length(lp.xz) / (BHX * 1.414);
        float innerGlow = 1.0 - 0.30 * centerDist * centerDist;
        float topPower = 0.36 + 0.38 * hBandAmp + 0.18 * lift + 0.10 * iA.y;
        float3 topFill = neon * topPower * innerGlow;

        // Контрастные, но цветные боковые стенки с мягким затенением в глубине зазора
        float sideFade = exp(-dyTop * 1.25);
        float3 sideFill = neon * (0.14 + 0.14 * lit + 0.10 * lift) * (0.45 + 0.55 * sideFade);
        float3 body = mix(sideFill, topFill, isTop) * (0.72 + 0.36 * lit);

        // Мягкий глянцевый блик и френель
        float nh = clamp(dot(n, Hv), 0.0, 1.0);
        float spec = pow(nh, 24.0) * 0.14 + pow(nh, 96.0) * 0.38;
        body += mix(neon, float3(1.0), 0.70) * spec * (0.35 + 0.55 * lift);

        float fres = pow(1.0 - ndv, 3.2);
        body += neon * fres * (0.20 + 0.24 * lift);

        // Аккуратная неоновая кромка по верхнему краю и рёбрам (гасится к верху экрана без мерцания)
        float distAA = smoothstep(MAX_T - 0.6, 3.5, hitT);
        float topRim = (1.0 - smoothstep(0.002, 0.022, topMin)) * isTop;
        float sideTopRim = (1.0 - smoothstep(0.002, 0.022, dyTop)) * (1.0 - isTop);
        float vertRim = (1.0 - smoothstep(0.001, 0.015, sideEdge)) * (1.0 - isTop) * exp(-dyTop * 1.6);
        float rim = max(max(topRim, sideTopRim), vertRim * 0.65);
        body += mix(neon, float3(1.0), 0.18) * rim * (0.42 + 0.48 * hBandAmp + 0.22 * lift) * distAA;

        // Дымка включается только в самой дальней верхней зоне, оставляя всю сцену сочной и чистой
        float fog = exp(-max(hitT - 4.5, 0.0) * 0.22) * smoothstep(MAX_T, 6.8, hitT);
        col = mix(fogC, body, fog);
    }

    return finish(col, fc);
}
"""

/** Всё состояние эффекта: предвыделенные массивы волн, числа и один шейдер (Zero-GC). */
private class CubesState {
    var lastT = -1f
    var clock = 0f
    var ph1 = 0f
    var hueT = 0f

    // Буфер до 3 мягких волн от тапов/свайпов (Zero-GC)
    val wx = FloatArray(CB_MAX_WAVES)
    val wz = FloatArray(CB_MAX_WAVES)
    val wage = FloatArray(CB_MAX_WAVES) { -1f }
    val wamp = FloatArray(CB_MAX_WAVES)

    // Очередь касаний экрана (проекция в мир в drawCubes, Zero-GC)
    val pNx = FloatArray(4)
    val pNy = FloatArray(4)
    val pAmp = FloatArray(4)
    var pCount = 0

    // Камера
    var sway = 0f
    var camY = 0f
    var drift = 0f

    val pal = FloatArray(15)

    /** Кнопка «Выход» была видна в момент касания: только такое касание может её нажать. */
    var armed = false

    var shader: RuntimeShader? = null
    var brush: ShaderBrush? = null
    var failed = false

    fun ensureShader() {
        if (shader == null && !failed) {
            try {
                val s = RuntimeShader(CUBES_AGSL)
                shader = s
                brush = ShaderBrush(s)
            } catch (_: Throwable) {
                failed = true
            }
        }
    }

    fun enqueueTouch(nx: Float, ny: Float, amp: Float) {
        val idx = if (pCount < 4) pCount++ else 3
        pNx[idx] = nx
        pNy[idx] = ny
        pAmp[idx] = amp
    }

    fun spawnWave(x: Float, z: Float, amp: Float) {
        var slot = -1
        var oldestAge = -1f
        for (i in 0 until CB_MAX_WAVES) {
            if (wage[i] < 0f) {
                slot = i
                break
            }
            if (wage[i] > oldestAge) {
                oldestAge = wage[i]
                slot = i
            }
        }
        if (slot < 0) slot = 0
        wx[slot] = x
        wz[slot] = z
        wage[slot] = 0f
        wamp[slot] = amp
    }
}

/**
 * Заставка «Неоновые кубики»: цветная неоновая 3D-мозаика на весь экран.
 *
 * - Каждые кубики привязаны к своей частотной полосе («инструменту») из [MusicPulse.bands] и плавно
 *   поднимаются/опускаются в такт музыке (кто выше, кто ниже).
 * - В тишине — спокойная переливающаяся гладь.
 * - Тапы и проведение пальцем запускают до 3 одновременных мягких, приятных волн поверх мозаики.
 * Выход: кнопка «Выход» (показывается по касанию на 3 с) или системный жест «Назад».
 */
@Composable
fun NeonCubesScreensaver(onTap: () -> Unit) {
    BackHandler { onTap() }
    val time = frameSeconds()
    val st = remember { CubesState() }
    val dragStepPx = with(LocalDensity.current) { 42.dp.toPx() }
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(touchTick) {
        shown = true
        delay(CB_HIDE_MS)
        shown = false
    }
    val btnAlpha = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "cubesExitAlpha"
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(dragStepPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    st.armed = btnAlpha.value > 0.6f
                    val w = size.width
                    val h = size.height
                    if (w > 0 && h > 0) {
                        st.enqueueTouch(down.position.x / w, down.position.y / h, 0.85f)
                    }
                    touchTick++

                    var lastX = down.position.x
                    var lastY = down.position.y
                    var lastMs = down.uptimeMillis
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        var active = ev.changes.firstOrNull { it.id == down.id }
                        if (active == null) active = ev.changes.firstOrNull()
                        if (active == null || !active.pressed) break
                        val dx = active.position.x - lastX
                        val dy = active.position.y - lastY
                        val dist = hypot(dx, dy)
                        if (dist >= dragStepPx && active.uptimeMillis - lastMs >= 160L && w > 0 && h > 0) {
                            lastX = active.position.x
                            lastY = active.position.y
                            lastMs = active.uptimeMillis
                            st.enqueueTouch(lastX / w, lastY / h, 0.65f)
                        }
                    }
                }
            }
    ) {
        // Слой рисуется в уменьшенном буфере (CB_RES) и растягивается на экран для стабильных 120 FPS
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val fw = constraints.maxWidth
                    val fh = constraints.maxHeight
                    val lw = max(1, (fw * CB_RES).toInt())
                    val lh = max(1, (fh * CB_RES).toInt())
                    val placeable = measurable.measure(Constraints.fixed(lw, lh))
                    val sx = fw.toFloat() / lw
                    val sy = fh.toFloat() / lh
                    layout(fw, fh) {
                        placeable.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = sx
                            scaleY = sy
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                    }
                }
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val fallback = Brush.verticalGradient(
                        listOf(Color(0xFF04060B), Color(0xFF0B1230), Color(0xFF04060B))
                    )
                    st.ensureShader()
                    onDrawBehind {
                        drawCubes(st, time.value, w, h, fallback)
                    }
                }
        )
        VolumeButton(
            text = "Выход",
            color = NeonCyan,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 36.dp)
                .graphicsLayer { alpha = btnAlpha.value },
            onClick = {
                if (st.armed) {
                    AudioEngine.back()
                    onTap()
                }
            }
        )
    }
}

private fun DrawScope.drawCubes(st: CubesState, t: Float, w: Float, h: Float, fallback: Brush) {
    // ---- время кадра
    val dt = if (st.lastT < 0f) 0.008f else (t - st.lastT).coerceIn(0f, 0.05f)
    st.lastT = t
    st.clock += dt
    val ck = st.clock

    // ---- плавная смена палитр каждые CB_MOOD_S секунд
    val mf = ck / CB_MOOD_S
    val mi = mf.toInt()
    val bw = CB_BLEND_S / CB_MOOD_S
    val bx = ((mf - mi - (1f - bw)) / bw).coerceIn(0f, 1f)
    val kb = bx * bx * (3f - 2f * bx)
    val ia = mi % CB_PALS.size
    val ib = (mi + 1) % CB_PALS.size
    val pa = CB_PALS[ia]
    val pb = CB_PALS[ib]
    for (j in 0 until 15) {
        st.pal[j] = pa[j] + (pb[j] - pa[j]) * kb
    }

    // ---- музыка: читаем живой пульс и все 8 частотных полос («инструментов»)
    val live = MusicPulse.isLive
    val pulse = if (live) MusicPulse.pulse.floatValue.coerceIn(0f, 1f) else 0f
    val b = MusicPulse.bands

    st.ph1 = (st.ph1 + dt * CB_WAVE_SPEED * (1f + 0.25f * pulse)) % CB_TAU
    st.hueT += dt * 0.025f
    val hd = st.hueT % 1f

    // ---- камера: едва заметное плавное покачивание
    st.sway = 0.08f * sin(ck * 0.10f)
    st.camY = 0.06f * sin(ck * 0.08f)
    st.drift = 0.55f * sin(ck * 0.042f)

    // ---- старение 3 мягких волн от пальца
    for (i in 0 until CB_MAX_WAVES) {
        if (st.wage[i] >= 0f) {
            st.wage[i] += dt
            if (st.wage[i] > CB_WAVE_LIFE_S) st.wage[i] = -1f
        }
    }

    // ---- проекция новых касаний/свайпов (под угол наклона камеры 55°)
    if (st.pCount > 0) {
        val f = 1.25f * w
        val cy = cos(st.sway)
        val sy = sin(st.sway)
        for (k in 0 until st.pCount) {
            val uu = (st.pNx[k] * w - 0.5f * w) / f
            val vv = (0.5f * h - st.pNy[k] * h) / f
            var dx = uu
            var dy = vv * 0.5736f - 0.8192f
            var dz = vv * 0.8192f + 0.5736f
            val inv = 1f / sqrt(dx * dx + dy * dy + dz * dz)
            dx *= inv
            dy *= inv
            dz *= inv
            val effDy = min(dy, -0.35f)
            val rx = dx * cy - dz * sy
            val rz = dx * sy + dz * cy
            val tt = min(-(2.40f + st.camY) / effDy, 7.2f)
            st.spawnWave(rx * tt, st.drift + rz * tt, st.pAmp[k])
        }
        st.pCount = 0
    }

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, pulse, hd, 0f)
            sh.setFloatUniform("iC", st.sway, st.camY, st.drift)
            sh.setFloatUniform("iB0", b[0], b[1], b[2], b[3])
            sh.setFloatUniform("iB1", b[4], b[5], b[6], b[7])
            sh.setFloatUniform("iW0", st.wx[0], st.wz[0], st.wage[0], st.wamp[0])
            sh.setFloatUniform("iW1", st.wx[1], st.wz[1], st.wage[1], st.wamp[1])
            sh.setFloatUniform("iW2", st.wx[2], st.wz[2], st.wage[2], st.wamp[2])
            val p = st.pal
            sh.setFloatUniform("iP0", p[0], p[1], p[2])
            sh.setFloatUniform("iP1", p[3], p[4], p[5])
            sh.setFloatUniform("iP2", p[6], p[7], p[8])
            sh.setFloatUniform("iP3", p[9], p[10], p[11])
            sh.setFloatUniform("iP4", p[12], p[13], p[14])
            drawRect(brush = br)
            return
        } catch (_: Throwable) {
            st.failed = true
        }
    }
    drawRect(fallback)
}
