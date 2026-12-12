package com.invisible.app.ui.screens

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.invisible.app.audio.AudioEngine
import com.invisible.app.compass.CompassEngine
import com.invisible.app.compass.CompassGnssCourse
import com.invisible.app.compass.CompassLocation
import com.invisible.app.compass.CompassSensors
import com.invisible.app.compass.DEG2RAD
import com.invisible.app.compass.angleDiff
import com.invisible.app.data.datastore.SettingsRepository
import com.invisible.app.ui.components.Neon3DTextButton
import com.invisible.app.ui.theme.BgVoid
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.TextSecondary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Два режима одного потока CompassReading. Любой неизвестный id (в том числе старый) даёт [ARROW]. */
private enum class CompassMode(val id: String, val title: String, val description: String) {
    ARROW(
        "arrow", "Стрелка",
        "Круг неподвижен, N сверху. Стрелка показывает на север и слегка перелетает при повороте. Пузырёк в центре — наклон телефона."
    ),
    MAGNET(
        "magnet", "Магнит",
        "Силовые линии: в норме 25–65 мкТл текут спокойно, при помехе гнутся к (Bx, By) и сгущаются. Толщина — Bz, метка на шкале держит пик 1.5 с."
    );

    companion object {
        fun fromId(id: String?): CompassMode = entries.firstOrNull { it.id == id } ?: ARROW
    }
}

private val Accent = NeonAmber
private val Cyan = NeonCyan

@Composable
fun CompassScreen(
    onBack: () -> Unit,
    lastLocation: CompassLocation? = null,
    gnssCourse: CompassGnssCourse? = null,
    onMagneticAnomaly: ((Float) -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val anomalyCallback by rememberUpdatedState(onMagneticAnomaly)

    val sensors = remember { CompassSensors(context) }
    val engine = remember {
        CompassEngine(sensors.reading).also { en ->
            en.onMagneticAnomaly = { v -> anomalyCallback?.invoke(v) }
            en.onCardinalTick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        }
    }
    val gfx = remember(density) { Gfx(density, textMeasurer) }

    // выбранный режим: null, пока не прочитан из DataStore (до этого рисуется только фон)
    var mode by remember { mutableStateOf<CompassMode?>(null) }
    var prevMode by remember { mutableStateOf(CompassMode.ARROW) }
    val blend = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        val saved = CompassMode.fromId(SettingsRepository.compassMode(context).first())
        mode = saved
        prevMode = saved
    }

    LaunchedEffect(lastLocation) { engine.setLocation(lastLocation) }
    LaunchedEffect(gnssCourse) { engine.gnssCourse = gnssCourse }

    // датчики и Fused-клиент: подписка по жизненному циклу, отписка в onDispose
    DisposableEffect(sensors) {
        val owner = context.findLifecycleOwner()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> sensors.start()
                Lifecycle.Event.ON_PAUSE -> sensors.stop()
                else -> Unit
            }
        }
        if (owner != null) owner.lifecycle.addObserver(observer) else sensors.start()
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            sensors.stop()
        }
    }

    // единый кадровый цикл: dt берётся из времени кадра, поэтому 24–120 Гц ведут себя одинаково
    LaunchedEffect(engine) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                last = now
                engine.step(dt)
            }
        }
    }

    // переключение режима: датчики не перезапускаются, меняется только кроссфейд 250 мс
    fun select(m: CompassMode) {
        val current = mode ?: return
        if (m == current) return
        prevMode = current
        mode = m
        scope.launch {
            blend.snapTo(0f)
            blend.animateTo(1f, tween(250, easing = FastOutSlowInEasing))
        }
        scope.launch { SettingsRepository.setCompassMode(context, m.id) }
    }

    val selected = mode ?: CompassMode.ARROW

    Box(
        Modifier
            .fillMaxSize()
            .background(BgVoid)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Neon3DTextButton(
                    text = "Назад",
                    color = Cyan,
                    onClick = {
                        AudioEngine.click()
                        onBack()
                    }
                )
                Text(
                    text = "Compass",
                    style = TextStyle(color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                )
            }

            // единственный Canvas: оба режима рисуются в нём, переключение — перекрёстное затухание 250 мс
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                @Suppress("UNUSED_VARIABLE")
                val tick = engine.frame // подписка на кадр только в фазе отрисовки
                val m = mode ?: return@Canvas
                if (!engine.ready) return@Canvas
                val b = blend.value
                if (b < 1f) drawMode(gfx, engine, prevMode, 1f - b)
                drawMode(gfx, engine, m, b)
            }

            if (!sensors.hasRotationSensor) {
                Text(
                    text = "Датчик ориентации недоступен на этом устройстве",
                    style = BodyStyle.copy(color = Accent, fontSize = 12.sp),
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            } else if (selected == CompassMode.MAGNET && !sensors.hasMagnetometer) {
                Text(
                    text = "Магнитометр недоступен на этом устройстве",
                    style = BodyStyle.copy(color = Accent, fontSize = 12.sp),
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            ModeSwitch(selected = selected, onSelect = { select(it) })

            // описание активного режима: от угла не зависит, не перекомпонуется; 3 строки зарезервированы,
            // чтобы Canvas не менял высоту при переключении
            Text(
                text = selected.description,
                modifier = Modifier.padding(top = 10.dp),
                style = BodyStyle.copy(color = TextSecondary, fontSize = 13.sp),
                minLines = 3,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Компактный переключатель из двух вариантов. */
@Composable
private fun ModeSwitch(selected: CompassMode, onSelect: (CompassMode) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.4.dp, Cyan.copy(alpha = 0.6f), shape)
    ) {
        CompassMode.entries.forEach { m ->
            ModeSegment(
                title = m.title,
                selected = m == selected,
                modifier = Modifier.weight(1f)
            ) { onSelect(m) }
        }
    }
}

@Composable
private fun ModeSegment(title: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val k by animateFloatAsState(if (selected) 1f else 0f, tween(250))
    Box(
        modifier = modifier
            .background(Cyan.copy(alpha = 0.06f + 0.18f * k))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = Color.White.copy(alpha = 0.7f + 0.3f * k),
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        )
    }
}

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}

