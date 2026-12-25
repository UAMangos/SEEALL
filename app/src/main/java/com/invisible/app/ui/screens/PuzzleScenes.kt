package com.invisible.app.ui.screens

import android.graphics.RuntimeShader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private const val JOINTS = 12
private val FISH_COLORS = arrayOf(Color(0xFFFF7A1A), Color(0xFFFFC928), Color(0xFFE8468C), Color(0xFF35C9A5), Color(0xFF9FC4E8))

/** Шейдеры, кисти и пути сцен: создаются один раз, в кадре только переиспользуются. */
internal class PuzzleArt {
    private val shaders = arrayOf(RuntimeShader(SPACE_AGSL), RuntimeShader(WATER_AGSL), RuntimeShader(FIRE_AGSL))
    private val brushes = Array(3) { ShaderBrush(shaders[it]) }
    val body = Path()
    val fin = Path()
    val spineX = FloatArray(JOINTS)
    val spineY = FloatArray(JOINTS)
    val half = FloatArray(JOINTS)

    fun background(scope: DrawScope, kind: Int, s: Float, t: Float) {
        shaders[kind].setFloatUniform("size", s)
        shaders[kind].setFloatUniform("t", t % 600f)
        scope.drawRect(brushes[kind], size = Size(s, s))
    }
}

private fun frac(i: Int, k: Float) = (i * k + 0.13f) % 1f

