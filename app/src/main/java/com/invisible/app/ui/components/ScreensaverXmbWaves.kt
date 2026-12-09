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
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.screens.VolumeButton
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val XMB_HIDE_MS = 3000L

private const val XMB_AGSL = """
uniform float2 iR;    // размер экрана
uniform float4 iA;    // x = время, y = дрейф палитры, z = резерв, w = резерв
uniform float3 iB;    // x = bass, y = mid, z = treb

float hash(float2 p) {
    return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
}

// 5-цветная фирменная неон-палитра SEEALL (циан, электрик, фиолет, маджента, изумруд)
half3 xmbPal(float t) {
    float f = fract(t) * 5.0;
    half3 c0 = half3(0.0, 0.95, 0.98);   // neon cyan
    half3 c1 = half3(0.12, 0.42, 0.98);  // electric blue
    half3 c2 = half3(0.55, 0.22, 0.96);  // violet
    half3 c3 = half3(0.98, 0.25, 0.75);  // magenta
    half3 c4 = half3(0.04, 0.92, 0.65);  // emerald
    half3 c = mix(c0, c1, half(smoothstep(0.0, 1.0, f)));
    c = mix(c, c2, half(smoothstep(1.0, 2.0, f)));
    c = mix(c, c3, half(smoothstep(2.0, 3.0, f)));
    c = mix(c, c4, half(smoothstep(3.0, 4.0, f)));
    c = mix(c, c0, half(smoothstep(4.0, 5.0, f)));
    return c;
}

half4 main(float2 fc) {
    float2 uv = fc / iR;
    float aspect = iR.x / iR.y;
    float2 p = (fc - 0.5 * iR) / iR.y;

    float t = iA.x * 0.4;
    float bass = iB.x;
    float mid = iB.y;
    float treb = iB.z;

    half3 col = half3(0.010, 0.012, 0.032); // глубокий тёмный фон SEEALL

    // 4 многослойные шёлковые ленты XMB
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float speed = 0.5 + fi * 0.18;
        float freq = 2.2 + fi * 0.8;
        float amp = 0.18 + fi * 0.06 + bass * 0.12;

        float waveY = sin(p.x * freq + t * speed + fi * 1.4) * amp;
        waveY += cos(p.x * (freq * 1.5) - t * 0.7 + fi) * (amp * 0.4);
        waveY += sin(p.x * 0.5 + t * 0.3) * (0.15 + mid * 0.10);

        float dist = abs(p.y - waveY);
        float thick = 0.012 + 0.008 * sin(p.x * 3.0 + t + fi);
        
        float glow = exp(-dist * 18.0) * (0.4 + 0.6 * bass);
        float core = smoothstep(thick, 0.0, dist);

        half3 waveColor = xmbPal(iA.y + fi * 0.22 + p.x * 0.15);
        col += waveColor * half(glow * 0.7 + core * 1.2);
    }

    // Парящие неоновые искры
    float2 sparkGrid = floor(uv * float2(24.0, 14.0));
    float sparkHash = hash(sparkGrid);
    if (sparkHash > 0.82) {
        float2 sparkCenter = (sparkGrid + 0.5) / float2(24.0, 14.0);
        sparkCenter.y += sin(t * 1.5 + sparkHash * 6.28) * 0.04;
        float dSpark = length(uv - sparkCenter);
        float sparkGlow = exp(-dSpark * 180.0) * (0.3 + 0.7 * treb);
        col += xmbPal(sparkHash + iA.y) * half(sparkGlow * 1.5);
    }

    // Мягкое виньетирование по краям
    float vign = 1.0 - length((uv - 0.5) * 1.3);
    col *= half(clamp(vign, 0.3, 1.0));

    return half4(col, 1.0);
}
"""

@Composable
fun ScreensaverXmbWaves(onExit: () -> Unit) {
    BackHandler { onExit() }
    PulseDriver(active = true)
    val time = frameSeconds()
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }

    LaunchedEffect(touchTick) {
        shown = true
        delay(XMB_HIDE_MS)
        shown = false
    }

    val btnAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "xmbExitAlpha"
    )

    var shader by remember { mutableStateOf<RuntimeShader?>(null) }
    var brush by remember { mutableStateOf<ShaderBrush?>(null) }
    var failed by remember { mutableStateOf(false) }

    if (shader == null && !failed) {
        try {
            val s = RuntimeShader(XMB_AGSL)
            shader = s
            brush = ShaderBrush(s)
        } catch (_: Throwable) {
            failed = true
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touchTick++
                }
            }
    ) {
        val fallback = Brush.verticalGradient(listOf(Color(0xFF04060B), Color(0xFF0B1230), Color(0xFF04060B)))
        Box(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val sh = shader
                    val br = brush
                    onDrawBehind {
                        if (sh != null && br != null && !failed) {
                            try {
                                sh.setFloatUniform("iR", w, h)
                                sh.setFloatUniform("iA", time.value, (time.value * 0.02f) % 1f, 0f, 0f)
                                sh.setFloatUniform("iB", MusicPulse.bass.floatValue, MusicPulse.mid.floatValue, MusicPulse.treb.floatValue)
                                drawRect(br)
                                return@onDrawBehind
                            } catch (_: Throwable) {
                                failed = true
                            }
                        }
                        drawRect(fallback)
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
                .graphicsLayer { alpha = btnAlpha },
            onClick = {
                if (btnAlpha > 0.5f) {
                    AudioEngine.back()
                    onExit()
                }
            }
        )
    }
}
