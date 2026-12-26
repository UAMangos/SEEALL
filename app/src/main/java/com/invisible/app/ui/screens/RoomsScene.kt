package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope

internal enum class Room(val title: String) { KITCHEN("кухня") }

/** Место в сцене, с которым можно что-то сделать. Координаты в условных единицах комнаты. */
internal enum class Door(
    val room: Room, val x: Float, val y: Float, val w: Float, val h: Float,
    val action: String, val once: Boolean = false, val needs: Tool? = null
) {
    FRIDGE(Room.KITCHEN, 3f, 22f, 26f, 70f, "Открыли холодильник."),
    CASKET(Room.KITCHEN, 48f, 62f, 16f, 13f, "Ключик подошёл: шкатулка открыта.", once = true, needs = Tool.KEY),
    UNDERBED(Room.KITCHEN, 26f, 90f, 40f, 11f, "Посветили под стол.", once = true, needs = Tool.FLASHLIGHT);

    fun contains(p: Offset) = p.x >= x && p.x <= x + w && p.y >= y && p.y <= y + h
}

/** Обманки: false — чужой носок, true — старый ключ. */
internal fun decoysIn(room: Room): List<Pair<Offset, Boolean>> = when (room) {
    Room.KITCHEN -> listOf(Offset(43f, 66f) to false, Offset(68f, 76f) to true)
}

internal fun DrawScope.roomBack(room: Room) {
    when (room) {
        Room.KITCHEN -> kitchenBack()
    }
}

internal fun DrawScope.roomFront(room: Room) {
    when (room) {
        Room.KITCHEN -> {
            kitchenFront()
            // запертая шкатулка на стене и темнота под столом
            box(Color(0xFF5A2C3E), 48f, 63f, 16f, 12f, 2f)
            box(Color(0xFF8A4A60), 48.6f, 63.6f, 14.8f, 4f, 1.5f)
            line(Color(0xFFD9B45C), 48f, 68f, 64f, 68f, 0.8f)
            dot(Color(0xFFD9B45C), 56f, 70.5f, 1.3f)
            drawOval(Color(0xCC100804), Offset(26f, 90f), Size(40f, 11f))
        }
    }
}

internal fun DrawScope.opened(door: Door) {
    val x = door.x
    val y = door.y
    val w = door.w
    val h = door.h
    when (door) {
        Door.FRIDGE -> {
            box(Color(0xFF2B2330), x - 0.7f, y - 0.7f, w + 1.4f, h + 1.4f, 3.6f)
            drawRoundRect(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFFFFBE8), Color(0xFF9FC4C2)), startY = y, endY = y + h),
                Offset(x, y), Size(w, h), androidx.compose.ui.geometry.CornerRadius(3f)
            )
            for (i in 1..4) line(Color(0xFF9DB8B4), x + 1f, y + i * 13f, x + w - 1f, y + i * 13f, 0.8f)
            box(Color(0xFFF2C14E), x + 3f, y + 5f, 6f, 8f, 1f)
            box(Color(0xFFE5534B), x + 14f, y + 19f, 5f, 7f, 2f)
            dot(Color(0xFF7FA070), x + 8f, y + 35f, 4f)
            box(Color(0xFFF7F2E4), x + 15f, y + 29f, 7f, 10f, 1f)
            dot(Color(0xFFD96C4F), x + 19f, y + 48f, 3.4f)
            box(Color(0xFF8FB9AE), x + w, y, 5f, h, 1.5f)
        }
        Door.CASKET -> {
            box(Color(0xFF7A3F52), x + 1f, y - 6f, w - 2f, 7f, 2f)
            box(Color(0xFF3A1E28), x + 1f, y + 2f, w - 2f, h - 3f, 1.5f)
            line(Color(0xFFD9B45C), x + 1f, y + 2f, x + w - 1f, y + 2f, 0.8f)
        }
        Door.UNDERBED -> {
            box(Color(0xFF8A5C38), x, y, w, h, 5f)
            drawOval(Color(0x66FFF4C2), Offset(x + 8f, y), Size(34f, h))
            for (i in 0..5) dot(Color(0x88C9C0B0), x + 6f + i * 8f, y + 8f - (i % 3) * 2f, 0.8f)
        }
    }
}
