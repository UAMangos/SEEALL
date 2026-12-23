package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

internal enum class Room(val title: String) { KITCHEN("кухня"), HALL("прихожая"), BEDROOM("спальня") }

/** Место в сцене, с которым можно что-то сделать. Координаты в условных единицах комнаты. */
internal enum class Door(
    val room: Room, val x: Float, val y: Float, val w: Float, val h: Float,
    val action: String, val once: Boolean = false, val needs: Tool? = null
) {
    FRIDGE(Room.KITCHEN, 3f, 22f, 26f, 70f, "Открыли холодильник."),
    WARDROBE(Room.HALL, 64f, 20f, 32f, 72f, "Открыли шкаф."),
    DRAWER(Room.HALL, 29f, 66f, 30f, 17f, "Выдвинули ящик."),
    CURTAIN(Room.BEDROOM, 64f, 8f, 30f, 44f, "Отдёрнули штору."),
    PILLOW(Room.BEDROOM, 7f, 57f, 24f, 16f, "Подняли подушку."),
    PIGGY(Room.BEDROOM, 76f, 58f, 18f, 15f, "Разбили копилку!", once = true),
    CASKET(Room.HALL, 7f, 73f, 18f, 15f, "Ключик подошёл: шкатулка открыта.", once = true, needs = Tool.KEY),
    UNDERBED(Room.BEDROOM, 14f, 100f, 52f, 11f, "Посветили под кровать.", once = true, needs = Tool.FLASHLIGHT);

    fun contains(p: Offset) = p.x >= x && p.x <= x + w && p.y >= y && p.y <= y + h
}

/** Прихожая и спальня: по одному тайнику на вещь. */
internal val HALL_SPOTS: Map<Lost, Spot> = mapOf(
    Lost.KEYS to Spot(17f, 58f, 70f, Color(0xFF8C7A55)),            // среди пальто
    Lost.PASSPORT to Spot(48f, 76f, 82f, Color(0xFF8A5B3E), Door.DRAWER),
    Lost.SOCK to Spot(21f, 103f, 40f, Color(0xFF6E5248)),           // в обуви
    Lost.PHONE to Spot(50f, 58f, 86f, Color(0xFF6F4A33)),           // на комоде под шляпой
    Lost.SPOON to Spot(87f, 76f, 25f, Color(0xFF8F8478), Door.WARDROBE),
    Lost.GLASSES to Spot(44f, 36f, -10f, Color(0xFFB9D4DC))         // на зеркале
)

internal val BEDROOM_SPOTS: Map<Lost, Spot> = mapOf(
    Lost.KEYS to Spot(85f, 68f, 15f, Color(0xFFC9A04A), Door.PIGGY),
    Lost.PASSPORT to Spot(23f, 33f, 3f, Color(0xFF9C4F55)),         // между книгами
    Lost.SOCK to Spot(37f, 113f, 110f, Color(0xFF8A6A9C)),          // в куче одежды
    Lost.PHONE to Spot(48f, 90f, 45f, Color(0xFF4E6A9E)),           // в узоре одеяла
    Lost.SPOON to Spot(79f, 34f, 20f, Color(0xFFAFC4D8), Door.CURTAIN),
    Lost.GLASSES to Spot(18f, 68f, 8f, Color(0xFFB9B4C8), Door.PILLOW)
)

/** Обманки по комнатам: false — чужой носок, true — старый ключ. */
internal fun decoysIn(room: Room): List<Pair<Offset, Boolean>> = when (room) {
    Room.KITCHEN -> listOf(Offset(43f, 66f) to false, Offset(68f, 76f) to true)
    Room.HALL -> listOf(Offset(55f, 99f) to false, Offset(10f, 93f) to true)
    Room.BEDROOM -> listOf(Offset(62f, 114f) to false, Offset(50f, 28f) to true)
}

private fun DrawScope.floor(color: Color) {
    box(color, 0f, 92f, KITCHEN_W, 33f)
    for (i in 0..4) line(Color(0x55301C10), 0f, 94f + i * 7f, KITCHEN_W, 94f + i * 7f, 0.5f)
}

internal fun DrawScope.roomBack(room: Room) {
    when (room) {
        Room.KITCHEN -> kitchenBack()
        Room.HALL -> hallBack()
        Room.BEDROOM -> bedroomBack()
    }
}

internal fun DrawScope.roomFront(room: Room) {
    when (room) {
        Room.KITCHEN -> kitchenFront()
        Room.HALL -> hallFront()
        Room.BEDROOM -> bedroomFront()
    }
}

