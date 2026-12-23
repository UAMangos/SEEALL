package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.cos
import kotlin.math.sin

/** Размер кухни в условных единицах: все координаты сцены и тайников заданы в них. */
internal const val KITCHEN_W = 100f
internal const val KITCHEN_H = 125f

internal enum class Lost(val title: String) {
    KEYS("ключи"), PASSPORT("паспорт"), SOCK("носок в полоску"), PHONE("телефон"), SPOON("ложка"), GLASSES("очки")
}

/** Тайник: где лежит вещь и каким цветом она сливается с фоном. */
internal class Spot(val x: Float, val y: Float, val angle: Float, val color: Color, val door: Door? = null)

/** По три тайника на вещь; в каждой игре выбирается один. */
internal val SPOTS: Map<Lost, List<Spot>> = mapOf(
    Lost.KEYS to listOf(
        Spot(88f, 52f, 20f, Color(0xFFB7A45A)),   // на дне аквариума
        Spot(36f, 78f, -35f, Color(0xFFC9942F)),  // среди фруктов
        Spot(13f, 104f, 80f, Color(0xFF5E8A4A))   // в листьях цветка
    ),
    Lost.PASSPORT to listOf(
        Spot(55f, 84f, -8f, Color(0xFF8E5A34)),   // под газетой на столе
        Spot(36f, 114f, 62f, Color(0xFF8C3F45)),  // на ковре
        Spot(83f, 15f, 4f, Color(0xFF9A6B55))     // между банками
    ),
    Lost.SOCK to listOf(
        Spot(60f, 111f, 75f, Color(0xFFA9555A)),  // в узоре ковра
        Spot(31f, 13f, 160f, Color(0xFFD9B45C)),  // на люстре
        Spot(93f, 43f, 0f, Color(0xFFB9A489)),    // среди сковородок
        Spot(14f, 54f, 90f, Color(0xFFB7D3CF), Door.FRIDGE)
    ),
    Lost.PHONE to listOf(
        Spot(70f, 49f, 8f, Color(0xFF8E7B62)),    // торчит из хлебницы
        Spot(23f, 62f, 0f, Color(0xFF86AFA4)),    // на дверце холодильника
        Spot(83f, 101f, 85f, Color(0xFF7A4E30))   // на стуле
    ),
    Lost.SPOON to listOf(
        Spot(74f, 42f, 0f, Color(0xFFADB0B4)),    // на крючке у сковородок
        Spot(17f, 98f, 40f, Color(0xFF7FA070)),   // в цветке
        Spot(56f, 35f, 90f, Color(0xFFE9E2D2))    // на подоконнике
    ),
    Lost.GLASSES to listOf(
        Spot(47f, 52f, 0f, Color(0xFFB59F7E)),    // на узоре плитки
        Spot(14f, 20f, -6f, Color(0xFF7FA89E)),   // на холодильнике
        Spot(38f, 21f, 75f, Color(0xFFD1767A))    // на занавеске
    )
)

private val sockPath = Path().apply {
    moveTo(-2.2f, -4.5f); lineTo(1.6f, -4.5f); lineTo(1.6f, 0.6f)
    quadraticTo(5.4f, 1.6f, 4.6f, 3.8f); quadraticTo(3.6f, 5.6f, 0.2f, 4.4f)
    quadraticTo(-2.2f, 3.4f, -2.2f, 1f); close()
}

private val INK = Color(0xFF2B2330)

