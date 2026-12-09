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

private const val RIBBONS_HIDE_MS = 3000L

private const val RIBBONS_AGSL = """
uniform float2 iR;    // размер экрана
uniform float4 iA;    // x = время, y = дрейф палитры, z = резерв, w = резерв
uniform float3 iB;    // x = bass, y = mid, z = treb

half3 ribPal(float t) {
    float f = fract(t) * 5.0;
    half3 c0 = half3(0.0, 0.95, 0.98);   // cyan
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

// Расстояние от точки p до 3D-параметрической кривой Лиссажу
float ribbonDist(float2 uv, float t, float id, float bass, float mid) {
    float minD = 1e5;
    for (int k = 0; k < 28; k++) {
        float s = float(k) / 28.0;
        float tt = t * 0.6 + s * 1.8 + id * 1.2;
        
        float2 pos = float2(
            sin(tt * 1.1 + id) * (0.35 + 0.10 * bass) + cos(tt * 0.4) * 0.20,
            cos(tt * 0.8 - id * 0.7) * (0.35 + 0.10 * mid) + sin(tt * 0.5) * 0.20
        );

        float d = length(uv - pos);
        minD = min(minD, d);
    }
    return minD;
}

half4 main(float2 fc) {
    float2 uv = (fc - 0.5 * iR) / iR.y;
    float t = iA.x;
    float bass = iB.x;
    float mid = iB.y;
    float treb = iB.z;

    half3 col = half3(0.010, 0.012, 0.032);

    // 5 переплетающихся 3D-лент
    for (int i = 0; i < 5; i++) {
        float id = float(i);
        float d = ribbonDist(uv, t, id, bass, mid);
        
        float width = 0.008 + 0.004 * sin(t * 2.0 + id);
        float core = smoothstep(width + 0.004, width, d);
        float aura = exp(-d * (14.0 - 4.0 * treb)) * (0.5 + 0.5 * bass);

        half3 ribColor = ribPal(iA.y + id * 0.20 + length(uv) * 0.3);
        col += ribColor * half(core * 1.6 + aura * 0.8);
    }

    // Тонкое неоновое виньетирование
    float vign = 1.0 - length(uv * 1.1);
    col *= half(clamp(vign, 0.35, 1.0));

    return half4(col, 1.0);
}
"""

@Composable
fun ScreensaverRibbons(onExit: () -> Unit) {
    BackHandler { onExit() }
    PulseDriver(active = true)
    val time = frameSeconds()
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }

    LaunchedEffect(touchTick) {
        shown = true
        delay(RIBBONS_HIDE_MS)
        shown = false
    }

    val btnAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "ribbonsExitAlpha"
    )

    var shader by remember { mutableStateOf<RuntimeShader?>(null) }
    var brush by remember { mutableStateOf<ShaderBrush?>(null) }
    var failed by remember { mutableStateOf(false) }

    if (shader == null && !failed) {
        try {
            val s = RuntimeShader(RIBBONS_AGSL)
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
