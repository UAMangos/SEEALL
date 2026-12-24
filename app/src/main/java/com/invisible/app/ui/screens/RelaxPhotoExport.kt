package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.net.Uri

/** Открывает фото, уменьшая длинную сторону до maxSide. */
internal fun decodePhoto(context: Context, uri: Uri, maxSide: Int): Bitmap {
    val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val k = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
        d.setTargetSize(
            (info.size.width * k).toInt().coerceAtLeast(1),
            (info.size.height * k).toInt().coerceAtLeast(1)
        )
    }
    return if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
}

/** Стиль, зона и портрет: один и тот же порядок для экрана и для сохранения. */
internal fun composePhoto(
    base: Bitmap, preview: Bitmap, styled: Bitmap?, style: Int, amount: Float,
    faces: List<FaceMap>, zone: Int, mask: FloatArray?, portrait: Boolean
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
    return out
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
