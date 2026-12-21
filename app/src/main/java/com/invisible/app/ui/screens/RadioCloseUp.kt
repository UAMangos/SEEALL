package com.invisible.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val CuNeon = listOf(Color(0xFF39F0FF), Color(0xFFFF4FD8), Color(0xFFA78BFF))
private val CuDead = Color(0xFFFF2D4A)
private val CuSky = Color(0xF2050914)

/** Крупный план: большая башня на горизонте и 3 станции с мини-башнями. */
@Composable
fun RadioCloseUp(
    stations: List<RadioStation>,
    currentId: String,
    playing: Boolean,
    loading: Boolean,
    dead: Boolean,
    onPick: (RadioStation) -> Unit,
    onDismiss: () -> Unit
) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(700)) }
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { time = (it - start) / 1_000_000_000f }
    }
    var picked by remember { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismiss)
    // 5 с после выбора или 8 с без касаний, но только когда звук уже пошёл
    LaunchedEffect(currentId, picked, playing) {
        if (playing) {
            delay(if (picked) 5_000L else 8_000L)
            dismiss()
        }
    }
    val active = stations.indexOfFirst { it.id == currentId }.coerceAtLeast(0)

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val k = appear.value
                alpha = k
                scaleX = 1.35f - 0.35f * k
                scaleY = 1.35f - 0.35f * k
            }
            .background(CuSky)
            .pointerInput(Unit) { detectTapGestures { dismiss() } }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time
            val w = size.width
            val h = size.height
            val u = density
            val ground = h * 0.60f
            val r = w * 1.6f
            val c = Offset(w * 0.5f, ground + r)
            drawCircle(CuNeon[0], r + 8f * u, c, alpha = 0.10f)
            drawCircle(Color(0xFF0B1630), r, c)
            val blink = if (loading) (if ((t * 3f).toInt() % 2 == 0) 1f else 0.25f) else 1f
            val col = if (dead) CuDead else CuNeon[active % 3]
            val top = ground - h * 0.34f
            RadioTower.draw(
                this, w * 0.5f, ground, w * 0.5f, top, 0f, -1f, 1f,
                u, col, if (dead) 0.55f else blink, t, 0f, 4.2f, if (playing) 1f else 0f
            )
            // мини-башни остальных станций стоят по бокам, активная выше и ярче
            for (i in stations.indices) {
                val x = w * (0.18f + 0.32f * i)
                val on = i == active
                val y = ground + h * 0.075f
                RadioTower.draw(
                    this, x, y, x, y - (if (on) 62f else 42f) * u, 0f, -1f, 1f,
                    u, if (on && dead) CuDead else CuNeon[i % 3], if (on) 1f else 0.6f, t, i * 1.9f,
                    if (on) 1f else 0.75f, if (on && playing) 1f else 0f
                )
            }
        }
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            stations.forEachIndexed { i, st ->
                val on = i == active
                // при нерабочей станции подсвечиваем следующую
                val next = dead && stations.size > 1 && i == (active + 1) % stations.size
                val col = if (on && dead) CuDead else CuNeon[i % 3]
                Box(
                    Modifier
                        .weight(1f)
                        .height(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(col.copy(alpha = if (on || next) 0.22f else 0.08f))
                        .border(if (next) 2.dp else 1.dp, col.copy(alpha = if (on || next) 1f else 0.4f), RoundedCornerShape(18.dp))
                        .clickable { picked = true; onPick(st) }
                        .padding(6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(st.name, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            // ровно три колонки, чтобы кнопки стояли под своими башнями
            repeat(3 - stations.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