// ======================================================================================
// Графика. Все Paint/Path/Stroke/TextLayout создаются один раз в Gfx; в onDraw аллокаций нет.
// ======================================================================================

private const val GLYPHS = "0123456789°+−."
private const val G_DEG = 10
private const val G_DOT = 13

/** Мелкие глифы для компонент Bx / By / Bz: «0123456789+−.». */
private const val S_GLYPHS = "0123456789+−."
private const val S_PLUS = 10
private const val S_MINUS = 11
private const val S_DOT = 12

/** Силовые линии «Магнита»: 6–8 кривых, FIELD_SEGS сегментов каждая. */
private const val FIELD_LINES = 7
private const val FIELD_SEGS = 36
private const val FIELD_STROKES = 6

private val RUMBS = arrayOf(
    "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
    "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
)

private class Gfx(d: Density, tm: TextMeasurer) {
    val u = d.density

    val path = Path()
    val path2 = Path()
    val buf = IntArray(8)
    val buf2 = IntArray(8)

    val sin5 = FloatArray(72) { sin(it * 5f * DEG2RAD) }
    val cos5 = FloatArray(72) { cos(it * 5f * DEG2RAD) }

    // рабочие массивы силовых линий и окно изгиба cos² (1 в центре, 0 на концах)
    val fx = FloatArray(FIELD_SEGS + 1)
    val fy = FloatArray(FIELD_SEGS + 1)
    val bell = FloatArray(FIELD_SEGS + 1) {
        val uu = -1f + 2f * it / FIELD_SEGS
        val c = cos(uu * 1.5707964f)
        c * c
    }