/** Рыба в своих координатах: нос смотрит вправо, по телу от головы к хвосту бежит волна. */
private fun DrawScope.fish(art: PuzzleArt, at: Offset, r: Float, color: Color, face: Float, tilt: Float, beat: Float, stripes: Boolean) {
    val xs = art.spineX
    val ys = art.spineY
    val hs = art.half
    for (i in 0 until JOINTS) {
        val u = i / (JOINTS - 1f)
        xs[i] = r * (1.15f - 2.2f * u)
        ys[i] = sin(beat - u * 3.6f) * r * 0.24f * u * u
        hs[i] = r * (0.08f + 0.56f * sin(PI.toFloat() * (0.06f + 0.86f * u)).pow(1.3f) * (1f - 0.35f * u))
    }
    hs[0] = r * 0.1f
    val tail = JOINTS - 1
    val swing = sin(beat - 4.6f) * r * 0.34f
    val dark = lerp(color, Color.Black, 0.35f)
    val body = art.body
    body.reset()
    body.moveTo(xs[0], ys[0] - hs[0])
    for (i in 1 until JOINTS) body.quadraticTo(xs[i - 1], ys[i - 1] - hs[i - 1], (xs[i - 1] + xs[i]) / 2, (ys[i - 1] - hs[i - 1] + ys[i] - hs[i]) / 2)
    body.lineTo(xs[tail], ys[tail] - hs[tail])
    body.lineTo(xs[tail], ys[tail] + hs[tail])
    for (i in tail - 1 downTo 0) body.quadraticTo(xs[i + 1], ys[i + 1] + hs[i + 1], (xs[i + 1] + xs[i]) / 2, (ys[i + 1] + hs[i + 1] + ys[i] + hs[i]) / 2)
    body.lineTo(xs[0], ys[0] + hs[0])
    body.quadraticTo(r * 1.28f, ys[0], xs[0], ys[0] - hs[0])
    body.close()

    withTransform({
        translate(at.x, at.y)
        rotate(tilt, Offset.Zero)
        scale(face, 1f, Offset.Zero)
    }) {
        val fin = art.fin
        // хвостовой плавник отстаёт от тела и прогибается
        fin.reset()
        fin.moveTo(xs[tail] + r * 0.12f, ys[tail])
        fin.quadraticTo(-r * 1.35f, ys[tail] - r * 0.15f, -r * 1.85f, ys[tail] - r * 0.68f + swing)
        fin.quadraticTo(-r * 1.45f, ys[tail] + swing * 0.6f, -r * 1.85f, ys[tail] + r * 0.68f + swing)
        fin.quadraticTo(-r * 1.35f, ys[tail] + r * 0.15f, xs[tail] + r * 0.12f, ys[tail])
        drawPath(fin, color.copy(alpha = 0.82f))
        // спинной и брюшной плавники
        val wave = sin(beat * 0.7f) * r * 0.08f
        fin.reset()
        fin.moveTo(r * 0.45f, -hs[3] * 0.85f)
        fin.quadraticTo(-r * 0.05f, -r * 1.15f + wave, -r * 0.65f, ys[8] - r * 0.72f + wave)
        fin.quadraticTo(-r * 0.4f, -r * 0.45f, -r * 0.55f, ys[8] - hs[8] * 0.8f)
        fin.close()
        fin.moveTo(r * 0.05f, hs[5] * 0.85f)
        fin.quadraticTo(-r * 0.2f, r * 0.95f - wave, -r * 0.62f, ys[8] + r * 0.7f - wave)
        fin.lineTo(-r * 0.5f, ys[8] + hs[8] * 0.7f)
        fin.close()
        drawPath(fin, dark.copy(alpha = 0.85f))
        drawPath(body, color)
        clipPath(body) {
            drawOval(dark.copy(alpha = 0.7f), Offset(-r * 1.3f, -r * 1.1f), Size(r * 2.6f, r * 0.85f))
            drawOval(Color.White.copy(alpha = 0.55f), Offset(-r * 0.9f, r * 0.14f), Size(r * 2.1f, r * 0.8f))
            if (stripes) for (i in 0 until 2) {
                val x = r * (0.35f - i * 0.75f)
                drawLine(Color.White.copy(alpha = 0.9f), Offset(x, -r), Offset(x - r * 0.12f, r), r * 0.2f)
            }
            for (i in 2..7) drawArc(Color.White.copy(alpha = 0.22f), 110f, 140f, false, Offset(xs[i] - r * 0.14f, ys[i] - r * 0.22f), Size(r * 0.3f, r * 0.3f), style = Stroke(r * 0.04f))
        }
        // жабра, грудной плавник, глаз, рот
        drawArc(dark, 100f, 160f, false, Offset(r * 0.38f, -r * 0.38f), Size(r * 0.36f, r * 0.76f), style = Stroke(r * 0.06f))
        val paddle = sin(beat * 1.3f) * r * 0.18f
        fin.reset()
        fin.moveTo(r * 0.35f, r * 0.12f)
        fin.quadraticTo(-r * 0.05f, r * 0.12f + paddle, -r * 0.22f, r * 0.48f + paddle)
        fin.quadraticTo(r * 0.12f, r * 0.46f, r * 0.35f, r * 0.12f)
        drawPath(fin, lerp(color, Color.White, 0.35f).copy(alpha = 0.8f))
        drawCircle(Color.White, r * 0.17f, Offset(r * 0.76f, -r * 0.13f))
        drawCircle(Color(0xFF07121C), r * 0.11f, Offset(r * 0.79f, -r * 0.13f))
        drawCircle(Color.White, r * 0.04f, Offset(r * 0.75f, -r * 0.17f))
        drawLine(dark, Offset(r * 1.17f, r * 0.08f), Offset(r * 0.96f, r * 0.14f), r * 0.06f, StrokeCap.Round)
    }
}

