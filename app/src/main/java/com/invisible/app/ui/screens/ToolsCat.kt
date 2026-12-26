package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform

internal enum class Tool(val title: String) { FLASHLIGHT("фонарик"), KEY("ключик"), SAUSAGE("колбаса") }

/** Где лежат инструменты в начале игры. */
internal val TOOL_SPOTS: Map<Tool, Pair<Room, Spot>> = mapOf(
    Tool.FLASHLIGHT to (Room.KITCHEN to Spot(66f, 146f, -20f, Color(0xFFE5534B))),
    Tool.KEY to (Room.KITCHEN to Spot(17f, 76f, 30f, Color(0xFFFFD54A))),
    Tool.SAUSAGE to (Room.KITCHEN to Spot(13f, 135f, 8f, Color(0xFFB4503F), Door.FRIDGE))
)

/** Тайники, для которых нужен инструмент. */
internal val CASKET_SPOT = Spot(28f, 100f, 20f, Color(0xFFD9C7A3), Door.CASKET)
internal val UNDERBED_SPOT = Spot(31f, 118f, 75f, Color(0xFFB9A489), Door.UNDERBED)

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


