package com.invisible.app.ui.screens

import android.content.Context
import android.content.ContextWrapper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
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
import com.invisible.app.compass.TAIL_N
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
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Пять режимов: три рисуются в Canvas из потока CompassReading, «Поле» и «Аврора» — отдельные композиции. Любой неизвестный id (в том числе старый) даёт [ARROW]. */
private enum class CompassMode(val id: String, val title: String, val description: String) {
    ARROW(
        "arrow", "Стрелка",
        "Планеты N, E, S, W качаются на орбите, а стрелка-комета тянет хвост из частиц. Пузырёк — наклон."
    ),
    MAGNET(
        "magnet", "Магнит",
        "Силовые линии с бегущими бусинами: при помехе гнутся к (Bx, By), бусины сгущаются и искрят."
    ),
    SKY(
        "sky", "Сфера",
        "Небесная сфера со звёздами и созвездиями поворачивается и наклоняется. Полярная звезда — на севере."
    ),
    FIELD(
        "field", "Поле",
        "Железные опилки по линиям реального поля, шип капли — на север. Поднесите магнит: опилки закрутятся."
    ),
    AURORA(
        "aurora", "Аврора",
        "Северное сияние над горизонтом строго на севере поверх камеры. Без доступа к камере — ночное небо."
    );

    /** Режимы со своей отрисовкой и датчиками: Canvas экрана для них ничего не рисует. */
    val isLive: Boolean get() = this == FIELD || this == AURORA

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

    // true, пока выбран режим «Поле» или «Аврора»: у них своя вибрация, тики сторон света отключены
    val liveMode = remember { mutableStateOf(false) }

    val sensors = remember { CompassSensors(context) }
    val engine = remember {
        CompassEngine(sensors.reading).also { en ->
            en.onMagneticAnomaly = { v -> anomalyCallback?.invoke(v) }
            en.onCardinalTick = { if (!liveMode.value) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        }
    }
    val gfx = remember(density) { Gfx(density, textMeasurer) }

    // следит только за точностью магнитометра: при низкой точности включается анимация калибровки
    val watcher = remember { CompassAccuracyWatcher(context) { low -> engine.needsCalibration = low } }

    // выбранный режим: null, пока не прочитан из DataStore (до этого рисуется только фон)
    var mode by remember { mutableStateOf<CompassMode?>(null) }
    var prevMode by remember { mutableStateOf(CompassMode.ARROW) }
    val blend = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        val saved = CompassMode.fromId(SettingsRepository.compassMode(context).first())
        mode = saved
        prevMode = saved
        liveMode.value = saved.isLive
        engine.skyTarget = if (saved == CompassMode.SKY) 1f else 0f
    }

    LaunchedEffect(lastLocation) { engine.setLocation(lastLocation) }
    LaunchedEffect(gnssCourse) { engine.gnssCourse = gnssCourse }

    // датчики и Fused-клиент: подписка по жизненному циклу, отписка в onDispose
    DisposableEffect(sensors) {
        val owner = context.findLifecycleOwner()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    sensors.start()
                    watcher.start()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    sensors.stop()
                    watcher.stop()
                }
                else -> Unit
            }
        }
        if (owner != null) {
            owner.lifecycle.addObserver(observer)
        } else {
            sensors.start()
            watcher.start()
        }
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            sensors.stop()
            watcher.stop()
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
        liveMode.value = m.isLive
        engine.skyTarget = if (m == CompassMode.SKY) 1f else 0f
        scope.launch {
            blend.snapTo(0f)
            blend.animateTo(1f, tween(650, easing = LinearEasing))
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
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            Canvas(Modifier.fillMaxSize()) {
                @Suppress("UNUSED_VARIABLE")
                val tick = engine.frame // подписка на кадр только в фазе отрисовки
                val m = mode ?: return@Canvas
                if (!engine.ready) return@Canvas
                val b = blend.value
                // «Поле» и «Аврора» рисуют сами: в готовом виде Canvas их не трогает
                if (m.isLive && b >= 1f) return@Canvas
                if (b < 1f) drawModeSwitch(gfx, engine, prevMode, m, b) else drawMode(gfx, engine, m, 1f)
                drawNorthLock(gfx, engine)
                drawCalibration(gfx, engine)
            }

            // «Поле» и «Аврора»: появляются после схлопывания старого режима (вторая половина кроссфейда)
            if (selected.isLive) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = ((blend.value - 0.5f) / 0.5f).coerceIn(0f, 1f) }
                ) {
                    if (selected == CompassMode.FIELD) {
                        CompassMagneticField(Modifier.fillMaxSize())
                    } else {
                        CompassAuroraAR(Modifier.fillMaxSize())
                    }
                }
            }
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