/** Вещь в своих координатах: центр в (0, 0), размер около 9 единиц. */
internal fun DrawScope.lostThing(thing: Lost, color: Color) {
    val edge = INK.copy(alpha = 0.45f)
    when (thing) {
        Lost.KEYS -> {
            drawCircle(color, 2f, Offset(-2.5f, -1.5f), style = Stroke(0.8f))
            for (dy in 0..1) {
                val from = Offset(-1f, -0.5f + dy * 0.8f)
                val to = Offset(4f, 1f + dy * 2.6f)
                drawLine(color, from, to, 1f, StrokeCap.Round)
                drawLine(color, to, Offset(to.x - 1f, to.y + 1.2f), 0.8f, StrokeCap.Round)
            }
            drawCircle(edge, 1f, Offset(-3.8f, 0.8f))
        }
        Lost.PASSPORT -> {
            drawRoundRect(color, Offset(-3.2f, -4.3f), Size(6.4f, 8.6f), CornerRadius(0.8f))
            drawRoundRect(edge, Offset(-3.2f, -4.3f), Size(6.4f, 8.6f), CornerRadius(0.8f), style = Stroke(0.35f))
            drawCircle(Color(0x99E8C873), 1.5f, Offset(0f, -0.6f), style = Stroke(0.4f))
            drawLine(Color(0x99E8C873), Offset(-1.8f, 2.4f), Offset(1.8f, 2.4f), 0.5f)
        }
        Lost.SOCK -> {
            drawPath(sockPath, color)
            drawPath(sockPath, edge, style = Stroke(0.35f))
            drawLine(Color(0xAAF4EBDD), Offset(-2.2f, -3f), Offset(1.6f, -3f), 0.7f)
            drawLine(Color(0xAAF4EBDD), Offset(-2.2f, -1.4f), Offset(1.6f, -1.4f), 0.7f)
        }
        Lost.PHONE -> {
            drawRoundRect(color, Offset(-2.6f, -4.8f), Size(5.2f, 9.6f), CornerRadius(1.1f))
            drawRoundRect(edge, Offset(-1.9f, -3.8f), Size(3.8f, 7.2f), CornerRadius(0.4f))
            drawCircle(Color(0x66FFFFFF), 0.45f, Offset(0f, -4.3f))
        }
        Lost.SPOON -> {
            drawOval(color, Offset(-1.8f, -5f), Size(3.6f, 4.4f))
            drawOval(edge, Offset(-1f, -4.2f), Size(2f, 2.8f), style = Stroke(0.3f))
            drawLine(color, Offset(0f, -1f), Offset(0f, 5f), 1.1f, StrokeCap.Round)
        }
        Lost.GLASSES -> {
            drawCircle(color, 2.1f, Offset(-2.6f, 0f), style = Stroke(0.7f))
            drawCircle(color, 2.1f, Offset(2.6f, 0f), style = Stroke(0.7f))
            drawLine(color, Offset(-0.5f, -0.4f), Offset(0.5f, -0.4f), 0.7f)
            drawLine(color, Offset(-4.7f, -0.3f), Offset(-5.8f, -2f), 0.6f, StrokeCap.Round)
            drawLine(color, Offset(4.7f, -0.3f), Offset(5.8f, -2f), 0.6f, StrokeCap.Round)
        }
    }
}

/** Обманка: чужой носок в горошек или старый ржавый ключ. */
internal fun DrawScope.decoy(at: Offset, isKey: Boolean) {
    withTransform({ translate(at.x, at.y); rotate(if (isKey) 25f else -30f, Offset.Zero) }) {
        if (isKey) {
            val rust = Color(0xFF8B5E3C)
            drawCircle(rust, 1.6f, Offset(-2.6f, 0f), style = Stroke(0.9f))
            drawLine(rust, Offset(-1f, 0f), Offset(4f, 0f), 1f, StrokeCap.Round)
            drawLine(rust, Offset(3.4f, 0f), Offset(3.4f, 1.6f), 0.9f)
        } else {
            drawPath(sockPath, Color(0xFF9C7FB8))
            for (i in 0..2) drawCircle(Color.White, 0.55f, Offset(-0.4f, -3f + i * 2.2f))
        }
    }
}

internal fun DrawScope.box(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float = 0f) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r))

internal fun DrawScope.dot(color: Color, x: Float, y: Float, r: Float) = drawCircle(color, r, Offset(x, y))

internal fun DrawScope.line(color: Color, x1: Float, y1: Float, x2: Float, y2: Float, w: Float) =
    drawLine(color, Offset(x1, y1), Offset(x2, y2), w, StrokeCap.Round)

