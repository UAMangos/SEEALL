package com.invisible.app.ui.screens

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Пять режимов («спутников») одного потока CompassReading. */
private enum class CompassMode(val id: String, val title: String, val description: String) {
    LIMB(
        "limb", "Лимб",
        "Вращается шкала, визир сверху неподвижен. Пузырёк показывает наклон: держите телефон ровно. Ход вязкий, без отскока."
    ),
    ARROW(
        "arrow", "Стрелка",
        "Круг неподвижен, N сверху. Стрелка указывает на север и слегка перелетает при резком повороте."
    ),
    BEARING(
        "bearing", "Пеленг",
        "Нажмите на лимб, чтобы зафиксировать цель; удержание сбрасывает. Дуга ведёт кратчайшим доворотом, у цели контур вспыхивает."
    ),
    ELECTRO(
        "electro", "Электро",
        "Лента и цифровое табло. Румб меняется с гистерезисом ±1.5°. Полоса показывает °/с, индикатор горит, когда курс устоялся."
    ),
    MAGNET(
        "magnet", "Магнит",
        "Лимб и живое поле |B|: дуги изгибаются и густеют при отклонении от нормы 25–65 мкТл. Резкий скачок даёт кольцо."
    );

    companion object {
        fun fromId(id: String?): CompassMode = entries.firstOrNull { it.id == id } ?: LIMB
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
            en.onBearingLock = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        }
    }
    val gfx = remember(density) { Gfx(density, textMeasurer) }

    // выбранный режим: null, пока не прочитан из DataStore (до этого рисуется только фон)
    var mode by remember { mutableStateOf<CompassMode?>(null) }
    var prevMode by remember { mutableStateOf(CompassMode.LIMB) }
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

    // единый кадровый цикл: dt берётся из времени кадра, поэтому 90 и 120 Гц ведут себя одинаково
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

    val selected = mode ?: CompassMode.LIMB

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

            // единственный Canvas: все режимы рисуются в нём, переключение — перекрёстное затухание 250 мс
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { if (mode == CompassMode.BEARING) engine.lockTarget() },
                            onLongPress = { if (mode == CompassMode.BEARING) engine.clearTarget() }
                        )
                    }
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompassMode.entries.forEach { m ->
                    ModeChip(title = m.title, selected = m == selected) { select(m) }
                }
            }

            // описание активного спутника: от угла не зависит, не перекомпонуется
            Text(
                text = selected.description,
                modifier = Modifier.padding(top = 10.dp),
                style = BodyStyle.copy(color = TextSecondary, fontSize = 13.sp),
                minLines = 3,
                maxLines = 3
            )
        }
    }
}

