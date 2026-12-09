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

private const val METABALLS_HIDE_MS = 3000L

private const val METABALLS_AGSL = """
uniform float2 iR;    // размер экрана
uniform float4 iA;    // x = время, y = дрейф палитры, z = резерв, w = резерв
uniform float3 iB;    // x = bass, y = mid, z = treb

half3 metaPal(float t) {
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

half4 main(float2 fc) {
    float2 p = (fc - 0.5 * iR) / iR.y;
    float t = iA.x * 0.5;

    float bass = iB.x;
    float mid = iB.y;
    float treb = iB.z;

    half3 col = half3(0.010, 0.012, 0.032);

    float field = 0.0;
    float2 normField = float2(0.0);

    // 5 плавно плавающих жидких неоновых метакапель
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        float speed = 0.6 + fi * 0.15;
        float radius = 0.06 + 0.025 * sin(t * 1.2 + fi) + 0.03 * bass;

        float2 center = float2(
            sin(t * speed + fi * 1.3) * (0.35 + 0.08 * mid),
            cos(t * (speed * 0.8) + fi * 0.9) * (0.45 + 0.08 * bass)
        );

        float2 d = p - center;
        float distSq = dot(d, d) + 0.0001;
        float val = (radius * radius) / distSq;
        field += val;
        normField += d * val / distSq;
    }

    float iso = 0.9;
    float alpha = smoothstep(iso - 0.08, iso + 0.08, field);

    if (alpha > 0.01) {
        float3 n = normalize(float3(-normField.x, -normField.y, 1.2));
        float3 L = normalize(float3(-0.4, 0.7, 0.8));
        float lit = clamp(0.3 + 0.7 * dot(n, L), 0.0, 1.0);

        float spec = pow(clamp(dot(n, L), 0.0, 1.0), 32.0) * (0.4 + 0.6 * treb);

        half3 dropCol = metaPal(iA.y + field * 0.15);
        half3 body = dropCol * half(lit * (0.8 + 0.4 * bass)) + half3(spec);

        col = mix(col, body, half(alpha));
    }

    // Мягкое свечение вокруг метакапель
    float aura = exp(-abs(field - iso) * 3.5) * (0.3 + 0.5 * bass);
    col += metaPal(iA.y + 0.3) * half(aura * 0.6);

    return half4(col, 1.0);
}
"""

@Composable
fun ScreensaverMetaballs(onExit: () -> Unit) {
    BackHandler { onExit() }
    PulseDriver(active = true)
    val time = frameSeconds()
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }

    LaunchedEffect(touchTick) {
        shown = true
        delay(METABALLS_HIDE_MS)
        shown = false
    }

    val btnAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "metaballsExitAlpha"
    )

    var shader by remember { mutableStateOf<RuntimeShader?>(null) }
    var brush by remember { mutableStateOf<ShaderBrush?>(null) }
    var failed by remember { mutableStateOf(false) }

    if (shader == null && !failed) {
        try {
            val s = RuntimeShader(METABALLS_AGSL)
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