private fun DrawScope.hallBack() {
    box(Color(0xFFBFAE93), 0f, 0f, KITCHEN_W, 92f)
    for (i in 0..16) {
        line(Color(0x33705840), i * 6.4f, 0f, i * 6.4f, 92f, 1.6f)
        for (j in 0..10) dot(Color(0x44705840), i * 6.4f + 3.2f, j * 9f + (i % 2) * 4f, 0.8f)
    }
    floor(Color(0xFF7D5538))
    // вешалка
    box(Color(0xFF5C3B25), 3f, 22f, 30f, 3f, 1f)
    for (i in 0..3) dot(Color(0xFFD9B45C), 7f + i * 7.5f, 26f, 1.2f)
    // зеркало и комод
    drawOval(Color(0xFF8E6B3C), Offset(32f, 17f), Size(24f, 36f))
    drawOval(Color(0xFFB9D4DC), Offset(34f, 19f), Size(20f, 32f))
    line(Color(0x88FFFFFF), 38f, 30f, 46f, 23f, 1.4f)
    box(Color(0xFF6F4A33), 27f, 58f, 34f, 5f, 1f)
    box(Color(0xFF8A5B3E), 29f, 63f, 30f, 31f, 1f)
    for (i in 0..1) {
        drawRect(Color(0xFF5C3B25), Offset(31f, 66f + i * 13f), Size(26f, 11f), style = Stroke(0.6f))
        dot(Color(0xFFD9B45C), 44f, 71.5f + i * 13f, 1.3f)
    }
    // шкаф
    box(Color(0xFF5C3B25), 64f, 20f, 32f, 72f, 2f)
    box(Color(0xFF7A5034), 66f, 23f, 13.5f, 66f, 1f)
    box(Color(0xFF7A5034), 80.5f, 23f, 13.5f, 66f, 1f)
    line(Color(0xFFD9B45C), 77f, 52f, 77f, 60f, 1.2f)
    line(Color(0xFFD9B45C), 83f, 52f, 83f, 60f, 1.2f)
    // коврик и разбросанные квитанции
    drawOval(Color(0xFF4F6B57), Offset(38f, 103f), Size(42f, 17f))
    drawOval(Color(0xFFC9B27A), Offset(42f, 105f), Size(34f, 13f), style = Stroke(0.8f))
    for (i in 0..24) {
        box(Color(if (i % 3 == 0) 0xAAF3EEDF else 0x99A9624A), 3f + (i * 41 % 92), 97f + (i * 13 % 25), 2.4f, 1.5f, 0.3f)
    }
}

private fun DrawScope.hallFront() {
    // пальто, шарф и шапка на вешалке
    box(Color(0xFF46566E), 4f, 27f, 13f, 30f, 5f)
    box(Color(0xFF8C6E4A), 16f, 27f, 14f, 27f, 5f)
    line(Color(0x55000000), 10.5f, 30f, 10.5f, 55f, 0.6f)
    line(Color(0xFFB64A50), 14f, 28f, 13f, 50f, 3f)
    drawArc(Color(0xFF3E7A68), 180f, 180f, true, Offset(20f, 14f), Size(12f, 16f))
    // шляпа на комоде
    drawOval(Color(0xFF3E3A44), Offset(49f, 57f), Size(13f, 3.5f))
    box(Color(0xFF4C4754), 52f, 51f, 7f, 8f, 2.5f)
    // обувь
    listOf(Triple(5f, 104f, 0xFF3A2C28), Triple(16f, 105f, 0xFF8C3F45), Triple(27f, 104f, 0xFF2F3E55)).forEach { (x, y, c) ->
        box(Color(c), x, y, 9.5f, 5f, 2.5f)
        box(Color(c), x, y - 3f, 4.5f, 5f, 1.5f)
    }
    // запертая шкатулка на подставке
    box(Color(0xFF5C3B25), 9f, 86f, 14f, 12f, 1f)
    box(Color(0xFF7A3F52), 8f, 75f, 16f, 11f, 2f)
    line(Color(0xFFD9B45C), 8f, 79f, 24f, 79f, 0.8f)
    box(Color(0xFFD9B45C), 14.5f, 78f, 3f, 4f, 0.6f)
    dot(Color(0xFF3A2430), 16f, 80f, 0.6f)
    // подставка с зонтами
    line(Color(0xFF2F3E55), 89f, 82f, 90f, 100f, 2f)
    line(Color(0xFFB64A50), 95f, 85f, 92f, 100f, 2f)
    box(Color(0xFF7E8A94), 85f, 96f, 12f, 20f, 3f)
}

