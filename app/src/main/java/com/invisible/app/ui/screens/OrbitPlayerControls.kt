package com.invisible.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * ORBIT_SHORTWAVE • DX TUNER — Шаг 2/3: HUD, карточка эфира, пульт управления.
 *
 * Zero-GC в draw-фазе: Brush / Path / Stroke / CornerRadius строятся один раз внутри
 * drawWithCache, состояние нажатий и биты читаются только в draw-лямбдах.
 * Без material3 — только foundation + ui (BasicText).
 */

val ORBIT_DEFAULT_PRESETS: List<String> = listOf("Все", "Украина", "Европа", "Мир", "Свои")

private const val TWO_PI = 6.2831855f
private const val PI_F = 3.1415927f

private val Amber = Color(0xFFFFB347)
private val Coral = Color(0xFFFF6B4A)
private val CyanC = Color(0xFF22D3EE)
private val Cream = Color(0xFFFFE9C9)
private val Mint = Color(0xFF7CF5C8)
private val Violet = Color(0xFFB48CFF)

private val PRESET_DOTS: List<Color> = listOf(Amber, CyanC, Coral, Mint, Violet)

private val NoGlow: State<Float> = mutableFloatStateOf(0f)

/** Текст координат для HUD: "50°27′N 30°31′E". Вызывать при композиции, не в draw. */
fun orbitCoordsText(latDeg: Float, lonDeg: Float): String {
    val la = abs(latDeg)
    val lo = abs(lonDeg)
    val laD = la.toInt()
    val laM = ((la - laD) * 60f).toInt()
    val loD = lo.toInt()
    val loM = ((lo - loD) * 60f).toInt()
    return String.format(
        Locale.US, "%d°%02d′%c %d°%02d′%c",
        laD, laM, if (latDeg >= 0f) 'N' else 'S',
        loD, loM, if (lonDeg >= 0f) 'E' else 'W',
    )
}

// ═════════════════════════ 1. ВЕРХНИЙ HUD ═════════════════════════

/**
 * @param micActive  true → чип «LIVE BEAT»; false → кликабельный «NO MIC · TAP» (onMicTap)
 * @param coordsText строка координат станции, см. [orbitCoordsText]
 */
