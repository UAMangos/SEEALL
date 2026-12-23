package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Лицо: черты лежат в «выпрямленных» координатах (наклон головы убран). */
internal class FaceMap(
    val leftEye: PointF, val rightEye: PointF, val nose: PointF,
    val mouth: PointF, val mouthLeft: PointF, val mouthRight: PointF,
    val center: PointF, val width: Float, val chin: Float,
    val tiltX: Float, val tiltY: Float,
    val leftEyeW: Float, val leftEyeH: Float, val rightEyeW: Float, val rightEyeH: Float,
    /** Края лица на уровне глаз и поворот головы: -1..1, 0 — анфас. */
    val sideLeft: PointF, val sideRight: PointF, val yaw: Float
)

// номера точек сетки MediaPipe (478 точек)
private val EYE_A = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246)
private val EYE_B = intArrayOf(362, 382, 381, 380, 374, 373, 390, 249, 263, 466, 388, 387, 386, 385, 384, 398)
private val OVAL = intArrayOf(10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378, 400, 377,
    152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109)
private val LIPS = intArrayOf(61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409, 270, 269, 267, 0, 37, 39, 40, 185)

private fun mid(p: List<PointF>) = PointF(p.map { it.x }.average().toFloat(), p.map { it.y }.average().toFloat())

private fun toMap(p: List<PointF>): FaceMap {
    val a = mid(EYE_A.map { p[it] })
    val b = mid(EYE_B.map { p[it] })
    val swap = a.x > b.x
    val l = if (swap) b else a
    val r = if (swap) a else b
    val len = hypot(r.x - l.x, r.y - l.y).coerceAtLeast(1f)
    val c = (r.x - l.x) / len
    val s = (r.y - l.y) / len
    fun up(q: PointF) = PointF(q.x * c + q.y * s, q.y * c - q.x * s)
    fun size(ids: IntArray): Pair<Float, Float> {
        val q = ids.map { up(p[it]) }
        return (q.maxOf { it.x } - q.minOf { it.x }) to (q.maxOf { it.y } - q.minOf { it.y })
    }
    val eyeL = size(if (swap) EYE_B else EYE_A)
    val eyeR = size(if (swap) EYE_A else EYE_B)
    val oval = OVAL.map { up(p[it]) }
    val minX = oval.minOf { it.x }
    val maxX = oval.maxOf { it.x }
    val center = PointF((minX + maxX) / 2f, (oval.minOf { it.y } + oval.maxOf { it.y }) / 2f)
    val lips = LIPS.map { up(p[it]) }
    val s1 = up(p[234])
    val s2 = up(p[454])
    val left = if (s1.x <= s2.x) s1 else s2
    val right = if (s1.x <= s2.x) s2 else s1
    val bridge = up(p[168])
    val yaw = (((bridge.x - left.x) - (right.x - bridge.x)) / (right.x - left.x).coerceAtLeast(1f)).coerceIn(-1f, 1f)
    return FaceMap(up(l), up(r), up(p[2]), mid(lips), lips.minBy { it.x }, lips.maxBy { it.x },
        center, maxX - minX, oval.maxOf { it.y }, c, s,
        eyeL.first, eyeL.second, eyeR.first, eyeR.second, left, right, yaw)
}

/** Сетка не получилась: черты ставим по пропорциям рамки лица. */
private fun approx(box: Rect): FaceMap {
    val w = box.width().toFloat()
    fun at(x: Float, y: Float) = PointF(box.left + x * w, box.top + y * box.height())
    return FaceMap(at(0.31f, 0.4f), at(0.69f, 0.4f), at(0.5f, 0.62f), at(0.5f, 0.77f), at(0.33f, 0.77f), at(0.67f, 0.77f),
        at(0.5f, 0.5f), w, box.bottom.toFloat(), 1f, 0f,
        w * 0.18f, w * 0.07f, w * 0.18f, w * 0.07f, at(0f, 0.45f), at(1f, 0.45f), 0f)
}

private fun landmarker(context: Context, count: Int): FaceLandmarker = FaceLandmarker.createFromOptions(
    context,
    FaceLandmarker.FaceLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
        .setRunningMode(RunningMode.IMAGE)
        .setNumFaces(count)
        .setMinFaceDetectionConfidence(0.35f)
        .setMinFacePresenceConfidence(0.35f)
        .build()
)

/** Точки всех лиц картинки в пикселях фото (dx, dy — сдвиг вырезки, k — её увеличение). */
private fun FaceLandmarker.points(img: Bitmap, dx: Float, dy: Float, k: Float): List<List<PointF>> =
    detect(BitmapImageBuilder(img).build()).faceLandmarks().map { face ->
        face.map { PointF(it.x() * img.width / k + dx, it.y() * img.height / k + dy) }
    }

/** ML Kit хорошо находит мелкие лица, поэтому он даёт рамки. */
private suspend fun boxes(bmp: Bitmap): List<Rect> = suspendCancellableCoroutine { cont ->
    val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setMinFaceSize(0.05f)
            .build()
    )
    detector.process(InputImage.fromBitmap(bmp, 0))
        .addOnSuccessListener { faces -> cont.resume(faces.map { it.boundingBox }.sortedByDescending { it.width() }.take(4)) }
        .addOnFailureListener { cont.resume(emptyList()) }
        .addOnCompleteListener { detector.close() }
}

/** До четырёх лиц, самые крупные первыми. Пустой список: не нашли. */
internal suspend fun findFaces(context: Context, bmp: Bitmap): List<FaceMap> {
    val found = boxes(bmp)
    return withContext(Dispatchers.Default) {
        if (found.isEmpty()) {
            // запасной путь: MediaPipe по всему снимку
            runCatching { landmarker(context, 4).use { it.points(bmp, 0f, 0f, 1f).map(::toMap) } }
                .getOrDefault(emptyList()).sortedByDescending { it.width }
        } else {
            val mesh = runCatching { landmarker(context, 1) }.getOrNull()
            try {
                found.map { box ->
                    runCatching {
                        val m = (box.width() * 0.4f).toInt()
                        val area = Rect(box.left - m, box.top - m, box.right + m, box.bottom + m)
                        check(area.intersect(0, 0, bmp.width, bmp.height))
                        val crop = Bitmap.createBitmap(bmp, area.left, area.top, area.width(), area.height())
                        val k = 640f / maxOf(crop.width, crop.height)
                        val big = Bitmap.createScaledBitmap(crop, (crop.width * k).toInt().coerceAtLeast(32), (crop.height * k).toInt().coerceAtLeast(32), true)
                        toMap(mesh!!.points(big, area.left.toFloat(), area.top.toFloat(), k).first())
                    }.getOrElse { approx(box) }
                }
            } finally {
                mesh?.close()
            }
        }
    }
}
