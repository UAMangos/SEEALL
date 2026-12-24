package com.invisible.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import com.invisible.app.audio.MusicPulse
import kotlin.random.Random

internal val BACKDROPS = listOf("как есть", "моё фото", "градиент", "неон-город", "ч/б")

/** Новый фон того же размера, что и фото. Для «ч/б» берётся само фото без цвета. */
internal fun backdropFor(kind: Int, photo: Bitmap, own: Bitmap?): Bitmap? {
    if (kind == 0 || (kind == 1 && own == null)) return null
    val w = photo.width
    val h = photo.height
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    when (kind) {
        1 -> {
            // заполняем кадр целиком, лишнее обрезается по центру
            val pic = own!!
            val k = maxOf(w.toFloat() / pic.width, h.toFloat() / pic.height)
            val left = (w - pic.width * k) / 2f
            val top = (h - pic.height * k) / 2f
            canvas.drawBitmap(pic, null, RectF(left, top, left + pic.width * k, top + pic.height * k), paint)
        }
        2 -> {
            paint.shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(0xFF0A1A4F.toInt(), 0xFF6A1BFF.toInt(), 0xFFFF2E93.toInt()), null, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        }
        3 -> neonCity(canvas, w.toFloat(), h.toFloat(), paint)
        else -> {
            paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            canvas.drawBitmap(photo, 0f, 0f, paint)
        }
    }
    return out
}

/** Все размеры в долях кадра и фиксированное зерно: на экране и в сохранённом фото город один и тот же. */
private fun neonCity(canvas: Canvas, w: Float, h: Float, paint: Paint) {
    val rnd = Random(7)
    val horizon = h * 0.72f
    paint.shader = LinearGradient(
        0f, 0f, 0f, horizon,
        intArrayOf(0xFF03040F.toInt(), 0xFF1B0B45.toInt(), 0xFF7A1670.toInt()), null, Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, w, h, paint)
    paint.shader = null
    val edges = intArrayOf(0xFF00F3FF.toInt(), 0xFFFF2E93.toInt(), 0xFF39FF88.toInt())
    var x = 0f
    while (x < w) {
        val bw = w * (0.08f + rnd.nextFloat() * 0.08f)
        val top = horizon - h * (0.12f + rnd.nextFloat() * 0.38f)
        val neon = edges[rnd.nextInt(edges.size)]
        paint.color = 0xFF090A1C.toInt()
        canvas.drawRect(x, top, x + bw, horizon, paint)
        paint.color = neon
        canvas.drawRect(x, top, x + bw, top + h * 0.004f, paint)
        for (row in 0 until 14) for (col in 0 until 4) {
            val wy = top + h * (0.02f + row * 0.03f)
            if (rnd.nextFloat() < 0.35f && wy < horizon - h * 0.02f) {
                val wx = x + bw * (0.14f + col * 0.21f)
                canvas.drawRect(wx, wy, wx + bw * 0.1f, wy + h * 0.012f, paint)
            }
        }
        x += bw + w * 0.008f
    }
    paint.color = 0xFF05060F.toInt()
    canvas.drawRect(0f, horizon, w, h, paint)
    paint.color = 0xAAFF2E93.toInt()
    paint.strokeWidth = maxOf(1f, h * 0.002f)
    for (i in 0..7) {
        val y = horizon + (h - horizon) * (i * i) / 49f
        canvas.drawLine(0f, y, w, y, paint)
    }
    for (i in -6..6) canvas.drawLine(w / 2f + i * w * 0.04f, horizon, w / 2f + i * w * 0.22f, h, paint)
}

/** Свечение по краю маски человека (циан сверху, малиновый снизу). Считается один раз на фото. */
internal fun neonRim(mask: FloatArray, w: Int, h: Int): Bitmap {
    val line = maxOf(1, maxOf(w, h) / 500)
    val px = IntArray(w * h)
    for (y in line until h - line) for (x in line until w - line) {
        val i = y * w + x
        if (mask[i] < 0.5f) continue
        if (mask[i - line] < 0.5f || mask[i + line] < 0.5f || mask[i - line * w] < 0.5f || mask[i + line * w] < 0.5f) {
            px[i] = Color.WHITE
        }
    }
    val core = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    val offset = IntArray(2)
    val blur = Paint().apply { maskFilter = BlurMaskFilter(maxOf(w, h) / 90f, BlurMaskFilter.Blur.NORMAL) }
    val halo = core.extractAlpha(blur, offset)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val tint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF00F3FF.toInt(), 0xFFFF2E93.toInt(), Shader.TileMode.CLAMP)
    }
    // два слоя ореола дают плотное свечение
    repeat(2) { canvas.drawBitmap(halo, offset[0].toFloat(), offset[1].toFloat(), tint) }
    val solid = core.extractAlpha()
    canvas.drawBitmap(solid, 0f, 0f, tint)
    canvas.drawBitmap(core, 0f, 0f, Paint().apply { alpha = 110 })
    halo.recycle()
    solid.recycle()
    core.recycle()
    return out
}

/** Накладывает контур на готовый кадр (для JPG и GIF). Кадр должен быть изменяемым. */
internal fun stampRim(frame: Bitmap, rim: Bitmap, level: Float) {
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        blendMode = BlendMode.PLUS
        alpha = (level.coerceIn(0f, 1f) * 255).toInt()
    }
    Canvas(frame).drawBitmap(rim, null, Rect(0, 0, frame.width, frame.height), paint)
}

/** Живой контур поверх фото: яркость идёт за ритмом музыки. */
@Composable
internal fun NeonRim(rim: Bitmap, modifier: Modifier) {
    val context = LocalContext.current
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var n = 0
        while (true) {
            withFrameNanos { frame = it }
            if (n++ % 45 == 0) MusicPulse.tryAttach(context)
            MusicPulse.tick()
        }
    }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.PLUS } }
    val rect = remember { RectF() }
    ComposeCanvas(modifier) {
        frame // чтение состояния перерисовывает слой каждый кадр
        val k = minOf(size.width / rim.width, size.height / rim.height)
        val left = (size.width - rim.width * k) / 2f
        val top = (size.height - rim.height * k) / 2f
        rect.set(left, top, left + rim.width * k, top + rim.height * k)
        paint.alpha = (90 + 165 * MusicPulse.pulse.floatValue.coerceIn(0f, 1f)).toInt()
        drawIntoCanvas { it.nativeCanvas.drawBitmap(rim, null, rect, paint) }
    }
}