/** Компактный переключатель из пяти режимов: короткие подписи в одну строку, сегменты равной ширины. */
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
            .padding(horizontal = 2.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            style = TextStyle(
                color = Color.White.copy(alpha = 0.7f + 0.3f * k),
                fontSize = 12.sp,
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

private const val TWO_PI_F = 6.2831855f
private const val RAD_TO_DEG = 57.29578f

/** Бусин на каждой силовой линии «Магнита». */
private const val BEADS_PER_LINE = 3

/** Число сегментов шлейфа стрелки. */
private const val TRAIL_SEGS = 6

/** Число точек «хвоста» в анимации калибровки. */
private const val CALIB_DOTS = 16

// ---- Солнечная система («Стрелка») ----
private val PlanetMagenta = Color(0xFFFF4FD8)
private val PlanetGreen = Color(0xFF7CFF6B)
private val SunCore = Color(0xFFFFE9A8)
private val PLANET_COLORS = arrayOf(Accent, Cyan, PlanetMagenta, PlanetGreen)
private val PLANET_R = floatArrayOf(11f, 8.5f, 9.5f, 8f)
private val LOCK_COLORS = arrayOf(Accent, Cyan, PlanetMagenta, PlanetGreen)

// ---- Небесная сфера ----
private val SkyDeep = Color(0xFF0A1636)

/** Звёзд созвездий (индексы 0..25) и фоновых звёзд; всего SKY_STARS. */
private const val SKY_CONST = 26
private const val SKY_STARS = 126

/**
 * Звёзды созвездий: прямое восхождение (часы), склонение (°), яркость 0..1.
 * 0 Полярная; 1–6 Малая Медведица; 7–13 Большая Медведица; 14–18 Кассиопея; 19–25 Орион.
 */
private val CONST_STARS = floatArrayOf(
    2.53f, 89.26f, 1.00f,
    17.54f, 86.59f, 0.55f,
    16.77f, 82.04f, 0.55f,
    15.73f, 77.79f, 0.55f,
    16.29f, 75.76f, 0.50f,
    15.35f, 71.83f, 0.60f,
    14.84f, 74.16f, 0.80f,
    11.06f, 61.75f, 0.80f,
    11.03f, 56.38f, 0.75f,
    11.90f, 53.69f, 0.70f,
    12.26f, 57.03f, 0.60f,
    12.90f, 55.96f, 0.85f,
    13.40f, 54.93f, 0.75f,
    13.79f, 49.31f, 0.75f,
    0.15f, 59.15f, 0.75f,
    0.68f, 56.54f, 0.75f,
    0.95f, 60.72f, 0.80f,
    1.43f, 60.24f, 0.70f,
    1.91f, 63.67f, 0.60f,
    5.92f, 7.41f, 0.90f,
    5.42f, 6.35f, 0.80f,
    5.53f, -0.30f, 0.70f,
    5.60f, -1.20f, 0.85f,
    5.68f, -1.94f, 0.75f,
    5.80f, -9.67f, 0.70f,
    5.24f, -8.20f, 0.95f
)

/** Линии созвездий: пары индексов звёзд. */
private val CONST_LINES = intArrayOf(
    0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 3,
    7, 8, 8, 9, 9, 10, 10, 7, 10, 11, 11, 12, 12, 13,
    14, 15, 15, 16, 16, 17, 17, 18,
    19, 23, 20, 21, 21, 22, 22, 23, 23, 24, 21, 25, 19, 20
)

private val CARD_EX = floatArrayOf(0f, 1f, 0f, -1f)
private val CARD_NY = floatArrayOf(1f, 0f, -1f, 0f)

/**
 * Анимация калибровки включается, когда точность магнитометра не выше этого уровня.
 * LOW = только плохая точность; SENSOR_STATUS_ACCURACY_MEDIUM покажет её заметно чаще.
 */
private const val CALIB_SHOW_UP_TO = SensorManager.SENSOR_STATUS_ACCURACY_LOW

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

    /** Широкий мягкий контур для неонового свечения стрелки и силовых линий. */
    val glowWide = Stroke(10f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

    /** Ободок шлейфа стрелки. */
    val trail = Stroke(3f * u, cap = StrokeCap.Round)

    /** Точки силовых линий текущего кадра: по них бегут бусины. */
    val lx = FloatArray(FIELD_LINES * (FIELD_SEGS + 1))
    val ly = FloatArray(FIELD_LINES * (FIELD_SEGS + 1))

    /** Толщина линий поля по глубине Bz: от 0.9 до 2.5 dp, заранее создана. */
    val fieldStrokes: Array<Stroke> = Array(FIELD_STROKES) {
        Stroke((0.9f + it * 0.32f) * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    }

    // ---- «Небесная сфера»: всё создаётся один раз ----
    val skyCosRa = FloatArray(SKY_STARS)
    val skySinRa = FloatArray(SKY_STARS)
    val skyCosDec = FloatArray(SKY_STARS)
    val skySinDec = FloatArray(SKY_STARS)
    val skyMag = FloatArray(SKY_STARS)
    val skyTw = FloatArray(SKY_STARS)
    val skyX = FloatArray(SKY_STARS)
    val skyY = FloatArray(SKY_STARS)
    val skyZ = FloatArray(SKY_STARS)

    /** Результат последнего [project]: x вправо, y вверх, z к зрителю (−1..1). */
    var pX = 0f
    var pY = 0f
    var pZ = 0f

    init {
        var seed = 1234567
        for (i in 0 until SKY_STARS) {
            val ra: Float
            val dec: Float
            if (i < SKY_CONST) {
                ra = CONST_STARS[i * 3] * 15f * DEG2RAD
                dec = CONST_STARS[i * 3 + 1] * DEG2RAD
                skyMag[i] = CONST_STARS[i * 3 + 2]
            } else {
                seed = seed * 1103515245 + 12345
                val r1 = ((seed ushr 8) and 0xFFFF) / 65535f
                seed = seed * 1103515245 + 12345
                val r2 = ((seed ushr 8) and 0xFFFF) / 65535f
                seed = seed * 1103515245 + 12345
                val r3 = ((seed ushr 8) and 0xFFFF) / 65535f
                ra = r1 * TWO_PI_F
                dec = asin(r2 * 2f - 1f)
                skyMag[i] = 0.14f + 0.36f * r3 * r3
            }
            skyCosRa[i] = cos(ra)
            skySinRa[i] = sin(ra)
            skyCosDec[i] = cos(dec)
            skySinDec[i] = sin(dec)
            skyTw[i] = (i * 2.399963f) % TWO_PI_F
        }
    }

    /**
     * Вектор в осях горизонта (восток, север, зенит) → экран: поворот на курс, наклон телефона
     * вокруг горизонтальной оси (cp, sp) и крен (ct, st). Без аллокаций, результат в pX, pY, pZ.
     */
    fun project(ex: Float, ny: Float, up: Float, cH: Float, sH: Float, cp: Float, sp: Float, ct: Float, st: Float) {
        val e1 = ex * cH - ny * sH
        val n1 = ny * cH + ex * sH
        val y2 = n1 * cp + up * sp
        val z2 = up * cp - n1 * sp
        pX = e1 * ct + z2 * st
        pY = y2
        pZ = z2 * ct - e1 * st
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
    val lblCalib = tm.measure("Покачайте телефон «восьмёркой»", smallStyle)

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
        CompassMode.SKY -> drawSkyMode(g, e, a)
        CompassMode.FIELD, CompassMode.AURORA -> Unit // рисуются отдельными композициями
    }
}

/**
 * Циферблат: тик каждые 5°, цифры и буквы по радиусу. [azDeg] — курс, который стоит под визиром.
 * [intro] 0..1 — входная анимация: метки зажигаются по кругу от N, затем проявляются цифры.
 * [needleDeg] — экранный угол острия (по часовой от верха, NaN — нет): метки рядом с ним загораются,
 * [needleBoost] усиливает это свечение (вспышка на N/E/S/W).
 */
private fun DrawScope.drawDial(
    g: Gfx, cx: Float, cy: Float, r: Float, azDeg: Float, a: Float, ring: Color,
    intro: Float = 1f, needleDeg: Float = Float.NaN, needleBoost: Float = 1f,
    showCardinals: Boolean = true, labelScale: Float = 1f
) {
    val u = g.u
    val c = Offset(cx, cy)
    val rot = -azDeg * DEG2RAD
    val cr = cos(rot)
    val sr = sin(rot)

    val playing = intro < 1f
    val front = intro * 1.35f
    val ringK = if (playing) (intro * 3f).coerceIn(0f, 1f) else 1f
    val labelK = if (playing) ((intro - 0.35f) * 2f).coerceIn(0f, 1f) else 1f
    val hasNeedle = !needleDeg.isNaN()

    drawCircle(ring.al(0.10f * a * ringK), r + 3f * u, c, style = g.glow)
    drawCircle(ring.al(0.85f * a * ringK), r, c, style = g.thin)
    drawCircle(Cyan.al(0.22f * a * ringK), r * 0.80f, c, style = g.thin)

    for (i in 0 until 72) {
        var vis = 1f
        var flare = 0f
        if (playing) {
            val s = front - i / 72f
            vis = (s * 6f).coerceIn(0f, 1f)
            if (vis <= 0f) continue
            flare = (1f - abs(s) * 9f).coerceIn(0f, 1f)
        }

        val sn = g.sin5[i] * cr + g.cos5[i] * sr
        val cs = g.cos5[i] * cr - g.sin5[i] * sr
        var len: Float
        var width: Float
        var col: Color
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

        // свечение у острия стрелки
        if (hasNeedle) {
            val d = abs(angleDiff(i * 5f, needleDeg))
            val p = (1f - d / 30f).coerceIn(0f, 1f)
            val gk = (p * p * needleBoost).coerceAtMost(1f)
            if (gk > 0f) {
                col = lerp(col, Accent, gk)
                width *= 1f + 0.9f * gk
                len += 0.05f * gk
            }
        }
        // яркий фронт входной анимации
        if (flare > 0f) {
            col = lerp(col, Color.White, flare)
            width *= 1f + 0.8f * flare
        }

        drawLine(
            col.al(vis),
            Offset(cx + r * sn, cy - r * cs),
            Offset(cx + r * (1f - len) * sn, cy - r * (1f - len) * cs),
            width
        )
    }

    if (labelK <= 0f) return

    // буквы и цифры каждые 30°, развёрнуты по радиусу вместе с циферблатом
    val aL = a * labelK * labelScale
    val labelR = r * 0.66f
    for (j in 0 until 12) {
        if (!showCardinals && j % 3 == 0) continue
        val lr = if (j % 3 == 0) g.cardLetters[j / 3] else g.numLabels[j]
        val color = when {
            j == 0 -> Accent.al(aL)
            j % 3 == 0 -> Color.White.al(0.95f * aL)
            else -> Color.White.al(0.6f * aL)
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

// ---------- 1. Стрелка: Солнечная система ----------
private fun DrawScope.drawArrowMode(g: Gfx, e: CompassEngine, a: Float) {
    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val c = Offset(cx, cy)

    // экранный угол острия (по часовой от верха); во время входной анимации к курсу добавлен «раскрут»
    val spin = if (e.intro01 < 1f) 540f * (1f - easeOutBack(e.intro01)) else 0f
    val needle = -(e.arrowDeg + spin)

    // буквы сторон света рисуют сами планеты, поэтому на циферблате их нет
    drawDial(
        g, cx, cy, r, 0f, a, Cyan, e.intro01, needle, 1f + 1.5f * e.cardFlash01,
        showCardinals = false
    )

    // импульс кольца в момент прохода N/E/S/W
    val cf = e.cardFlash01
    if (cf > 0.01f) {
        drawCircle(Accent.al(0.55f * cf * a), r + (3f + 8f * (1f - cf)) * u, c, style = g.glow)
    }
    drawLevelRing(g, e, cx, cy, r, a)

    // объём: система парит над циферблатом и сдвигается против наклона, а тень остаётся «на стекле»
    val nx = -e.parX * r * 0.10f
    val ny = -e.parY * r * 0.10f

    g.path.reset()
    g.path.moveTo(cx, cy - r * 0.66f)
    g.path.lineTo(cx - r * 0.10f, cy)
    g.path.lineTo(cx + r * 0.10f, cy)
    g.path.close()
    g.path2.reset()
    g.path2.moveTo(cx, cy + r * 0.66f)
    g.path2.lineTo(cx - r * 0.10f, cy)
    g.path2.lineTo(cx + r * 0.10f, cy)
    g.path2.close()

    translate(left = 2.5f * u, top = 4f * u) {
        rotate(degrees = needle, pivot = c) {
            drawPath(g.path, Color.Black.al(0.22f * a))
            drawPath(g.path2, Color.Black.al(0.18f * a))
        }
    }

    translate(left = nx, top = ny) {
        // стрелка стала тонким «лучом» под кометой
        rotate(degrees = needle, pivot = c) {
            drawPath(g.path, Accent.al(0.14f * a), style = g.glowWide)
            drawPath(g.path, Accent.al(0.50f * a))
            drawPath(g.path2, Cyan.al(0.18f * a))
            drawPath(g.path2, Cyan.al(0.55f * a), style = g.thin)
        }

        drawPlanets(g, e, cx, cy, r, a)
        drawCometTail(g, e, cx, cy, r, a)

        // голова кометы на острие
        val th = needle * DEG2RAD
        val head = Offset(cx + r * 0.66f * sin(th), cy - r * 0.66f * cos(th))
        drawCircle(Accent.al(0.14f * a), 17f * u, head)
        drawCircle(Accent.al(0.30f * a), 10f * u, head)
        drawCircle(Accent.al(0.95f * a), 5.5f * u, head)
        drawCircle(Color.White.al(0.95f * a), 3f * u, head)

        // Солнце в центре
        val sp = 1f + 0.08f * sin(e.orbitPhase * 2f)
        drawCircle(Accent.al(0.10f * a), 17f * u * sp, c)
        drawCircle(Accent.al(0.22f * a), 11f * u * sp, c)
        drawCircle(SunCore.al(0.95f * a), 5.5f * u, c)
        drawCircle(Color.White.al(0.95f * a), 2.6f * u, c)
    }
    drawLevelDot(e, cx, cy, r, a)

    drawGlare(g, e, cx, cy, r, a)
    drawReadout(g, e, e.arrowDeg, cx, h, cy + r, a)
}

/**
 * Блик на «стекле»: мягкое пятно из вложенных кругов и яркая дужка на ободе. Оба смещаются против
 * наклона телефона, поэтому циферблат ощущается объёмным. Круги целиком остаются внутри кольца.
 */
private fun DrawScope.drawGlare(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val mag = (hypot(e.parX, e.parY) / 0.2f).coerceAtMost(1f)
    val gx = (-0.22f - e.parX).coerceIn(-0.40f, 0.40f) * r
    val gy = (-0.30f - e.parY).coerceIn(-0.40f, 0.40f) * r
    val p = Offset(cx + gx, cy + gy)
    val k = 0.025f * a * (0.6f + 0.4f * mag)
    drawCircle(Color.White.al(k), r * 0.30f, p)
    drawCircle(Color.White.al(k), r * 0.24f, p)
    drawCircle(Color.White.al(k), r * 0.18f, p)
    drawCircle(Color.White.al(k), r * 0.12f, p)
    drawCircle(Color.White.al(k), r * 0.06f, p)

    // дужка отражения на ободе — со стороны пятна
    val ang = atan2(gy, gx) * RAD_TO_DEG
    val rr = r * 0.985f
    drawArc(
        Color.White.al((0.18f + 0.50f * mag) * a), ang - 22f, 44f, false,
        Offset(cx - rr, cy - rr), Size(rr * 2f, rr * 2f), style = g.ring
    )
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
    drawDial(g, cx, cy, r, e.headingDeg, a * 0.32f, tint, e.intro01)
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

    drawMagnetCore(g, e, cx, cy, r, a, k, tint)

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
    val pulse = 1f + 0.22f * k * sin(e.wavePhase * 2f)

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
            val base = i * (FIELD_SEGS + 1)
            val y0 = oy + amp * sin(phase)
            g.lx[base] = ox
            g.ly[base] = y0
            g.path.reset()
            g.path.moveTo(ox, y0)
            for (j in 1..FIELD_SEGS) {
                val px = ox + g.fx[j]
                val py = oy + g.fy[j] + amp * sin(j * ds * waveK + phase)
                g.lx[base + j] = px
                g.ly[base + j] = py
                g.path.lineTo(px, py)
            }
            if (k > 0.12f) drawPath(g.path, col.al(0.10f * k * weight * a), style = g.glowWide)
            drawPath(g.path, col.al((0.14f + 0.62f * weight) * contrast * pulse * a), style = stroke)

            // бусины бегут вдоль линии слева направо; у центра сгущаются, при помехе разлетаются искрами
            for (bd in 0 until BEADS_PER_LINE) {
                var t = e.beadPhase + i * 0.29f + bd / BEADS_PER_LINE.toFloat()
                t -= t.toInt()
                val sc = t + 0.55f * sin(t * TWO_PI_F) / TWO_PI_F
                val pos = sc.coerceIn(0f, 0.9999f) * FIELD_SEGS
                val j0 = pos.toInt()
                val fr = pos - j0
                val bx = g.lx[base + j0] + (g.lx[base + j0 + 1] - g.lx[base + j0]) * fr
                var by = g.ly[base + j0] + (g.ly[base + j0 + 1] - g.ly[base + j0]) * fr
                if (k > 0.15f) by += k * 9f * u * sin(e.wavePhase * 3f + i * 2.3f + bd * 4.1f)
                val edge = sin(t * 3.1415927f)
                val bc = Offset(bx, by)
                drawCircle(col.al(0.30f * edge * a), (3.6f + 1.6f * depth) * u, bc)
                drawCircle(Color.White.al(0.90f * edge * a), (1.5f + 0.9f * depth) * u, bc)
            }
        }
    }
}

/** Выезд с лёгким перелётом (~3 %): раскрут стрелки при входе на экран. */
private fun easeOutBack(p: Float): Float {
    val t = p - 1f
    return 1f + 1.7f * t * t * t + 0.7f * t * t
}

/**
 * Сердцевина «Магнита»: два расходящихся кольца-пульса (заметнее при помехе) и маленькая
 * стрелка-магнит вдоль горизонтального вектора поля (Bx, By). При помехе она подрагивает.
 */
private fun DrawScope.drawMagnetCore(
    g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float, k: Float, tint: Color
) {
    val u = g.u
    val c = Offset(cx, cy)

    val p0 = e.wavePhase / TWO_PI_F
    val ripple = 0.25f + 0.75f * k
    for (n in 0 until 2) {
        var p = p0 + n * 0.5f
        if (p >= 1f) p -= 1f
        val q = 1f - p
        drawCircle(tint.al(q * q * 0.45f * ripple * a), r * (0.10f + 0.55f * p), c, style = g.thin)
    }

    val spin = if (e.intro01 < 1f) 540f * (1f - easeOutBack(e.intro01)) * DEG2RAD else 0f
    val ang = spin + 0.10f * k * sin(e.wavePhase * 2.7f)
    val ca = cos(ang)
    val sa = sin(ang)
    val dx = e.fieldDx * ca - e.fieldDy * sa
    val dy = e.fieldDx * sa + e.fieldDy * ca
    val len = r * 0.30f
    val hw = r * 0.055f
    val px = -dy * hw
    val py = dx * hw

    g.path.reset()
    g.path.moveTo(cx + dx * len, cy + dy * len)
    g.path.lineTo(cx + px, cy + py)
    g.path.lineTo(cx - px, cy - py)
    g.path.close()
    drawPath(g.path, Accent.al(0.25f * a), style = g.glowWide)
    drawPath(g.path, Accent.al(0.95f * a))

    g.path2.reset()
    g.path2.moveTo(cx - dx * len, cy - dy * len)
    g.path2.lineTo(cx + px, cy + py)
    g.path2.lineTo(cx - px, cy - py)
    g.path2.close()
    drawPath(g.path2, Cyan.al(0.30f * a))
    drawPath(g.path2, Cyan.al(0.85f * a), style = g.thin)

    val pulse = 1f + 0.3f * sin(e.wavePhase * 2f)
    drawCircle(tint.al(0.22f * a), 7f * u * pulse, c)
    drawCircle(Color.White.al(0.9f * a), 3f * u, c)
}

/**
 * Калибровка: пока точность магнитометра низкая, поверх циферблата рисуется «восьмёрка» с бегущей
 * светящейся точкой и подсказкой. Когда точность восстановилась, фигура гаснет, а от центра идёт вспышка.
 */
private fun DrawScope.drawCalibration(g: Gfx, e: CompassEngine) {
    val k = e.calib01
    val fl = e.calibFlash01
    if (k < 0.01f && fl < 0.01f) return

    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val c = Offset(cx, cy)

    if (k >= 0.01f) {
        val ax = r * 0.62f
        val ay = r * 0.34f

        // лёгкое затемнение под фигурой, чтобы взгляд шёл на неё
        drawCircle(BgVoid.al(0.55f * k), r * 0.97f, c)

        // направляющая: вся восьмёрка тонкой линией
        g.path.reset()
        for (j in 0..40) {
            val t = j * (TWO_PI_F / 40f)
            val x = cx + ax * sin(t)
            val y = cy + ay * sin(2f * t)
            if (j == 0) g.path.moveTo(x, y) else g.path.lineTo(x, y)
        }
        drawPath(g.path, Cyan.al(0.28f * k), style = g.thin)

        // бегущая точка и затухающий хвост
        val t0 = e.calibPhase
        for (i in CALIB_DOTS - 1 downTo 0) {
            val t = t0 - i * 0.11f
            val f = 1f - i / CALIB_DOTS.toFloat()
            drawCircle(
                Accent.al(f * f * 0.9f * k),
                (2f + 3.2f * f) * u,
                Offset(cx + ax * sin(t), cy + ay * sin(2f * t))
            )
        }
        val hx = cx + ax * sin(t0)
        val hy = cy + ay * sin(2f * t0)
        drawCircle(Accent.al(0.25f * k), 14f * u, Offset(hx, hy))
        drawCircle(Color.White.al(0.95f * k), 4.5f * u, Offset(hx, hy))

        drawCentered(g.lblCalib, cx, cy + r * 0.58f, Color.White.al(0.8f * k))
    }

    // вспышка после восстановления точности
    if (fl >= 0.01f) {
        val rad = r * (0.20f + 0.85f * (1f - fl))
        drawCircle(Cyan.al(fl * 0.18f), rad, c)
        drawCircle(Color.White.al(fl * fl * 0.9f), rad, c, style = g.ring)
    }
}

/**
 * Следит только за точностью магнитометра: значения событий не используются, поэтому частота низкая.
 * [onLow] получает true, пока точность не выше [CALIB_SHOW_UP_TO]. Нет магнитометра: всегда false.
 */
private class CompassAccuracyWatcher(
    context: Context,
    private val onLow: (Boolean) -> Unit
) : SensorEventListener {
    private val sm = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val mag = sm?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    fun start() {
        if (mag != null) sm?.registerListener(this, mag, SensorManager.SENSOR_DELAY_NORMAL)
    }

    fun stop() {
        sm?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        onLow(event.accuracy <= CALIB_SHOW_UP_TO)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        onLow(accuracy <= CALIB_SHOW_UP_TO)
    }
}

/**
 * «Север защёлкнулся»: когда телефон смотрит на север (±3°), вокруг N на ободе разгорается дуга,
 * расходятся короткие лучи, буква N увеличивается, а в момент защёлки идёт кольцо-вспышка.
 */
private fun DrawScope.drawNorthLock(g: Gfx, e: CompassEngine) {
    val n = e.northLock01
    val bst = e.northBurst01
    if (n < 0.01f && bst < 0.01f) return

    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val c = Offset(cx, cy)
    val idx = e.lockShown
    val col = LOCK_COLORS[idx]

    if (n >= 0.01f) {
        val tl = Offset(cx - r, cy - r)
        val sz = Size(r * 2f, r * 2f)
        val half = 14f + 22f * n
        drawArc(col.al(0.25f * n), -90f - half, 2f * half, false, tl, sz, style = g.glowWide)
        drawArc(Color.White.al(0.90f * n), -90f - half * 0.6f, 1.2f * half, false, tl, sz, style = g.ring)

        // короткие лучи наружу, самый длинный по центру
        for (i in -3..3) {
            val ang = i * 11f * DEG2RAD
            val sn = sin(ang)
            val co = cos(ang)
            val len = (7f + 9f * (1f - abs(i) / 4f)) * u * (0.4f + 0.6f * n) * (1f + 0.7f * bst)
            val r0 = r + 5f * u
            drawLine(
                col.al(0.8f * n * (1f - abs(i) / 5f)),
                Offset(cx + r0 * sn, cy - r0 * co),
                Offset(cx + (r0 + len) * sn, cy - (r0 + len) * co),
                1.8f * u
            )
        }

        // увеличенная буква N поверх обычной
        val ly = cy - r * 0.66f
        scale(1f + 0.5f * n, Offset(cx, ly)) {
            drawCentered(g.cardLetters[idx], cx, ly, col.al(n))
        }
    }

    if (bst >= 0.01f) {
        val q = 1f - bst
        drawCircle(col.al(bst * bst * 0.7f), r * (0.5f + 0.55f * q), c, style = g.ring)
    }
}

/**
 * Переход между режимами (0..1): старый режим сворачивается в точку, в середине вспышка,
 * новый разворачивается из точки с лёгким перелётом, от центра уходит кольцо.
 */
private fun DrawScope.drawModeSwitch(g: Gfx, e: CompassEngine, prev: CompassMode, next: CompassMode, b: Float) {
    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val c = Offset(cx, cy)

    if (b < 0.45f) {
        val p = b / 0.45f
        val s = 1f - p * p * p
        if (s > 0.02f) scale(s, c) { drawMode(g, e, prev, s) }
    } else if (b > 0.55f) {
        val p = (b - 0.55f) / 0.45f
        val s = easeOutBack(p)
        if (s > 0.02f) scale(s, c) { drawMode(g, e, next, (p * 1.6f).coerceAtMost(1f)) }
    }

    // вспышка в точке схлопывания
    val f = (1f - abs(b - 0.5f) / 0.14f).coerceIn(0f, 1f)
    if (f > 0f) {
        drawCircle(Cyan.al(0.35f * f), 16f * u * (0.5f + f), c)
        drawCircle(Color.White.al(0.95f * f), 5f * u * (0.6f + f), c)
    }
    // расходящееся кольцо после вспышки
    if (b > 0.5f) {
        val q = (b - 0.5f) / 0.5f
        val iq = 1f - q
        drawCircle(Color.White.al(iq * iq * 0.8f), r * (0.06f + 1.04f * q), c, style = g.ring)
        drawCircle(Cyan.al(iq * iq * 0.4f), r * (0.06f + 0.9f * q), c, style = g.glow)
    }
}

/** Солнечная система: N, E, S, W — планеты на орбите; при повороте раскачиваются как маятники. */
private fun DrawScope.drawPlanets(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val u = g.u
    val k = ((e.intro01 - 0.25f) / 0.75f).coerceIn(0f, 1f)
    if (k <= 0f) return
    val ks = easeOutBack(k)
    val orR = r * 0.50f
    val c = Offset(cx, cy)

    drawCircle(Cyan.al(0.16f * a * k), orR, c, style = g.thin)
    for (i in 0 until 4) {
        val col = PLANET_COLORS[i]
        // отклонение планеты от курса стрелки: чем сильнее качнуло, тем дальше планета уходит от Солнца
        val dev = angleDiff(e.arrowDeg, e.planetAng[i])
        val sway = 2.2f * sin(e.orbitPhase + i * 1.7f)
        val ang = (-e.planetAng[i] + 90f * i + sway) * DEG2RAD
        val rad = orR * (1f + (abs(dev) * 0.004f).coerceAtMost(0.12f)) * ks
        val px = cx + rad * sin(ang)
        val py = cy - rad * cos(ang)
        val p = Offset(px, py)
        val lk = if (e.lockShown == i) e.northLock01 else 0f
        val rr = PLANET_R[i] * u * ks * (1f + 0.35f * lk)

        drawLine(col.al(0.14f * a * k), c, p, 1f * u)
        drawCircle(col.al((0.16f + 0.30f * lk) * a * k), rr * (2.5f + 0.8f * lk), p)
        drawCircle(col.al(0.28f * a * k), rr * 1.5f, p)
        drawCircle(col.al(0.95f * a * k), rr, p)
        drawCircle(Color.Black.al(0.28f * a * k), rr * 0.55f, Offset(px + rr * 0.30f, py + rr * 0.32f))
        drawCircle(Color.White.al(0.55f * a * k), rr * 0.26f, Offset(px - rr * 0.33f, py - rr * 0.35f))
        if (lk < 0.05f) {
            drawCentered(g.cardLetters[i], px, py, BgVoid.al(0.92f * a * k))
        }
        if (i == 0) {
            // у планеты N есть маленькая луна
            val mp = e.orbitPhase * 3f
            drawCircle(
                Color.White.al(0.80f * a * k), 1.8f * u,
                Offset(px + rr * 2.1f * cos(mp), py + rr * 1.2f * sin(mp))
            )
        }
    }
}

/** Хвост кометы: янтарный у головы, к концу голубеет и гаснет. */
private fun DrawScope.drawCometTail(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val u = g.u
    for (i in 0 until TAIL_N) {
        val life = e.tailLife[i]
        val age = e.tailAge[i]
        if (age >= life) continue
        val k = 1f - age / life
        val p = Offset(cx + e.tailX[i] * r, cy + e.tailY[i] * r)
        drawCircle(lerp(Cyan, Accent, k * k).al(0.55f * k * a), (0.9f + 2.8f * k) * u, p)
        if (k > 0.78f) drawCircle(Color.White.al((k - 0.78f) * 3.5f * a), 1.1f * u, p)
    }
}

// ---------- 3. Небесная сфера ----------
private fun DrawScope.drawSkyMode(g: Gfx, e: CompassEngine, a: Float) {
    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = h * 0.40f
    val r = minOf(w * 0.44f, h * 0.36f)
    val mix = e.skyMix

    // обычный циферблат: когда сфера «раскрыта», он приглушён, когда сложена, виден полностью
    drawDial(
        g, cx, cy, r, e.headingDeg, a * (1f - 0.55f * mix), Cyan, e.intro01,
        showCardinals = true, labelScale = 1f - 0.9f * mix
    )
    drawGnssMarker(g, e, cx, cy, r, a * 0.5f)
    drawVisor(g, cx, cy - r + 1f * u, a * 0.5f)

    if (mix > 0.01f) drawSphere(g, e, cx, cy, r, a, mix)

    drawReadout(g, e, e.headingDeg, cx, h, cy + r, a)
}

private fun DrawScope.drawStar(g: Gfx, e: CompassEngine, i: Int, sa: Float, u: Float) {
    val depth = 0.5f + 0.5f * g.skyZ[i]
    val mag = g.skyMag[i]
    val tw = 0.78f + 0.22f * sin(e.twPhase + g.skyTw[i])
    val al = (0.22f + 0.78f * depth) * mag * tw * sa
    if (al < 0.02f) return
    val p = Offset(g.skyX[i], g.skyY[i])
    val rad = (0.7f + 2.1f * mag) * u * (0.65f + 0.35f * depth)
    val col = if (mag > 0.65f) Color.White else lerp(Cyan, Color.White, 0.6f)
    if (i < SKY_CONST || mag > 0.5f) drawCircle(Cyan.al(0.14f * al), rad * 3f, p)
    drawCircle(col.al(al), rad, p)
}

/**
 * Звёздная сфера: 126 звёзд и 4 созвездия в экваториальных координатах. Небо медленно вращается
 * вокруг Полярной звезды, сфера поворачивается на курс и наклоняется вместе с телефоном.
 * Задние звёзды рисуются до «стекла», передние после него: отсюда глубина. [mix] 0 — плоский диск.
 */
private fun DrawScope.drawSphere(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float, mix: Float) {
    val u = g.u
    val c = Offset(cx, cy)
    val rad = r * 0.80f
    val sa = mix * mix * a

    val hd = e.headingDeg * DEG2RAD
    val cH = cos(hd)
    val sH = sin(hd)
    val lat = e.latDeg * DEG2RAD
    val sinLat = sin(lat)
    val cosLat = cos(lat)
    val cR = cos(e.skyRot)
    val sR = sin(e.skyRot)
    val phi = mix * (0.55f + 1.1f * e.parY)
    val th = mix * 1.1f * e.parX
    val cp = cos(phi)
    val sp = sin(phi)
    val ct = cos(th)
    val st = sin(th)
    val pf = 0.10f * mix

    // проекция всех звёзд: ноль тригонометрии на звезду
    for (i in 0 until SKY_STARS) {
        val cRa = g.skyCosRa[i]
        val sRa = g.skySinRa[i]
        val cosH = cR * cRa + sR * sRa
        val sinH = sR * cRa - cR * sRa
        val cd = g.skyCosDec[i]
        val sd = g.skySinDec[i]
        g.project(
            -cd * sinH,
            sd * cosLat - cd * sinLat * cosH,
            sinLat * sd + cosLat * cd * cosH,
            cH, sH, cp, sp, ct, st
        )
        val s = 1f + pf * g.pZ
        g.skyX[i] = cx + rad * g.pX * s
        g.skyY[i] = cy - rad * g.pY * s
        g.skyZ[i] = g.pZ
    }

    // задняя полусфера
    for (i in 1 until SKY_STARS) if (g.skyZ[i] < 0f) drawStar(g, e, i, sa, u)

    // «стекло»: тёмная синева поверх задних звёзд
    drawCircle(SkyDeep.al(0.55f * sa), rad, c)
    drawCircle(Cyan.al(0.04f * sa), rad * 0.74f, c)

    // линии созвездий
    val lines = CONST_LINES.size / 2
    for (l in 0 until lines) {
        val ia = CONST_LINES[2 * l]
        val ib = CONST_LINES[2 * l + 1]
        val depth = 0.5f + 0.25f * (g.skyZ[ia] + g.skyZ[ib])
        drawLine(
            Cyan.al((0.12f + 0.38f * depth) * sa),
            Offset(g.skyX[ia], g.skyY[ia]), Offset(g.skyX[ib], g.skyY[ib]),
            1.1f * u
        )
    }

    // горизонт: окружность N-E-S-W в тех же осях
    g.path.reset()
    for (k in 0..72) {
        val idx = if (k == 72) 0 else k
        g.project(g.sin5[idx], g.cos5[idx], 0f, cH, sH, cp, sp, ct, st)
        val s = 1f + pf * g.pZ
        val x = cx + rad * g.pX * s
        val y = cy - rad * g.pY * s
        if (k == 0) g.path.moveTo(x, y) else g.path.lineTo(x, y)
    }
    drawPath(g.path, Cyan.al(0.60f * sa), style = g.thin)

    // ось мира: от южного полюса неба к Полярной звезде
    g.project(0f, cosLat, sinLat, cH, sH, cp, sp, ct, st)
    val s1 = 1f + pf * g.pZ
    val ax1 = cx + rad * g.pX * s1
    val ay1 = cy - rad * g.pY * s1
    g.project(0f, -cosLat, -sinLat, cH, sH, cp, sp, ct, st)
    val s2 = 1f + pf * g.pZ
    drawLine(
        Cyan.al(0.20f * sa),
        Offset(cx + rad * g.pX * s2, cy - rad * g.pY * s2), Offset(ax1, ay1), 1f * u
    )

    // передняя полусфера
    for (i in 1 until SKY_STARS) if (g.skyZ[i] >= 0f) drawStar(g, e, i, sa, u)

    // Полярная звезда: самая яркая, пульсирует, разгорается сильнее, когда телефон смотрит на север
    val p0 = Offset(g.skyX[0], g.skyY[0])
    val pd = 0.55f + 0.45f * (0.5f + 0.5f * g.skyZ[0])
    val pulse = 0.85f + 0.15f * sin(e.orbitPhase * 3f)
    val nl = if (e.lockShown == 0) e.northLock01 else 0f
    val hr = (9f + 7f * nl) * u * pulse
    val ray = hr * (2.0f + 1.2f * nl)
    drawCircle(Accent.al(0.14f * sa * pd), hr * 1.8f, p0)
    drawCircle(Accent.al(0.30f * sa * pd), hr, p0)
    drawLine(Accent.al(0.55f * sa * pd), Offset(p0.x - ray, p0.y), Offset(p0.x + ray, p0.y), 1.3f * u)
    drawLine(Accent.al(0.55f * sa * pd), Offset(p0.x, p0.y - ray), Offset(p0.x, p0.y + ray), 1.3f * u)
    drawCircle(Color.White.al(0.98f * sa * pd), 2.6f * u, p0)

    // стороны света на горизонте
    for (q in 0 until 4) {
        g.project(CARD_EX[q], CARD_NY[q], 0f, cH, sH, cp, sp, ct, st)
        val s = 1f + pf * g.pZ
        var x = cx + rad * g.pX * s
        var y = cy - rad * g.pY * s
        val dx = x - cx
        val dy = y - cy
        val dl = hypot(dx, dy)
        if (dl > 1f) {
            x += dx / dl * 13f * u
            y += dy / dl * 13f * u
        }
        val depth = 0.4f + 0.6f * (0.5f + 0.5f * g.pZ)
        val col = if (q == 0) Accent else Color.White
        drawCentered(g.cardLetters[q], x, y, col.al(depth * sa))
    }

    // редкий метеор
    val mt = e.mt01
    if (mt >= 0f) {
        val hx = cx + (e.mtX + e.mtDx * mt) * r
        val hy = cy + (e.mtY + e.mtDy * mt) * r
        val t0 = (mt - 0.35f).coerceAtLeast(0f)
        val tx = cx + (e.mtX + e.mtDx * t0) * r
        val ty = cy + (e.mtY + e.mtDy * t0) * r
        val fade = (1f - mt) * sa
        drawLine(Cyan.al(0.35f * fade), Offset(tx, ty), Offset(hx, hy), 4f * u)
        drawLine(Color.White.al(0.90f * fade), Offset(tx, ty), Offset(hx, hy), 1.6f * u)
        drawCircle(Color.White.al(fade), 2f * u, Offset(hx, hy))
    }

    // обод и блик на стекле
    drawCircle(Cyan.al(0.10f * sa), rad + 3f * u, c, style = g.glow)
    drawCircle(Cyan.al(0.45f * sa), rad, c, style = g.thin)
    drawArc(
        Color.White.al(0.20f * sa), 200f, 42f, false,
        Offset(cx - rad, cy - rad), Size(rad * 2f, rad * 2f), style = g.ring
    )
}