private fun DrawScope.bedroomBack() {
    box(Color(0xFF8EA6C4), 0f, 0f, KITCHEN_W, 92f)
    for (i in 0..39) {
        val x = 5f + (i * 29 % 92)
        val y = 4f + (i * 17 % 80)
        line(Color(0x66F2F5FF), x - 1f, y, x + 1f, y, 0.5f)
        line(Color(0x66F2F5FF), x, y - 1f, x, y + 1f, 0.5f)
    }
    floor(Color(0xFF8F6A4A))
    // окно за шторой
    box(Color(0xFFEDE6D6), 64f, 8f, 30f, 44f, 1f)
    box(Color(0xFF9CCBEA), 66f, 10f, 26f, 40f)
    // книжная полка
    box(Color(0xFF6E4226), 8f, 39f, 34f, 2.4f)
    val books = listOf(0xFF9C4F55, 0xFF3E7A68, 0xFFD9A441, 0xFF4E6A9E, 0xFF9C4F55, 0xFF6B5A8A)
    for (i in 0..8) box(Color(books[i % books.size]), 9f + i * 3.6f, 27f + (i % 3) * 1.5f, 3.2f, 12f - (i % 3) * 1.5f, 0.4f)
    // картина
    box(Color(0xFF8E6B3C), 36f, 12f, 20f, 14f, 1f)
    box(Color(0xFFD9C7A3), 38f, 14f, 16f, 10f)
    dot(Color(0xFFE3B04B), 49f, 18f, 2.5f)
    // кровать
    box(Color(0xFF6E4226), 3f, 56f, 6f, 44f, 2f)
    box(Color(0xFFE9E4EE), 7f, 70f, 62f, 12f, 3f)
    box(Color(0xFF4E6A9E), 16f, 76f, 55f, 26f, 4f)
    for (r in 0..2) for (c in 0..7) {
        val x = 20f + c * 6.6f + (r % 2) * 3f
        val y = 81f + r * 7.5f
        line(Color(0x88A9C0E8), x, y, x + 2.5f, y + 3f, 1.6f)
        dot(Color(0x88E8C873), x + 3.5f, y, 0.8f)
    }
    // тумбочка и лампа
    box(Color(0xFF6E4226), 73f, 73f, 24f, 3f, 1f)
    box(Color(0xFF8E5A34), 75f, 76f, 20f, 22f, 1f)
    dot(Color(0xFFD9B45C), 85f, 82f, 1.2f)
    // ковёр
    drawOval(Color(0xFF7A5A86), Offset(22f, 105f), Size(48f, 17f))
}

private fun DrawScope.bedroomFront() {
    // темнота под кроватью
    box(Color(0xEE120C14), 16f, 101f, 53f, 9f, 1f)
    // штора
    box(Color(0xFFB5566A), 63f, 7f, 32f, 46f, 3f)
    for (i in 0..5) line(Color(0x55401020), 67f + i * 5f, 10f, 66f + i * 5f, 50f, 1.2f)
    line(Color(0xFFD9B45C), 61f, 7f, 97f, 7f, 1.6f)
    // подушка
    box(Color(0xFFF4F1F8), 9f, 61f, 20f, 11f, 5f)
    line(Color(0x55807890), 13f, 67f, 25f, 66f, 0.5f)
    // копилка
    box(Color(0xFFE893A8), 77f, 61f, 15f, 11f, 5.5f)
    dot(Color(0xFFD97790), 92f, 66f, 2.6f)
    dot(Color(0xFF3A2430), 88f, 64f, 0.7f)
    line(Color(0xFF8C3F55), 82f, 62f, 87f, 62f, 0.8f)
    for (i in 0..1) box(Color(0xFFD97790), 79f + i * 8f, 70f, 3f, 3f, 0.8f)
    // куча одежды и тапки
    box(Color(0xFF3E7A68), 27f, 113f, 14f, 7f, 3f)
    box(Color(0xFFC96A70), 36f, 115f, 13f, 6f, 3f)
    box(Color(0xFF55586A), 31f, 117f, 12f, 6f, 3f)
    for (i in 0..1) box(Color(0xFFD9A441), 72f + i * 8f, 106f + i * 2f, 6f, 11f, 3f)
}

