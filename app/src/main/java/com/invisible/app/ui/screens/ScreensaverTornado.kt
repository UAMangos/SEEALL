package com.invisible.app.ui.screens

import android.graphics.RuntimeShader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.components.ExitOverlay
import com.invisible.app.ui.components.frameSeconds
import kotlin.math.exp
import kotlin.math.min

/** Заставка «Шёлковая волна»: ленты из IRadio на весь экран. */
@Composable
fun SilkTornadoScreensaver(effect: Int, onExit: () -> Unit) {
    val time = frameSeconds()
    ExitOverlay(onExit = onExit) {
        Spacer(Modifier.fillMaxSize().background(Color(0xFF02040C)).drawWithCache {
            val shader = RuntimeShader(RIBBONS)
            val brush = ShaderBrush(shader)
            val mid = Offset(size.width / 2, size.height / 2)
            val half = Offset(size.width * 0.50f, min(size.height * 0.28f, size.width * 0.6f))
            val box = Offset(half.x, half.y + half.x * 0.14f)
            var last = -1f
            var start = 0f
            var flow = 0f
            var swell = 0f
            var energy = 0f
            onDrawBehind {
                val t = time.value
                if (last < 0f) { last = t; start = t }
                val dt = (t - last).coerceIn(0f, 0.05f)
                last = t
                val beat = MusicPulse.pulse.floatValue.coerceIn(0f, 1f)
                energy += (MusicPulse.mid.floatValue.coerceIn(0f, 1f) - energy) * (1f - exp(-dt * 1.6f))
                swell += (beat - swell) * (1f - exp(-dt * (if (beat > swell) 5f else 1.8f)))
                flow = (flow + dt * (0.3f + energy * 0.7f + swell * 0.3f)) % 628.318f
                shader.setFloatUniform("lock", effect.toFloat())
                shader.setFloatUniform("mid", mid.x, mid.y)
                shader.setFloatUniform("ext", half.x, half.y)
                shader.setFloatUniform("ph", flow)
                shader.setFloatUniform("amp", (0.5f + 0.3f * energy + 0.16f * swell).coerceAtMost(0.9f))
                shader.setFloatUniform("glow", swell)
                shader.setFloatUniform("fade", min(1f, (t - start) / 1.5f))
                shader.setFloatUniform("t", (t - start) % 1440f)
                drawRect(brush, mid - box, Size(box.x * 2, box.y * 2))
            }
        })
    }
}
