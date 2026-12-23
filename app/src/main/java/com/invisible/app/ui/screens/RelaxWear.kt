package com.invisible.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.atan2

internal val GLASSES_NAMES = listOf("без очков", "авиаторы", "круглые", "кошачий глаз")
internal val HAT_NAMES = listOf("без шапки", "бини с помпоном", "шляпа", "берет")
internal val SCARF_NAMES = listOf("без шарфа", "красный вязаный", "изумрудный", "серый в полоску")

/**
 * Прозрачный слой с вещами в размер фото. Накладывается в шейдере и поэтому
 * двигается вместе с головой. Возвращает null, если надевать нечего или не на кого.
 */
internal fun renderWear(width: Int, height: Int, faces: List<FaceMap>, glasses: Int, hat: Int, scarf: Int): Bitmap? {
    if (faces.isEmpty() || (glasses == 0 && hat == 0 && scarf == 0)) return null
    val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(image)
    faces.take(4).forEach { face ->
        canvas.save()
        // черты лица заданы в «выпрямленных» координатах: поворот возвращает наклон головы
        canvas.rotate(Math.toDegrees(atan2(face.tiltY, face.tiltX).toDouble()).toFloat())
        if (scarf > 0) canvas.scarf(face, scarf)
        if (glasses > 0) canvas.glasses(face, glasses)
        if (hat > 0) canvas.hat(face, hat)
        canvas.restore()
    }
    return image
}

private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

/** Объёмная заливка: светлый верх, тёмный низ и мягкая тень под вещью. */
private fun volume(light: Int, dark: Int, top: Float, bottom: Float, shadow: Float) =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, top, 0f, bottom, light, dark, Shader.TileMode.CLAMP)
        setShadowLayer(shadow, 0f, shadow * 0.6f, 0x70000000)
    }

private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    style = Paint.Style.STROKE
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

private fun Canvas.glasses(f: FaceMap, kind: Int) {
    val cx = (f.leftEye.x + f.rightEye.x) / 2f
    val cy = (f.leftEye.y + f.rightEye.y) / 2f
    val half = (f.rightEye.x - f.leftEye.x) / 2f
    val w = f.width
    val base = minOf(half * 0.82f, w * 0.19f)
    val thick = w * if (kind == 3) 0.028f else 0.017f
    val rim = when (kind) {
        1 -> Color.rgb(226, 188, 96)
        2 -> Color.rgb(70, 52, 44)
        else -> Color.rgb(128, 22, 52)
    }
    val frame = stroke(rim, thick).apply { setShadowLayer(thick, 0f, thick, 0x80000000.toInt()) }
    for (side in intArrayOf(-1, 1)) {
        val x = cx + side * half
        // дальняя от камеры линза уже ближней
        val rx = base * (1f + side * f.yaw * 0.25f).coerceIn(0.75f, 1.2f)
        val ry = base * if (kind == 2) 0.95f else 0.72f
        val lens = Path()
        when (kind) {
            // авиаторы: капля, расширенная книзу и к виску
            1 -> {
                lens.moveTo(x - rx, cy - ry * 0.7f)
                lens.quadTo(x, cy - ry * 1.15f, x + rx, cy - ry * 0.7f)
                lens.cubicTo(x + rx * 1.15f, cy + ry * 0.7f, x + side * rx * 0.5f, cy + ry * 1.5f, x, cy + ry * 1.25f)
                lens.cubicTo(x - rx * 0.9f, cy + ry, x - rx * 1.1f, cy, x - rx, cy - ry * 0.7f)
            }
            2 -> lens.addOval(RectF(x - rx, cy - ry, x + rx, cy + ry), Path.Direction.CW)
            // кошачий глаз: внешний верхний уголок поднят
            else -> {
                lens.moveTo(x - side * rx, cy - ry * 0.55f)
                lens.quadTo(x, cy - ry * 1.05f, x + side * rx * 1.25f, cy - ry * 1.35f)
                lens.quadTo(x + side * rx * 1.05f, cy + ry, x, cy + ry)
                lens.quadTo(x - side * rx, cy + ry * 0.9f, x - side * rx, cy - ry * 0.55f)
            }
        }
        lens.close()
        val glass = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            val top = if (kind == 1) Color.argb(205, 40, 60, 90) else Color.argb(45, 190, 225, 255)
            val bottom = if (kind == 1) Color.argb(120, 150, 110, 70) else Color.argb(15, 255, 255, 255)
            shader = LinearGradient(x - rx, cy - ry, x + rx, cy + ry, top, bottom, Shader.TileMode.CLAMP)
        }
        drawPath(lens, glass)
        drawPath(lens, frame)
        // блики на стекле и на оправе
        drawLine(x - rx * 0.55f, cy - ry * 0.05f, x - rx * 0.1f, cy - ry * 0.6f, stroke(Color.argb(170, 255, 255, 255), thick * 0.9f))
        drawArc(RectF(x - rx * 0.9f, cy - ry * 0.95f, x + rx * 0.9f, cy + ry), 215f, 80f, false, stroke(0x88FFFFFF.toInt(), thick * 0.3f))
        // дужка к уху
        val ear = if (side < 0) f.sideLeft else f.sideRight
        // при сильном повороте дальняя дужка скрыта головой
        if (side * f.yaw > -0.35f) drawLine(x + side * rx, cy - ry * if (kind == 3) 1.1f else 0.45f, ear.x, ear.y, frame)
    }
    val rx = base
    val ry = base * if (kind == 2) 0.95f else 0.72f
    val bridge = Path().apply {
        moveTo(cx - half + rx * 0.9f, cy - ry * 0.45f)
        quadTo(cx, cy - ry * 0.9f, cx + half - rx * 0.9f, cy - ry * 0.45f)
    }
    drawPath(bridge, frame)
}

