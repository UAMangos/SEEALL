package com.invisible.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.screens.PlasmaBallHandle
import com.invisible.app.ui.screens.PlasmaBallLayer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val CYCLE_S = 24f
private const val POINTS = 160
private const val TAU = (2.0 * PI).toFloat()

private fun step(a: Float, b: Float, x: Float): Float {
    val k = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return k * k * (3f - 2f * k)
}

/** 0 = волна, 1 = кольцо. */
private fun curl(t: Float): Float = (t % CYCLE_S).let { step(8f, 11f, it) - step(22f, 24f, it) }

/** 0 = шара нет, 1 = шар родился. */
private fun birth(t: Float): Float = (t % CYCLE_S).let { step(11f, 13.5f, it) - step(20f, 22.5f, it) }

/** Заставка «Превращение»: волна сворачивается в кольцо, из него рождается плазменный шар, и обратно. */
@Composable
fun MorphScreensaver(onExit: () -> Unit) {
    var time by remember { mutableFloatStateOf(0f) }
    val ball = remember { PlasmaBallHandle.createOrNull() }
    LaunchedEffect(Unit) {
        var start = -1L
        while (true) {
            withFrameNanos { now ->
                if (start < 0L) start = now
                time = (now - start) / 1_000_000_000f
            }
        }
    }
    ExitOverlay(onExit = onExit) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (ball != null && !ball.failed) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val b = birth(time)
                        alpha = b
                        scaleX = 0.15f + 0.85f * b
                        scaleY = scaleX
                        transformOrigin = TransformOrigin(0.5f, 0.4f)
                    }
                ) {
                    PlasmaBallLayer(ball, { time }, true, 0f)
                }
            } else {
                Canvas(Modifier.fillMaxSize()) {
                    val b = birth(time)
                    if (b > 0.01f) {
                        val c = Offset(size.width / 2f, size.height * 0.4f)
                        val r = min(size.width, size.height) * 0.43f * b
                        drawCircle(Brush.radialGradient(listOf(Color(0xFFB47CFF), Color.Transparent), c, r), r, c, b)
                    }
                }
            }
            Spacer(
                Modifier.fillMaxSize().drawWithCache {
                    val brush = Brush.linearGradient(
                        listOf(Color(0xFFFF3D7F), Color(0xFFFFB13D), Color(0xFF4DFF9B), Color(0xFF3DD6FF), Color(0xFFB45CFF)),
                        Offset.Zero, Offset(size.width, size.height * 0.3f)
                    )
                    val path = Path()
                    val wide = Stroke(22.dp.toPx(), cap = StrokeCap.Round)
                    val mid = Stroke(8.dp.toPx(), cap = StrokeCap.Round)
                    val thin = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                    onDrawBehind {
                        val t = time
                        val k = curl(t)
                        val b = birth(t)
                        val bass = MusicPulse.bass.floatValue.coerceIn(0f, 1f)
                        val flash = MusicPulse.beatFlash.floatValue.coerceIn(0f, 1f)
                        val cx = size.width / 2f + size.width * 0.014f * sin(t * 0.5f)
                        val cy = size.height * 0.4f + size.height * 0.011f * sin(t * 0.8f + 1f)
                        // перед рождением шара кольцо сжимается, потом раскрывается в тонкий ореол
                        val radius = min(size.width, size.height) * 0.45f * (1f - 0.55f * sin(PI.toFloat() * b))
                        val fade = 1f - 0.75f * b
                        for (line in 0 until 3) {
                            path.rewind()
                            val shift = line * 0.7f
                            val amp = size.height * (0.07f + 0.05f * bass + 0.02f * flash) * (1f - line * 0.22f)
                            for (i in 0 until POINTS) {
                                val u = i / (POINTS - 1f)
                                val wx = u * size.width
                                val wy = cy + amp * sin(PI.toFloat() * u) * sin(u * TAU * 2f - t * 1.7f + shift)
                                val a = PI.toFloat() + u * TAU
                                // рябь с целым числом волн: концы кольца сходятся без шва
                                val rr = radius * (1f + (0.03f + 0.04f * flash) * sin(a * 6f + t * 2f + shift))
                                val x = wx + (cx + rr * cos(a) - wx) * k
                                val y = wy + (cy + rr * sin(a) - wy) * k
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(path, brush, alpha = 0.07f * fade, style = wide, blendMode = BlendMode.Plus)
                            drawPath(path, brush, alpha = 0.2f * fade, style = mid, blendMode = BlendMode.Plus)
                            drawPath(path, brush, alpha = 0.85f * fade, style = thin, blendMode = BlendMode.Plus)
                        }
                    }
                }
            )
        }
    }
}