    val thin = Stroke(1.2f * u)
    val glow = Stroke(7f * u)
    val ring = Stroke(2f * u)

    /** Толщина линий поля по глубине Bz: от 0.9 до 2.5 dp, заранее создана. */
    val fieldStrokes: Array<Stroke> = Array(FIELD_STROKES) {
        Stroke((0.9f + it * 0.32f) * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    private val bigStyle = TextStyle(
        color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"
    )
    private val cardStyle = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    private val numStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontFeatureSettings = "tnum")
    private val rumbStyle = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    private val smallStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    private val compStyle = TextStyle(
        color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"
    )

    val glyphs: Array<TextLayoutResult> = Array(GLYPHS.length) { tm.measure(GLYPHS[it].toString(), bigStyle) }
    val cell: Float = (0..9).maxOf { glyphs[it].size.width }.toFloat()

    val sGlyphs: Array<TextLayoutResult> = Array(S_GLYPHS.length) { tm.measure(S_GLYPHS[it].toString(), compStyle) }
    val sCell: Float = (0..9).maxOf { sGlyphs[it].size.width }.toFloat()

    val cardLetters: Array<TextLayoutResult> = Array(4) { tm.measure("NESW"[it].toString(), cardStyle) }
    val numLabels: Array<TextLayoutResult> = Array(12) { tm.measure((it * 30).toString(), numStyle) }
    val rumbs: Array<TextLayoutResult> = Array(16) { tm.measure(RUMBS[it], rumbStyle) }

    val lblMag = tm.measure("МАГН.", smallStyle)
    val lblTrue = tm.measure("ИСТ.", smallStyle)
    val unitUt = tm.measure("мкТл", smallStyle)
    val lblBx = tm.measure("Bx", smallStyle)
    val lblBy = tm.measure("By", smallStyle)
    val lblBz = tm.measure("Bz", smallStyle)

    fun advance(gi: Int): Float = if (gi <= 9) cell else glyphs[gi].size.width.toFloat()

    fun rowWidth(n: Int): Float {
        var t = 0f
        for (i in 0 until n) t += advance(buf[i])
        return t
    }

    fun sAdvance(gi: Int): Float = if (gi <= 9) sCell else sGlyphs[gi].size.width.toFloat()

    fun sRowWidth(n: Int): Float {
        var t = 0f
        for (i in 0 until n) t += sAdvance(buf2[i])
        return t
    }

    /** Трёхзначный курс и знак градуса. Возвращает число глифов. */
    fun putHeading(deg: Float): Int {
        val v = (deg + 0.5f).toInt() % 360
        buf[0] = v / 100
        buf[1] = (v / 10) % 10
        buf[2] = v % 10
        buf[3] = G_DEG
        return 4
    }

    /** |B| с одним знаком после запятой, например «48.3». */
    fun putField(ut: Float): Int {
        val v = (ut * 10f + 0.5f).toInt().coerceIn(0, 9999)
        val ip = v / 10
        var n = 0
        if (ip >= 100) buf[n++] = ip / 100
        if (ip >= 10) buf[n++] = (ip / 10) % 10
        buf[n++] = ip % 10
        buf[n++] = G_DOT
        buf[n++] = v % 10
        return n
    }

    /** Компонента со знаком и одним знаком после запятой, например «−41.0». Пишет в [buf2]. */
    fun putComponent(v: Float): Int {
        val t = (abs(v) * 10f + 0.5f).toInt().coerceAtMost(9999)
        val ip = t / 10
        var n = 0
        buf2[n++] = if (v < 0f && t != 0) S_MINUS else S_PLUS
        if (ip >= 100) buf2[n++] = ip / 100
        if (ip >= 10) buf2[n++] = (ip / 10) % 10
        buf2[n++] = ip % 10
        buf2[n++] = S_DOT
        buf2[n++] = t % 10
        return n
    }
}

private fun Color.al(k: Float): Color = copy(alpha = (alpha * k).coerceIn(0f, 1f))

private fun DrawScope.drawCentered(lr: TextLayoutResult, cx: Float, cy: Float, color: Color) {
    drawText(lr, color = color, topLeft = Offset(cx - lr.size.width / 2f, cy - lr.size.height / 2f))
}

private fun DrawScope.drawGlyphRowAt(g: Gfx, n: Int, left: Float, cy: Float, color: Color) {
    var x = left
    for (i in 0 until n) {
        val gi = g.buf[i]
        val lr = g.glyphs[gi]
        val adv = g.advance(gi)
        drawText(
            lr,
            color = color,
            topLeft = Offset(x + (adv - lr.size.width) / 2f, cy - lr.size.height / 2f)
        )
        x += adv
    }
}

private fun DrawScope.drawGlyphRow(g: Gfx, n: Int, cx: Float, cy: Float, color: Color) {
    drawGlyphRowAt(g, n, cx - g.rowWidth(n) / 2f, cy, color)
}

private fun DrawScope.drawMode(g: Gfx, e: CompassEngine, mode: CompassMode, a: Float) {
    when (mode) {
        CompassMode.ARROW -> drawArrowMode(g, e, a)
        CompassMode.MAGNET -> drawMagnetMode(g, e, a)
    }
}

/** Циферблат: тик каждые 5°, цифры и буквы по радиусу. [azDeg] — курс, который стоит под визиром. */
private fun DrawScope.drawDial(g: Gfx, cx: Float, cy: Float, r: Float, azDeg: Float, a: Float, ring: Color) {
    val u = g.u
    val c = Offset(cx, cy)
    val rot = -azDeg * DEG2RAD
    val cr = cos(rot)
    val sr = sin(rot)

    drawCircle(ring.al(0.10f * a), r + 3f * u, c, style = g.glow)
    drawCircle(ring.al(0.85f * a), r, c, style = g.thin)
    drawCircle(Cyan.al(0.22f * a), r * 0.80f, c, style = g.thin)

    for (i in 0 until 72) {
        val sn = g.sin5[i] * cr + g.cos5[i] * sr
        val cs = g.cos5[i] * cr - g.sin5[i] * sr
        val len: Float
        val width: Float
        val col: Color
        when {
            i == 0 -> {
                len = 0.17f; width = 3f * u; col = Accent.al(a)
            }
            i % 18 == 0 -> {
                len = 0.17f; width = 2.4f * u; col = Cyan.al(0.95f * a)
            }
            i % 6 == 0 -> {
                len = 0.11f; width = 1.8f * u; col = Cyan.al(0.75f * a)
            }
            i % 2 == 0 -> {
                len = 0.07f; width = 1.2f * u; col = Cyan.al(0.5f * a)
            }
            else -> {
                len = 0.045f; width = 1f * u; col = Cyan.al(0.32f * a)
            }
        }
        drawLine(
            col,
            Offset(cx + r * sn, cy - r * cs),
            Offset(cx + r * (1f - len) * sn, cy - r * (1f - len) * cs),
            width
        )
    }

    // буквы и цифры каждые 30°, развёрнуты по радиусу вместе с циферблатом
    val labelR = r * 0.66f
    for (j in 0 until 12) {
        val lr = if (j % 3 == 0) g.cardLetters[j / 3] else g.numLabels[j]
        val color = when {
            j == 0 -> Accent.al(a)
            j % 3 == 0 -> Color.White.al(0.95f * a)
            else -> Color.White.al(0.6f * a)
        }
        rotate(degrees = j * 30f - azDeg, pivot = c) {
            drawText(
                lr,
                color = color,
                topLeft = Offset(cx - lr.size.width / 2f, cy - labelR - lr.size.height / 2f)
            )
        }
    }
}

/** Неподвижный верхний визир: треугольник остриём вниз, остриё в точке (cx, tipY). */
private fun DrawScope.drawVisor(g: Gfx, cx: Float, tipY: Float, a: Float) {
    val u = g.u
    g.path.reset()
    g.path.moveTo(cx, tipY)
    g.path.lineTo(cx - 7f * u, tipY - 13f * u)
    g.path.lineTo(cx + 7f * u, tipY - 13f * u)
    g.path.close()
    drawPath(g.path, Color.White.al(0.95f * a))
}

/** Метка курса движения GNSS: полое колечко снаружи циферблата (только когда курс уверенный). */
private fun DrawScope.drawGnssMarker(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val gd = e.gnssDeg
    if (gd.isNaN()) return
    val ph = angleDiff(gd, e.headingDeg) * DEG2RAD
    drawCircle(
        Color.White.al(0.85f * a), 4.5f * g.u,
        Offset(cx + r * 1.09f * sin(ph), cy - r * 1.09f * cos(ph)),
        style = g.thin
    )
}

/** Курс цифрами, румб и подпись МАГН./ИСТ. под кольцом. */
private fun DrawScope.drawReadout(g: Gfx, e: CompassEngine, deg: Float, cx: Float, h: Float, ringBottom: Float, a: Float) {
    val room = h - ringBottom
    val n = g.putHeading(deg)
    drawGlyphRow(g, n, cx, ringBottom + room * 0.40f, Color.White.al(0.95f * a))
    val rumb = g.rumbs[((deg + 11.25f) / 22.5f).toInt() % 16]
    val y2 = ringBottom + room * 0.80f
    drawCentered(rumb, cx - 30f * g.u, y2, Cyan.al(0.95f * a))
    drawCentered(if (e.isTrue) g.lblTrue else g.lblMag, cx + 30f * g.u, y2, Color.White.al(0.65f * a))
}

/** Кольцо пузырька уровня (под стрелкой): приглушается, когда телефон стоит вертикально. */
private fun DrawScope.drawLevelRing(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val rr = r * 0.18f
    val k = ((abs(e.levelZ) - 0.6f) / 0.3f).coerceIn(0.25f, 1f)
    drawCircle(Cyan.al(0.45f * a * k), rr, Offset(cx, cy), style = g.thin)
    drawLine(Cyan.al(0.25f * a * k), Offset(cx - rr, cy), Offset(cx + rr, cy), 1f * g.u)
    drawLine(Cyan.al(0.25f * a * k), Offset(cx, cy - rr), Offset(cx, cy + rr), 1f * g.u)
}

/** Сам пузырёк (над стрелкой): уходит к верхней стороне по данным уровня из CompassReading. */
private fun DrawScope.drawLevelDot(e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val rr = r * 0.18f
    val k = ((abs(e.levelZ) - 0.6f) / 0.3f).coerceIn(0.25f, 1f)
    var bu = e.levelX / 0.26f
    var bv = -e.levelY / 0.26f
    val bm = hypot(bu, bv)
    if (bm > 1f) {
        bu /= bm; bv /= bm
    }
    val br = rr * 0.28f
    val range = rr - br
    drawCircle(Cyan.al(0.95f * a * k), br, Offset(cx + bu * range, cy + bv * range))
}

// ---------- 1. Стрелка ----------
private fun DrawScope.drawArrowMode(g: Gfx, e: CompassEngine, a: Float) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val c = Offset(cx, cy)

