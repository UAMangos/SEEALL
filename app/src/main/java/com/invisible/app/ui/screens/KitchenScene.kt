package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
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

/** Объёмная деталь: светлее сверху, темнее снизу. */
private fun DrawScope.shade(top: Long, bottom: Long, x: Float, y: Float, w: Float, h: Float, r: Float = 0f) =
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(top), Color(bottom)), startY = y, endY = y + h),
        Offset(x, y), Size(w, h), CornerRadius(r)
    )

/** Шар с бликом. */
private fun DrawScope.ball(light: Long, dark: Long, x: Float, y: Float, r: Float) {
    drawCircle(
        Brush.radialGradient(listOf(Color(light), Color(dark)), center = Offset(x - r * 0.35f, y - r * 0.4f), radius = r * 1.5f),
        r, Offset(x, y)
    )
    dot(Color(0x88FFFFFF), x - r * 0.35f, y - r * 0.4f, r * 0.16f)
}

/** Мягкое пятно света или тени. */
private fun DrawScope.glow(color: Color, x: Float, y: Float, rx: Float, ry: Float = rx) {
    withTransform({ translate(x, y); scale(1f, ry / rx, Offset.Zero) }) {
        drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = Offset.Zero, radius = rx), rx, Offset.Zero)
    }
}

private val MAGNETS = listOf(Color(0xFFE5534B), Color(0xFFF2C14E), Color(0xFF4A7BD0), Color(0xFF8E5BB5))

