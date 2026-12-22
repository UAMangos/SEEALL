package com.invisible.app.ui.screens

import android.graphics.PointF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal val EMOTIONS = listOf("нет", "плакса", "злюка", "влюблённый", "в шоке")

internal val LIVE = listOf("нет", "моргает", "говорит", "подмигивает", "смеётся", "зевает", "жуёт",
    "играет бровями", "шевелит носом", "кивает «да»", "мотает «нет»")

/** Оживление: сдвиг точки сетки в выпрямленных координатах лица. */
internal fun FaceMap.animate(p: FloatArray, live: Int, t: Float) {
    if (live == 0) return
    var x = p[0] * tiltX + p[1] * tiltY
    var y = p[1] * tiltX - p[0] * tiltY
    val w = width
    fun fall(cx: Float, cy: Float, r: Float): Float {
        val d = hypot(x - cx, y - cy) / r
        return if (d < 1f) (1f - d) * (1f - d) else 0f
    }
    fun close(eye: PointF, amount: Float) {
        y -= (y - eye.y) * minOf(1f, fall(eye.x, eye.y, w * 0.2f) * 2f) * 0.85f * amount
    }
    /** Волна 0..1..0 длиной len секунд раз в period секунд. */
    fun pulse(period: Float, len: Float): Float {
        val phase = t % period
        return if (phase < len) sin(phase / len * 3.1416f) else 0f
    }
    fun jaw(open: Float) {
        if (y > mouth.y) y += w * open * fall(mouth.x, mouth.y, w * 0.55f)
    }
    fun corners(dx: Float, dy: Float) {
        for ((c, side) in listOf(mouthLeft to -1f, mouthRight to 1f)) {
            val f = fall(c.x, c.y, w * 0.28f)
            x += side * dx * w * f
            y += dy * w * f
        }
    }
    when (live) {
        1 -> pulse(2.2f, 0.3f).let { close(leftEye, it); close(rightEye, it) }
        2 -> jaw(0.15f * kotlin.math.abs(sin(t * 9f) * sin(t * 2.3f + 1f)))
        3 -> {
            val wink = pulse(2f, 0.6f)
            close(rightEye, wink)
            corners(0f, -0.09f * wink)
        }
        4 -> {
            val ha = kotlin.math.abs(sin(t * 8f))
            corners(0.06f, -0.12f)
            jaw(0.14f * ha)
            close(leftEye, 0.5f); close(rightEye, 0.5f)
            y -= w * 0.03f * ha * fall(center.x, center.y, w * 1.2f)
        }
        5 -> {
            val yawn = pulse(4f, 2.2f)
            jaw(0.32f * yawn)
            corners(-0.07f * yawn, 0f)
            close(leftEye, yawn); close(rightEye, yawn)
        }
        6 -> {
            x += w * 0.06f * sin(t * 6f) * fall(mouth.x, mouth.y, w * 0.45f)
            jaw(0.07f * kotlin.math.abs(sin(t * 6f)))
        }
        7 -> for (eye in listOf(leftEye, rightEye)) y -= w * 0.12f * kotlin.math.abs(sin(t * 7f)) * fall(eye.x, eye.y - w * 0.14f, w * 0.2f)
        8 -> {
            val sniff = sin(t * 14f) * pulse(1.8f, 0.9f)
            x += w * 0.06f * sniff * fall(nose.x, nose.y, w * 0.28f)
        }
        9 -> y += w * 0.14f * sin(t * 5f) * fall(center.x, center.y, w * 1.2f)
        else -> x += w * 0.16f * sin(t * 6f) * fall(center.x, center.y, w * 1.2f)
    }
    p[0] = x * tiltX - y * tiltY
    p[1] = y * tiltX + x * tiltY
}

/** Искажает точку сетки p = [x, y] (пиксели фото) под эмоцию. */
internal fun FaceMap.warp(p: FloatArray, mood: Int, t: Float, power: Float) {
    if (mood == 0) return
    var x = p[0] * tiltX + p[1] * tiltY
    var y = p[1] * tiltX - p[0] * tiltY
    val w = width
    fun fall(cx: Float, cy: Float, r: Float): Float {
        val d = hypot(x - cx, y - cy) / r
        return if (d < 1f) (1f - d) * (1f - d) else 0f
    }
    fun move(cx: Float, cy: Float, r: Float, dx: Float, dy: Float) {
        val f = fall(cx, cy, r) * power
        x += dx * w * f
        y += dy * w * f
    }
    fun bulge(c: PointF, r: Float, a: Float) {
        val k = (a * power).coerceIn(-0.7f, 2.2f) * fall(c.x, c.y, r)
        x += (x - c.x) * k
        y += (y - c.y) * k
    }
    /** inner/outer — сдвиг внутреннего и внешнего края бровей (плюс вниз). */
    fun brows(inner: Float, outer: Float) {
        for ((eye, side) in listOf(leftEye to 1f, rightEye to -1f)) {
            val by = eye.y - w * 0.13f
            move(eye.x + side * w * 0.09f, by, w * 0.2f, 0f, inner)
            move(eye.x - side * w * 0.09f, by, w * 0.2f, 0f, outer)
        }
    }
    fun corners(dy: Float) {
        move(mouthLeft.x, mouthLeft.y, w * 0.28f, 0f, dy)
        move(mouthRight.x, mouthRight.y, w * 0.28f, 0f, dy)
    }
    when (mood) {
        1 -> {
            brows(-0.13f, 0.05f)
            corners(0.17f)
            move(mouth.x, mouth.y, w * 0.3f, 0f, -0.05f + 0.02f * sin(t * 22f))
            bulge(leftEye, w * 0.18f, -0.2f); bulge(rightEye, w * 0.18f, -0.2f)
        }
        2 -> {
            brows(0.15f, -0.09f)
            corners(0.09f)
            bulge(nose, w * 0.25f, 0.45f)
        }
        3 -> {
            bulge(leftEye, w * 0.22f, 0.6f); bulge(rightEye, w * 0.22f, 0.6f)
            corners(-0.12f)
        }
        else -> {
            brows(-0.14f, -0.12f)
            bulge(leftEye, w * 0.22f, 1.4f); bulge(rightEye, w * 0.22f, 1.4f)
            if (y > mouth.y) move(mouth.x, mouth.y + w * 0.12f, w * 0.55f, 0f, 0.28f)
        }
    }
    p[0] = x * tiltX - y * tiltY
    p[1] = y * tiltX + x * tiltY
}