private fun Canvas.hat(f: FaceMap, kind: Int) {
    val cx = (f.leftEye.x + f.rightEye.x) / 2f
    val eyeY = (f.leftEye.y + f.rightEye.y) / 2f
    val w = f.width
    val brow = eyeY - w * 0.30f
    val soft = w * 0.04f
    when (kind) {
        1 -> {
            val dome = Path().apply {
                moveTo(cx - w * 0.57f, brow)
                cubicTo(cx - w * 0.62f, brow - w * 0.72f, cx + w * 0.62f, brow - w * 0.72f, cx + w * 0.57f, brow)
                close()
            }
            drawPath(dome, volume(Color.rgb(78, 132, 214), Color.rgb(24, 45, 105), brow - w * 0.55f, brow, soft))
            for (i in -4..4) {
                val x = cx + i * w * 0.11f
                val rib = Path().apply {
                    moveTo(x, brow - w * 0.08f)
                    quadTo(x, brow - w * 0.36f, cx + i * w * 0.02f, brow - w * 0.52f)
                }
                drawPath(rib, stroke(0x40000000, w * 0.018f))
            }
            val cuff = RectF(cx - w * 0.60f, brow - w * 0.12f, cx + w * 0.60f, brow + w * 0.06f)
            drawRoundRect(cuff, w * 0.08f, w * 0.08f, volume(Color.rgb(100, 158, 232), Color.rgb(35, 62, 130), cuff.top, cuff.bottom, soft))
            for (i in -8..8) drawLine(cx + i * w * 0.068f, cuff.top + w * 0.025f, cx + i * w * 0.068f, cuff.bottom - w * 0.025f,
                stroke(0x45000000, w * 0.012f))
            val top = brow - w * 0.57f
            drawCircle(cx, top, w * 0.14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(cx - w * 0.04f, top - w * 0.05f, w * 0.18f, Color.WHITE, Color.rgb(150, 165, 195), Shader.TileMode.CLAMP)
                setShadowLayer(soft, 0f, soft, 0x70000000)
            })
        }
        2 -> {
            val brim = RectF(cx - w * 0.92f, brow - w * 0.13f, cx + w * 0.92f, brow + w * 0.13f)
            drawOval(brim, volume(Color.rgb(125, 88, 60), Color.rgb(52, 33, 22), brim.top, brim.bottom, soft * 1.5f))
            val crown = Path().apply {
                moveTo(cx - w * 0.50f, brow)
                cubicTo(cx - w * 0.50f, brow - w * 0.35f, cx - w * 0.42f, brow - w * 0.62f, cx - w * 0.22f, brow - w * 0.60f)
                quadTo(cx, brow - w * 0.45f, cx + w * 0.22f, brow - w * 0.60f)
                cubicTo(cx + w * 0.42f, brow - w * 0.62f, cx + w * 0.50f, brow - w * 0.35f, cx + w * 0.50f, brow)
                quadTo(cx, brow + w * 0.09f, cx - w * 0.50f, brow)
                close()
            }
            drawPath(crown, volume(Color.rgb(150, 108, 74), Color.rgb(70, 46, 31), brow - w * 0.6f, brow, soft))
            val band = Path().apply {
                moveTo(cx - w * 0.49f, brow - w * 0.11f)
                quadTo(cx, brow - w * 0.03f, cx + w * 0.49f, brow - w * 0.11f)
            }
            drawPath(band, stroke(Color.rgb(28, 22, 24), w * 0.09f))
            drawArc(brim, 20f, 140f, false, stroke(0x55FFFFFF, w * 0.012f))
        }
        else -> {
            val body = RectF(cx - w * 0.66f, brow - w * 0.46f, cx + w * 0.52f, brow + w * 0.02f)
            drawOval(body, volume(Color.rgb(196, 48, 72), Color.rgb(96, 12, 32), body.top, body.bottom, soft))
            drawArc(RectF(body.left + w * 0.14f, body.top + w * 0.05f, body.right - w * 0.2f, body.bottom), 200f, 90f, false,
                stroke(0x60FFFFFF, w * 0.035f))
            drawLine(cx - w * 0.48f, brow - w * 0.02f, cx + w * 0.42f, brow - w * 0.02f, stroke(Color.rgb(72, 8, 24), w * 0.065f))
            drawLine(cx - w * 0.08f, body.top + w * 0.02f, cx - w * 0.05f, body.top - w * 0.07f, stroke(Color.rgb(96, 12, 32), w * 0.035f))
        }
    }
}