@Composable
fun OrbitTopHudBar(
    stationCount: Int,
    micActive: Boolean,
    coordsText: String,
    onBack: () -> Unit,
    onMicTap: () -> Unit,
    onAddUrl: () -> Unit,
    onOpenList: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "ORBIT_SHORTWAVE • DX TUNER",
    feedLabel: String = "GLOBAL FEED • LIVE",
    beatFlash: Float = 0f,
    onOpenBrowser: () -> Unit = {},
) {
    val beat = rememberUpdatedState(beatFlash)
    val countText = remember(stationCount) {
        String.format(Locale.US, "%,d STATIONS", stationCount)
    }

    Column(
        modifier
            .fillMaxWidth()
            .glassPanel(16.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OrbitKey(Modifier.size(38.dp), circle = true, accent = Amber, onClick = onBack) {
                GlyphIcon(Glyph.BACK, Cream, Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                OText(title, 13.sp, Amber, FontWeight.Bold, spacing = 0.6.sp)
                Spacer(Modifier.height(2.dp))
                OText(coordsText, 10.sp, Cream.copy(alpha = 0.72f), FontWeight.Medium, spacing = 0.4.sp)
            }
            Spacer(Modifier.width(8.dp))
            OrbitKey(Modifier.width(56.dp).height(36.dp), circle = false, accent = Amber, onClick = onAddUrl) {
                OText("+ URL", 11.sp, Cream, FontWeight.Bold, spacing = 0.4.sp)
            }
            Spacer(Modifier.width(6.dp))
            OrbitKey(Modifier.width(38.dp).height(36.dp), circle = false, accent = Amber, onClick = onOpenBrowser) {
                OText("🌍", 15.sp, Cream, FontWeight.Bold)
            }
            Spacer(Modifier.width(6.dp))
            OrbitKey(Modifier.width(38.dp).height(36.dp), circle = false, accent = Amber, onClick = onOpenList) {
                GlyphIcon(Glyph.LIST, Cream, Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HudChip(feedLabel, Amber, dot = Amber, pulse = beat)
            HudChip(countText, CyanC, dot = null, pulse = null)
            if (micActive) {
                HudChip("LIVE BEAT", CyanC, dot = CyanC, pulse = beat)
            } else {
                HudChip("NO MIC · TAP", Coral, dot = Coral, pulse = null, onClick = onMicTap)
            }
        }
    }
}

@Composable
private fun HudChip(
    text: String,
    accent: Color,
    dot: Color?,
    pulse: State<Float>?,
    onClick: (() -> Unit)? = null,
) {
    val src = remember { MutableInteractionSource() }
    var m: Modifier = Modifier.drawBehind {
        val cr = CornerRadius(size.height * 0.5f)
        drawRoundRect(accent, Offset.Zero, size, cr, alpha = 0.10f)
        drawRoundRect(accent, Offset.Zero, size, cr, style = Stroke(1.dp.toPx()), alpha = 0.55f)
    }
    if (onClick != null) m = m.clickable(interactionSource = src, indication = null, onClick = onClick)
    Row(m.padding(horizontal = 9.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) {
            Spacer(
                Modifier.size(8.dp).drawBehind {
                    val k = pulse?.value ?: 0f
                    val r = size.minDimension * 0.5f
                    drawCircle(dot, radius = r * (1.5f + 0.6f * k), alpha = 0.22f + 0.2f * k)
                    drawCircle(dot, radius = r * 0.62f)
                },
            )
            Spacer(Modifier.width(6.dp))
        }
        OText(text, 10.sp, accent, FontWeight.SemiBold, spacing = 0.5.sp)
    }
}

// ═════════════════════════ 2. КАРТОЧКА ЭФИРА ═════════════════════════

/**
 * @param bands     спектр из MusicPulse (значения 0..1); массив читается каждый кадр, его
 *                  можно мутировать «на месте» без рекомпозиции
 * @param beatFlash 0..1, вспышка на ударе
 */
@Composable
fun OrbitBroadcastCard(
    waveName: String,
    freqMhz: Float,
    subtitle: String,
    bands: FloatArray,
    beatFlash: Float,
    modifier: Modifier = Modifier,
) {
    val beat = rememberUpdatedState(beatFlash)
    val tick = rememberFrameTick()
    val freqText = remember((freqMhz * 10f + 0.5f).toInt()) {
        String.format(Locale.US, "%.1f MHz", freqMhz)
    }

    Column(
        modifier
            .fillMaxWidth()
            .glassPanel(18.dp, beat)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                OText(waveName, 14.sp, Amber, FontWeight.Bold, spacing = 0.4.sp)
                Spacer(Modifier.height(2.dp))
                OText(subtitle, 12.sp, Cream.copy(alpha = 0.78f), FontWeight.Normal)
            }
            Spacer(Modifier.width(10.dp))
            OText(freqText, 15.sp, Coral, FontWeight.Bold, spacing = 0.3.sp)
        }
        Spacer(Modifier.height(8.dp))
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val mid = h * 0.5f
                    val cols = min(160, max(2, (w / 3.dp.toPx()).toInt()))
                    val ys = FloatArray(cols + 1)
                    val nb = bands.size
                    val sm = FloatArray(nb)
                    val path = Path()
                    val mirror = Path()
                    val grad = Brush.horizontalGradient(
                        0f to CyanC, 0.45f to CyanC, 0.55f to Coral, 1f to Coral,
                        startX = 0f, endX = w,
                    )
                    val glowS = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val coreS = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val thinS = Stroke(1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val gridStroke = 0.7.dp.toPx()
                    val norm = 2.2f / (1f + nb * 0.28f)
                    val ampMax = h * 0.44f

                    onDrawBehind {
                        val t = tick.longValue * 1e-9f
                        val bt = beat.value.coerceIn(0f, 1f)

                        // сетка
                        for (i in 1..9) {
                            val gx = w * i / 10f
                            drawLine(Amber, Offset(gx, 0f), Offset(gx, h), gridStroke, alpha = 0.05f)
                        }
                        drawLine(Amber, Offset(0f, mid), Offset(w, mid), gridStroke, alpha = 0.16f + 0.2f * bt)

                        for (b in 0 until nb) {
                            sm[b] += (bands[b].coerceIn(0f, 1f) - sm[b]) * 0.4f
                        }
                        val boost = 1f + 0.5f * bt
                        for (i in 0..cols) {
                            val x = i.toFloat() / cols
                            var a = 0.12f * sin(x * 5f * TWO_PI + t * 2f)
                            for (b in 0 until nb) {
                                val fq = 1.5f + b * 1.35f
                                val sp = 1.2f + b * 0.55f
                                a += sm[b] * norm * 0.45f * sin(x * fq * TWO_PI + t * sp + b * 1.3f)
                            }
                            val env = 0.18f + 0.82f * sin(PI_F * x)
                            ys[i] = (a * boost * env).coerceIn(-1f, 1f) * ampMax
                        }
                        path.rewind()
                        mirror.rewind()
                        for (i in 0..cols) {
                            val x = w * i / cols
                            if (i == 0) {
                                path.moveTo(x, mid - ys[i])
                                mirror.moveTo(x, mid + ys[i])
                            } else {
                                path.lineTo(x, mid - ys[i])
                                mirror.lineTo(x, mid + ys[i])
                            }
                        }
                        drawPath(path, grad, alpha = 0.20f + 0.2f * bt, style = glowS)
                        drawPath(mirror, grad, alpha = 0.35f, style = thinS)
                        drawPath(path, grad, alpha = 0.95f, style = coreS)
                    }
                },
        )
    }
}

