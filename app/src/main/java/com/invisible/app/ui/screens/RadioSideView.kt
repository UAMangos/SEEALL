package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

private val SvCyan = Color(0xFF39F0FF)
private val SvPink = Color(0xFFFF4FD8)
private val SvMetal = Color(0xFFC9CFD9)

/**
 * Вид сбоку. Чужая страна: приёмник, спутник, передатчик. Своя страна ([single]): одна вышка.
 * [controls] = false - заставка: без кнопок и без перехвата касаний.
 */
@Composable
fun RadioSideView(
    single: Boolean,
    stationName: String,
    stationFlag: String,
    userFlag: String,
    playing: Boolean,
    active: Boolean,
    controls: Boolean,
    onPrev: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit
) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1_000_000_000f }
    }
    val path = remember { Path() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF01030A))
            .then(if (controls) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier)
    ) {
        val h = maxHeight
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            val t = time
            val u = density
            val wp = size.width
            val hp = size.height
            // Земля - большая дуга внизу с мягкой атмосферой
            val r = wp * 1.5f
            val c = Offset(wp * 0.5f, hp * 0.66f + r)
            drawCircle(SvCyan, r + 14f * u, c, alpha = 0.06f)
            drawCircle(SvCyan, r + 4f * u, c, alpha = 0.18f)
            drawCircle(Color(0xFF0C1A3A), r, c)
            val live = if (playing) 1f else 0f
            val stX = if (single) wp * 0.5f else wp * 0.77f
            val stBase = hp * (if (single) 0.68f else 0.67f)
            val stTop = stBase - hp * (if (single) 0.32f else 0.22f)
            tower(path, stX, stBase, stTop, if (single) 3.6f else 2.4f, SvCyan, t, 0f, live)
            if (!single) {
                val usX = wp * 0.24f
                val usBase = hp * 0.71f
                val usTop = usBase - hp * 0.26f
                tower(path, usX, usBase, usTop, 3.0f, SvPink, t, 2.3f, live)
                val sx = wp * 0.5f + sin(t * 0.3f) * 10f * u
                val sy = hp * 0.22f + cos(t * 0.4f) * 6f * u
                beam(stX, stTop - 10f * u, sx, sy, SvCyan, t, live)
                beam(sx, sy, usX, usTop - 10f * u, SvPink, t, live)
                satellite(sx, sy, 20f * u, t)
            }
        }
        // флаги и название под вышками
        Column(
            Modifier.offset(x = w * (if (single) 0.2f else 0.55f), y = h * 0.73f).width(w * (if (single) 0.6f else 0.44f)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stationFlag, fontSize = 24.sp)
            Text(stationName, color = Color.White, fontSize = 12.sp, maxLines = 2)
        }
        if (!single) {
            Column(Modifier.offset(x = w * 0.02f, y = h * 0.73f).width(w * 0.44f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(userFlag, fontSize = 24.sp)
            }
        }
        if (controls) {
            Row(
                Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SvButton("⏮", onPrev)
                SvButton(if (active) "❚❚" else "▶", onToggle)
                SvButton("⏭", onNext)
            }
        }
    }
}

@Composable
private fun SvButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(SvCyan.copy(alpha = 0.16f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = Color.White, fontSize = 16.sp) }
}

/** Объёмная вышка: тень, гранёное основание (светлая и тёмная стороны) и неоновая решётка. */
private fun DrawScope.tower(path: Path, x: Float, base: Float, top: Float, k: Float, col: Color, t: Float, seed: Float, live: Float) {
    val u = density
    val s = 9f * u * k
    drawOval(Color.Black, Offset(x - s * 1.2f, base), androidx.compose.ui.geometry.Size(s * 3.2f, s * 0.8f), alpha = 0.45f)
    fun face(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, c: Color) {
        path.reset()
        path.moveTo(x0, y0); path.lineTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close()
        drawPath(path, c)
    }
    face(x - s * 1.4f, base, x, base + s * 0.35f, x, base + s * 0.9f, x - s * 1.4f, base + s * 0.5f, Color(0xFF39455F))
    face(x, base + s * 0.35f, x + s * 1.4f, base, x + s * 1.4f, base + s * 0.5f, x, base + s * 0.9f, Color(0xFF1B2336))
    face(x - s * 1.4f, base, x, base - s * 0.35f, x + s * 1.4f, base, x, base + s * 0.35f, Color(0xFF58688C))
    RadioTower.draw(this, x, base, x, top, 0f, -1f, 1f, u, col, 1f, t, seed, k, live)
}

private fun DrawScope.beam(x0: Float, y0: Float, x1: Float, y1: Float, col: Color, t: Float, live: Float) {
    val u = density
    val a = Offset(x0, y0)
    val b = Offset(x1, y1)
    drawLine(col, a, b, 7f * u, StrokeCap.Round, alpha = 0.10f, blendMode = BlendMode.Plus)
    drawLine(col, a, b, 1.4f * u, StrokeCap.Round, alpha = 0.25f + 0.45f * live)
    if (live == 0f) return
    for (i in 0 until 3) {
        var p = t * 0.4f + i / 3f
        p -= floor(p)
        val at = Offset(x0 + (x1 - x0) * p, y0 + (y1 - y0) * p)
        drawCircle(col, 6f * u, at, alpha = 0.4f, blendMode = BlendMode.Plus)
        drawCircle(Color.White, 2f * u, at)
    }
}

private fun DrawScope.satellite(x: Float, y: Float, r: Float, t: Float) {
    val u = density
    drawCircle(SvCyan, r * 2f, Offset(x, y), alpha = 0.08f, blendMode = BlendMode.Plus)
    for (i in 0 until 4) {
        val ph = t * 0.5f + i * 1.5707964f
        val end = Offset(x + cos(ph) * r * 3f, y + r * (1.7f + 0.6f * sin(ph)))
        drawLine(SvMetal, Offset(x + cos(ph) * r * 0.6f, y), end, 1.8f * u, StrokeCap.Round)
        drawCircle(SvPink, 2.2f * u, end)
    }
    drawCircle(Color(0xFF3A3F49), r, Offset(x, y))
    drawCircle(SvMetal, r * 0.82f, Offset(x - r * 0.1f, y - r * 0.1f))
    drawCircle(Color.White, r * 0.4f, Offset(x - r * 0.25f, y - r * 0.25f), alpha = 0.55f)
}
