package com.invisible.app.ui.screens

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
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
        Spot(57f, 120f, 20f, Color(0xFFB7925A)),
        Spot(79f, 76f, 10f, Color(0xFFB7A45A)),
        Spot(30f, 136f, -35f, Color(0xFFA8844A))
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
        Spot(73f, 102f, 8f, Color(0xFFC9C0A8)),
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

/** Тёплый утренний оттенок, чтобы вещи не выбивались из картинки. */
internal val WARM = Color(0xFFFFEBD2)

/** Вещь-картинка с центром в (0, 0); [length] — длинная сторона в единицах сцены. */
internal fun DrawScope.itemSprite(picture: ImageBitmap, length: Float, tint: Color = Color.White) {
    val k = length / maxOf(picture.width, picture.height)
    withTransform({
        scale(k, k, Offset.Zero)
        translate(-picture.width / 2f, -picture.height / 2f)
    }) {
        drawImage(picture, colorFilter = ColorFilter.tint(tint, BlendMode.Modulate), filterQuality = FilterQuality.Medium)
    }
}