/** Задний план: стены, мебель и отвлекающие мелочи. Рисуется один раз в картинку. */
internal fun DrawScope.kitchenBack() {
    // кухня продолжается вверх и вниз до краёв экрана
    shade(0xFF8D7456, 0xFFE6D5AF, -90f, -90f, 280f, 90f)
    for (row in -11..-1) for (col in -1..13) {
        val x = col * 8f + if (row % 2 == 0) 0f else 4f
        drawRect(Color(0x22755B3C), Offset(x, row * 8f), Size(8f, 8f), style = Stroke(0.3f))
        dot(Color(0x55A8875C), x + 4f, row * 8f + 4f, 0.7f)
    }
    // верхние шкафчики
    for (i in 0..3) {
        val x = 1f + i * 25f
        box(INK, x - 0.6f, -34.6f, 24.2f, 29.2f, 2.4f)
        shade(0xFF9CC9BD, 0xFF5E8A80, x, -34f, 23f, 28f, 2f)
        drawRoundRect(Color(0x55FFFFFF), Offset(x + 2.5f, -31.5f), Size(18f, 23f), CornerRadius(1.5f), style = Stroke(0.6f))
        ball(0xFFFFE7A0, 0xFFA87C28, x + if (i % 2 == 0) 19f else 4f, -12f, 1.3f)
    }
    shade(0xFFB07C4E, 0xFF4A2C18, -90f, 125f, 280f, 90f)
    for (i in 0..10) line(Color(0x88382010), -90f, 131f + i * 7.5f, 190f, 131f + i * 7.5f, 0.5f)
    // стена с плиткой
    shade(0xFFE6D5AF, 0xFFCBB48C, 0f, 0f, KITCHEN_W, 82f)
    for (row in 0..10) for (col in 0..12) {
        val x = col * 8f + if (row % 2 == 0) 0f else 4f
        val y = row * 8f
        line(Color(0x55FFF8E4), x + 0.5f, y + 0.4f, x + 7.5f, y + 0.4f, 0.35f)
        drawRect(Color(0x22755B3C), Offset(x, y), Size(8f, 8f), style = Stroke(0.3f))
        dot(Color(0x55A8875C), x + 4f, y + 4f, if ((row + col) % 3 == 0) 1.6f else 0.7f)
    }
    // пол: доски с волокнами и сучками
    shade(0xFF8A5C38, 0xFFB07C4E, 0f, 82f, KITCHEN_W, 43f)
    for (i in 0..5) {
        val y = 86f + i * 7.5f
        line(Color(0x88382010), 0f, y, KITCHEN_W, y, 0.5f)
        line(Color(0x33FFD9A8), 0f, y + 0.6f, KITCHEN_W, y + 0.6f, 0.35f)
    }
    for (i in 0..13) line(Color(0x77382010), i * 7.7f, 86f + (i % 5) * 7.5f, i * 7.7f, 93.5f + (i % 5) * 7.5f, 0.5f)
    for (i in 0..59) {
        val x = (i * 53 % 97).toFloat()
        val y = 87f + (i * 29 % 37)
        line(Color(0x2A4A2A14), x, y, x + 3f + i % 5, y + (i % 3 - 1) * 0.3f, 0.3f)
    }
    for (i in 0..3) glow(Color(0x66301808), 9f + i * 26f, 92f + (i * 13 % 28), 2.2f, 1f)
    glow(Color(0x66201008), 50f, 83f, 60f, 7f)   // тень под стеной
    // окно: холодное утро и город
    shade(0xFFFBF6E9, 0xFFD6CCB8, 36f, 7f, 28f, 27f, 1f)
    shade(0xFF5F8FC4, 0xFFFFD9B0, 38f, 9f, 24f, 23f)
    for (i in 0..5) {
        val h = 5f + (i * 7 % 6)
        box(Color(0xFF54627E), 38f + i * 4f, 32f - h, 3.6f, h)
        dot(Color(0xFFFFE08A), 39.8f + i * 4f, 34f - h, 0.45f)
    }
    glow(Color(0xCCFFFFFF), 46f, 15f, 7f, 3.5f)
    line(Color(0xFFF4EEDF), 50f, 9f, 50f, 32f, 1f)
    line(Color(0xFFF4EEDF), 38f, 20f, 62f, 20f, 0.7f)
    line(Color(0x55FFFFFF), 40f, 28f, 47f, 11f, 1.4f)
    line(Color(0xFF8A6A4A), 32f, 6f, 68f, 6f, 1f)   // карниз
    glow(Color(0x55301808), 50f, 39f, 18f, 3f)
    shade(0xFFFFFAEC, 0xFFC9BCA2, 34f, 34f, 32f, 3f, 1f)
    // люстра
    line(INK, 30f, 0f, 30f, 8f, 0.6f)
    glow(Color(0x99FFDE8A), 30f, 16f, 20f)
    shade(0xFFF7DA8A, 0xFFB38A34, 22f, 8f, 16f, 7f, 4f)
    line(Color(0x99FFFFFF), 25f, 10f, 30f, 9.4f, 0.8f)
    for (i in 0..3) {
        glow(Color(0xCCFFF2B0), 24f + i * 4f, 16f, 2.6f)
        dot(Color(0xFFFFFBE0), 24f + i * 4f, 16f, 1.2f)
    }
    // холодильник с магнитами
    glow(Color(0x66201008), 19f, 93f, 20f, 4f)
    drawRoundRect(Color(0x44301808), Offset(5f, 24f), Size(26f, 69f), CornerRadius(3f))
    drawRoundRect(
        Brush.horizontalGradient(listOf(Color(0xFF6F9C91), Color(0xFFAAD2C7), Color(0xFF8FB9AE), Color(0xFF5E8A80)), startX = 3f, endX = 29f),
        Offset(3f, 22f), Size(26f, 70f), CornerRadius(3f)
    )
    line(Color(0xAA2F4C45), 3f, 46f, 29f, 46f, 0.8f)
    line(Color(0x88FFFFFF), 3.5f, 47f, 28.5f, 47f, 0.4f)
    line(Color(0x55FFFFFF), 7f, 25f, 7f, 89f, 1.2f)
    listOf(32f to 42f, 50f to 58f).forEach { (from, to) ->
        line(Color(0x66203830), 25.8f, from + 0.8f, 25.8f, to + 0.8f, 1.4f)
        line(Color(0xFFF2F6F3), 25f, from, 25f, to, 1.4f)
    }
    for (i in 0..11) {
        val x = 6f + (i % 4) * 4.6f
        val y = 49f + (i / 4) * 7f + (i % 3)
        box(Color(0x55102018), x + 0.5f, y + 0.6f, 2.6f, 2.6f, 0.6f)
        box(MAGNETS[i % 4], x, y, 2.6f, 2.6f, 0.6f)
        dot(Color(0x99FFFFFF), x + 0.8f, y + 0.8f, 0.4f)
    }
    box(Color(0x55102018), 9.8f, 72f, 11f, 13f)
    shade(0xFFFFFCF0, 0xFFE6DCC4, 9f, 71f, 11f, 13f)
    for (i in 0..4) line(Color(0x66404050), 11f, 74f + i * 2f, 18f - (i % 2) * 2f, 74f + i * 2f, 0.4f)
    ball(0xFFFF8A80, 0xFFA8302A, 14.5f, 71.5f, 1f)
    // полка с банками
    glow(Color(0x66301808), 83f, 25f, 19f, 3f)
    shade(0xFF9A6A44, 0xFF573420, 66f, 21f, 32f, 2.4f, 0.4f)
    val jars = listOf(Color(0xFFD96C4F), Color(0xFF7FA070), Color(0xFF9A6B55), Color(0xFFE3B04B))
    listOf(67f, 73f, 88f, 93f).forEachIndexed { i, x ->
        box(jars[i], x, 11f, 5f, 10f, 1.2f)
        box(Color(0x55000000), x + 3.6f, 11.4f, 1.4f, 9.2f, 0.7f)
        line(Color(0x88FFFFFF), x + 1f, 12.5f, x + 1f, 19f, 0.5f)
        shade(0xFFC9CDD4, 0xFF777C86, x + 0.4f, 9.8f, 4.2f, 1.6f, 0.5f)
        box(Color(0xFFF3E9D2), x + 0.8f, 14f, 3.4f, 3f)
    }
    box(Color(0xFF9A6B55), 79f, 10f, 8f, 11f, 0.6f)
    line(Color(0x55FFE0C0), 80f, 10.6f, 80f, 20f, 0.6f)
    // перекладина со сковородками
    line(Color(0xFF6B6E73), 65f, 36f, 98f, 36f, 1f)
    line(Color(0x99FFFFFF), 65f, 35.6f, 98f, 35.6f, 0.25f)
    listOf(69f to 4.2f, 82f to 5.2f, 95f to 3.4f).forEach { (x, r) ->
        glow(Color(0x55301808), x + 1.4f, 45f + r, r * 1.3f)
        line(Color(0xFF3E4046), x, 36f, x, 43f, 1.2f)
        ball(0xFF8B8F98, 0xFF33353B, x, 43f + r, r)
        drawCircle(Color(0x66FFFFFF), r * 0.65f, Offset(x, 43f + r), style = Stroke(0.3f))
    }
    // тумба с плитой
    shade(0xFFFAF6EC, 0xFFC4BCAA, 59f, 62f, 41f, 30f)
    shade(0xFFD0A06C, 0xFF8A5E3A, 58f, 58f, 42f, 4f)
    glow(Color(0x55201008), 79f, 62.5f, 22f, 2.5f)
    for (i in 0..3) ball(0xFF9A9DA6, 0xFF2E3036, 63f + i * 5f, 66f, 1.4f)
    shade(0xFF23252B, 0xFF484B54, 62f, 70f, 22f, 18f, 2f)
    glow(Color(0x88FF8A30), 73f, 85f, 10f, 5f)
    line(Color(0x44FFFFFF), 65f, 85f, 72f, 74f, 1.6f)
    line(Color(0xFFD5D8DE), 65f, 73f, 81f, 73f, 1f)
    // ковёр с узором
    drawOval(Color(0x55180C06), Offset(19f, 102.5f), Size(59f, 22f))
    drawOval(Color(0xFF8C3F45), Offset(20f, 101f), Size(56f, 21f))
    drawOval(Color(0xFFD9B45C), Offset(24f, 103f), Size(48f, 17f), style = Stroke(1f))
    drawOval(Color(0x66E8DCC0), Offset(21.5f, 101.8f), Size(53f, 19.4f), style = Stroke(0.4f))
    for (i in 0..8) {
        val x = 28f + i * 5f
        line(Color(0xFFA9555A), x, 109f, x + 2.5f, 114f, 1.8f)
        line(Color(0xFFD9B45C), x + 2.5f, 114f, x + 5f, 109f, 0.7f)
        dot(Color(0xFFE8DCC0), x, 106.5f, 0.7f)
    }
    // стол
    glow(Color(0x88180C06), 46f, 106f, 32f, 5f)
    line(Color(0xFF5C3720), 23f, 88f, 21f, 107f, 2.6f)
    line(Color(0xFF5C3720), 69f, 88f, 71f, 107f, 2.6f)
    line(Color(0x44FFD9A8), 22.4f, 89f, 20.6f, 106f, 0.6f)
    shade(0xFFB97F4E, 0xFF6E4226, 18f, 82f, 56f, 6f, 1.5f)
    line(Color(0x88FFE3BC), 19.5f, 82.5f, 72.5f, 82.5f, 0.45f)
    // стул
    glow(Color(0x77180C06), 85f, 120f, 13f, 3f)
    line(Color(0xFF6E4226), 90f, 84f, 90f, 120f, 2f)
    line(Color(0xFF6E4226), 77f, 103f, 76f, 120f, 2f)
    shade(0xFF9A6840, 0xFF5E3A22, 75f, 99f, 17f, 5f, 1.5f)
    shade(0xFFA9713F, 0xFF6E4226, 85f, 84f, 7f, 7f, 1f)
    // аквариум: вода позади вещей
    shade(0xFF7CC6D8, 0xFF2F708C, 80f, 43f, 17f, 15f, 2f)
    shade(0xFFD4C494, 0xFF9C8A5C, 80f, 54f, 17f, 4f, 1f)
    // беспорядок: крошки, крышки, обрывки
    for (i in 0..44) {
        val x = 4f + (i * 37 % 93)
        val y = 90f + (i * 17 % 32)
        val r = 0.5f + (i % 3) * 0.35f
        dot(Color(0x55180C06), x + 0.3f, y + 0.4f, r)
        dot(MAGNETS[i % 4].copy(alpha = 0.75f), x, y, r)
    }
    ball(0xFFFFFFFF, 0xFF9DA2AA, 49f, 96f, 2.4f)
    box(Color(0xFFF7F2E4), 8f, 95f, 6f, 4f, 0.5f)
    // утренний луч из окна и затемнение по краям
    val ray = Path().apply { moveTo(38f, 32f); lineTo(62f, 32f); lineTo(84f, 122f); lineTo(34f, 122f); close() }
    drawPath(ray, Brush.verticalGradient(listOf(Color(0x44D6ECFF), Color(0x08D6ECFF)), startY = 32f, endY = 122f))
    drawRect(
        Brush.radialGradient(listOf(Color.Transparent, Color(0x66140A20)), center = Offset(45f, 55f), radius = 88f),
        Offset.Zero, Size(KITCHEN_W, KITCHEN_H)
    )
}