    drawDial(g, cx, cy, r, 0f, a, Cyan)
    drawLevelRing(g, e, cx, cy, r, a)

    rotate(degrees = -e.arrowDeg, pivot = c) {
        g.path.reset()
        g.path.moveTo(cx, cy - r * 0.66f)
        g.path.lineTo(cx - r * 0.10f, cy)
        g.path.lineTo(cx + r * 0.10f, cy)
        g.path.close()
        drawPath(g.path, Accent.al(0.95f * a))

        g.path2.reset()
        g.path2.moveTo(cx, cy + r * 0.66f)
        g.path2.lineTo(cx - r * 0.10f, cy)
        g.path2.lineTo(cx + r * 0.10f, cy)
        g.path2.close()
        drawPath(g.path2, Cyan.al(0.30f * a))
        drawPath(g.path2, Cyan.al(0.85f * a), style = g.thin)
    }
    drawCircle(Color.White.al(0.9f * a), 3.5f * g.u, c)
    drawLevelDot(e, cx, cy, r, a)

    drawReadout(g, e, e.arrowDeg, cx, h, cy + r, a)
}

// ---------- 2. Магнит ----------
private fun DrawScope.drawMagnetMode(g: Gfx, e: CompassEngine, a: Float) {
    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val k = e.anomaly01
    val tint = lerp(Cyan, Accent, k)

    // шкала на втором плане: тот же круг, что у «Стрелки», но приглушён
    drawDial(g, cx, cy, r, e.headingDeg, a * 0.32f, tint)
    drawGnssMarker(g, e, cx, cy, r, a * 0.5f)
    drawVisor(g, cx, cy - r + 1f * u, a * 0.5f)

    // нет измерений магнитометра: показываем только шкалу, чтобы не рисовать фальшивые 0.0 мкТл
    if (!e.fieldReady) return

    drawFieldLines(g, e, a, cx, cy, r, w)

    // одиночная волна от центра при резком скачке |B|
    val wv = e.wave01
    if (wv > 0.02f) {
        val rad = r * (0.10f + 1.02f * (1f - wv * wv))
        drawCircle(Accent.al(wv * wv * 0.9f * a), rad, Offset(cx, cy), style = g.ring)
    }

    val room = h - (cy + r)
    val yMain = cy + r + room * 0.28f
    val yComp = cy + r + room * 0.58f
    val yGauge = cy + r + room * 0.84f

    // |B| в мкТл
    val n = g.putField(e.fieldUt)
    val rowW = g.rowWidth(n)
    val unitW = g.unitUt.size.width.toFloat()
    val gap = 8f * u
    val left = cx - (rowW + gap + unitW) / 2f
    drawGlyphRowAt(g, n, left, yMain, lerp(Color.White, Accent, k).al(0.95f * a))
    drawCentered(g.unitUt, left + rowW + gap + unitW / 2f, yMain + 6f * u, Color.White.al(0.65f * a))

    // компоненты поля, мкТл
    val step = w * 0.31f
    drawComponent(g, g.lblBx, e.bxF, cx - step, yComp, a)
    drawComponent(g, g.lblBy, e.byF, cx, yComp, a)
    drawComponent(g, g.lblBz, e.bzF, cx + step, yComp, a)

    drawGauge(g, e, a, cx, yGauge, w * 0.70f, tint)
}

