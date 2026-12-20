package com.invisible.app.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Общая палитра экрана радио
internal val RadioInk = Color(0xFFEAF6FF)
internal val RadioDim = Color(0x99EAF6FF)
internal val RadioCyan = Color(0xFF39F0FF)
internal val RadioPink = Color(0xFFFF4FD8)
internal val RadioGlass = Color(0xB3081020)
internal val RadioGlassEdge = Color(0x3339F0FF)

/** Объём рамок: стекло светлее сверху и темнее снизу, кромка циан -> прозрачный -> розовый, снаружи мягкая тень-свечение. */
internal val RadioVolumeBrush = Brush.verticalGradient(listOf(Color(0xE61C3050), Color(0xE6070F20)))
internal val RadioRimBrush = Brush.linearGradient(listOf(Color(0xCC39F0FF), Color(0x2239F0FF), Color(0x88FF4FD8)))

/** Флаг-эмодзи по двухбуквенному коду страны; пустая строка, если код не подходит. */
fun radioFlag(code: String): String {
    if (code.length != 2) return ""
    val a = code[0].uppercaseChar()
    val b = code[1].uppercaseChar()
    if (a !in 'A'..'Z' || b !in 'A'..'Z') return ""
    return String(Character.toChars(0x1F1E6 + (a - 'A'))) + String(Character.toChars(0x1F1E6 + (b - 'A')))
}

/**
 * Плашка станций "была | сейчас | будет". Свайп вправо - предыдущая станция, влево - следующая.
 * [hint] показывается вместо подписи центральной станции (например, когда избранное пусто).
 */
@Composable
fun RadioStationPlate(
    prev: RadioStation?,
    current: RadioStation?,
    next: RadioStation?,
    hint: String?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var dragX by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val prevCb by rememberUpdatedState(onPrev)
    val nextCb by rememberUpdatedState(onNext)
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .shadow(8.dp, shape, ambientColor = RadioCyan, spotColor = RadioCyan)
            .clip(shape)
            .background(RadioVolumeBrush)
            .border(1.2.dp, RadioRimBrush, shape)
            .drawWithCache {
                // верхний блик: тонкая светлая линия под кромкой даёт ощущение выпуклого стекла
                val r = 18.dp.toPx()
                onDrawWithContent {
                    drawContent()
                    drawLine(Color.White.copy(alpha = 0.22f), Offset(r, 2.dp.toPx()), Offset(size.width - r, 2.dp.toPx()), strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        settleJob?.cancel()
                        settleJob = null
                    },
                    onDragEnd = {
                        val start = dragX
                        settleJob?.cancel()
                        settleJob = scope.launch {
                            settlePlate(start, widthPx, prevCb, nextCb) { dragX = it }
                        }
                    },
                    onDragCancel = {
                        val start = dragX
                        settleJob?.cancel()
                        settleJob = scope.launch {
                            animate(start, 0f, animationSpec = spring(stiffness = 500f)) { value, _ ->
                                dragX = value
                            }
                        }
                    },
                    onHorizontalDrag = { change, dx ->
                        change.consume()
                        // Без корутины на каждое событие: смещение обновляется синхронно в кадре жеста.
                        dragX = (dragX + dx).coerceIn(-widthPx * 0.45f, widthPx * 0.45f)
                    }
                )
            }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp)
                .graphicsLayer { translationX = dragX },
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlateSlot("была", prev, 0.42f, Modifier.weight(1f), null)
            PlateSlot("сейчас", current, 1f, Modifier.weight(1.7f), hint)
            PlateSlot("будет", next, 0.42f, Modifier.weight(1f), null)
        }
    }
}

private suspend fun settlePlate(
    startX: Float,
    w: Float,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    setX: (Float) -> Unit
) {
    val slot = w / 3f
    when {
        startX > w * 0.16f -> {
            animate(startX, slot, animationSpec = tween(130)) { value, _ -> setX(value) }
            onPrev()
            setX(0f)
        }
        startX < -w * 0.16f -> {
            animate(startX, -slot, animationSpec = tween(130)) { value, _ -> setX(value) }
            onNext()
            setX(0f)
        }
        else -> animate(startX, 0f, animationSpec = spring(stiffness = 500f)) { value, _ -> setX(value) }
    }
}