/** Задний план: стены, мебель и отвлекающие мелочи. Рисуется один раз в картинку. */
internal fun DrawScope.kitchenBack() {
    box(Color(0xFFD9C7A3), 0f, 0f, KITCHEN_W, 82f)
    for (row in 0..10) for (col in 0..12) {
        val x = col * 8f + if (row % 2 == 0) 0f else 4f
        val y = row * 8f
        drawRect(Color(0x22755B3C), Offset(x, y), Size(8f, 8f), style = Stroke(0.3f))
        dot(Color(0x55A8875C), x + 4f, y + 4f, if ((row + col) % 3 == 0) 1.6f else 0.7f)
    }
    box(Color(0xFF9B6B43), 0f, 82f, KITCHEN_W, 43f)
    for (i in 0..5) line(Color(0x55442A18), 0f, 86f + i * 7.5f, KITCHEN_W, 86f + i * 7.5f, 0.5f)
    for (i in 0..13) line(Color(0x55442A18), i * 7.7f, 86f + (i % 5) * 7.5f, i * 7.7f, 93.5f + (i % 5) * 7.5f, 0.5f)
    // окно, занавески, подоконник
    box(Color(0xFFEDE6D6), 36f, 7f, 28f, 27f, 1f)
    box(Color(0xFF9CCBEA), 38f, 9f, 24f, 23f)
    dot(Color(0xFFFFFFFF), 49f, 17f, 3f); dot(Color(0xFFFFFFFF), 53f, 18f, 4f)
    line(Color(0xFFEDE6D6), 50f, 9f, 50f, 32f, 1f)
    for (i in 0..1) box(Color(0xFFC96A70), 34f + i * 25f, 6f, 7f, 29f, 3f)
    box(Color(0xFFF1EADB), 34f, 34f, 32f, 3f, 1f)
    // люстра
    line(INK, 30f, 0f, 30f, 8f, 0.6f)
    dot(Color(0x55FFE9A8), 30f, 13f, 10f)
    box(Color(0xFFE0B95A), 22f, 8f, 16f, 7f, 4f)
    for (i in 0..3) dot(Color(0xFFFFF4C2), 24f + i * 4f, 16f, 1.2f)
    // холодильник с магнитами
    box(Color(0xFF8FB9AE), 3f, 22f, 26f, 70f, 3f)
    line(Color(0x88355C54), 3f, 46f, 29f, 46f, 0.8f)
    line(Color(0xFFE8EFEA), 25f, 32f, 25f, 42f, 1.4f)
    line(Color(0xFFE8EFEA), 25f, 50f, 25f, 58f, 1.4f)
    val magnets = listOf(Color(0xFFE5534B), Color(0xFFF2C14E), Color(0xFF4A7BD0), Color(0xFF8E5BB5))
    for (i in 0..11) box(magnets[i % 4], 6f + (i % 4) * 4.6f, 49f + (i / 4) * 7f + (i % 3), 2.6f, 2.6f, 0.6f)
    box(Color(0xFFF7F2E4), 9f, 71f, 11f, 13f)
    for (i in 0..4) line(Color(0x66404050), 11f, 74f + i * 2f, 18f - (i % 2) * 2f, 74f + i * 2f, 0.4f)
    // полка с банками
    box(Color(0xFF7A4E30), 66f, 21f, 32f, 2.4f)
    val jars = listOf(Color(0xFFD96C4F), Color(0xFF7FA070), Color(0xFF9A6B55), Color(0xFFE3B04B))
    listOf(67f, 73f, 88f, 93f).forEachIndexed { i, x ->
        box(jars[i], x, 11f, 5f, 10f, 1.2f)
        box(Color(0xFFF3E9D2), x + 0.8f, 14f, 3.4f, 3f)
    }
    box(Color(0xFF9A6B55), 79f, 10f, 8f, 11f, 0.6f)
    // перекладина со сковородками
    line(Color(0xFF6B6E73), 65f, 36f, 98f, 36f, 1f)
    listOf(69f to 4.2f, 82f to 5.2f, 95f to 3.4f).forEach { (x, r) ->
        line(Color(0xFF55585E), x, 36f, x, 43f, 1.2f)
        dot(Color(0xFF55585E), x, 43f + r, r)
        dot(Color(0xFF75787F), x, 43f + r, r * 0.65f)
    }
    // тумба с плитой
    box(Color(0xFFB08155), 58f, 58f, 42f, 4f)
    box(Color(0xFFE7E2D6), 59f, 62f, 41f, 30f)
    for (i in 0..3) dot(Color(0xFF54565C), 63f + i * 5f, 66f, 1.4f)
    box(Color(0xFF3A3C43), 62f, 70f, 22f, 18f, 2f)
    line(Color(0xFFB9BCC2), 65f, 73f, 81f, 73f, 1f)
    // стол
    box(Color(0xFF8E5A34), 18f, 82f, 56f, 6f, 1.5f)
    line(Color(0xFF6E4226), 23f, 88f, 21f, 107f, 2.6f)
    line(Color(0xFF6E4226), 69f, 88f, 71f, 107f, 2.6f)
    // ковёр с узором
    drawOval(Color(0xFF8C3F45), Offset(20f, 101f), Size(56f, 21f))
    drawOval(Color(0xFFD9B45C), Offset(24f, 103f), Size(48f, 17f), style = Stroke(1f))
    for (i in 0..8) {
        val x = 28f + i * 5f
        line(Color(0xFFA9555A), x, 109f, x + 2.5f, 114f, 1.8f)
        line(Color(0xFFD9B45C), x + 2.5f, 114f, x + 5f, 109f, 0.7f)
        dot(Color(0xFFE8DCC0), x, 106.5f, 0.7f)
    }
    // стул
    line(Color(0xFF6E4226), 90f, 84f, 90f, 120f, 2f)
    line(Color(0xFF6E4226), 77f, 103f, 76f, 120f, 2f)
    box(Color(0xFF7A4E30), 75f, 99f, 17f, 5f, 1.5f)
    box(Color(0xFF8E5A34), 85f, 84f, 7f, 7f, 1f)
    // аквариум: вода позади вещей
    box(Color(0xFF4F9FB5), 80f, 43f, 17f, 15f, 2f)
    box(Color(0xFFC2B280), 80f, 54f, 17f, 4f, 1f)
    // беспорядок: крошки, крышки, обрывки
    for (i in 0..44) {
        val x = 4f + (i * 37 % 93)
        val y = 90f + (i * 17 % 32)
        dot(magnets[i % 4].copy(alpha = 0.75f), x, y, 0.5f + (i % 3) * 0.35f)
    }
    dot(Color(0xFFE8EFEA), 49f, 96f, 2.4f); dot(Color(0xFFB9BCC2), 49f, 96f, 1.4f)
    box(Color(0xFFF7F2E4), 8f, 95f, 6f, 4f, 0.5f)
}