// ═════════════════════════ 3. ПУЛЬТ УПРАВЛЕНИЯ ═════════════════════════

/**
 * @param isPlaying      true → на центральной кнопке показан ❚❚, иначе ▶
 * @param volume         0..1 (громкость / подстройка)
 * @param selectedPreset индекс выбранного пресета
 */
@Composable
fun OrbitControlDeck(
    isPlaying: Boolean,
    volume: Float,
    selectedPreset: Int,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onStationList: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onPresetSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    beatFlash: Float = 0f,
    presets: List<String> = ORBIT_DEFAULT_PRESETS,
    sliderLabel: String = "VOL",
) {
    val beat = rememberUpdatedState(beatFlash)
    val pctText = remember((volume * 100f).toInt()) { "${(volume * 100f).toInt()}%" }

    Column(
        modifier
            .fillMaxWidth()
            .glassPanel(22.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OrbitKey(Modifier.size(54.dp), circle = true, accent = Amber, onClick = onPrev) {
                GlyphIcon(Glyph.PREV, Cream, Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            OrbitKey(
                Modifier.size(80.dp), circle = true, accent = Coral, tint = 0.55f,
                glowBase = 0.45f, glow = beat, onClick = onPlayPause,
            ) {
                GlyphIcon(if (isPlaying) Glyph.PAUSE else Glyph.PLAY, Cream, Modifier.size(32.dp))
            }
            Spacer(Modifier.width(12.dp))
            OrbitKey(Modifier.size(54.dp), circle = true, accent = Amber, onClick = onNext) {
                GlyphIcon(Glyph.NEXT, Cream, Modifier.size(22.dp))
            }
            Spacer(Modifier.weight(1f))
            OrbitKey(Modifier.width(118.dp).height(54.dp), circle = false, accent = Amber, onClick = onStationList) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    OText("STATION LIST", 11.sp, Cream, FontWeight.Bold, spacing = 0.5.sp)
                    OText("/ BAND", 10.sp, Amber, FontWeight.SemiBold, spacing = 0.5.sp)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OText(sliderLabel, 10.sp, Amber.copy(alpha = 0.85f), FontWeight.Bold, spacing = 1.sp)
            Spacer(Modifier.weight(1f))
            OText(pctText, 10.sp, Cream, FontWeight.SemiBold)
        }
        OrbitSlider(volume, onVolumeChange, beat, Modifier.fillMaxWidth())

        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (i in presets.indices) {
                PresetChip(
                    label = presets[i],
                    dot = PRESET_DOTS[i % PRESET_DOTS.size],
                    selected = i == selectedPreset,
                    onClick = { onPresetSelect(i) },
                )
            }
        }
    }
}

@Composable
private fun PresetChip(label: String, dot: Color, selected: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier
            .drawBehind {
                val cr = CornerRadius(size.height * 0.5f)
                if (selected) {
                    drawRoundRect(Amber, Offset.Zero, size, cr, alpha = 0.16f)
                    drawRoundRect(Amber, Offset.Zero, size, cr, style = Stroke(1.3.dp.toPx()), alpha = 0.95f)
                } else {
                    drawRoundRect(Color.Black, Offset.Zero, size, cr, alpha = 0.35f)
                    drawRoundRect(Amber, Offset.Zero, size, cr, style = Stroke(1.dp.toPx()), alpha = 0.28f)
                }
                val c = Offset(14.dp.toPx(), size.height * 0.5f)
                drawCircle(dot, radius = 7.dp.toPx(), center = c, alpha = if (selected) 0.30f else 0.16f)
                drawCircle(dot, radius = 3.2.dp.toPx(), center = c, alpha = if (selected) 1f else 0.75f)
            }
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .padding(start = 28.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
    ) {
        OText(
            label, 12.sp,
            if (selected) Cream else Amber.copy(alpha = 0.75f),
            FontWeight.SemiBold,
        )
    }
}

@Composable
private fun OrbitSlider(
    value: Float,
    onChange: (Float) -> Unit,
    beat: State<Float>,
    modifier: Modifier = Modifier,
) {
    val v = rememberUpdatedState(value.coerceIn(0f, 1f))
    val cb = rememberUpdatedState(onChange)
    Spacer(
        modifier
            .height(36.dp)
            .pointerInput(Unit) {
                val pad = 14.dp.toPx()
                detectTapGestures { o ->
                    cb.value(((o.x - pad) / (size.width - 2f * pad)).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                val pad = 14.dp.toPx()
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    cb.value(((change.position.x - pad) / (size.width - 2f * pad)).coerceIn(0f, 1f))
                }
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val pad = 14.dp.toPx()
                val cy = h * 0.5f
                val trackH = 6.dp.toPx()
                val trackW = w - 2f * pad
                val cr = CornerRadius(trackH * 0.5f)
                val grad = Brush.horizontalGradient(0f to Amber, 1f to Coral, startX = pad, endX = pad + trackW)
                val groove = Brush.verticalGradient(
                    0f to Color(0xFF080706), 1f to Color(0xFF2C2824),
                    startY = cy - trackH * 0.5f, endY = cy + trackH * 0.5f,
                )
                val rimS = Stroke(0.8.dp.toPx())
                val tickW = 1.dp.toPx()
                val r = 9.dp.toPx()
                val tickTop = cy + 8.dp.toPx()
                val tickBot = cy + 12.dp.toPx()

                onDrawBehind {
                    val p = v.value
                    val bt = beat.value
                    val fx = pad + trackW * p
                    drawRoundRect(groove, Offset(pad, cy - trackH * 0.5f), Size(trackW, trackH), cr)
                    drawRoundRect(Amber, Offset(pad, cy - trackH * 0.5f), Size(trackW, trackH), cr, style = rimS, alpha = 0.25f)
                    val fw = max(trackH, fx - pad)
                    drawRoundRect(grad, Offset(pad, cy - trackH * 1.2f), Size(fw, trackH * 2.4f), CornerRadius(trackH * 1.2f), alpha = 0.18f + 0.15f * bt)
                    drawRoundRect(grad, Offset(pad, cy - trackH * 0.5f), Size(fw, trackH), cr)
                    for (i in 0..20) {
                        val tx = pad + trackW * i / 20f
                        val on = tx <= fx
                        drawLine(
                            if (on) Amber else Cream, Offset(tx, tickTop), Offset(tx, if (i % 5 == 0) tickBot + 2.dp.toPx() else tickBot),
                            tickW, alpha = if (on) 0.65f else 0.22f,
                        )
                    }
                    val c = Offset(fx, cy)
                    drawCircle(Coral, radius = r * (2.0f + 0.4f * bt), center = c, alpha = 0.12f)
                    drawCircle(Amber, radius = r * 1.45f, center = c, alpha = 0.22f)
                    drawCircle(Color(0xFF1A1714), radius = r, center = c)
                    drawCircle(Amber, radius = r, center = c, style = Stroke(1.6.dp.toPx()), alpha = 0.95f)
                    drawCircle(Coral, radius = r * 0.5f, center = c)
                    drawCircle(Cream, radius = r * 0.2f, center = c)
                }
            },
    )
}

// ═════════════════════════ Общие строительные блоки ═════════════════════════

private enum class Glyph { PREV, NEXT, PLAY, PAUSE, BACK, LIST }

@Composable
private fun OText(
    text: String,
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Medium,
    modifier: Modifier = Modifier,
    spacing: TextUnit = 0.sp,
    maxLines: Int = 1,
) {
    BasicText(
        text,
        modifier,
        TextStyle(color = color, fontSize = size, fontWeight = weight, letterSpacing = spacing),
        overflow = TextOverflow.Ellipsis,
        maxLines = maxLines,
    )
}

@Composable
private fun rememberFrameTick(): MutableLongState {
    val tick = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val onFrame: (Long) -> Unit = { tick.longValue = it }
        while (isActive) withFrameNanos(onFrame)
    }
    return tick
}

/** Стеклянная панель: тёмный градиент + золотисто-коралловая окантовка. */
private fun Modifier.glassPanel(corner: Dp, flash: State<Float> = NoGlow): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val cr = CornerRadius(corner.toPx())
    val full = Size(w, h)
    val fill = Brush.verticalGradient(0f to Color(0xCC2B2723), 1f to Color(0xCC12100E), startY = 0f, endY = h)
    val border = Brush.linearGradient(
        0f to Amber.copy(alpha = 0.95f), 0.5f to Amber.copy(alpha = 0.35f), 1f to Coral.copy(alpha = 0.6f),
        start = Offset.Zero, end = Offset(w, h),
    )
    val hiH = h * 0.4f
    val hi = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.10f), 1f to Color.Transparent, startY = 0f, endY = hiH)
    val line = Stroke(1.dp.toPx())
    val glow = Stroke(4.dp.toPx())
    onDrawBehind {
        val f = flash.value
        drawRoundRect(fill, Offset.Zero, full, cr)
        drawRoundRect(hi, Offset.Zero, Size(w, hiH), cr)
        drawRoundRect(border, Offset.Zero, full, cr, alpha = 0.12f + 0.30f * f, style = glow)
        drawRoundRect(border, Offset.Zero, full, cr, alpha = 0.75f + 0.25f * f, style = line)
    }
}

