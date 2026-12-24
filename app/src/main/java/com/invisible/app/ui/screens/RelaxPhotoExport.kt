package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.net.Uri

/** Открывает фото, уменьшая длинную сторону до maxSide. */
internal fun decodePhoto(context: Context, uri: Uri, maxSide: Int, turns: Int = 0, crop: Int = 0): Bitmap {
    val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val k = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
        d.setTargetSize(
            (info.size.width * k).toInt().coerceAtLeast(1),
            (info.size.height * k).toInt().coerceAtLeast(1)
        )
    }
    return reshape(if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false), turns, crop)
}

internal val CROPS = listOf("как есть", "1:1", "4:5", "9:16")

/** Поворот на четверти круга, потом обрезка по центру. */
private fun reshape(src: Bitmap, turns: Int, crop: Int): Bitmap {
    var out = if (turns % 4 == 0) src else Bitmap.createBitmap(
        src, 0, 0, src.width, src.height, Matrix().apply { postRotate(90f * turns) }, true
    )
    if (crop > 0) {
        val ratio = floatArrayOf(1f, 1f, 0.8f, 0.5625f)[crop]
        val w = minOf(out.width, (out.height * ratio).toInt()).coerceAtLeast(1)
        val h = minOf(out.height, (w / ratio).toInt()).coerceAtLeast(1)
        out = Bitmap.createBitmap(out, (out.width - w) / 2, (out.height - h) / 2, w, h)
    }
    return out
}

/** Яркость -0.3..0.3, контраст 0.7..1.4, тепло -1..1. */
internal data class Tone(val bright: Float = 0f, val contrast: Float = 1f, val warm: Float = 0f)

/** «Авто»: растягивает тусклое фото и выравнивает среднюю яркость. */
internal fun autoTone(photo: Bitmap): Tone {
    val small = Bitmap.createScaledBitmap(photo, 64, 64, true)
    val px = IntArray(4096).also { small.getPixels(it, 0, 64, 0, 0, 64, 64) }
    val light = FloatArray(px.size) {
        (Color.red(px[it]) * 0.299f + Color.green(px[it]) * 0.587f + Color.blue(px[it]) * 0.114f) / 255f
    }.also { it.sort() }
    val low = light[light.size / 50]
    val high = light[light.size * 49 / 50]
    val contrast = (0.9f / (high - low).coerceAtLeast(0.1f)).coerceIn(1f, 1.3f)
    val bright = ((0.5f - (low + high) / 2f) * contrast * 0.6f).coerceIn(-0.2f, 0.2f)
    return Tone(bright, contrast, 0f)
}

private fun toned(src: Bitmap, tone: Tone): Bitmap {
    if (tone == Tone()) return src
    val c = tone.contrast
    val shift = 128f * (1f - c) + 255f * tone.bright
    val red = 1f + 0.15f * tone.warm
    val blue = 1f - 0.15f * tone.warm
    val matrix = ColorMatrix(floatArrayOf(
        c * red, 0f, 0f, 0f, shift,
        0f, c, 0f, 0f, shift,
        0f, 0f, c * blue, 0f, shift,
        0f, 0f, 0f, 1f, 0f
    ))
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
    return out
}

/** Стиль, зона и портрет: один и тот же порядок для экрана и для сохранения. */
internal fun composePhoto(
    base: Bitmap, preview: Bitmap, styled: Bitmap?, style: Int, amount: Float,
    faces: List<FaceMap>, zone: Int, mask: FloatArray?, portrait: Boolean, tone: Tone,
    backdrop: Int = 0, own: Bitmap? = null
): Bitmap {
    var out = base
    val person = mask?.let { maskBitmap(it, preview.width, preview.height) }
    if (style > 0 && styled != null && styled !== preview) {
        val layer = if (base === preview) styled else Bitmap.createScaledBitmap(styled, base.width, base.height, true)
        val k = base.width.toFloat() / preview.width
        val whole = blendStyle(base, layer, style, amount, faces.map { it.scaled(k) })
        out = when {
            person == null || zone == 0 -> whole
            zone == 1 -> over(whole, base, person)   // стиль только на фоне
            else -> over(base, whole, person)        // стиль только на человеке
        }
    }
    if (portrait && person != null) out = over(blurBackground(out, person), out, person)
    if (person != null) backdropFor(backdrop, out, own)?.let { out = over(it, out, person) }
    return toned(out, tone)
}

private fun maskBitmap(mask: FloatArray, w: Int, h: Int): Bitmap {
    val px = IntArray(w * h) { (((mask[it] - 0.3f) / 0.4f).coerceIn(0f, 1f) * 255).toInt() shl 24 }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

/** Вырезает из фото по маске: DST_IN оставляет человека, DST_OUT — фон. */
private fun cut(photo: Bitmap, mask: Bitmap, mode: PorterDuff.Mode): Bitmap {
    val out = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawBitmap(photo, 0f, 0f, null)
    canvas.drawBitmap(mask, null, Rect(0, 0, photo.width, photo.height),
        Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(mode) })
    return out
}

/** Человек из top поверх bottom. */
private fun over(bottom: Bitmap, top: Bitmap, mask: Bitmap): Bitmap {
    val out = bottom.copy(Bitmap.Config.ARGB_8888, true)
    Canvas(out).drawBitmap(cut(top, mask, PorterDuff.Mode.DST_IN), 0f, 0f, null)
    return out
}

/** Размытие только по точкам фона, чтобы вокруг человека не было ореола. */
private fun blurBackground(photo: Bitmap, mask: Bitmap): Bitmap {
    var small = cut(photo, mask, PorterDuff.Mode.DST_OUT)
    while (maxOf(small.width, small.height) > 160) {
        small = Bitmap.createScaledBitmap(small, (small.width / 2).coerceAtLeast(1), (small.height / 2).coerceAtLeast(1), true)
    }
    val w = small.width
    val h = small.height
    var px = IntArray(w * h).also { small.getPixels(it, 0, w, 0, 0, w, h) }
    px = IntArray(px.size) { if (px[it] ushr 24 >= 24) px[it] or (0xFF shl 24) else 0 }
    // дыру на месте человека заполняем соседними цветами фона
    repeat(w + h) {
        if (px.none { it == 0 }) return@repeat
        val next = px.copyOf()
        for (i in px.indices) {
            if (px[i] != 0) continue
            val x = i % w
            next[i] = when {
                x > 0 && px[i - 1] != 0 -> px[i - 1]
                x < w - 1 && px[i + 1] != 0 -> px[i + 1]
                i >= w && px[i - w] != 0 -> px[i - w]
                i + w < px.size && px[i + w] != 0 -> px[i + w]
                else -> 0
            }
        }
        px = next
    }
    var out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    while (out.width * 2 < photo.width) out = Bitmap.createScaledBitmap(out, out.width * 2, out.height * 2, true)
    return Bitmap.createScaledBitmap(out, photo.width, photo.height, true)
}

private fun FaceMap.scaled(k: Float): FaceMap {
    fun p(q: PointF) = PointF(q.x * k, q.y * k)
    return FaceMap(
        p(leftEye), p(rightEye), p(nose), p(mouth), p(mouthLeft), p(mouthRight),
        p(center), width * k, chin * k, tiltX, tiltY,
        leftEyeW * k, leftEyeH * k, rightEyeW * k, rightEyeH * k,
        p(sideLeft), p(sideRight), yaw
    )
}
