package com.invisible.app.ui.screens

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas

/**
 * Маленький флаг-бейдж страны у основания вышки: тёмная «таблетка» с неоновой обводкой и эмодзи-флагом.
 * Рисуется через nativeCanvas (DrawScope не умеет рисовать текст), Paint один на всех.
 */
internal object RadioFlagBadge {
    private const val BG_COLOR = 0xE6081224L

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private var strokeU = -1f
    private var stroke = Stroke(1f)

    fun draw(ds: DrawScope, x: Float, y: Float, u: Float, code: String, radiusDp: Float, alpha: Float, accent: Color) {
        if (alpha <= 0.02f) return
        val r = radiusDp * u
        val a = alpha.coerceIn(0f, 1f)
        if (strokeU != u) {
            strokeU = u
            stroke = Stroke(width = 1.1f * u)
        }
        ds.drawCircle(color = Color(BG_COLOR).copy(alpha = 0.88f * a), radius = r, center = Offset(x, y))
        ds.drawCircle(color = accent.copy(alpha = 0.70f * a), radius = r, center = Offset(x, y), style = stroke)
        val flag = radioFlag(code)
        if (flag.isEmpty()) return
        val p = textPaint
        p.textSize = r * 1.22f
        p.alpha = (a * 255f).toInt().coerceIn(0, 255)
        val baseline = y - (p.ascent() + p.descent()) * 0.5f
        ds.drawContext.canvas.nativeCanvas.drawText(flag, x, baseline, p)
    }
}