/** Передний план: то, что частично закрывает спрятанные вещи. */
internal fun DrawScope.kitchenFront() {
    // хлебница
    glow(Color(0x66201008), 70f, 59f, 11f, 2f)
    shade(0xFFD4AE7E, 0xFF80603C, 61f, 50f, 16f, 9f, 3f)
    for (i in 0..3) line(Color(0x88553A22), 64f + i * 3.4f, 52f, 64f + i * 3.4f, 57f, 0.6f)
    line(Color(0x88FFF0D0), 63.5f, 51f, 74.5f, 51f, 0.5f)
    // аквариум: стекло и водоросли
    box(Color(0x334FB3D0), 80f, 43f, 17f, 15f, 2f)
    drawRoundRect(Color(0xCCE8F6FA), Offset(80f, 43f), Size(17f, 15f), CornerRadius(2f), style = Stroke(0.6f))
    for (i in 0..2) line(Color(0xAA3E8A4F), 82f + i * 1.6f, 56f, 81f + i * 2.4f, 48f, 0.8f)
    line(Color(0x88FFFFFF), 81.5f, 45f, 81.5f, 52f, 0.7f)
    // ваза с фруктами
    ball(0xFFFF9A78, 0xFFA8432E, 30f, 79f, 3.4f)
    ball(0xFFFFDC80, 0xFFB07E28, 40f, 80f, 3.2f)
    ball(0xFFB2D49C, 0xFF4E7042, 35f, 81f, 3f)
    shade(0xFF7C9ACC, 0xFF364C78, 26f, 80.5f, 19f, 4.5f, 2f)
    line(Color(0x99FFFFFF), 28f, 81.3f, 40f, 81.3f, 0.4f)
    // газета и чашка
    box(Color(0x55180C06), 57.8f, 83f, 14f, 5f, 0.5f)
    shade(0xFFF7F3E8, 0xFFD0C9B8, 57f, 82f, 14f, 5f, 0.5f)
    for (i in 0..2) line(Color(0x77333340), 59f, 83.4f + i * 1.3f, 69f, 83.4f + i * 1.3f, 0.35f)
    drawCircle(Color(0xFFD9D4C8), 1.6f, Offset(26.4f, 79f), style = Stroke(0.7f))
    drawRoundRect(
        Brush.horizontalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFBDB7AA)), startX = 21f, endX = 26f),
        Offset(21f, 76f), Size(5f, 6f), CornerRadius(1f)
    )
    drawOval(Color(0xFF4A2A18), Offset(21.5f, 75.7f), Size(4f, 1.2f))
    // цветок в горшке
    glow(Color(0x66180C06), 13f, 120f, 10f, 2.5f)
    for (i in 0..13) {
        val a = 3.4f + i * 0.19f
        val len = 9f + (i % 3) * 3f
        val x = 12f + cos(a) * len
        val y = 110f + sin(a) * len
        line(Color(if (i % 2 == 0) 0xFF4F7F45 else 0xFF6A9957), 12f, 110f, x, y, if (i % 3 == 0) 1.6f else 2.4f)
        line(Color(0x66C8EFA8), 12f, 110f, x, y, 0.3f)
    }
    shade(0xFFC66E4A, 0xFF82422A, 6f, 109f, 12f, 11f, 2f)
    shade(0xFFE08A66, 0xFFA85838, 5f, 108f, 14f, 3f, 1f)
}

