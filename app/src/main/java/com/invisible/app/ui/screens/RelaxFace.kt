package com.invisible.app.ui.screens

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal val FACE_FX = listOf("большой нос", "глаза", "улыбка до ушей", "большая голова", "моргает", "говорит")

/** Лицо: черты лежат в «выпрямленных» координатах (наклон головы убран), points — в пикселях фото. */
internal class FaceMap(
    val leftEye: PointF, val rightEye: PointF, val nose: PointF,
    val mouth: PointF, val mouthLeft: PointF, val mouthRight: PointF,
    val center: PointF, val width: Float,
    val eyeSize: Float, val chin: Float, val tiltX: Float, val tiltY: Float, val points: List<PointF>
)

private fun mid(p: List<PointF>) = PointF(p.map { it.x }.average().toFloat(), p.map { it.y }.average().toFloat())

private fun detector(contours: Boolean): FaceDetector {
    val options = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
        .setMinFaceSize(0.05f)
    if (contours) options.setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
    return FaceDetection.getClient(options.build())
}

/** Точные контуры по вырезанному и увеличенному лицу. */
private fun refine(bmp: Bitmap, box: Rect, done: (FaceMap?) -> Unit) {
    val m = (box.width() * 0.4f).toInt()
    val area = Rect(box.left - m, box.top - m, box.right + m, box.bottom + m)
    if (!area.intersect(0, 0, bmp.width, bmp.height)) return done(null)
    val crop = Bitmap.createBitmap(bmp, area.left, area.top, area.width(), area.height())
    val k = 720f / maxOf(crop.width, crop.height)
    val big = Bitmap.createScaledBitmap(crop, (crop.width * k).toInt().coerceAtLeast(32), (crop.height * k).toInt().coerceAtLeast(32), true)
    val d = detector(true)
    d.process(InputImage.fromBitmap(big, 0))
        .addOnSuccessListener { faces -> done(faces.maxByOrNull { it.boundingBox.width() }?.let { toMap(it, area.left.toFloat(), area.top.toFloat(), k) }) }
        .addOnFailureListener { done(null) }
        .addOnCompleteListener { d.close() }
}

private fun toMap(face: Face, dx: Float, dy: Float, k: Float): FaceMap? {
    fun pts(type: Int) = face.getContour(type)?.points.orEmpty().map { PointF(it.x / k + dx, it.y / k + dy) }
    val le = pts(FaceContour.LEFT_EYE)
    val re = pts(FaceContour.RIGHT_EYE)
    val nose = pts(FaceContour.NOSE_BOTTOM)
    val lips = pts(FaceContour.UPPER_LIP_TOP) + pts(FaceContour.LOWER_LIP_BOTTOM)
    if (le.isEmpty() || re.isEmpty() || nose.isEmpty() || lips.isEmpty()) return null
    val a = mid(le)
    val b = mid(re)
    // ось глаз всегда смотрит вправо, чтобы «низ лица» не перепутался с верхом
    val l = if (a.x <= b.x) a else b
    val r = if (a.x <= b.x) b else a
    val len = hypot(r.x - l.x, r.y - l.y).coerceAtLeast(1f)
    val c = (r.x - l.x) / len
    val s = (r.y - l.y) / len
    fun up(p: PointF) = PointF(p.x * c + p.y * s, p.y * c - p.x * s)
    val mouthPts = lips.map(::up)
    val box = face.boundingBox
    fun span(p: List<PointF>) = p.map(::up).let { q -> q.maxOf { it.x } - q.minOf { it.x } }
    val oval = pts(FaceContour.FACE).map(::up)
    val chin = oval.maxOfOrNull { it.y } ?: (mid(mouthPts).y + box.width() / k * 0.25f)
    return FaceMap(up(l), up(r), up(mid(nose)), mid(mouthPts), mouthPts.minBy { it.x }, mouthPts.maxBy { it.x },
        up(PointF(box.exactCenterX() / k + dx, box.exactCenterY() / k + dy)), box.width() / k,
        (span(le) + span(re)) / 2f, chin, c, s, le + re + nose + lips + pts(FaceContour.FACE))
}

