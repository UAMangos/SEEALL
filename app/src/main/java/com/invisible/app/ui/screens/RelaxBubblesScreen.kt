package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.neonColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val MAXB = 34
private const val MAXP = 180

/** Мир пузырей: все массивы заранее выделены, в кадре ничего не создаётся (без GC). */
private class BubbleWorld {
    var w = 0f
    var h = 0f
    val x = FloatArray(MAXB)
    val y = FloatArray(MAXB)
    val r = FloatArray(MAXB)
    val vy = FloatArray(MAXB)
    val hue = FloatArray(MAXB)
    val ph = FloatArray(MAXB)
    val alive = BooleanArray(MAXB)

    val px = FloatArray(MAXP)
    val py = FloatArray(MAXP)
    val pvx = FloatArray(MAXP)
    val pvy = FloatArray(MAXP)
    val plife = FloatArray(MAXP)
    val phue = FloatArray(MAXP)

    var t = 0f
    var spawnTimer = 0f
    var popped = 0
    private val rnd = java.util.Random()

    private fun f() = rnd.nextFloat()

    private fun spawn(i: Int, anywhere: Boolean) {
        val base = min(w, h)
        r[i] = base * (0.045f + 0.075f * f())
        x[i] = r[i] + f() * (w - 2f * r[i]).coerceAtLeast(1f)
        y[i] = if (anywhere) f() * h else h + r[i] * 1.2f
        vy[i] = -h * (0.045f + 0.07f * f())
        hue[i] = f()
        ph[i] = f() * 6.28f
        alive[i] = true
    }

    fun fill() {
        for (i in 0 until MAXB) {
            if (i < 18) spawn(i, true) else alive[i] = false
        }
    }

    fun step(dt: Float) {
        t += dt
        spawnTimer -= dt
        if (spawnTimer <= 0f) {
            spawnTimer = 0.35f
            for (i in 0 until MAXB) {
                if (!alive[i]) {
                    spawn(i, false)
                    break
                }
            }
        }
        for (i in 0 until MAXB) {
            if (!alive[i]) continue
            y[i] += vy[i] * dt
            x[i] += sin(t * 1.1f + ph[i]) * 14f * dt
            if (y[i] < -r[i] * 1.3f) alive[i] = false
        }
        for (k in 0 until MAXP) {
            if (plife[k] <= 0f) continue
            px[k] += pvx[k] * dt
            py[k] += pvy[k] * dt
            pvx[k] *= 0.96f
            pvy[k] *= 0.96f
            plife[k] -= dt
        }
    }

    /** Возвращает индекс лопнувшего пузыря или -1. */
    fun popAt(tx: Float, ty: Float): Int {
        for (i in 0 until MAXB) {
            if (!alive[i]) continue
            val dx = x[i] - tx
            val dy = y[i] - ty
            val rr = r[i] * 1.08f
            if (dx * dx + dy * dy <= rr * rr) {
                alive[i] = false
                popped++
                burst(i)
                return i
            }
        }
        return -1
    }

    private fun burst(i: Int) {
        var n = 0
        for (k in 0 until MAXP) {
            if (plife[k] > 0f) continue
            val a = f() * 6.2832f
            val sp = r[i] * (2.5f + 4f * f())
            px[k] = x[i] + cos(a) * r[i] * 0.9f
            py[k] = y[i] + sin(a) * r[i] * 0.9f
            pvx[k] = cos(a) * sp
            pvy[k] = sin(a) * sp
            plife[k] = 0.5f + 0.3f * f()
            phue[k] = hue[i]
            n++
            if (n >= 14) break
        }
    }
}

@Composable
fun RelaxBubblesScreen(onBack: () -> Unit) {
    val world = remember { BubbleWorld() }
    val sounds = remember { PopSounds() }
    val tick = remember { mutableIntStateOf(0) }
    val count = remember { mutableIntStateOf(0) }
    val haptic = LocalHapticFeedback.current
    val accent = NeonCyan

    DisposableEffect(Unit) {
        onDispose { sounds.release() }
    }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
                last = now
                if (world.w > 0f) world.step(dt)
                tick.intValue++
            }
        }
    }

    RelaxFrame(title = "Пузыри", onBack = onBack, accent = accent, background = Color(0xFF040612)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .onSizeChanged {
                    val first = world.w == 0f
                    world.w = it.width.toFloat()
                    world.h = it.height.toFloat()
                    if (first) world.fill()
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var pos = down.position
                        fun hit() {
                            val i = world.popAt(pos.x, pos.y)
                            if (i >= 0) {
                                count.intValue++
                                val note = ((1f - world.r[i] / (min(world.w, world.h) * 0.12f)) * 5.5f).toInt().coerceIn(0, 5)
                                sounds.play(note)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        hit()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull() ?: break
                            if (!ch.pressed) break
                            pos = ch.position
                            hit()
                            ch.consume()
                        }
                    }
                }
        ) {
            tick.intValue // подписка на кадр
            for (i in 0 until MAXB) {
                if (!world.alive[i]) continue
                val c = neonColor(world.hue[i] + world.t * 0.01f)
                val ctr = Offset(world.x[i], world.y[i])
                val rad = world.r[i]
                drawCircle(c.copy(alpha = 0.07f), radius = rad, center = ctr)
                drawCircle(c.copy(alpha = 0.12f), radius = rad, center = ctr, style = Stroke(width = 11f))
                drawCircle(c.copy(alpha = 0.55f), radius = rad, center = ctr, style = Stroke(width = 3.5f))
                drawCircle(Color.White.copy(alpha = 0.55f), radius = rad, center = ctr, style = Stroke(width = 1.2f))
                // блик
                drawArc(
                    color = Color.White.copy(alpha = 0.7f),
                    startAngle = 200f,
                    sweepAngle = 50f,
                    useCenter = false,
                    topLeft = Offset(ctr.x - rad * 0.72f, ctr.y - rad * 0.72f),
                    size = Size(rad * 1.44f, rad * 1.44f),
                    style = Stroke(width = 4f, cap = StrokeCap.Round)
                )
            }
            for (k in 0 until MAXP) {
                val life = world.plife[k]
                if (life <= 0f) continue
                val a = (life / 0.8f).coerceIn(0f, 1f)
                drawCircle(neonColor(world.phue[k]).copy(alpha = a), radius = 4f * a + 1f, center = Offset(world.px[k], world.py[k]))
            }
        }

        Text(
            text = "Лопнуло: ${count.intValue}",
            style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp)
        )
    }
}
