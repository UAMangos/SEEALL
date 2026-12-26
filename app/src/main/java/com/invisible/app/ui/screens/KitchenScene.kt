package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.sin

/** Размер кухни в условных единицах: все координаты сцены и тайников заданы в них. */
internal const val KITCHEN_W = 100f
internal const val KITCHEN_H = 177.8f

internal enum class Lost(val title: String) {
    KEYS("ключи"), PASSPORT("паспорт"), SOCK("носок в полоску"), PHONE("телефон"), SPOON("ложка"), GLASSES("очки")
}

/** Тайник: где лежит вещь и каким цветом она сливается с фоном. */
internal class Spot(val x: Float, val y: Float, val angle: Float, val color: Color, val door: Door? = null)

/** По три тайника на вещь; в каждой игре выбирается один. */
/** Тайники на нарисованной кухне; в каждой игре выбирается один из списка. */
internal val SPOTS: Map<Lost, List<Spot>> = mapOf(
    Lost.KEYS to listOf(
        Spot(56f, 132f, 20f, Color(0xFFB7925A)),
        Spot(79f, 76f, 10f, Color(0xFFB7A45A)),
        Spot(44f, 137f, -35f, Color(0xFFA8844A))
    ),
    Lost.PASSPORT to listOf(
        Spot(74f, 117f, -8f, Color(0xFF8E5A34)),
        Spot(26f, 60f, 4f, Color(0xFF9A6B55)),
        Spot(33f, 144f, 62f, Color(0xFF8C3F45))
    ),
    Lost.SOCK to listOf(
        Spot(46f, 131f, 75f, Color(0xFFA9785A)),
        Spot(38f, 85f, 160f, Color(0xFFB5564A)),
        Spot(80f, 56f, 20f, Color(0xFFCFC3A0)),
        Spot(13f, 122f, 90f, Color(0xFFB7D3CF), Door.FRIDGE)
    ),
    Lost.PHONE to listOf(
        Spot(35f, 102f, 80f, Color(0xFF8E6B42)),
        Spot(85f, 116f, 8f, Color(0xFFC9C0A8)),
        Spot(80f, 132f, 85f, Color(0xFF7A4E30))
    ),
    Lost.SPOON to listOf(
        Spot(86f, 90f, 0f, Color(0xFFADB0B4)),
        Spot(63f, 117f, 70f, Color(0xFFB9A489)),
        Spot(56f, 96f, 90f, Color(0xFFD8D2C2))
    ),
    Lost.GLASSES to listOf(
        Spot(58f, 93f, 0f, Color(0xFFB59F7E)),
        Spot(83f, 70f, -6f, Color(0xFF8A6A4A)),
        Spot(55f, 137f, 15f, Color(0xFF9C6A48))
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

/** Мягкое пятно света или тени. */
internal fun DrawScope.softSpot(color: Color, x: Float, y: Float, r: Float) =
    drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center = Offset(x, y), radius = r), r, Offset(x, y))

/** Нарисованная кухня: картинка растянута ровно на размер сцены. */
internal fun DrawScope.kitchenPicture(picture: ImageBitmap) =
    withTransform({ scale(KITCHEN_W / picture.width, KITCHEN_H / picture.height, Offset.Zero) }) {
        drawImage(picture, filterQuality = FilterQuality.Medium)
    }

/** Живой свет: солнце «дышит», в луче летают пылинки. */
internal fun DrawScope.kitchenAlive(time: Float) {
    softSpot(Color(0xFFFFD08A).copy(alpha = 0.14f + 0.08f * sin(time * 0.6f)), 52f, 76f, 30f)
    for (i in 0..27) {
        val p = (i * 0.137f + time * 0.012f) % 1f
        val x = 50f - p * 30f + (i * 29 % 23) + sin(time * 0.5f + i) * 2f
        dot(Color.White.copy(alpha = 0.15f + 0.3f * (0.5f + 0.5f * sin(time * 2f + i * 1.7f))), x, 80f + p * 80f, 0.3f)
    }
}

/** Кот-картинка. [at] — середина кота, [breath] от -1 до 1, [hop] — высота прыжка. */
internal fun DrawScope.catSprite(picture: ImageBitmap, at: Offset, width: Float, breath: Float, hop: Float = 0f) {
    val k = width / picture.width
    val height = picture.height * k
    val feet = at.y + height / 2f
    drawOval(Color.Black.copy(alpha = 0.3f), Offset(at.x - width / 2f, feet - 2.5f), Size(width, 4f))
    // сплющивание и растяжение от нижней точки, как в мультфильме
    withTransform({
        translate(at.x, feet - hop)
        scale(1f - breath * 0.02f, 1f + breath * 0.03f, Offset.Zero)
        translate(-width / 2f, -height)
        scale(k, k, Offset.Zero)
    }) { drawImage(picture, filterQuality = FilterQuality.Medium) }
}