private fun DrawScope.drawComponent(g: Gfx, label: TextLayoutResult, v: Float, cx: Float, cy: Float, a: Float) {
    val n = g.putComponent(v)
    val gap = 4f * g.u
    val lw = label.size.width.toFloat()
    val left = cx - (lw + gap + g.sRowWidth(n)) / 2f
    drawText(
        label,
        color = Color.White.al(0.55f * a),
        topLeft = Offset(left, cy - label.size.height / 2f)
    )
    var x = left + lw + gap
    val color = Color.White.al(0.9f * a)
    for (i in 0 until n) {
        val gi = g.buf2[i]
        val lr = g.sGlyphs[gi]
        val adv = g.sAdvance(gi)
        drawText(
            lr,
            color = color,
            topLeft = Offset(x + (adv - lr.size.width) / 2f, cy - lr.size.height / 2f)
        )
        x += adv
    }
}

private fun gaugeX(left: Float, width: Float, ut: Float): Float = left + width * (ut / 100f).coerceIn(0f, 1f)

/**
 * Шкала |B| 0–100 мкТл: полоса земной нормы 25–65, заливка до текущего значения
 * и метка пика, которая держится ~1.5 с и потом плавно оползает к значению.
 */
private fun DrawScope.drawGauge(g: Gfx, e: CompassEngine, a: Float, cx: Float, cy: Float, width: Float, tint: Color) {
    val u = g.u
    val left = cx - width / 2f
    val sw = 6f * u

    drawLine(Cyan.al(0.18f * a), Offset(left, cy), Offset(left + width, cy), sw, StrokeCap.Round)
    drawLine(
        Cyan.al(0.38f * a),
        Offset(gaugeX(left, width, 25f), cy), Offset(gaugeX(left, width, 65f), cy), sw
    )
    if (e.fieldUt > 0.5f) {
        drawLine(tint.al(0.9f * a), Offset(left, cy), Offset(gaugeX(left, width, e.fieldUt), cy), sw, StrokeCap.Round)
    }
    val px = gaugeX(left, width, e.peakUt)
    drawLine(Color.White.al(0.9f * a), Offset(px, cy - 8f * u), Offset(px, cy + 8f * u), 2f * u)
}