/** Контуры не получились: черты ставим по пропорциям рамки лица. */
private fun approx(box: Rect): FaceMap {
    val w = box.width().toFloat()
    fun at(x: Float, y: Float) = PointF(box.left + x * w, box.top + y * box.height())
    return FaceMap(at(0.31f, 0.4f), at(0.69f, 0.4f), at(0.5f, 0.62f), at(0.5f, 0.77f), at(0.33f, 0.77f), at(0.67f, 0.77f),
        at(0.5f, 0.5f), w, w * 0.17f, box.bottom.toFloat(), 1f, 0f, emptyList())
}

/** До четырёх лиц, самые крупные первыми. Пустой список: не нашли. */
internal fun findFaces(bmp: Bitmap, done: (List<FaceMap>) -> Unit) {
    val d = detector(false)
    d.process(InputImage.fromBitmap(bmp, 0))
        .addOnSuccessListener { faces ->
            val boxes = faces.map { it.boundingBox }.sortedByDescending { it.width() }.take(4)
            val found = ArrayList<FaceMap>()
            fun next(i: Int) {
                if (i == boxes.size) done(found)
                else refine(bmp, boxes[i]) { map -> found.add(map ?: approx(boxes[i])); next(i + 1) }
            }
            next(0)
        }
        .addOnFailureListener { done(emptyList()) }
        .addOnCompleteListener { d.close() }
}

internal val CHARACTERS = listOf("нет", "авто-шарж", "начальник", "малыш", "удивлённый", "хитрец")

/** Насколько менять: нос, глаза, ширину рта, подбородок, расстояние между глазами. */
internal fun FaceMap.traits(kind: Int): FloatArray = when (kind) {
    // авто: усиливаем отличие от средних пропорций (значения приблизительные)
    1 -> {
        val eyeY = (leftEye.y + rightEye.y) / 2f
        fun more(value: Float, usual: Float) = ((value / width / usual - 1f) * 4f).coerceIn(-0.55f, 1.3f)
        floatArrayOf(more(nose.y - eyeY, 0.27f), more(eyeSize, 0.17f), more(mouthRight.x - mouthLeft.x, 0.38f),
            more(chin - mouth.y, 0.25f), more(rightEye.x - leftEye.x, 0.42f))
    }
    2 -> floatArrayOf(0.4f, -0.5f, -0.15f, 0.9f, 0f)
    3 -> floatArrayOf(-0.5f, 0.9f, -0.2f, -0.4f, 0.15f)
    4 -> floatArrayOf(0f, 1.1f, -0.3f, 0.35f, 0f)
    5 -> floatArrayOf(0.6f, -0.45f, 0.6f, 0f, -0.15f)
    else -> FloatArray(5)
}

/** Сдвигает точку сетки p = [x, y] под включённые эффекты; t в секундах. */
internal fun FaceMap.warp(p: FloatArray, on: List<Boolean>, t: Float, shape: FloatArray, power: Float) {
    // в выпрямленные координаты и обратно после эффектов
    val px = p[0] * tiltX + p[1] * tiltY
    p[1] = p[1] * tiltX - p[0] * tiltY
    p[0] = px
    fun fall(c: PointF, r: Float): Float {
        val d = hypot(p[0] - c.x, p[1] - c.y) / r
        return if (d < 1f) (1f - d) * (1f - d) else 0f
    }
    fun bulge(c: PointF, r: Float, a: Float) {
        val k = a * fall(c, r)
        p[0] += (p[0] - c.x) * k
        p[1] += (p[1] - c.y) * k
    }
    fun amount(i: Int) = (shape[i] * power).coerceIn(-0.7f, 2.2f)
    bulge(nose, width * 0.3f, amount(0))
    bulge(leftEye, width * 0.2f, amount(1))
    bulge(rightEye, width * 0.2f, amount(1))
    p[0] += (p[0] - mouth.x) * amount(2) * 0.7f * fall(mouth, width * 0.45f)
    p[1] += (p[1] - mouth.y) * amount(3) * 0.8f * fall(PointF(mouth.x, chin), width * 0.55f)
    for (eye in listOf(leftEye, rightEye)) p[0] += (eye.x - nose.x) * amount(4) * 0.8f * fall(eye, width * 0.3f)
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
    val bx = p[0] * tiltX - p[1] * tiltY
    p[1] = p[1] * tiltX + p[0] * tiltY
    p[0] = bx
}