@Composable
private fun ModeChip(title: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(Cyan.copy(alpha = if (selected) 0.22f else 0.08f))
            .border(1.4.dp, Cyan.copy(alpha = if (selected) 1f else 0.4f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = title,
            style = TextStyle(
                color = Color.White.copy(alpha = if (selected) 1f else 0.7f),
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
// Графика. Все Paint/Path/TextLayout создаются один раз в Gfx; в onDraw аллокаций нет.
// ======================================================================================

private const val GLYPHS = "0123456789°+−."
private const val G_DEG = 10
private const val G_PLUS = 11
private const val G_MINUS = 12
private const val G_DOT = 13

private val RUMBS = arrayOf(
    "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
    "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
)

private class Gfx(d: Density, tm: TextMeasurer) {
    val u = d.density

    val path = Path()
    val path2 = Path()
    val buf = IntArray(8)

    val sin5 = FloatArray(72) { sin(it * 5f * DEG2RAD) }
    val cos5 = FloatArray(72) { cos(it * 5f * DEG2RAD) }

    val thin = Stroke(1.2f * u)
    val glow = Stroke(7f * u)
    val arc = Stroke(3f * u, cap = StrokeCap.Round)
    val fieldLine = Stroke(1.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

    private val bigStyle = TextStyle(
        color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"
    )
    private val cardStyle = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    private val numStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontFeatureSettings = "tnum")
    private val rumbStyle = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    private val smallStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)

    val glyphs: Array<TextLayoutResult> = Array(GLYPHS.length) { tm.measure(GLYPHS[it].toString(), bigStyle) }
    val cell: Float = (0..9).maxOf { glyphs[it].size.width }.toFloat()

    val cardLetters: Array<TextLayoutResult> = Array(4) { tm.measure("NESW"[it].toString(), cardStyle) }
    val numLabels: Array<TextLayoutResult> = Array(12) { tm.measure((it * 30).toString(), numStyle) }
    val rumbs: Array<TextLayoutResult> = Array(16) { tm.measure(RUMBS[it], rumbStyle) }

    val lblMag = tm.measure("МАГН.", smallStyle)
    val lblTrue = tm.measure("ИСТ.", smallStyle)
    val unitUt = tm.measure("мкТл", smallStyle)
    val unitDps = tm.measure("°/с", smallStyle)
    val lblSteady = tm.measure("курс устоялся", smallStyle)

    fun advance(gi: Int): Float = if (gi <= 9) cell else glyphs[gi].size.width.toFloat()

    fun rowWidth(n: Int): Float {
        var t = 0f
        for (i in 0 until n) t += advance(buf[i])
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

    /** Знаковая ошибка доворота, например «−12°». */
    fun putSigned(err: Float): Int {
        val v = abs(err).roundToInt().coerceAtMost(180)
        var n = 0
        buf[n++] = if (err < 0f) G_MINUS else G_PLUS
        if (v >= 100) buf[n++] = v / 100
        if (v >= 10) buf[n++] = (v / 10) % 10
        buf[n++] = v % 10
        buf[n++] = G_DEG
        return n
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
        CompassMode.LIMB -> drawLimbMode(g, e, a)
        CompassMode.ARROW -> drawArrowMode(g, e, a)
        CompassMode.BEARING -> drawBearingMode(g, e, a)
        CompassMode.ELECTRO -> drawElectroMode(g, e, a)
        CompassMode.MAGNET -> drawMagnetMode(g, e, a)
    }
}

/** Лимб: тик каждые 5°, цифры и буквы по радиусу. [azDeg] — курс, который стоит под визиром. */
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

    // буквы и цифры каждые 30°, развёрнуты по радиусу вместе с лимбом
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

/** Метка курса движения GNSS: полое колечко снаружи лимба (только когда курс уверенный). */
private fun DrawScope.drawGnssMarker(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val gd = e.gnssDeg
    if (gd.isNaN()) return
    val ph = angleDiff(gd, e.limbDeg) * DEG2RAD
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

// ---------- 1. Лимб ----------
private fun DrawScope.drawLimbMode(g: Gfx, e: CompassEngine, a: Float) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)

    drawDial(g, cx, cy, r, e.limbDeg, a, Cyan)
    drawGnssMarker(g, e, cx, cy, r, a)
    drawVisor(g, cx, cy - r + 1f * g.u, a)

    // пузырёк уровня: уходит к верхней стороне; приглушается, когда телефон стоит вертикально
    val rr = r * 0.18f
    val k = ((abs(e.levelZ) - 0.6f) / 0.3f).coerceIn(0.25f, 1f)
    drawCircle(Cyan.al(0.45f * a * k), rr, Offset(cx, cy), style = g.thin)
    drawLine(Cyan.al(0.25f * a * k), Offset(cx - rr, cy), Offset(cx + rr, cy), 1f * g.u)
    drawLine(Cyan.al(0.25f * a * k), Offset(cx, cy - rr), Offset(cx, cy + rr), 1f * g.u)
    var bu = e.levelX / 0.26f
    var bv = -e.levelY / 0.26f
    val bm = hypot(bu, bv)
    if (bm > 1f) {
        bu /= bm; bv /= bm
    }
    val br = rr * 0.28f
    val range = rr - br
    drawCircle(Cyan.al(0.95f * a * k), br, Offset(cx + bu * range, cy + bv * range))

    drawReadout(g, e, e.limbDeg, cx, h, cy + r, a)
}

// ---------- 2. Стрелка ----------
private fun DrawScope.drawArrowMode(g: Gfx, e: CompassEngine, a: Float) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val c = Offset(cx, cy)

    drawDial(g, cx, cy, r, 0f, a, Cyan)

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

    drawReadout(g, e, e.arrowDeg, cx, h, cy + r, a)
}

// ---------- 3. Пеленг ----------
private fun DrawScope.drawBearingMode(g: Gfx, e: CompassEngine, a: Float) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val c = Offset(cx, cy)

    drawDial(g, cx, cy, r, e.limbDeg, a, Cyan)
    drawGnssMarker(g, e, cx, cy, r, a)
    drawVisor(g, cx, cy - r + 1f * g.u, a)

    if (e.hasTarget) {
        val err = e.errDeg
        // цель лежит на экране под углом err от верха: кратчайшая дуга от визира к цели
        val rr = r * 0.90f
        drawArc(
            Cyan.al(0.9f * a), -90f, err, false,
            topLeft = Offset(cx - rr, cy - rr), size = Size(rr * 2f, rr * 2f), style = g.arc
        )
        val ph = err * DEG2RAD
        val sn = sin(ph)
        val cs = cos(ph)
        drawLine(
            Color.White.al(0.9f * a),
            Offset(cx + r * 0.80f * sn, cy - r * 0.80f * cs),
            Offset(cx + r * 1.00f * sn, cy - r * 1.00f * cs),
            2f * g.u
        )
        drawCircle(Color.White.al(0.95f * a), 5f * g.u, Offset(cx + r * 1.00f * sn, cy - r * 1.00f * cs))

        // вспышка контура у цели (|ошибка| < 2°)
        if (e.flash > 0.02f) {
            drawCircle(Color.White.al(0.45f * e.flash * a), r, c, style = g.glow)
            drawCircle(Cyan.al(e.flash * a), r, c, style = g.arc)
        }

        g.putSigned(err).let { drawGlyphRow(g, it, cx, cy, Color.White.al(0.95f * a)) }
    } else {
        drawLine(Cyan.al(0.3f * a), Offset(cx - 8f * g.u, cy), Offset(cx + 8f * g.u, cy), 1f * g.u)
        drawLine(Cyan.al(0.3f * a), Offset(cx, cy - 8f * g.u), Offset(cx, cy + 8f * g.u), 1f * g.u)
    }

    drawReadout(g, e, e.limbDeg, cx, h, cy + r, a)
}

// ---------- 4. Электро ----------
private fun DrawScope.drawElectroMode(g: Gfx, e: CompassEngine, a: Float) {
    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val az = e.fastDeg

    // лента: ±45° по ширине
    val ty = h * 0.20f
    val ppd = (w * 0.46f) / 45f
    drawLine(Cyan.al(0.35f * a), Offset(8f * u, ty), Offset(w - 8f * u, ty), 1.2f * u)
    val first = floor((az - 50f) / 5f).toInt()
    for (i in first..first + 20) {
        val t = i * 5
        val x = cx + (t - az) * ppd
        if (x < 10f * u || x > w - 10f * u) continue
        val td = ((t % 360) + 360) % 360
        val fade = (1f - abs(x - cx) / (w * 0.5f)).coerceIn(0f, 1f).let { (it * 2f).coerceAtMost(1f) }
        val len = when {
            td % 30 == 0 -> 22f * u
            td % 10 == 0 -> 14f * u
            else -> 8f * u
        }
        val col = if (td == 0) Accent.al(a * fade) else Cyan.al((if (td % 30 == 0) 0.95f else 0.55f) * a * fade)
        drawLine(col, Offset(x, ty), Offset(x, ty + len), (if (td % 30 == 0) 2.2f else 1.2f) * u)
        if (td % 30 == 0) {
            val lr = if (td % 90 == 0) g.cardLetters[td / 90] else g.numLabels[td / 30]
            val lc = if (td == 0) Accent.al(a * fade) else Color.White.al(0.85f * a * fade)
            drawCentered(lr, x, ty + len + 12f * u, lc)
        }
    }
    drawVisor(g, cx, ty - 3f * u, a)

    // цифровое табло (tnum) и румб с гистерезисом
    drawGlyphRow(g, g.putHeading(az), cx, h * 0.47f, Color.White.al(0.95f * a))
    val y2 = h * 0.60f
    drawCentered(g.rumbs[e.rumbIdx], cx - 30f * u, y2, Cyan.al(0.95f * a))
    drawCentered(if (e.isTrue) g.lblTrue else g.lblMag, cx + 30f * u, y2, Color.White.al(0.65f * a))

    // полоса °/с и индикатор «курс устоялся»
    val bw = w * 0.60f
    val bx = cx - bw / 2f + 14f * u
    val by = h * 0.76f
    drawLine(Cyan.al(0.2f * a), Offset(bx, by), Offset(bx + bw, by), 6f * u, StrokeCap.Round)
    val f = sqrt((e.rateDps / 90f).coerceIn(0f, 1f))
    if (f > 0.005f) drawLine(Cyan.al(0.9f * a), Offset(bx, by), Offset(bx + bw * f, by), 6f * u, StrokeCap.Round)
    val ft = sqrt(3f / 90f)
    drawLine(Color.White.al(0.7f * a), Offset(bx + bw * ft, by - 8f * u), Offset(bx + bw * ft, by + 8f * u), 1.5f * u)
    drawCentered(g.unitDps, bx + bw + 20f * u, by, Color.White.al(0.65f * a))

    val dot = Offset(bx - 18f * u, by)
    if (e.steady) {
        drawCircle(Cyan.al(0.25f * a), 9f * u, dot)
        drawCircle(Cyan.al(0.95f * a), 5f * u, dot)
    } else {
        drawCircle(Cyan.al(0.4f * a), 5f * u, dot, style = g.thin)
    }
    drawCentered(g.lblSteady, cx, by + 26f * u, Color.White.al((if (e.steady) 0.9f else 0.35f) * a))
}

// ---------- 5. Магнит ----------
private fun DrawScope.drawMagnetMode(g: Gfx, e: CompassEngine, a: Float) {
    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val r = minOf(w * 0.30f, h * 0.22f)
    val cy = r + 22f * u
    val k = e.anomaly01

    // спокойный лимб; контур теплеет к акценту при помехе
    drawDial(g, cx, cy, r, e.limbDeg, a, lerp(Cyan, Accent, k))
    drawGnssMarker(g, e, cx, cy, r, a)
    drawVisor(g, cx, cy - r + 1f * u, a)

    // одиночное затухающее кольцо при резком скачке
    if (e.ring01 > 0.02f) {
        val t = 1f - e.ring01
        drawCircle(
            Accent.al(e.ring01 * e.ring01 * 0.85f * a),
            r * (1.02f + 0.7f * t), Offset(cx, cy),
            style = g.thin
        )
    }

    // |B| в мкТл
    val n = g.putField(e.fieldUt)
    val rowW = g.rowWidth(n)
    val unitW = g.unitUt.size.width.toFloat()
    val gap = 8f * u
    val left = cx - (rowW + gap + unitW) / 2f
    val dy = cy + r + 36f * u
    drawGlyphRowAt(g, n, left, dy, lerp(Color.White, Accent, k).al(0.95f * a))
    drawCentered(g.unitUt, left + rowW + gap + unitW / 2f, dy + 6f * u, Color.White.al(0.65f * a))

    // живое поле
    drawField(g, e, a, 4f * u, dy + g.glyphs[0].size.height / 2f + 10f * u, w - 4f * u, h - 4f * u)
}

/**
 * Силовые линии горизонтального вектора (Bx, By): направление берётся из вектора, кривизна и густота
 * растут с отклонением |B| от земной нормы, по линиям ползёт пик.
 */
private fun DrawScope.drawField(g: Gfx, e: CompassEngine, a: Float, left: Float, top: Float, right: Float, bottom: Float) {
    val bw = right - left
    val bh = bottom - top
    if (bh < 20f * g.u) return
    val cx = (left + right) / 2f
    val cy = (top + bottom) / 2f
    val k = e.anomaly01

    // направление горизонтального вектора на экране (ось Y экрана вниз)
    var dx = 1f
    var dy = 0f
    val bxy = hypot(e.bxF, e.byF)
    if (bxy > 1.5f) {
        dx = e.bxF / bxy
        dy = -e.byF / bxy
    }
    val nx = -dy
    val ny = dx

    val lines = 11
    val mid = (lines - 1) / 2f
    val half = hypot(bw, bh) / 2f + 10f * g.u
    val segs = 26
    val spacing = minOf(bw, bh) * 0.82f / (lines - 1) * (1f - 0.30f * k)
    val lambda = bw * 0.55f / (1f + 1.2f * k)
    val waveK = 6.2831855f / lambda
    val amp = (0.02f + 0.10f * k) * bh
    val curv = (0.08f + 0.50f * k) * bh * (0.4f + 0.6f * abs(e.inclination)) * (if (e.inclination >= 0f) 1f else -1f)
    val peakAmp = bh * 0.10f * (0.4f + 0.6f * k)
    val peakCenter = -1f + 2f * e.peakPos
    val col = lerp(Cyan, Accent, k)

    clipRect(left, top, right, bottom) {
        for (i in 0 until lines) {
            val off = (i - mid) * spacing
            val weight = 1f - abs(i - mid) / (mid + 1f)
            val phase = e.wavePhase + i * 0.55f
            g.path.reset()
            for (j in 0..segs) {
                val u01 = j / segs.toFloat()
                val s = -half + 2f * half * u01
                val uu = s / half
                val q = (uu - peakCenter) / 0.12f
                val bump = peakAmp * weight / (1f + q * q)
                val lateral = off + amp * sin(s * waveK + phase) + curv * uu * uu + bump
                val px = cx + dx * s + nx * lateral
                val py = cy + dy * s + ny * lateral
                if (j == 0) g.path.moveTo(px, py) else g.path.lineTo(px, py)
            }
            drawPath(g.path, col.al((0.16f + 0.55f * weight) * (0.7f + 0.3f * k) * a), style = g.fieldLine)
        }
    }
}