/**
 * Силовые линии «Магнита». Курс линий — слева направо. В земной норме они текут спокойно;
 * чем сильнее отклонение |B| от нормы, тем сильнее линии гнутся в сторону горизонтального вектора (Bx, By),
 * сгущаются, а волна на них становится выше и короче. Вертикальная составляющая Bz задаёт глубину:
 * толщину и контраст. Весь рабочий буфер лежит в [Gfx], аллокаций в кадре нет.
 */
private fun DrawScope.drawFieldLines(g: Gfx, e: CompassEngine, a: Float, cx: Float, cy: Float, r: Float, w: Float) {
    val u = g.u
    val k = e.anomaly01
    val depth = e.depth01
    val mid = (FIELD_LINES - 1) / 2f

    val ds = w * 1.3f / FIELD_SEGS
    val spacing = r * 1.7f / (FIELD_LINES - 1) * (1f - 0.35f * k)
    val waveK = 6.2831855f / (w * 0.5f / (1f + 0.9f * k))
    val amp = r * (0.05f + 0.22f * k)

    // sin(угол вектора к оси потока) = fieldDy: поворот к вектору, непрерывный при любом направлении
    val bend = (0.08f + 0.82f * k) * e.fieldDy

    val sIdx = (depth * (FIELD_STROKES - 1) + 0.5f).toInt().coerceIn(0, FIELD_STROKES - 1)
    val stroke = g.fieldStrokes[sIdx]
    val contrast = 0.55f + 0.45f * depth
    val col = lerp(Cyan, Accent, k)
    val m = FIELD_SEGS / 2

    clipRect(0f, cy - r - 6f * u, w, cy + r + 6f * u) {
        for (i in 0 until FIELD_LINES) {
            val dist = abs(i - mid)
            val weight = 1f - dist / (mid + 1f)
            val lf = 1f - 0.30f * dist / mid // внешние линии гнутся слабее: веер
            val phase = e.wavePhase + i * 0.55f

            // проход 1: форма изгиба в локальных координатах
            var x = 0f
            var y = 0f
            g.fx[0] = 0f
            g.fy[0] = 0f
            for (j in 1..FIELD_SEGS) {
                val phi = bend * lf * g.bell[j]
                x += ds * cos(phi)
                y += ds * sin(phi)
                g.fx[j] = x
                g.fy[j] = y
            }

            // проход 2: центр линии (середина) ложится на свою полосу, добавляется бегущая волна
            val ox = cx - g.fx[m]
            val oy = cy + (i - mid) * spacing - g.fy[m]
            g.path.reset()
            g.path.moveTo(ox, oy + amp * sin(phase))
            for (j in 1..FIELD_SEGS) {
                g.path.lineTo(ox + g.fx[j], oy + g.fy[j] + amp * sin(j * ds * waveK + phase))
            }
            drawPath(g.path, col.al((0.14f + 0.62f * weight) * contrast * a), style = stroke)
        }
    }
}