private fun Canvas.scarf(f: FaceMap, kind: Int) {
    val cx = f.mouth.x
    val w = f.width
    val y = f.chin + w * 0.10f
    val light = when (kind) {
        1 -> Color.rgb(222, 62, 62)
        2 -> Color.rgb(38, 160, 122)
        else -> Color.rgb(178, 182, 192)
    }
    val dark = when (kind) {
        1 -> Color.rgb(112, 14, 26)
        2 -> Color.rgb(8, 72, 60)
        else -> Color.rgb(72, 76, 90)
    }
    val soft = w * 0.045f
    val tail = Path().apply {
        moveTo(cx + w * 0.02f, y + w * 0.10f)
        lineTo(cx + w * 0.34f, y + w * 0.08f)
        quadTo(cx + w * 0.44f, y + w * 0.58f, cx + w * 0.40f, y + w * 0.98f)
        lineTo(cx + w * 0.08f, y + w * 1.02f)
        quadTo(cx + w * 0.12f, y + w * 0.55f, cx + w * 0.02f, y + w * 0.10f)
        close()
    }
    // бахрома под концом шарфа
    for (i in 0..7) {
        val x = cx + w * (0.095f + i * 0.042f)
        drawLine(x, y + w * 0.98f, x + w * 0.008f, y + w * 1.12f, stroke(dark, w * 0.018f))
    }
    drawPath(tail, volume(light, dark, y, y + w * 1.2f, soft))
    fun loop(shift: Float, half: Float) = Path().apply {
        moveTo(cx - w * half, y - w * 0.14f + shift)
        quadTo(cx, y + w * 0.16f + shift, cx + w * half, y - w * 0.14f + shift)
        quadTo(cx + w * (half + 0.09f), y + shift, cx + w * half, y + w * 0.09f + shift)
        quadTo(cx, y + w * 0.42f + shift, cx - w * half, y + w * 0.09f + shift)
        quadTo(cx - w * (half + 0.09f), y + shift, cx - w * half, y - w * 0.14f + shift)
        close()
    }
    for ((shift, half) in listOf(w * 0.14f to 0.56f, 0f to 0.50f)) {
        val wrap = loop(shift, half)
        drawPath(wrap, volume(light, dark, y - w * 0.12f + shift, y + w * 0.36f + shift, soft))
        save()
        clipPath(wrap)
        // вязка, а у третьего шарфа широкие полосы
        val knit = if (kind == 3) stroke(0x99F2F2F2.toInt(), w * 0.035f) else stroke(0x38000000, w * 0.012f)
        val step = if (kind == 3) 0.17f else 0.07f
        var x = -0.7f
        while (x <= 0.7f) {
            drawLine(cx + w * x, y - w * 0.2f + shift, cx + w * (x + 0.08f), y + w * 0.45f + shift, knit)
            x += step
        }
        restore()
        val fold = Path().apply {
            moveTo(cx - w * half * 0.8f, y + w * 0.02f + shift)
            quadTo(cx, y + w * 0.28f + shift, cx + w * half * 0.8f, y + w * 0.02f + shift)
        }
        drawPath(fold, stroke(0x50FFFFFF, w * 0.022f))
    }
    drawOval(RectF(cx + w * 0.02f, y + w * 0.08f, cx + w * 0.34f, y + w * 0.34f),
        volume(light, dark, y + w * 0.08f, y + w * 0.34f, soft))
    drawCircle(cx + w * 0.12f, y + w * 0.14f, w * 0.025f, fill(0x55FFFFFF))
}
