package com.invisible.app.ui.screens

import android.app.WallpaperManager
import android.widget.Toast
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonMagenta
import com.invisible.app.ui.theme.neonColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

private const val LIFE_S = 22f

private class MStroke(val hue: Float, val brush: Int, born: Float) {
    val path = Path()
    var n = 0
    var lx = 0f
    var ly = 0f
    var last = born

    fun add(x: Float, y: Float, now: Float): Boolean {
        if (n > 0 && hypot(x - lx, y - ly) < 5f) return false
        if (n >= 700) return false
        if (n == 0) path.moveTo(x, y) else path.quadraticTo(lx, ly, (lx + x) / 2f, (ly + y) / 2f)
        lx = x
        ly = y
        n++
        last = now
        return true
    }
}

private class Spark(val x: Float, val y: Float, val vx: Float, val vy: Float, val born: Float, val hue: Float)

private val PALETTES = listOf(
    "радуга" to (0f to 1f),
    "огонь" to (0.0f to 0.14f),
    "океан" to (0.48f to 0.18f),
    "сирень" to (0.70f to 0.22f)
)

private fun colorOf(palette: Int, v: Float): Color {
    val (from, span) = PALETTES[palette].second
    val p = ((v % 1f) + 1f) % 1f
    val wave = if (span >= 1f) p else 1f - kotlin.math.abs(p * 2f - 1f)
    return neonColor(from + wave * span)
}

/** Повторяет рисунок по лучам вокруг центра, при mirror добавляет отражение. */
private inline fun DrawScope.rays(sym: Int, mirror: Boolean, spin: Float, block: DrawScope.() -> Unit) {
    for (k in 0 until sym) {
        rotate(spin + k * 360f / sym, Offset.Zero) {
            block()
            if (mirror) scale(1f, -1f, Offset.Zero) { block() }
        }
    }
}

/** Калейдоскоп: цветные стёклышки плавают в одном секторе и отражаются по кругу. */
private fun DrawScope.kaleidoscope(t: Float, sym: Int, palette: Int, seed: Float, shard: Path) {
    val reach = size.width * 0.52f
    rays(sym, true, t * 7f) {
        for (i in 0 until 14) {
            val f = i * 0.61803f + seed
            val d = reach * (0.08f + 0.92f * (0.5f + 0.5f * sin(t * (0.13f + (i % 5) * 0.035f) + f * 9f)))
            val a = (0.5f + 0.5f * sin(t * 0.21f + f * 5f)) * PI.toFloat() / sym
            val c = Offset(cos(a) * d, sin(a) * d)
            val r = (7f + (i % 4) * 6f).dp.toPx()
            val col = colorOf(palette, f + t * 0.03f)
            when (i % 3) {
                0 -> drawCircle(col.copy(alpha = 0.32f), r, c, blendMode = BlendMode.Plus)
                1 -> rotate(t * 40f + i * 33f, c) {
                    shard.reset()
                    shard.moveTo(c.x, c.y - r * 1.5f)
                    shard.lineTo(c.x + r, c.y + r)
                    shard.lineTo(c.x - r, c.y + r * 0.6f)
                    shard.close()
                    drawPath(shard, col.copy(alpha = 0.36f), blendMode = BlendMode.Plus)
                    drawPath(shard, col.copy(alpha = 0.9f), style = Stroke(1.2.dp.toPx()))
                }
                else -> drawCircle(col.copy(alpha = 0.85f), r, c, style = Stroke(1.6.dp.toPx()))
            }
        }
    }
}