/** Открытое состояние: рисуется поверх комнаты и закрывает то, что было на этом месте. */
internal fun DrawScope.opened(door: Door) {
    val x = door.x
    val y = door.y
    val w = door.w
    val h = door.h
    when (door) {
        Door.FRIDGE -> {
            box(Color(0xFFEAF4F2), x, y, w, h, 3f)
            for (i in 1..4) line(Color(0xFF9DB8B4), x + 1f, y + i * 13f, x + w - 1f, y + i * 13f, 0.8f)
            box(Color(0xFFF2C14E), x + 3f, y + 5f, 6f, 8f, 1f)
            box(Color(0xFFE5534B), x + 14f, y + 19f, 5f, 7f, 2f)
            dot(Color(0xFF7FA070), x + 8f, y + 35f, 4f)
            box(Color(0xFFF7F2E4), x + 15f, y + 29f, 7f, 10f, 1f)
            dot(Color(0xFFD96C4F), x + 19f, y + 48f, 3.4f)
            box(Color(0xFF8FB9AE), x + w, y, 5f, h, 1.5f)
        }
        Door.WARDROBE -> {
            box(Color(0xFF2C1C14), x + 2f, y + 3f, w - 4f, h - 6f, 1f)
            line(Color(0xFFB9BCC2), x + 3f, y + 10f, x + w - 3f, y + 10f, 0.8f)
            listOf(0xFF6E7F99, 0xFFA9624A, 0xFF8F8478).forEachIndexed { i, c ->
                box(Color(c), x + 4f + i * 8.5f, y + 11f, 7f, 36f, 3f)
            }
            box(Color(0xFF6E4226), x + 3f, y + 60f, w - 6f, 3f)
            box(Color(0xFF7A5034), x - 6f, y + 1f, 7f, h - 2f, 1f)
            box(Color(0xFF7A5034), x + w - 1f, y + 1f, 5f, h - 2f, 1f)
        }
        Door.DRAWER -> {
            box(Color(0xFF3A2418), x + 1f, y, w - 2f, h - 5f, 1f)
            box(Color(0xFFE9E4D8), x + 4f, y + 3f, 9f, 6f, 0.5f)
            dot(Color(0xFF7E8A94), x + 26f, y + 8f, 2f)
            box(Color(0xFF9C6A48), x, y + h - 5f, w, 6f, 1f)
            dot(Color(0xFFD9B45C), x + w / 2f, y + h - 2f, 1.3f)
        }
        Door.CURTAIN -> {
            box(Color(0xFF9CCBEA), x + 2f, y + 2f, w - 4f, h - 4f)
            dot(Color.White, x + 9f, y + 11f, 3f)
            dot(Color.White, x + 13f, y + 12f, 4f)
            line(Color(0xFFEDE6D6), x + w / 2f, y + 2f, x + w / 2f, y + h - 2f, 1f)
            box(Color(0xFFF1EADB), x - 1f, y + h - 8f, w + 2f, 3f, 1f)
            box(Color(0xFFB5566A), x + w - 3f, y - 1f, 7f, h + 2f, 3f)
            line(Color(0xFFD9B45C), x - 3f, y - 1f, x + w + 3f, y - 1f, 1.6f)
        }
        Door.PILLOW -> {
            box(Color(0xFFD8D2E0), x + 1f, y + 5f, w - 2f, h - 5f, 3f)
            box(Color(0xFFF4F1F8), x + 2f, y - 8f, 20f, 10f, 5f)
        }
        Door.CASKET -> {
            box(Color(0xFF7A3F52), x + 1f, y - 6f, w - 2f, 7f, 2f)
            box(Color(0xFF3A1E28), x + 1f, y + 2f, w - 2f, h - 3f, 1.5f)
            line(Color(0xFFD9B45C), x + 1f, y + 2f, x + w - 1f, y + 2f, 0.8f)
        }
        Door.UNDERBED -> {
            box(Color(0xFF6B4E3A), x + 2f, y + 1f, w - 1f, h - 2f, 1f)
            drawOval(Color(0x66FFF4C2), Offset(x + 8f, y), Size(34f, h))
            for (i in 0..5) dot(Color(0x88C9C0B0), x + 6f + i * 8f, y + 8f - (i % 3) * 2f, 0.8f)
        }
        Door.PIGGY -> {
            box(Color(0xFF8EA6C4), x, y, w, 15f)
            for (i in 0..8) {
                val a = i * 0.7f
                val at = Offset(x + 9f + cos(a) * (5f + i % 3), y + 11f + sin(a) * 3f)
                drawArc(Color(0xFFE893A8), i * 40f, 110f, true, Offset(at.x - 2.5f, at.y - 2.5f), Size(5f, 5f))
                dot(Color(0xFFE3B04B), x + 2f + i * 1.8f, y + 14f - (i % 2), 1f)
            }
        }
    }
}
