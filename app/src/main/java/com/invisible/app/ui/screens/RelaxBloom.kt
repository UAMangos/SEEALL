package com.invisible.app.ui.screens

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.invisible.app.ui.theme.neonColor
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Один венец узора. Форма построена вдоль оси X в долях радиуса (0..1). */
internal class BloomRing(val path: Path, val count: Int, val color: Color, val fill: Boolean, val turn: Float, val dot: Float)

internal class Bloom(val rings: List<BloomRing>, val glow: Color)

private const val R = 1000f

/** Случайный узор: у каждого венца своя форма, число лучей и направление вращения. */
internal fun newBloom(): Bloom {
    val hue = Random.nextFloat()
    val spread = 0.08f + Random.nextFloat() * 0.45f
    val base = listOf(6, 8, 9, 10, 12).random()
    val shapes = (0..7).shuffled()
    val total = 6 + Random.nextInt(3)
    val rings = (0 until total).map { i ->
        val inner = R * (0.06f + 0.86f * i / total)
        val outer = inner + R * (0.14f + Random.nextFloat() * 0.14f)
        val count = base * (1 + (i + Random.nextInt(2)) / 3)
        val half = (PI.toFloat() * (inner + outer) / 2f / count) * (0.55f + Random.nextFloat() * 0.6f)
        val len = outer - inner
        val mid = inner + len * 0.5f
        val p = Path()
        var dot = 0f
        when (shapes[i % shapes.size]) {
            0 -> { // лепесток
                p.moveTo(inner, 0f)
                p.cubicTo(inner + len * 0.2f, half, inner + len * 0.8f, half * 0.7f, outer, 0f)
                p.cubicTo(inner + len * 0.8f, -half * 0.7f, inner + len * 0.2f, -half, inner, 0f)
            }
            1 -> { // капля
                p.moveTo(inner, 0f)
                p.cubicTo(outer, half * 1.4f, outer + len * 0.3f, -half * 1.4f, inner, 0f)
            }
            2 -> { // остриё
                p.moveTo(inner, -half)
                p.quadraticTo(mid, 0f, outer, 0f)
                p.quadraticTo(mid, 0f, inner, half)
            }
            3 -> { // ромбы
                p.moveTo(inner, 0f); p.lineTo(mid, half * 0.7f); p.lineTo(outer, 0f); p.lineTo(mid, -half * 0.7f); p.close()
                p.moveTo(inner + len * 0.25f, 0f); p.lineTo(mid, half * 0.35f); p.lineTo(outer - len * 0.25f, 0f); p.lineTo(mid, -half * 0.35f); p.close()
            }
            4 -> { // арки кружева
                p.moveTo(inner, -half)
                p.cubicTo(outer, -half, outer, half, inner, half)
                p.moveTo(inner, -half * 0.6f)
                p.cubicTo(mid + len * 0.2f, -half * 0.6f, mid + len * 0.2f, half * 0.6f, inner, half * 0.6f)
            }
            5 -> { // завитки
                p.moveTo(inner, 0f)
                p.cubicTo(mid, 0f, outer, half * 0.3f, outer, half)
                p.cubicTo(outer - len * 0.4f, half * 1.3f, mid, half * 0.4f, outer - len * 0.3f, half * 0.55f)
                p.moveTo(inner, 0f)
                p.cubicTo(mid, 0f, outer, -half * 0.3f, outer, -half)
                p.cubicTo(outer - len * 0.4f, -half * 1.3f, mid, -half * 0.4f, outer - len * 0.3f, -half * 0.55f)
            }
            6 -> { // сердца
                p.moveTo(inner, 0f)
                p.cubicTo(mid, half * 1.2f, outer + len * 0.2f, half * 0.9f, outer - len * 0.2f, 0f)
                p.cubicTo(outer + len * 0.2f, -half * 0.9f, mid, -half * 1.2f, inner, 0f)
            }
            else -> { // нить с бусиной
                p.moveTo(inner, -half); p.quadraticTo(outer, 0f, inner, half)
                dot = half.coerceAtMost(len) * 0.28f
            }
        }
        BloomRing(
            path = p,
            count = count,
            color = neonColor(hue + spread * (i % 3) + i * 0.015f),
            fill = Random.nextInt(3) == 0,
            turn = (if (i % 2 == 0) 1f else -1f) * (1f + Random.nextFloat() * 5f),
            dot = dot
        )
    }
    return Bloom(rings, neonColor(hue))
}

/** Рисует узор в центре координат; age — секунды с рождения (венцы раскрываются по очереди). */
internal fun DrawScope.drawBloom(bloom: Bloom, t: Float, age: Float) {
    val fit = size.width * 0.47f / (R * 1.05f)
    drawCircle(bloom.glow.copy(alpha = 0.10f), R * fit, Offset.Zero)
    // внешние венцы рисуются первыми, чтобы центр оставался сверху
    for (i in bloom.rings.indices.reversed()) {
        val ring = bloom.rings[i]
        val open = ((age - i * 0.22f) / 0.9f).coerceIn(0f, 1f)
        if (open <= 0f) continue
        val ease = 1f - (1f - open) * (1f - open) * (1f - open)
        val breath = 1f + 0.035f * sin(t * 1.3f - i * 0.7f)
        val zoom = fit * ease * breath
        for (k in 0 until ring.count) {
            rotate(k * 360f / ring.count + t * ring.turn + (1f - ease) * 70f, Offset.Zero) {
                scale(zoom, zoom, Offset.Zero) {
                    if (ring.fill) drawPath(ring.path, ring.color.copy(alpha = 0.22f * ease), blendMode = BlendMode.Plus)
                    drawPath(ring.path, ring.color.copy(alpha = 0.16f * ease), style = Stroke(16f), blendMode = BlendMode.Plus)
                    drawPath(ring.path, ring.color.copy(alpha = ease), style = Stroke(4f))
                    if (ring.dot > 0f) {
                        val len = ring.path.getBounds().right
                        drawCircle(Color.White.copy(alpha = 0.85f * ease), ring.dot, Offset(len, 0f))
                    }
                }
            }
        }
    }
    drawCircle(Color.White, 5f, Offset.Zero)
}

internal fun renderBloom(bloom: Bloom, px: IntSize, density: Density): Bitmap {
    val image = ImageBitmap(px.width, px.height)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), Size(px.width.toFloat(), px.height.toFloat())) {
        drawRect(Color(0xFF05070D))
        translate(size.width / 2f, size.height / 2f) { drawBloom(bloom, 0f, 100f) }
    }
    return image.asAndroidBitmap()
}

internal fun saveToGallery(context: Context, bmp: Bitmap): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "mandala_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SEEALL")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
    context.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
}.getOrDefault(false)