/** Живые детали позади вещей: штора и часы. [time] — секунды с начала игры, [left] — до увольнения. */
internal fun DrawScope.kitchenBehind(time: Float, left: Float) {
    // занавески колышутся
    for (i in 0..1) {
        val x = 34f + i * 25f
        val sway = sin(time * 1.3f + i * 2f) * 1.1f
        val cloth = Path().apply {
            moveTo(x, 6f); lineTo(x + 7f, 6f)
            quadraticTo(x + 7f - sway, 21f, x + 7f + sway, 34f)
            quadraticTo(x + 3.5f + sway, 36.5f, x + sway, 34f)
            quadraticTo(x - sway, 21f, x, 6f)
            close()
        }
        drawPath(cloth, Brush.horizontalGradient(listOf(Color(0xFFD98086), Color(0xFF9E474F), Color(0xFFD07076)), startX = x, endX = x + 7f))
        line(Color(0x55FFD0D0), x + 2f, 8f, x + 2f + sway, 32f, 0.5f)
    }
    // часы: идут от 8:55 к 9:00, под конец дрожат
    val panic = left <= 30f
    val jitter = if (panic) sin(time * 60f) * 0.5f else 0f
    val c = Offset(49f + jitter, 43f)
    glow(Color(0x66301808), 50f, 44f, 6.5f)
    drawCircle(if (panic) Color(0xFFD8433B) else Color(0xFF6E4226), 5f, c)
    drawCircle(Color(0xFFFBF6E9), 4.1f, c)
    for (i in 0..11) {
        val a = i * PI.toFloat() / 6f
        dot(INK, c.x + cos(a) * 3.4f, c.y + sin(a) * 3.4f, 0.22f)
    }
    fun hand(turns: Float, length: Float, width: Float, color: Color) {
        val a = (turns - 0.25f) * 2f * PI.toFloat()
        line(color, c.x, c.y, c.x + cos(a) * length, c.y + sin(a) * length, width)
    }
    val minute = 55f + 5f * (1f - (left / 300f).coerceIn(0f, 1f))
    hand((8f + minute / 60f) / 12f, 2f, 0.55f, INK)
    hand(minute / 60f, 3f, 0.4f, INK)
    hand(time / 60f, 3.3f, 0.18f, Color(0xFFD8433B))
    dot(INK, c.x, c.y, 0.4f)
}

