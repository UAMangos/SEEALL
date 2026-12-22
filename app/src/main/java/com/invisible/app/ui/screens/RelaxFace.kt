package com.invisible.app.ui.screens

import android.graphics.Bitmap
import android.graphics.PointF
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal val FACE_FX = listOf("большой нос", "глаза", "улыбка до ушей", "большая голова", "моргает", "говорит")

/** Точки лица в пикселях фото. */
internal class FaceMap(
    val leftEye: PointF, val rightEye: PointF, val nose: PointF,
    val mouth: PointF, val mouthLeft: PointF, val mouthRight: PointF,
    val center: PointF, val width: Float
)

private fun mid(p: List<PointF>) = PointF(p.map { it.x }.average().toFloat(), p.map { it.y }.average().toFloat())

/** done(null), если лицо не найдено или распознавание не сработало. */
internal fun findFace(bmp: Bitmap, done: (FaceMap?) -> Unit) {
    val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .build()
    )
    detector.process(InputImage.fromBitmap(bmp, 0))
        .addOnSuccessListener { faces ->
            val face = faces.maxByOrNull { it.boundingBox.width() }
            fun pts(type: Int) = face?.getContour(type)?.points.orEmpty()
            val le = pts(FaceContour.LEFT_EYE)
            val re = pts(FaceContour.RIGHT_EYE)
            val nose = pts(FaceContour.NOSE_BOTTOM)
            val lips = pts(FaceContour.UPPER_LIP_TOP) + pts(FaceContour.LOWER_LIP_BOTTOM)
            if (face == null || le.isEmpty() || re.isEmpty() || nose.isEmpty() || lips.isEmpty()) done(null)
            else {
                val box = face.boundingBox
                done(FaceMap(mid(le), mid(re), mid(nose), mid(lips), lips.minBy { it.x }, lips.maxBy { it.x },
                    PointF(box.exactCenterX(), box.exactCenterY()), box.width().toFloat()))
            }
        }
        .addOnFailureListener { done(null) }
        .addOnCompleteListener { detector.close() }
}

/** Сдвигает точку сетки p = [x, y] под включённые эффекты; t в секундах. */
internal fun FaceMap.warp(p: FloatArray, on: List<Boolean>, t: Float) {
    fun fall(c: PointF, r: Float): Float {
        val d = hypot(p[0] - c.x, p[1] - c.y) / r
        return if (d < 1f) (1f - d) * (1f - d) else 0f
    }
    fun bulge(c: PointF, r: Float, a: Float) {
        val k = a * fall(c, r)
        p[0] += (p[0] - c.x) * k
        p[1] += (p[1] - c.y) * k
    }
    if (on[0]) bulge(nose, width * 0.3f, 1.4f)
    if (on[1]) { bulge(leftEye, width * 0.22f, 1.3f); bulge(rightEye, width * 0.22f, 1.3f) }
    if (on[2]) for (corner in listOf(mouthLeft, mouthRight)) {
        val f = fall(corner, width * 0.35f)
        p[0] += (corner.x - mouth.x) * 0.7f * f
        p[1] -= width * 0.13f * f
    }
    if (on[4]) {
        val phase = t % 2.5f
        if (phase < 0.3f) {
            val shut = sin(phase / 0.3f * 3.1416f)
            for (eye in listOf(leftEye, rightEye)) {
                val f = fall(eye, width * 0.2f)
                p[1] -= (p[1] - eye.y) * minOf(1f, f * 2f) * 0.85f * shut
            }
        }
    }
    if (on[5] && p[1] > mouth.y) p[1] += width * 0.14f * abs(sin(t * 9f)) * fall(mouth, width * 0.55f)
    if (on[3]) bulge(center, width * 1.1f, 0.5f)
}