/** Вся сцена в квадрате s×s; party — прошло от победы 0..1. */
internal fun DrawScope.scene(art: PuzzleArt, kind: Int, s: Float, t: Float, party: Float) {
    fun p(x: Float, y: Float) = Offset(x * s, y * s)
    val path = art.fin
    fun tri(c: Color, a: Offset, b: Offset, d: Offset) {
        path.reset()
        path.moveTo(a.x, a.y)
        path.lineTo(b.x, b.y)
        path.lineTo(d.x, d.y)
        path.close()
        drawPath(path, c)
    }
    art.background(this, kind, s, t)
    when (kind) {
        0 -> {
            for (i in 0 until 3) {
                val life = (t * 0.3f + i * 0.37f) % 1f
                val tip = p(frac(i, 0.71f) + life * 0.5f, life * 0.8f)
                drawLine(Color.hsv(i * 120f + 40f, 0.5f, 1f, 1f - life), tip - p(0.1f, 0.16f), tip, s * 0.008f, StrokeCap.Round)
            }
            drawCircle(Color(0xFFE8ECFF), s * 0.08f, p(0.82f, 0.17f))
            drawCircle(Color(0xFFAAB2D0), s * 0.02f, p(0.8f, 0.15f))
            drawCircle(Color(0xFF00E5FF), s * 0.025f, p(0.32f + 0.3f * sin(t * 0.8f), 0.37f + 0.09f * cos(t * 0.8f)))
            tri(Color(0xFF2B1B55), p(0f, 1f), p(0.22f, 0.72f), p(0.5f, 1f))
            tri(Color(0xFF45257A), p(0.3f, 1f), p(0.68f, 0.8f), p(1f, 1f))
            if (party > 0f) for (i in 0 until 30) drawCircle(
                lerp(Color.White, Color(0xFF00E5FF), i / 30f).copy(alpha = 1f - i / 30f), s * 0.025f * (1f - i / 34f),
                p((t * 0.35f) % 1.6f - i * 0.018f, 0.1f + (t * 0.35f) % 1.6f * 0.4f - i * 0.007f)
            )
        }
        1 -> {
            // водоросли-ленты: сужаются к верхушке, качаются волной
            for (i in 0 until 8) {
                val root = 0.04f + i * 0.135f
                val tall = 0.16f + 0.14f * frac(i, 0.618f)
                fun sway(u: Float) = root + sin(t * 1.3f + i * 1.7f - u * 3f) * 0.045f * u
                path.reset()
                path.moveTo((root - 0.016f) * s, 0.96f * s)
                for (k in 1..8) path.lineTo((sway(k / 8f) - 0.016f * (1f - k / 8f)) * s, (0.96f - tall * k / 8f) * s)
                for (k in 7 downTo 0) path.lineTo((sway(k / 8f) + 0.016f * (1f - k / 8f)) * s, (0.96f - tall * k / 8f) * s)
                path.close()
                drawPath(path, if (i % 2 == 0) Color(0xFF2FBF71) else Color(0xFF17855A))
            }
            // медузы с куполом и тонкими щупальцами
            for (i in 0 until 2) {
                val x = 0.22f + i * 0.55f + sin(t * 0.4f + i * 2f) * 0.07f
                val y = 1.15f - (t * 0.03f + i * 0.55f) % 1.3f
                val pulse = sin(t * 2.4f + i)
                val w = 0.055f * (1f + 0.18f * pulse)
                val c = if (i == 0) Color(0xFFD59BFF) else Color(0xFF8FE9FF)
                for (k in -3..3) {
                    var from = p(x + k * w * 0.27f, y)
                    for (j in 1..5) {
                        val to = p(x + k * w * 0.27f + sin(t * 3f - j * 0.9f + k) * 0.004f * j, y + j * 0.022f)
                        drawLine(c.copy(alpha = 0.55f - j * 0.07f), from, to, s * 0.003f, StrokeCap.Round)
                        from = to
                    }
                }
                path.reset()
                path.moveTo((x - w) * s, y * s)
                path.cubicTo((x - w) * s, (y - 0.09f + 0.012f * pulse) * s, (x + w) * s, (y - 0.09f + 0.012f * pulse) * s, (x + w) * s, y * s)
                path.quadraticTo(x * s, (y - 0.018f) * s, (x - w) * s, y * s)
                drawPath(path, c.copy(alpha = 0.55f))
            }
            // рыбы плавают туда-сюда и плавно разворачиваются у края
            for (i in 0 until 5) {
                val a = t * (0.17f + 0.035f * i) + i * 1.9f
                val turn = (cos(a) * 3.5f).coerceIn(-1f, 1f)
                val face = if (abs(turn) < 0.12f) 0.12f else turn
                val x = 0.5f + 0.4f * sin(a)
                val y = 0.14f + i * 0.14f + 0.035f * sin(a * 2.3f + i)
                fish(art, p(x, y), s * (0.052f + 0.014f * (i % 3)), FISH_COLORS[i], face, cos(a * 2.3f + i) * 7f, t * (6.5f - i * 0.5f) + i, i % 2 == 0)
            }
            for (i in 0 until 16) {
                val life = (t * (0.07f + 0.04f * frac(i, 0.31f)) + frac(i, 0.77f)) % 1f
                val at = p((if (i < 8) 0.14f else 0.72f) + sin(t * 2f + i) * 0.012f + frac(i, 0.618f) * 0.05f, 0.92f - life)
                val radius = s * (0.004f + 0.009f * frac(i, 0.43f)) * (0.6f + life)
                drawCircle(Color.White.copy(alpha = 0.6f), radius, at, style = Stroke(s * 0.002f))
                drawCircle(Color.White.copy(alpha = 0.8f), radius * 0.25f, at - Offset(radius * 0.35f, radius * 0.35f))
            }
            if (party > 0f) for (i in 0 until 14) fish(
                art, p((t * 0.2f + frac(i, 0.137f) * 0.4f) % 1.6f - 0.3f, 0.22f + frac(i, 0.618f) * 0.5f),
                s * 0.022f, FISH_COLORS[i % 5], 1f, sin(t * 2f + i) * 5f, t * 9f + i, false
            )
        }
        else -> {
            // поленья с тлеющими трещинами поверх основания пламени
            fun log(a: Offset, b: Offset, phase: Float) {
                drawLine(Color(0xFF1E0E07), a, b, s * 0.085f, StrokeCap.Round)
                drawLine(Color(0xFF4A2712), a - p(0f, 0.012f), b - p(0f, 0.012f), s * 0.045f, StrokeCap.Round)
                for (k in 1..6) {
                    val from = a + (b - a) * (k / 7.5f)
                    val glow = 0.45f + 0.45f * sin(t * (2f + k * 0.4f) + k + phase)
                    drawLine(Color(0xFFFF6A12).copy(alpha = glow), from, from + (b - a) * 0.06f + p(0f, 0.014f), s * 0.008f, StrokeCap.Round)
                }
            }
            log(p(0.22f, 0.92f), p(0.76f, 0.84f), 0f)
            log(p(0.24f, 0.84f), p(0.78f, 0.92f), 2f)
            // искры вылетают и остывают
            for (i in 0 until 26) {
                val life = (t * (0.3f + 0.3f * frac(i, 0.43f)) + frac(i, 0.291f)) % 1f
                fun spark(l: Float) = p(0.5f + (frac(i, 0.754f) - 0.5f) * (0.2f + l * 0.5f) + sin(t * 2.5f + i + l * 8f) * 0.035f * l, 0.8f - l * 0.75f)
                drawLine(lerp(Color(0xFFFFF0A0), Color(0xFFFF3D00), life).copy(alpha = 1f - life), spark(life), spark((life - 0.03f).coerceAtLeast(0f)), s * 0.006f, StrokeCap.Round)
            }
            if (party > 0f) {
                val y = 0.75f - 0.45f * party
                val flap = sin(t * 5f) * 0.1f
                for (d in listOf(-1f, 1f)) for (k in 0 until 4) tri(
                    lerp(Color(0xFFFFE27A), Color(0xFFFF3D00), k / 4f).copy(alpha = 0.9f),
                    p(0.5f, y), p(0.5f + d * (0.42f - k * 0.06f), y - 0.14f + flap + k * 0.055f), p(0.5f + d * 0.1f, y + 0.09f)
                )
                drawOval(Color(0xFFFFF2A0), p(0.46f, y - 0.09f), Size(s * 0.08f, s * 0.22f))
                drawCircle(Color(0xFFFFD54A), s * 0.045f, p(0.5f, y - 0.11f))
            }
        }
    }
}
