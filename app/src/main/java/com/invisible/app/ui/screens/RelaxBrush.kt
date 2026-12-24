package com.invisible.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PathMeasure
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput

/** Точки хранятся в долях фото (0..1), поэтому линии совпадают на экране, в JPG и в GIF. */
internal class BrushStroke(val color: Int, val points: ArrayList<Offset> = ArrayList())

/** Неоновые линии; progress < 1 рисует только начало, как будто их ведут прямо сейчас. */
private fun drawStrokes(canvas: Canvas, strokes: List<BrushStroke>, left: Float, top: Float, w: Float, h: Float, progress: Float) {
    val base = maxOf(w, h) * 0.007f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val full = android.graphics.Path()
    val part = android.graphics.Path()
    val measure = PathMeasure()
    var budget = progress * strokes.sumOf { it.points.size }
    for (s in strokes) {
        if (budget <= 0f) break
        val share = minOf(1f, budget / s.points.size)
        budget -= s.points.size
        full.rewind()
        s.points.forEachIndexed { i, p ->
            if (i == 0) full.moveTo(left + p.x * w, top + p.y * h) else full.lineTo(left + p.x * w, top + p.y * h)
        }
        // касание без движения даёт светящуюся точку
        if (s.points.size == 1) full.lineTo(left + s.points[0].x * w + 0.5f, top + s.points[0].y * h)
        val path = if (share >= 1f) full else {
            measure.setPath(full, false)
            part.rewind()
            measure.getSegment(0f, measure.length * share, part, true)
            part
        }
        fun layer(width: Float, color: Int, alpha: Int, mode: BlendMode) {
            paint.strokeWidth = width
            paint.color = color
            paint.alpha = alpha
            paint.blendMode = mode
            canvas.drawPath(path, paint)
        }
        layer(base * 5f, s.color, 35, BlendMode.PLUS)
        layer(base * 2.6f, s.color, 80, BlendMode.PLUS)
        layer(base, s.color, 255, BlendMode.SRC_OVER)
        layer(base * 0.35f, android.graphics.Color.WHITE, 210, BlendMode.SRC_OVER)
    }
}

/** Наносит линии на готовый кадр. Кадр должен быть изменяемым. */
internal fun stampStrokes(frame: Bitmap, strokes: List<BrushStroke>, progress: Float = 1f) =
    drawStrokes(Canvas(frame), strokes, 0f, 0f, frame.width.toFloat(), frame.height.toFloat(), progress)

/** Слой линий поверх фото. onStart/onPoint == null — только показ, без рисования. */
@Composable
internal fun BrushLayer(
    photo: Bitmap, strokes: List<BrushStroke>, version: Int, modifier: Modifier,
    onStart: ((Offset) -> Unit)? = null, onPoint: ((Offset) -> Unit)? = null
) {
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onPoint)
    val input = if (onStart == null) Modifier else Modifier.pointerInput(photo) {
        fun inPhoto(p: Offset): Offset {
            val k = minOf(size.width.toFloat() / photo.width, size.height.toFloat() / photo.height)
            val w = photo.width * k
            val h = photo.height * k
            return Offset(
                ((p.x - (size.width - w) / 2f) / w).coerceIn(0f, 1f),
                ((p.y - (size.height - h) / 2f) / h).coerceIn(0f, 1f)
            )
        }
        awaitEachGesture {
            val down = awaitFirstDown()
            start?.invoke(inPhoto(down.position))
            drag(down.id) {
                move?.invoke(inPhoto(it.position))
                it.consume()
            }
        }
    }
    ComposeCanvas(modifier.clipToBounds().then(input)) {
        version // чтение счётчика перерисовывает слой при новой точке
        val k = minOf(size.width / photo.width, size.height / photo.height)
        val w = photo.width * k
        val h = photo.height * k
        drawIntoCanvas { drawStrokes(it.nativeCanvas, strokes, (size.width - w) / 2f, (size.height - h) / 2f, w, h, 1f) }
    }
}
