package com.invisible.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.drawscope.Stroke

/** Рамка лица в координатах экрана (фото вписано по центру). */
private fun frame(f: FaceMap, bmp: Bitmap, w: Float, h: Float): Rect {
    val k = minOf(w / bmp.width, h / bmp.height)
    val cx = (w - bmp.width * k) / 2f + (f.center.x * f.tiltX - f.center.y * f.tiltY) * k
    val cy = (h - bmp.height * k) / 2f + (f.center.y * f.tiltX + f.center.x * f.tiltY) * k
    val fw = f.width * k * 1.1f
    return Rect(Offset(cx - fw / 2f, cy - fw * 0.65f), Size(fw, fw * 1.3f))
}

/** Рамки поверх фото: касание по лицу переключает его, мимо — открывает весь экран. */
@Composable
internal fun FaceFrames(
    bmp: Bitmap, faces: List<FaceMap>, off: Set<Int>, show: Boolean,
    onFace: (Int) -> Unit, onElse: () -> Unit, modifier: Modifier
) {
    val tapFace by rememberUpdatedState(onFace)
    val tapElse by rememberUpdatedState(onElse)
    Canvas(modifier.pointerInput(bmp, faces, show) {
        detectTapGestures { at ->
            val hit = if (show) faces.indices.firstOrNull {
                frame(faces[it], bmp, size.width.toFloat(), size.height.toFloat()).contains(at)
            } else null
            if (hit != null) tapFace(hit) else tapElse()
        }
    }) {
        if (show) faces.forEachIndexed { i, f ->
            val r = frame(f, bmp, size.width, size.height)
            drawRoundRect(
                if (i in off) Color.Gray else Color(0xFF00F3FF), r.topLeft, r.size,
                CornerRadius(14.dp.toPx()), style = Stroke((if (i in off) 1.5f else 3f).dp.toPx())
            )
        }
    }
}