@Composable
private fun PlateSlot(label: String, st: RadioStation?, alpha: Float, modifier: Modifier, hint: String?) {
    val big = alpha >= 1f
    Column(
        modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            letterSpacing = 1.5.sp,
            color = RadioCyan.copy(alpha = 0.75f * alpha)
        )
        Spacer(Modifier.height(2.dp))
        if (st != null) {
            val title = (radioFlag(st.countryCode) + " " + st.name).trim()
            Text(
                text = title,
                color = RadioInk.copy(alpha = alpha),
                fontSize = if (big) 15.sp else 11.sp,
                lineHeight = if (big) 18.sp else 13.sp,
                fontWeight = if (big) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (big) {
                val sub = hint ?: listOfNotNull(st.frequencyText, st.locationText.ifBlank { null })
                    .joinToString(" · ")
                    .ifBlank { st.bitrateText }
                Text(
                    text = sub,
                    color = RadioDim,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Text(
                text = hint ?: "—",
                color = RadioDim.copy(alpha = if (big) 0.6f else 0.3f),
                fontSize = if (big) 14.sp else 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Кнопки ⏮ / ▶❚❚ / ⏭: значки рисуются на Canvas, при подключении вокруг центральной бежит кольцо. */
@Composable
fun RadioTransportButtons(
    isActive: Boolean,
    isBuffering: Boolean,
    onPrev: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TransportButton(46.dp, KIND_PREV, false, false, "Предыдущая станция", onPrev)
        TransportButton(
            62.dp, KIND_TOGGLE, isActive, isBuffering,
            if (isActive) "Пауза" else "Слушать", onToggle
        )
        TransportButton(46.dp, KIND_NEXT, false, false, "Следующая станция", onNext)
    }
}

private const val KIND_PREV = 0
private const val KIND_TOGGLE = 1
private const val KIND_NEXT = 2

@Composable
private fun TransportButton(
    size: Dp,
    kind: Int,
    active: Boolean,
    buffering: Boolean,
    desc: String,
    onClick: () -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.92f else 1f, label = "radioBtnPress")

    Box(
        Modifier
            .size(size)
            .graphicsLayer {
                scaleX = sc
                scaleY = sc
            }
            .shadow(if (kind == KIND_TOGGLE) 10.dp else 6.dp, CircleShape, ambientColor = RadioCyan, spotColor = RadioCyan)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xF0264468), Color(0xF0070F20))))
            .border(1.3.dp, RadioRimBrush, CircleShape)
            .semantics { contentDescription = desc }
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .drawWithCache {
                val w = this.size.width
                val h = this.size.height
                val cx = w / 2f
                val cy = h / 2f
                val s = minOf(w, h) * 0.17f
                val tri = Path()
                when (kind) {
                    KIND_PREV -> {
                        tri.moveTo(cx + s * 0.9f, cy - s * 1.1f)
                        tri.lineTo(cx + s * 0.9f, cy + s * 1.1f)
                        tri.lineTo(cx - s * 0.6f, cy)
                        tri.close()
                    }
                    KIND_NEXT -> {
                        tri.moveTo(cx - s * 0.9f, cy - s * 1.1f)
                        tri.lineTo(cx - s * 0.9f, cy + s * 1.1f)
                        tri.lineTo(cx + s * 0.6f, cy)
                        tri.close()
                    }
                    else -> {
                        tri.moveTo(cx - s * 0.8f, cy - s * 1.35f)
                        tri.lineTo(cx - s * 0.8f, cy + s * 1.35f)
                        tri.lineTo(cx + s * 1.25f, cy)
                        tri.close()
                    }
                }
                val bar = Size(s * 0.5f, s * 2.2f)
                onDrawBehind {
                    when (kind) {
                        KIND_PREV -> {
                            drawPath(tri, RadioInk)
                            drawRect(RadioInk, Offset(cx - s * 1.25f, cy - s * 1.1f), bar)
                        }
                        KIND_NEXT -> {
                            drawPath(tri, RadioInk)
                            drawRect(RadioInk, Offset(cx + s * 0.75f, cy - s * 1.1f), bar)
                        }
                        else -> {
                            if (active) {
                                val pb = Size(s * 0.7f, s * 2.6f)
                                drawRect(RadioCyan, Offset(cx - s * 1.0f, cy - s * 1.3f), pb)
                                drawRect(RadioCyan, Offset(cx + s * 0.3f, cy - s * 1.3f), pb)
                            } else {
                                drawPath(tri, RadioCyan)
                            }
                        }
                    }
                }
            }
    ) {
        if (kind == KIND_TOGGLE && buffering) BufferingRing()
    }
}

/** Бегущая дуга вокруг центральной кнопки, пока идёт подключение или буферизация. */
@Composable
private fun BufferingRing() {
    val t = rememberInfiniteTransition(label = "radioRing")
    val rot = t.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "radioRingRot"
    )
    Box(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                val inset = 5.dp.toPx()
                val tl = Offset(inset, inset)
                val sz = Size(this.size.width - inset * 2f, this.size.height - inset * 2f)
                onDrawBehind {
                    drawArc(
                        color = RadioCyan,
                        startAngle = rot.value,
                        sweepAngle = 100f,
                        useCenter = false,
                        topLeft = tl,
                        size = sz,
                        style = stroke
                    )
                }
            }
    )
}
