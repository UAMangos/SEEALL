package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Найденные лица и понятная подсказка о том, что не так с фото. */
internal suspend fun lookAtFaces(context: Context, bmp: Bitmap): Pair<List<FaceMap>, String> {
    val faces = findFaces(context, bmp)
    val dark = withContext(Dispatchers.Default) {
        val small = Bitmap.createScaledBitmap(bmp, 32, 32, true)
        val px = IntArray(1024).also { small.getPixels(it, 0, 32, 0, 0, 32, 32) }
        px.map { Color.red(it) * 0.299 + Color.green(it) * 0.587 + Color.blue(it) * 0.114 }.average() < 55
    }
    val hint = when {
        faces.isEmpty() && dark -> "Лицо не найдено: фото слишком тёмное"
        faces.isEmpty() -> "Лицо не найдено: возможно, оно мелкое, повёрнуто боком или закрыто"
        faces.any { it.width < 90f } -> "Есть мелкое лицо: эффект на нём может быть слабо виден"
        faces.any { abs(it.yaw) > 0.45f } -> "Лицо повёрнуто боком: эффект может лечь неточно"
        dark -> "Фото тёмное: эффект может лечь неточно"
        else -> "Найдено лиц: ${faces.size}. Касание по рамке включает и выключает лицо"
    }
    return faces to hint
}

/** Маска человека: уверенность 0..1 для каждой точки фото. null — модель не сработала. */
internal suspend fun personMask(bmp: Bitmap): FloatArray? = suspendCancellableCoroutine { cont ->
    val client = Segmentation.getClient(
        SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build()
    )
    client.process(InputImage.fromBitmap(bmp, 0))
        .addOnSuccessListener { mask ->
            val values = runCatching {
                check(mask.width == bmp.width && mask.height == bmp.height)
                val buffer = mask.buffer.also { it.rewind() }
                FloatArray(mask.width * mask.height) { buffer.float }
            }.getOrNull()
            cont.resume(values)
        }
        .addOnFailureListener { cont.resume(null) }
        .addOnCompleteListener { client.close() }
}

private fun cutPerson(bmp: Bitmap, mask: FloatArray): Bitmap {
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
    for (i in px.indices) {
        val a = (((mask[i] - 0.3f) / 0.4f).coerceIn(0f, 1f) * 255).toInt()
        px[i] = (px[i] and 0x00FFFFFF) or (a shl 24)
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}

/** zone: 1 — стиль только на фоне, 2 — только на человеке. */
internal fun styleZone(src: Bitmap, styled: Bitmap, mask: FloatArray, zone: Int): Bitmap {
    val out = (if (zone == 1) styled else src).copy(Bitmap.Config.ARGB_8888, true)
    Canvas(out).drawBitmap(cutPerson(if (zone == 1) src else styled, mask), 0f, 0f, null)
    return out
}