/** Передний план: то, что частично закрывает спрятанные вещи. */
internal fun DrawScope.kitchenFront() {
    // хлебница
    box(Color(0xFFA9855C), 61f, 50f, 16f, 9f, 3f)
    for (i in 0..3) line(Color(0x66553A22), 64f + i * 3.4f, 52f, 64f + i * 3.4f, 57f, 0.6f)
    // аквариум: стекло, водоросли и рыбка
    box(Color(0x444FB3D0), 80f, 43f, 17f, 15f, 2f)
    drawRoundRect(Color(0xCCE8F6FA), Offset(80f, 43f), Size(17f, 15f), CornerRadius(2f), style = Stroke(0.6f))
    for (i in 0..2) line(Color(0xAA3E8A4F), 82f + i * 1.6f, 56f, 81f + i * 2.4f, 48f, 0.8f)
    dot(Color(0xFFF28C38), 92f, 47f, 1.6f); line(Color(0xFFF28C38), 93.5f, 47f, 95f, 46f, 1f)
    // ваза с фруктами
    dot(Color(0xFFD96C4F), 30f, 79f, 3.4f); dot(Color(0xFFE3B04B), 40f, 80f, 3.2f); dot(Color(0xFF7FA070), 35f, 81f, 3f)
    box(Color(0xFF5B78A8), 26f, 80.5f, 19f, 4.5f, 2f)
    // газета и чашка
    box(Color(0xFFE9E4D8), 57f, 82f, 14f, 5f, 0.5f)
    for (i in 0..2) line(Color(0x77333340), 59f, 83.4f + i * 1.3f, 69f, 83.4f + i * 1.3f, 0.35f)
    box(Color(0xFFF3F0E8), 21f, 76f, 5f, 6f, 1f)
    drawCircle(Color(0xFFF3F0E8), 1.6f, Offset(26.4f, 79f), style = Stroke(0.7f))
    // цветок в горшке
    for (i in 0..13) {
        val a = 3.4f + i * 0.19f
        val len = 9f + (i % 3) * 3f
        line(Color(if (i % 2 == 0) 0xFF4F7F45 else 0xFF6A9957), 12f, 110f,
            12f + cos(a) * len, 110f + sin(a) * len, if (i % 3 == 0) 1.6f else 2.4f)
    }
    box(Color(0xFFB4603F), 6f, 109f, 12f, 11f, 2f)
    box(Color(0xFFC97350), 5f, 108f, 14f, 3f, 1f)
}
