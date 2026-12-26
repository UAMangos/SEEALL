package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.sin

internal enum class Tool(val title: String) { FLASHLIGHT("фонарик"), KEY("ключик"), SAUSAGE("колбаса") }

/** Где лежат инструменты в начале игры. */
internal val TOOL_SPOTS: Map<Tool, Pair<Room, Spot>> = mapOf(
    Tool.FLASHLIGHT to (Room.KITCHEN to Spot(58f, 97f, -20f, Color(0xFFE5534B))),
    Tool.KEY to (Room.BEDROOM to Spot(90f, 119f, 30f, Color(0xFFFFD54A))),
    Tool.SAUSAGE to (Room.KITCHEN to Spot(14f, 70f, 8f, Color(0xFFB4503F), Door.FRIDGE))
)

/** Тайники, для которых нужен инструмент. */
internal val CASKET_SPOT = Spot(16f, 80f, 20f, Color(0xFFD9C7A3), Door.CASKET)
internal val UNDERBED_SPOT = Spot(38f, 106f, 75f, Color(0xFFB9A489), Door.UNDERBED)

/** Инструмент в своих координатах: центр в (0, 0), размер около 9 единиц. */
internal fun DrawScope.toolThing(tool: Tool, color: Color) {
    when (tool) {
        Tool.FLASHLIGHT -> {
            drawRoundRect(color, Offset(-4.5f, -1.6f), Size(6f, 3.2f), CornerRadius(1f))
            drawRoundRect(Color(0xFFD7DEEA), Offset(1.2f, -2.4f), Size(2.8f, 4.8f), CornerRadius(0.6f))
            drawOval(Color(0xFFFFF4C2), Offset(3.4f, -2f), Size(1.4f, 4f))
            drawCircle(Color.White, 0.6f, Offset(-1.6f, -1.6f))
        }
        Tool.KEY -> {
            drawCircle(color, 1.8f, Offset(-2.8f, 0f), style = Stroke(1f))
            drawLine(color, Offset(-1f, 0f), Offset(4f, 0f), 1f, StrokeCap.Round)
            drawLine(color, Offset(2.4f, 0f), Offset(2.4f, 1.8f), 0.9f)
            drawLine(color, Offset(4f, 0f), Offset(4f, 1.8f), 0.9f)
        }
        Tool.SAUSAGE -> {
            drawLine(color, Offset(-3.6f, 1f), Offset(3.6f, -1f), 3.4f, StrokeCap.Round)
            drawLine(Color(0x66FFFFFF), Offset(-2.6f, 0f), Offset(2f, -1.3f), 0.7f, StrokeCap.Round)
            drawLine(Color(0xFFE8DCC0), Offset(4.8f, -1.3f), Offset(6f, -2f), 0.6f, StrokeCap.Round)
            drawLine(Color(0xFFE8DCC0), Offset(-4.8f, 1.3f), Offset(-6f, 2f), 0.6f, StrokeCap.Round)
        }
    }
}

private val INK_CAT = Color(0xFF2B2330)

/**
 * Рыжий кот, смотрит вправо. [time] двигает лапы, хвост и моргает, [asleep] сворачивает его клубком.
 * [gaze] — точка, за которой следят зрачки, [smirk] — ехидная ухмылка после промаха.
 */
internal fun DrawScope.cat(at: Offset, time: Float, asleep: Boolean, gaze: Offset = at, smirk: Boolean = false) {
    val fur = Color(0xFFD9822F)
    val dark = Color(0xFF9C5418)
    withTransform({ translate(at.x, at.y) }) {
        drawOval(Color(0x55000000), Offset(-9f, 4f), Size(19f, 3.5f))
        val wag = if (asleep) 0f else sin(time * 5f) * 2f
        val tailEnd = if (asleep) Offset(4f + sin(time * 1.5f) * 2.5f, 5f) else Offset(-12f + wag, -8f)
        drawLine(fur, Offset(-7f, 0f), tailEnd, 2.4f, StrokeCap.Round)
        if (!asleep) for (i in 0..3) {
            val step = sin(time * 9f + i * 1.6f) * 1.6f
            val x = -5f + i * 3.2f
            drawLine(dark, Offset(x, 2f), Offset(x + step, 6f), 1.8f, StrokeCap.Round)
        }
        val breath = if (asleep) sin(time * 2.2f) * 0.6f else 0f
        drawOval(fur, Offset(-8f, -4f - breath), Size(14f, if (asleep) 9f + breath else 8f))
        // спящий кот выдыхает пузырьки сна
        if (asleep) for (i in 0..2) {
            val k = (time * 0.4f + i / 3f) % 1f
            drawCircle(Color.White.copy(alpha = 0.8f * (1f - k)), 0.6f + k * 1.4f,
                Offset(8f + k * 6f, -5f - k * 12f), style = androidx.compose.ui.graphics.drawscope.Stroke(0.4f))
        }
        for (i in 0..2) drawLine(dark, Offset(-4f + i * 3f, -3.6f), Offset(-3f + i * 3f, -0.5f), 1f, StrokeCap.Round)
        val head = if (asleep) Offset(5f, 1f) else Offset(7f, -4f)
        for (side in intArrayOf(-1, 1)) {
            drawLine(fur, Offset(head.x + side * 2.2f, head.y - 2f), Offset(head.x + side * 3f, head.y - 5.6f), 2f, StrokeCap.Round)
        }
        drawCircle(fur, 4f, head)
        for (side in intArrayOf(-1, 1)) {
            val eye = Offset(head.x + side * 1.6f, head.y - 0.6f)
            if (asleep || time % 3.5f < 0.15f) drawLine(dark, Offset(eye.x - 0.8f, eye.y), Offset(eye.x + 0.8f, eye.y), 0.5f)
            else {
                drawCircle(Color(0xFFB8F060), 1f, eye)
                val dx = ((gaze.x - at.x - eye.x) / 40f).coerceIn(-0.45f, 0.45f)
                val dy = ((gaze.y - at.y - eye.y) / 40f).coerceIn(-0.3f, 0.3f)
                drawLine(Color.Black, Offset(eye.x + dx, eye.y + dy - 0.65f), Offset(eye.x + dx, eye.y + dy + 0.65f), 0.45f)
                if (smirk) drawLine(dark, Offset(eye.x - 1.1f, eye.y - 1.4f - side * 0.4f), Offset(eye.x + 1.1f, eye.y - 1.4f + side * 0.4f), 0.5f)
            }
            drawLine(Color(0xCCFFFFFF), Offset(head.x + side * 1f, head.y + 1.4f), Offset(head.x + side * 5f, head.y + 1f), 0.25f)
        }
        drawCircle(Color(0xFFE8737F), 0.6f, Offset(head.x, head.y + 1f))
        if (smirk && !asleep) {
            drawLine(INK_CAT, Offset(head.x - 1.2f, head.y + 2.3f), Offset(head.x + 0.4f, head.y + 2.5f), 0.4f, StrokeCap.Round)
            drawLine(INK_CAT, Offset(head.x + 0.4f, head.y + 2.5f), Offset(head.x + 1.9f, head.y + 1.6f), 0.4f, StrokeCap.Round)
        }
    }
}