@Composable
fun RelaxMandalaScreen(onBack: () -> Unit) {
    val time = rememberRelaxTime()
    val strokes = remember { ArrayList<MStroke>() }
    val sparks = remember { ArrayList<Spark>() }
    var kaleido by remember { mutableStateOf(false) }
    var bloom by remember { mutableStateOf(true) }
    var flower by remember { mutableStateOf(newBloom()) }
    var bornAt by remember { mutableFloatStateOf(0f) }
    var viewPx by remember { mutableStateOf(IntSize.Zero) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    fun next() {
        flower = newBloom()
        bornAt = time.value
    }
    fun save(wallpaper: Boolean) {
        if (viewPx.width == 0) return
        val picture = renderBloom(flower, viewPx, density)
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (wallpaper) runCatching { WallpaperManager.getInstance(context).setBitmap(picture) }.isSuccess
                else saveToGallery(context, picture)
            }
            Toast.makeText(context, if (ok) "готово" else "не получилось", Toast.LENGTH_SHORT).show()
        }
    }
    var sym by remember { mutableIntStateOf(8) }
    var palette by remember { mutableIntStateOf(0) }
    var brush by remember { mutableIntStateOf(0) }
    var mirror by remember { mutableStateOf(true) }
    var dissolve by remember { mutableStateOf(true) }
    var spinning by remember { mutableStateOf(true) }
    var auto by remember { mutableStateOf(false) }
    var seed by remember { mutableFloatStateOf(0f) }
    val spin = remember { floatArrayOf(0f) }
    val shard = remember { Path() }
    val beads = remember { PathEffect.dashPathEffect(floatArrayOf(1f, 22f)) }
    val accent = NeonMagenta

    LaunchedEffect(Unit) {
        var prev = 0L
        while (true) {
            val frame = withFrameNanos { it }
            if (prev != 0L && spinning) spin[0] = (spin[0] + (frame - prev) / 1e9f * 5f) % 360f
            prev = frame
            val now = time.value
            sparks.removeAll { now - it.born > 1.2f }
            if (dissolve) strokes.removeAll { now - it.last > LIFE_S }
        }
    }

    // «Само»: мандала рисуется без пальца плавными фигурами
    LaunchedEffect(auto, kaleido, bloom) {
        while (auto && !kaleido && !bloom) {
            val st = MStroke(Random.nextFloat(), brush, time.value)
            strokes.add(st)
            val a = 60f + Random.nextFloat() * 260f
            val b = 40f + Random.nextFloat() * 130f
            val k = 2 + Random.nextInt(5)
            for (i in 0..90) {
                val u = i / 90f * PI.toFloat()
                val r = a + b * sin(u * k)
                st.add(r * cos(u * 0.8f), r * sin(u * 0.8f), time.value)
                withFrameNanos { }
            }
            if (strokes.size > 14) strokes.removeAt(0)
            kotlinx.coroutines.delay(500)
        }
    }

    RelaxFrame(title = "Мандала", onBack = onBack, accent = accent) {
        Canvas(
            Modifier
                .fillMaxSize()
                .onSizeChanged { viewPx = it }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (bloom) {
                            down.consume()
                            next()
                            return@awaitEachGesture
                        }
                        if (kaleido) seed += 0.37f
                        val st = if (kaleido) null else MStroke(Random.nextFloat(), brush, time.value).also { strokes.add(it) }
                        fun put(p: Offset) {
                            // точку переводим в координаты вращающегося рисунка
                            val x = p.x - size.width / 2f
                            val y = p.y - size.height / 2f
                            val a = -spin[0] * PI.toFloat() / 180f
                            val rx = x * cos(a) - y * sin(a)
                            val ry = x * sin(a) + y * cos(a)
                            if (st?.add(rx, ry, time.value) == true && sparks.size < 90) {
                                val d = Random.nextFloat() * 6.283f
                                val v = 30f + Random.nextFloat() * 130f
                                sparks.add(Spark(rx, ry, cos(d) * v, sin(d) * v, time.value, st.hue + time.value * 0.05f))
                            }
                        }
                        put(down.position)
                        while (true) {
                            val ch = awaitPointerEvent().changes.firstOrNull() ?: break
                            if (!ch.pressed) break
                            if (kaleido) seed += (ch.position.x - ch.previousPosition.x) / 900f
                            put(ch.position)
                            ch.consume()
                        }
                    }
                }
        ) {
            val now = time.value
            val center = Offset(size.width / 2f, size.height / 2f)
            val breath = 0.5f + 0.5f * sin(now * 0.8f)
            drawCircle(
                Brush.radialGradient(listOf(colorOf(palette, now * 0.04f).copy(alpha = 0.12f + 0.12f * breath), Color.Transparent), center, size.width * 0.7f),
                size.width * 0.7f, center
            )
            translate(center.x, center.y) {
                if (bloom) {
                    drawBloom(flower, now, now - bornAt)
                } else if (kaleido) {
                    kaleidoscope(now, sym, palette, seed, shard)
                } else {
                    // дышащие кольца-ориентиры
                    for (i in 1..4) {
                        drawCircle(Color.White.copy(alpha = 0.06f), size.width * 0.12f * i + 6.dp.toPx() * breath, Offset.Zero, style = Stroke(1f))
                    }
                    for (st in strokes) {
                        val alpha = if (dissolve) (1f - (now - st.last) / LIFE_S).coerceIn(0f, 1f) else 1f
                        if (alpha <= 0.01f) continue
                        val col = colorOf(palette, st.hue + now * 0.03f)
                        rays(sym, mirror, spin[0]) {
                            if (st.brush == 2) {
                                drawPath(st.path, col.copy(alpha = alpha), style = Stroke(9f, cap = StrokeCap.Round, pathEffect = beads))
                            } else {
                                val wide = if (st.brush == 1) 30f else 13f
                                drawPath(st.path, col.copy(alpha = 0.14f * alpha), style = Stroke(wide, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
                                drawPath(st.path, col.copy(alpha = 0.95f * alpha), style = Stroke(if (st.brush == 1) 1.2f else 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        }
                    }
                    rays(sym, false, spin[0]) {
                        for (s in sparks) {
                            val age = now - s.born
                            val fade = (1f - age / 1.2f).coerceIn(0f, 1f)
                            drawCircle(colorOf(palette, s.hue).copy(alpha = fade), 2.dp.toPx() * fade + 1f, Offset(s.x + s.vx * age, s.y + s.vy * age), blendMode = BlendMode.Plus)
                        }
                    }
                }
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                if (bloom) "коснись, и расцветёт новый узор" else if (kaleido) "коснись или веди пальцем: стёклышки пересыпаются" else "рисуй пальцем: линия повторяется лучами",
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
            )
            ChipRow {
                RelaxChip("Цветение", bloom, accent) { bloom = true; kaleido = false; next() }
                RelaxChip("Рисовать", !bloom && !kaleido, accent) { bloom = false; kaleido = false }
                RelaxChip("Калейдоскоп", kaleido, accent) { bloom = false; kaleido = true }
            }
            if (bloom) {
                ChipRow {
                    RelaxChip("новый", false, accent) { next() }
                    RelaxChip("на обои", false, accent) { save(true) }
                    RelaxChip("в галерею", false, accent) { save(false) }
                }
            } else {
                ChipRow {
                    listOf(6, 8, 12, 16).forEach { n -> RelaxChip("$n", n == sym, accent) { sym = n } }
                }
                ChipRow { PALETTES.forEachIndexed { i, p -> RelaxChip(p.first, i == palette, accent) { palette = i } } }
            }
            if (!kaleido && !bloom) {
                ChipRow {
                    listOf("неон", "свет", "бусы").forEachIndexed { i, n -> RelaxChip(n, i == brush, accent) { brush = i } }
                    RelaxChip("само", auto, accent) { auto = !auto }
                    RelaxChip("вращение", spinning, accent) { spinning = !spinning }
                }
                ChipRow {
                    RelaxChip("зеркало", mirror, accent) { mirror = !mirror }
                    RelaxChip("растворять", dissolve, accent) { dissolve = !dissolve }
                    RelaxChip("очистить", false, accent) { strokes.clear(); sparks.clear() }
                }
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}