/** Объёмная клавиша: тень, боковая грань, лицевая грань, ободок, блик, неоновое свечение. */
private fun Modifier.keyFace(
    circle: Boolean,
    accent: Color,
    tint: Float,
    glowBase: Float,
    pressed: State<Boolean>,
    glow: State<Float>,
): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val m = min(w, h)
    val depth = m * 0.07f
    val bh = h - depth
    val bw = if (circle) min(w, bh) else w
    val x0 = (w - bw) * 0.5f
    val corner = if (circle) bw * 0.5f else min(bw, bh) * 0.28f
    val cr = CornerRadius(corner)
    val bodySize = Size(bw, bh)
    val face = lerp(Color(0xFF3E3832), accent, tint)
    val faceDark = lerp(Color(0xFF14110F), accent, tint * 0.45f)
    val topBrush = Brush.verticalGradient(
        0f to face, 0.55f to lerp(face, faceDark, 0.6f), 1f to faceDark,
        startY = 0f, endY = bh,
    )
    val sideBrush = Brush.verticalGradient(
        0f to lerp(faceDark, Color.Black, 0.35f), 1f to Color.Black,
        startY = depth, endY = depth + bh,
    )
    val rimBrush = Brush.verticalGradient(
        0f to accent.copy(alpha = 0.95f), 1f to accent.copy(alpha = 0.25f),
        startY = 0f, endY = bh,
    )
    val hiH = bh * 0.55f
    val hiBrush = Brush.verticalGradient(
        0f to Color.White.copy(alpha = 0.34f), 1f to Color.Transparent,
        startY = 0f, endY = hiH,
    )
    val gc = Offset(w * 0.5f, bh * 0.5f)
    val glowR = m * 0.95f
    val glowBrush = Brush.radialGradient(
        0f to accent.copy(alpha = 0.55f), 1f to Color.Transparent,
        center = gc, radius = glowR,
    )
    val rim = Stroke(1.4.dp.toPx())
    val inset = 2.dp.toPx()
    val hiCorner = CornerRadius(max(0f, corner - inset))
    val hiSize = Size(bw - 2f * inset, hiH)

    onDrawBehind {
        val p = pressed.value
        val g = glow.value
        val dy = if (p) depth * 0.75f else 0f
        val ga = (glowBase + (1f - glowBase) * g).coerceIn(0f, 1f) * (if (p) 1f else 0.85f)
        drawCircle(glowBrush, radius = glowR, center = gc, alpha = ga)
        drawRoundRect(Color.Black, Offset(x0, depth * 1.6f), bodySize, cr, alpha = 0.45f)
        drawRoundRect(sideBrush, Offset(x0, depth), bodySize, cr)
        translate(top = dy) {
            drawRoundRect(topBrush, Offset(x0, 0f), bodySize, cr)
            drawRoundRect(hiBrush, Offset(x0 + inset, inset), hiSize, hiCorner)
            drawRoundRect(rimBrush, Offset(x0, 0f), bodySize, cr, style = rim)
        }
    }
}

