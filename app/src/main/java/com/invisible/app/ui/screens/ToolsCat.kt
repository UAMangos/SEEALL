package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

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