/** Живые детали поверх мебели: рыбка, пар и пылинки. */
internal fun DrawScope.kitchenAlive(time: Float) {
    // тёплое солнце медленно «дышит», по столу и полу ходят блики
    val warm = 0.5f + 0.5f * sin(time * 0.6f)
    glow(Color(0xFFFFC46B).copy(alpha = 0.10f + 0.10f * warm), 50f, 22f, 34f)
    glow(Color(0xFFFFE2A8).copy(alpha = 0.12f + 0.08f * warm), 52f + sin(time * 0.25f) * 4f, 84f, 20f, 4f)
    glow(Color(0xFFFFD48A).copy(alpha = 0.10f + 0.08f * warm), 58f + sin(time * 0.25f) * 6f, 115f, 24f, 8f)
    // блики на стекле и холодильнике пробегают раз в несколько секунд
    val sweep = (time % 6f) / 1.2f
    if (sweep < 1f) {
        val a = sin(sweep * PI.toFloat()) * 0.7f
        line(Color.White.copy(alpha = a), 40f + sweep * 18f, 30f, 45f + sweep * 18f, 11f, 1.2f)
        line(Color.White.copy(alpha = a * 0.6f), 6f + sweep * 18f, 44f, 10f + sweep * 18f, 26f, 1f)
    }
    // рыбка плавает туда и обратно
    val fx = 88.5f + sin(time * 0.7f) * 5f
    val fy = 47f + sin(time * 1.9f) * 0.8f
    val dir = if (cos(time * 0.7f) >= 0f) 1f else -1f
    line(Color(0xFFF28C38), fx - dir * 1.2f, fy, fx - dir * 2.9f, fy - 1f + sin(time * 8f) * 0.4f, 1f)
    drawOval(Color(0xFFF28C38), Offset(fx - 1.8f, fy - 1.2f), Size(3.6f, 2.4f))
    dot(INK, fx + dir * 0.9f, fy - 0.3f, 0.3f)
    for (i in 0..2) {
        val k = (time * 0.35f + i * 0.33f) % 1f
        drawCircle(Color(0x99FFFFFF), 0.4f + k * 0.3f, Offset(94f - i, 53f - k * 9f), style = Stroke(0.2f))
    }
    // пар над чашкой
    for (i in 0..5) {
        val k = (time * 0.3f + i / 6f) % 1f
        glow(Color.White.copy(alpha = 0.4f * (1f - k)), 23.5f + sin(k * 6f + i) * 1.4f, 74.5f - k * 12f, 1f + k * 2.2f)
    }
    // пылинки в утреннем луче
    for (i in 0..17) {
        val k = (i * 0.137f + time * 0.012f) % 1f
        val x = 39f + (i * 29 % 31) + sin(time * 0.5f + i) * 2f
        dot(Color.White.copy(alpha = 0.15f + 0.3f * (0.5f + 0.5f * sin(time * 2f + i * 1.7f))), x, 34f + k * 84f, 0.3f)
    }
}