@Composable
private fun OrbitKey(
    modifier: Modifier,
    circle: Boolean,
    accent: Color,
    onClick: () -> Unit,
    tint: Float = 0f,
    glowBase: Float = 0.0f,
    glow: State<Float> = NoGlow,
    content: @Composable BoxScope.() -> Unit,
) {
    val pressed = remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .keyFace(circle, accent, tint, glowBase, pressed, glow)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed.value = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        tryAwaitRelease()
                        pressed.value = false
                    },
                    onTap = { click() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val depth = size.minDimension * 0.07f
                    translationY = (if (pressed.value) depth * 0.75f else 0f) - depth * 0.5f
                },
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

@Composable
private fun GlyphIcon(glyph: Glyph, color: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val sw = max(1.6.dp.toPx(), w * 0.09f)
            val tri = Path()
            when (glyph) {
                Glyph.PLAY -> {
                    tri.moveTo(w * 0.30f, h * 0.16f)
                    tri.lineTo(w * 0.30f, h * 0.84f)
                    tri.lineTo(w * 0.86f, h * 0.50f)
                    tri.close()
                }
                Glyph.PREV -> {
                    tri.moveTo(w * 0.84f, h * 0.18f)
                    tri.lineTo(w * 0.84f, h * 0.82f)
                    tri.lineTo(w * 0.36f, h * 0.50f)
                    tri.close()
                }
                Glyph.NEXT -> {
                    tri.moveTo(w * 0.16f, h * 0.18f)
                    tri.lineTo(w * 0.16f, h * 0.82f)
                    tri.lineTo(w * 0.64f, h * 0.50f)
                    tri.close()
                }
                else -> {}
            }
            val glowS = Stroke(sw * 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val barSize = Size(w * 0.10f, h * 0.64f)
            val barCr = CornerRadius(w * 0.03f)
            val pauseSize = Size(w * 0.17f, h * 0.64f)
            val pauseCr = CornerRadius(w * 0.05f)

            onDrawBehind {
                when (glyph) {
                    Glyph.PLAY -> {
                        drawPath(tri, color, alpha = 0.30f, style = glowS)
                        drawPath(tri, color)
                    }
                    Glyph.PREV -> {
                        drawPath(tri, color, alpha = 0.30f, style = glowS)
                        drawPath(tri, color)
                        drawRoundRect(color, Offset(w * 0.14f, h * 0.18f), barSize, barCr)
                    }
                    Glyph.NEXT -> {
                        drawPath(tri, color, alpha = 0.30f, style = glowS)
                        drawPath(tri, color)
                        drawRoundRect(color, Offset(w * 0.76f, h * 0.18f), barSize, barCr)
                    }
                    Glyph.PAUSE -> {
                        drawRoundRect(color, Offset(w * 0.22f, h * 0.18f), pauseSize, pauseCr)
                        drawRoundRect(color, Offset(w * 0.61f, h * 0.18f), pauseSize, pauseCr)
                    }
                    Glyph.BACK -> {
                        drawLine(color, Offset(w * 0.80f, h * 0.50f), Offset(w * 0.20f, h * 0.50f), sw, StrokeCap.Round)
                        drawLine(color, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.46f, h * 0.24f), sw, StrokeCap.Round)
                        drawLine(color, Offset(w * 0.20f, h * 0.50f), Offset(w * 0.46f, h * 0.76f), sw, StrokeCap.Round)
                    }
                    Glyph.LIST -> {
                        drawLine(color, Offset(w * 0.16f, h * 0.26f), Offset(w * 0.84f, h * 0.26f), sw, StrokeCap.Round)
                        drawLine(color, Offset(w * 0.16f, h * 0.50f), Offset(w * 0.84f, h * 0.50f), sw, StrokeCap.Round)
                        drawLine(color, Offset(w * 0.16f, h * 0.74f), Offset(w * 0.84f, h * 0.74f), sw, StrokeCap.Round)
                    }
                }
            }
        },
    )
}
