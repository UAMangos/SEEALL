package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

internal enum class Room(val title: String) { KITCHEN("кухня") }

/** Место на картинке, которое можно открыть. Координаты в единицах сцены. */
internal enum class Door(
    val room: Room, val x: Float, val y: Float, val w: Float, val h: Float,
    val action: String, val once: Boolean = false, val needs: Tool? = null
) {
    FRIDGE(Room.KITCHEN, 9f, 106f, 9f, 36f, "Открыли холодильник."),
    CASKET(Room.KITCHEN, 22f, 95f, 13f, 9f, "Ключик подошёл: хлебница открыта.", once = true, needs = Tool.KEY),
    UNDERBED(Room.KITCHEN, 25f, 108f, 13f, 20f, "Посветили в тёмный шкафчик.", once = true, needs = Tool.FLASHLIGHT);

    fun contains(p: Offset) = p.x >= x && p.x <= x + w && p.y >= y && p.y <= y + h
}

/** Обманки: false — чужой носок, true — старый ключ. */
internal fun decoysIn(room: Room): List<Pair<Offset, Boolean>> = when (room) {
    Room.KITCHEN -> listOf(Offset(20f, 147f) to false, Offset(87f, 144f) to true)
}

/** Открытый тайник: тёплое нутро с мягким светом и полкой. */
internal fun DrawScope.opened(door: Door) {
    if (door == Door.FRIDGE) return   // холодильник показывается крупным планом
    val at = Offset(door.x, door.y)
    val size = Size(door.w, door.h)
    val round = CornerRadius(2f)
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFFFF1C9), Color(0xFF8C6A45)), startY = door.y, endY = door.y + door.h), at, size, round)
    drawRoundRect(Color(0xCC3A2414), at, size, round, style = Stroke(0.8f))
    line(Color(0x883A2414), door.x + 0.6f, door.y + door.h * 0.62f, door.x + door.w - 0.6f, door.y + door.h * 0.62f, 0.7f)
}

/** Намёк, что это можно открыть: замочек или темнота. */
internal fun DrawScope.closedMark(door: Door) {
    val cx = door.x + door.w / 2f
    val cy = door.y + door.h / 2f
    if (door == Door.UNDERBED) softSpot(Color.Black.copy(alpha = 0.8f), cx, cy, door.h * 0.6f)
    if (door == Door.CASKET) {
        drawCircle(Color(0xFF5A3A14), 1.5f, Offset(cx, cy))
        drawCircle(Color(0xFFFFD54A), 1f, Offset(cx, cy))
    }
}