/** Слёзы, пар, сердечки поверх фото. origin и k переводят пиксели фото в экран. */
internal fun DrawScope.drawMood(face: FaceMap, mood: Int, t: Float, origin: Offset, k: Float) {
    fun at(p: PointF, dx: Float = 0f, dy: Float = 0f): Offset {
        val x = p.x + dx * face.width
        val y = p.y + dy * face.width
        return origin + Offset(x * face.tiltX - y * face.tiltY, y * face.tiltX + x * face.tiltY) * k
    }
    val w = face.width * k
    fun heart(c: Offset, r: Float, color: Color) {
        val path = Path().apply {
            moveTo(c.x, c.y + r)
            cubicTo(c.x - r * 1.7f, c.y - r * 0.2f, c.x - r * 0.7f, c.y - r * 1.4f, c.x, c.y - r * 0.4f)
            cubicTo(c.x + r * 0.7f, c.y - r * 1.4f, c.x + r * 1.7f, c.y - r * 0.2f, c.x, c.y + r)
        }
        drawPath(path, color)
    }
    when (mood) {
        1 -> for ((i, eye) in listOf(face.leftEye, face.rightEye).withIndex()) {
            val side = if (i == 0) -1f else 1f
            val start = at(eye, 0f, 0.06f)
            val end = at(eye, side * 0.12f, 0.85f)
            drawLine(Color(0x886FC8FF), start, end, w * 0.05f, cap = StrokeCap.Round)
            for (n in 0 until 5) {
                val life = (t * 0.9f + n * 0.2f + i * 0.1f) % 1f
                drawCircle(Color(0xDDBDE8FF), w * (0.02f + 0.025f * life), start + (end - start) * life)
            }
            drawOval(Color(0x996FC8FF), end - Offset(w * 0.2f, w * 0.04f), Size(w * 0.4f, w * (0.08f + 0.03f * sin(t * 3f))))
        }
        2 -> {
            val c = at(face.center)
            drawCircle(Brush.radialGradient(listOf(Color(0x77FF1500), Color.Transparent), c, w * 0.65f), w * 0.65f, c)
            for (side in listOf(-1f, 1f)) for (n in 0 until 6) {
                val life = (t * 0.8f + n / 6f) % 1f
                drawCircle(Color.White.copy(alpha = 0.7f * (1f - life)), w * (0.04f + 0.1f * life),
                    at(face.center, side * (0.55f + 0.35f * life), -0.4f * life))
            }
        }
        3 -> {
            val beat = 1f + 0.18f * sin(t * 7f)
            for (eye in listOf(face.leftEye, face.rightEye)) {
                heart(at(eye), w * 0.11f * beat, Color(0xEEFF2D6F))
                drawCircle(Color(0x55FF5C8A), w * 0.11f, at(eye, 0f, 0.27f))
            }
            for (n in 0 until 9) {
                val life = (t * 0.35f + n * 0.111f) % 1f
                heart(at(face.center, cos(n * 2.4f) * 0.75f + 0.05f * sin(t * 3f + n), 0.4f - life * 1.3f),
                    w * 0.05f, Color(0xFFFF4D8D).copy(alpha = 1f - life))
            }
        }
        4 -> {
            for (n in 0 until 9) {
                val a = 3.1416f + n * 0.3927f
                val far = 0.95f + 0.08f * sin(t * 14f + n)
                drawLine(Color(0xFFFFE14A), at(face.center, cos(a) * 0.72f, sin(a) * 0.82f),
                    at(face.center, cos(a) * far, sin(a) * (far + 0.1f)), w * 0.025f, cap = StrokeCap.Round)
            }
            val life = (t * 0.6f) % 1f
            drawCircle(Color(0xCC9FDCFF), w * 0.05f, at(face.rightEye, 0.28f, -0.2f + 0.3f * life))
        }
    }
}
