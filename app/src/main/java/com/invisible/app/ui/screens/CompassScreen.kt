package com.invisible.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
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
import com.invisible.app.compass.CompassAstro
import com.invisible.app.compass.CompassEngine
import com.invisible.app.compass.SkyState
import com.invisible.app.compass.CompassGnssCourse
import com.invisible.app.compass.CompassGps
import com.invisible.app.compass.CompassLocation
import com.invisible.app.compass.CompassSensors
import com.invisible.app.compass.CompassSound
import com.invisible.app.compass.COMET_TIP_R
import com.invisible.app.compass.DEG2RAD
import com.invisible.app.compass.EarthGlobe
import com.invisible.app.compass.TAIL_N
import com.invisible.app.compass.angleDiff
import com.invisible.app.data.datastore.SettingsRepository
import com.invisible.app.ui.components.Neon3DTextButton
import com.invisible.app.ui.theme.BgVoid
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Два режима: «Стрелка» рисуется в Canvas, «Аврора» — отдельная композиция. Неизвестный id даёт [ARROW]. */
private enum class CompassMode(val id: String, val title: String, val description: String) {
    ARROW(
        "arrow", "Стрелка",
        "3D-Земля с днём и ночью в реальном времени, ваша точка пульсирует. Стрелка-комета; Солнце и Луна за кольцом. Тап по Земле открывает «Планету» с поиском городов."
    ),
    AURORA(
        "aurora", "Аврора",
        "Северное сияние над горизонтом строго на севере поверх камеры. Без доступа к камере — ночное небо."
    );
    /** Режим со своей отрисовкой и датчиками: Canvas экрана для него ничего не рисует. */
    val isLive: Boolean get() = this == AURORA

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
    onMagneticAnomaly: ((Float) -> Unit)? = null,
    onOpenAtlas: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val anomalyCallback by rememberUpdatedState(onMagneticAnomaly)
    // тап по Земле: большой глобус теперь живёт на отдельном экране «Планета»; без колбэка работает прежний разворот
    val openAtlas by rememberUpdatedState(onOpenAtlas)

    // true, пока выбран режим «Аврора»: у неё своя вибрация, тики сторон света отключены
    val liveMode = remember { mutableStateOf(false) }
    // true, пока развёрнут большой глобус: звуков в этом режиме нет
    val globeOpen = remember { mutableStateOf(false) }

    // свой источник координат: если вызывающий код их не передал, берём из GPS
    val gps = remember { CompassGps(context) }
    val location = lastLocation ?: gps.location
    val course = gnssCourse ?: gps.course
    // уровень подмены: детектор CompassGps либо проверка точки, пришедшей от вызывающего кода (та же логика: сеть UA, точка вне Украины)
    val spoofLevel = if (gps.spoof != 0) gps.spoof else lastLocation?.let { gps.judge(it.latitude, it.longitude) } ?: 0
    // проверенная точка: при подмене это последняя достоверная точка из CompassGps (например, Киев), никогда не подменная
    val trusted: CompassLocation? = if (spoofLevel != 0) gps.location else location
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        gps.start()
    }
    LaunchedEffect(Unit) {
        if (!gps.hasPermission()) {
            askLocation.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    val sensors = remember { CompassSensors(context) }
    val sound = remember { CompassSound() }
    DisposableEffect(sound) { onDispose { sound.release() } }
    LaunchedEffect(sound) { sound.play(CompassSound.Cue.ENTER) }
    val spoofed = spoofLevel != 0
    LaunchedEffect(spoofed) { if (spoofed && !globeOpen.value) sound.play(CompassSound.Cue.SPOOF) }
    val engine = remember {
        CompassEngine(sensors.reading).also { en ->
            en.onMagneticAnomaly = { v -> anomalyCallback?.invoke(v) }
            en.onCardinalTick = { if (!liveMode.value) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        }
    }
    val gfx = remember(density) { Gfx(density, textMeasurer).also { it.updateSun(System.currentTimeMillis()) } }
    // текстуры Земли (res/drawable-nodpi: earth_day, earth_night) грузятся вне главного потока; нет файлов — запасные
    LaunchedEffect(gfx) { gfx.earth.loadTextures(context) }

    // следит только за точностью магнитометра: при низкой точности включается анимация калибровки
    val watcher = remember { CompassAccuracyWatcher(context) { low -> engine.needsCalibration = low } }

    // выбранный режим: null, пока не прочитан из DataStore (до этого рисуется только фон)
    var mode by remember { mutableStateOf<CompassMode?>(null) }
    var prevMode by remember { mutableStateOf(CompassMode.ARROW) }
    val blend = remember { Animatable(1f) }

    // тап по Земле: false -> true -> false; expandAnim 0..1 плавно ведёт весь переход, в кадре читается только его значение
    var expandedEarth by remember { mutableStateOf(false) }
    val expandAnim = remember { Animatable(0f) }
    LaunchedEffect(expandedEarth) {
        expandAnim.animateTo(if (expandedEarth) 1f else 0f, tween(520, easing = FastOutSlowInEasing))
    }
    BackHandler(enabled = expandedEarth) { expandedEarth = false }
    // жесты глобуса работают только в развёрнутом режиме; при сворачивании ручной поворот и зум плавно возвращаются к курсу
    LaunchedEffect(expandedEarth, gfx) {
        gfx.earth.manualEnabled = expandedEarth
        globeOpen.value = expandedEarth
    }

    LaunchedEffect(Unit) {
        val saved = CompassMode.fromId(SettingsRepository.compassMode(context).first())
        mode = saved
        prevMode = saved
        liveMode.value = saved.isLive
    }

    LaunchedEffect(trusted, spoofLevel) {
        val spoofed = spoofLevel != 0
        sensors.trustLocation = !spoofed
        // при подмене склонение считается по последней нормальной точке, даже если ей больше 30 минут
        engine.setLocation(if (spoofed) trusted?.copy(timeMs = System.currentTimeMillis()) else trusted)
        gfx.setCoords(trusted)
        gfx.altitudeM = trusted?.altitudeM?.takeIf { it != 0.0 }
    }
    // глобус: при подмене центрируется по последней достоверной точке из CompassGps (Киев), подменные координаты (Перу) не используются
    LaunchedEffect(trusted?.latitude, trusted?.longitude, gfx) {
        gfx.earth.setTarget(trusted?.latitude, trusted?.longitude)
    }
    LaunchedEffect(gps.status, gfx) { gfx.setStatus(gps.status) }
    LaunchedEffect(spoofLevel, gfx) { gfx.setSpoof(spoofLevel) }
    LaunchedEffect(course, gfx) {
        engine.gnssCourse = course
        gfx.gnss = course
    }
    // Подсолнечная точка (по ней строится терминатор Земли) считается ТОЛЬКО по текущему времени UTC:
    // координаты и подмена GPS (РЭБ «Lima») на освещение планеты не влияют
    LaunchedEffect(gfx) {
        while (true) {
            gfx.updateSun(System.currentTimeMillis())
            delay(5_000)
        }
    }
    // Солнце и Луна (азимут и высота для значков 2-го экрана, восход и закат): всегда для проверенной точки; при подмене это
    // последняя достоверная точка из CompassGps, ложная точка (Лима) сюда никогда не попадает. Берём самое свежее значение
    // trusted на каждом шаге, пересчёт раз в 30 с, при смене точки или уровня подмены — сразу
    val trustedNow by rememberUpdatedState(trusted)
    val latKey = trusted?.let { Math.round(it.latitude * 100) }
    val lonKey = trusted?.let { Math.round(it.longitude * 100) }
    LaunchedEffect(latKey, lonKey, spoofLevel, gfx) {
        while (true) {
            val at = trustedNow
            gfx.updateSky(at?.let { CompassAstro.compute(it.latitude, it.longitude, System.currentTimeMillis()) })
            delay(30_000)
        }
    }

    // датчики и Fused-клиент: подписка по жизненному циклу, отписка в onDispose
    DisposableEffect(sensors) {
        val owner = context.findLifecycleOwner()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    sensors.start()
                    watcher.start()
                    gps.start()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    sensors.stop()
                    watcher.stop()
                    gps.stop()
                }
                else -> Unit
            }
        }
        if (owner != null) {
            owner.lifecycle.addObserver(observer)
        } else {
            sensors.start()
            watcher.start()
            gps.start()
        }
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            sensors.stop()
            watcher.stop()
            gps.stop()
        }
    }

    // единый кадровый цикл: dt берётся из времени кадра, поэтому 24–120 Гц ведут себя одинаково
    LaunchedEffect(engine) {
        var last = 0L
        var northArmed = false // сначала нужно отвернуться от севера
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                last = now
                engine.step(dt)
                if (engine.ready) {
                    val off = abs(angleDiff(engine.headingDeg, 0f))
                    if (off > 8f) {
                        northArmed = true
                    } else if (off < 3f && northArmed) {
                        northArmed = false
                        if (!liveMode.value && !globeOpen.value) sound.play(CompassSound.Cue.NORTH)
                    }
                }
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
                        if (!expandedEarth) AudioEngine.click()
                        if (expandedEarth) {
                            expandedEarth = false
                        } else {
                            onBack()
                        }
                    }
                )
                Text(
                    text = "Compass",
                    style = TextStyle(color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                )
            }

            // единственный Canvas: «Стрелка» рисуется в нём, переключение — перекрёстное затухание
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            Canvas(
                Modifier
                    // циферблат шире полей экрана: Canvas выступает за поля Column на CANVAS_BLEED_DP с каждой стороны
                    // при зуме Земли выступ растёт до полей Column, и Canvas занимает всю ширину экрана
                    .layout { measurable, constraints ->
                        val bleed = (CANVAS_BLEED_DP + (SCREEN_PAD_DP - CANVAS_BLEED_DP) * expandAnim.value).dp.roundToPx()
                        val wide = constraints.maxWidth + 2 * bleed
                        val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
                        layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
                    }
                    .fillMaxSize()
                    // тап по области 3D-Земли переключает зум; в других режимах и во время кроссфейда не работает
                    .pointerInput(selected, expandedEarth) {
                        // развёрнутый глобус: вращение пальцем с инерцией, щипок, двойной тап; одиночный тап его не сворачивает
                        if (selected != CompassMode.ARROW || !expandedEarth) return@pointerInput
                        detectGlobeGestures(
                            onStart = { gfx.earth.beginDrag() },
                            onDrag = { d -> gfx.earth.dragBy(d.x, d.y) },
                            onZoom = { z -> gfx.earth.zoomBy(z) },
                            onRotate = { r -> gfx.earth.rotateBy(r) },
                            onEnd = { gfx.earth.endDrag() },
                            onDoubleTap = { gfx.earth.toggleZoom() }
                        )
                    }
                    .pointerInput(selected, expandedEarth) {
                        if (selected != CompassMode.ARROW || expandedEarth) return@pointerInput
                        detectTapGestures { p ->
                            if (blend.value >= 1f && hitEarth(gfx, size.width.toFloat(), size.height.toFloat(), p.x, p.y)) {
                                val atlas = openAtlas
                                if (atlas != null) atlas() else expandedEarth = true
                            }
                        }
                    }
            ) {
                gfx.expand = expandAnim.value
                @Suppress("UNUSED_VARIABLE")
                val tick = engine.frame // подписка на кадр только в фазе отрисовки
                val m = mode ?: return@Canvas
                if (!engine.ready) return@Canvas
                val b = blend.value
                // «Аврора» и «Аврора 3D» рисуют сами: в готовом виде Canvas их не трогает
                if (m.isLive && b >= 1f) return@Canvas
                if (b < 1f) drawModeSwitch(gfx, engine, prevMode, m, b) else drawMode(gfx, engine, m, 1f)
                drawNorthLock(gfx, engine)
                drawCalibration(gfx, engine)
            }

            // кнопка «К моей точке»: видна только на развёрнутом глобусе при проверенной точке; без звука и вибрации
            if (selected == CompassMode.ARROW && trusted != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 6.dp)
                        .graphicsLayer { alpha = expandAnim.value }
                        .clip(RoundedCornerShape(10.dp))
                        .background(BgVoid.copy(alpha = 0.6f))
                        .background(Cyan.copy(alpha = 0.14f))
                        .border(1.2.dp, Cyan.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .then(
                            if (expandedEarth) {
                                Modifier.pointerInput(Unit) { detectTapGestures { gfx.earth.recenter() } }
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "К моей точке",
                        maxLines = 1,
                        softWrap = false,
                        style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    )
                }
            }

            // «Аврора»: появляются после схлопывания старого режима (вторая половина кроссфейда)
            if (selected.isLive) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = ((blend.value - 0.5f) / 0.5f).coerceIn(0f, 1f) }
                ) {
                    CompassAuroraAR(Modifier.fillMaxSize())
                }
            }
            }

            if (!sensors.hasRotationSensor) {
                Text(
                    text = "Датчик ориентации недоступен на этом устройстве",
                    style = BodyStyle.copy(color = Accent, fontSize = 12.sp),
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            // переключатель и описание гаснут при зуме Земли, а их место отдаётся Canvas: его высота плавно растёт
            Column(
                Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val p = measurable.measure(constraints)
                        layout(p.width, (p.height * (1f - expandAnim.value)).roundToInt()) { p.place(0, 0) }
                    }
                    .graphicsLayer { alpha = 1f - expandAnim.value }
            ) {
                ModeSwitch(selected = selected, onSelect = { if (!expandedEarth) select(it) })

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
}

/** Компактный переключатель режимов: короткие подписи в одну строку, сегменты равной ширины. */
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

private const val TWO_PI_F = 6.2831855f
private const val RAD_TO_DEG = 57.29578f

// ---- Геометрия циферблата («Стрелка») ----
/** Насколько Canvas выступает за поля экрана с каждой стороны, dp. */
private const val CANVAS_BLEED_DP = 10
/** Центр кольца по вертикали, доля высоты Canvas. */
private const val DIAL_CY = 0.37f
/** Радиус букв N/E/S/W в долях радиуса кольца. */
private const val CARD_LETTER_R = 1.115f
/** Свободное место от крайней буквы E/W до края Canvas, dp. */
private const val DIAL_SIDE_DP = 12f
/** Земля внутри кольца: радиус в долях радиуса кольца. */
private const val GLOBE_R = 0.75f
/** Направляющая окружность между Землёй и кометой. */
private const val GUIDE_R = 0.775f
/** Основание стрелки-кометы; острие — [COMET_TIP_R]. */
private const val ARROW_BASE_R = 0.80f
/** Радиус цифр 30/60/120… на циферблате: между кометой и внутренними концами тиков. */
private const val DIAL_LABEL_R = 0.835f

/** Развёрнутая Земля (тап): шар занимает весь «радиус» зума, циферблата, шкалы и стрелки в этом режиме нет. */
private const val GLOBE_R_EXP = 1.0f
/** Диаметр развёрнутой Земли в долях ширины экрана (94 %), отступ от края ~11 dp. */
private const val EXPAND_EARTH_FRAC = 0.47f
/** Минимальный отступ Земли от края экрана при зуме, dp. */
private const val EXPAND_SIDE_DP = 10f
/** Зазор между компактным азимутом (он стоит у самого верха Canvas) и Землёй при зуме, dp. */
private const val EXPAND_GAP_DP = 6f
/** Насколько азимут при зуме приподнят над верхом блока, dp (цифры стоят вплотную к верхней панели). */
private const val EXPAND_DIGITS_LIFT_DP = 2f
/** Боковое поле Column с Canvas, dp: при зуме Canvas выходит за него и занимает всю ширину экрана. */
private const val SCREEN_PAD_DP = 16

private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** Радиус кольца в обычном виде: максимум по ширине (с местом под буквы сторон света), но не выше доли высоты Canvas. */
private fun dialR(g: Gfx, w: Float, h: Float): Float =
    minOf((w * 0.5f - DIAL_SIDE_DP * g.u) / CARD_LETTER_R, h * 0.29f)

/** Радиус развёрнутой Земли: ~94 % ширины экрана, высота (с запасом под плашку РЭБ) её не сжимает. */
private fun expandFullR(g: Gfx, w: Float, h: Float): Float {
    val byWidth = minOf(w * EXPAND_EARTH_FRAC, w * 0.5f - EXPAND_SIDE_DP * g.u)
    val byHeight = (h - expandTop(g) - 8f * g.u - g.spoofReserve) * 0.5f
    return minOf(byWidth, byHeight)
}

/** Текущий радиус кольца с учётом зума [Gfx.expand] (0..1). При зуме кольцо не рисуется, радиус равен радиусу Земли. */
private fun dialRadius(g: Gfx, w: Float, h: Float): Float {
    val base = dialR(g, w, h)
    val ex = g.expand
    if (ex <= 0f) return base
    return mix(base, maxOf(expandFullR(g, w, h), base), ex)
}

/** Высота блока «компактный азимут у верха Canvas + зазор» над Землёй при зуме. */
private fun expandTop(g: Gfx): Float =
    g.glyphs[0].size.height * 0.8f - EXPAND_DIGITS_LIFT_DP * g.u + EXPAND_GAP_DP * g.u

/** Текущий центр кольца по вертикали: при зуме азимут вверху, Земля сразу под ним, плашка РЭБ под Землёй. */
private fun dialCenterY(g: Gfx, w: Float, h: Float): Float {
    val base = h * DIAL_CY
    val ex = g.expand
    if (ex <= 0f) return base
    val full = maxOf(expandFullR(g, w, h), dialR(g, w, h))
    val top = expandTop(g)
    // свободное место по высоте делится: чуть больше трети уходит вниз, чтобы сверху не было пустоты
    val spare = (h - top - 2f * full - g.spoofReserve - 8f * g.u).coerceAtLeast(0f)
    return mix(base, top + full + spare * 0.35f, ex)
}

/** Попадание тапа в область 3D-Земли (с небольшим запасом по краю). */
private fun hitEarth(g: Gfx, w: Float, h: Float, x: Float, y: Float): Boolean {
    val gr = dialRadius(g, w, h) * mix(GLOBE_R, GLOBE_R_EXP, g.expand)
    val dx = x - w * 0.5f
    val dy = y - dialCenterY(g, w, h)
    val lim = gr * 1.08f
    return dx * dx + dy * dy <= lim * lim
}

/**
 * Жесты развёрнутого глобуса: перетаскивание одним пальцем, щипок двумя, двойной тап.
 * Одиночный тап ничего не делает: из глобуса выходят только кнопкой «Назад» или системным жестом.
 */
private suspend fun PointerInputScope.detectGlobeGestures(
    onStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onZoom: (Float) -> Unit,
    onRotate: (Float) -> Unit,
    onEnd: () -> Unit,
    onDoubleTap: () -> Unit
) {
    val slop = viewConfiguration.touchSlop
    val tapTimeout = viewConfiguration.longPressTimeoutMillis
    val dblTimeout = viewConfiguration.doubleTapTimeoutMillis
    val dblDist = 48f * density
    var lastTapUp = 0L
    var lastTapPos = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        onStart()
        var zoomAcc = 1f
        var rotAcc = 0f
        var panAcc = Offset.Zero
        var pastSlop = false
        var multi = false
        var lastUp = down.uptimeMillis
        do {
            val event = awaitPointerEvent()
            lastUp = event.changes.maxOf { it.uptimeMillis }
            if (event.changes.size > 1) multi = true
            val canceled = event.changes.any { it.isConsumed }
            if (!canceled) {
                val zoomChange = event.calculateZoom()
                val rotChange = event.calculateRotation()
                val panChange = event.calculatePan()
                if (!pastSlop) {
                    zoomAcc *= zoomChange
                    rotAcc += rotChange
                    panAcc += panChange
                    val centroidSize = event.calculateCentroidSize(useCurrent = false)
                    if (abs(1f - zoomAcc) * centroidSize > slop || panAcc.getDistance() > slop ||
                        abs(rotAcc * 0.017453292f) * centroidSize > slop) pastSlop = true
                }
                if (pastSlop) {
                    if (panChange != Offset.Zero) onDrag(panChange)
                    if (zoomChange != 1f) onZoom(zoomChange)
                    if (rotChange != 0f) onRotate(rotChange)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            }
        } while (!canceled && event.changes.any { it.pressed })
        onEnd()
        if (!pastSlop && !multi && lastUp - down.uptimeMillis <= tapTimeout) {
            if (down.uptimeMillis - lastTapUp <= dblTimeout && (down.position - lastTapPos).getDistance() <= dblDist) {
                lastTapUp = 0L
                onDoubleTap()
            } else {
                lastTapUp = lastUp
                lastTapPos = down.position
            }
        }
    }
}

/** Число сегментов шлейфа стрелки. */
private const val TRAIL_SEGS = 6

/** Число точек «хвоста» в анимации калибровки. */
private const val CALIB_DOTS = 16

// ---- Солнечная система («Стрелка») ----
private val PlanetMagenta = Color(0xFFFF4FD8)
private val PlanetGreen = Color(0xFF7CFF6B)
private val SunCore = Color(0xFFFFE9A8)
private val PLANET_COLORS = arrayOf(Accent, Cyan, PlanetMagenta, PlanetGreen)
private val LOCK_COLORS = arrayOf(Accent, Cyan, PlanetMagenta, PlanetGreen)

/**
 * Анимация калибровки включается, когда точность магнитометра не выше этого уровня.
 * LOW = только плохая точность; SENSOR_STATUS_ACCURACY_MEDIUM покажет её заметно чаще.
 */
private const val CALIB_SHOW_UP_TO = SensorManager.SENSOR_STATUS_ACCURACY_LOW

private val RUMBS = arrayOf(
    "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
    "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
)

private class Gfx(d: Density, private val tm: TextMeasurer) {
    val u = d.density

    val path = Path()
    val path2 = Path()
    val buf = IntArray(8)

    val sin5 = FloatArray(72) { sin(it * 5f * DEG2RAD) }
    val cos5 = FloatArray(72) { cos(it * 5f * DEG2RAD) }

    val thin = Stroke(1.2f * u)
    val glow = Stroke(7f * u)
    val ring = Stroke(2f * u)

    /** Широкий мягкий контур для неонового свечения стрелки. */
    val glowWide = Stroke(10f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

    /** Ободок шлейфа стрелки. */
    val trail = Stroke(3f * u, cap = StrokeCap.Round)

    private val bigStyle = TextStyle(
        color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"
    )
    private val cardStyle = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    private val numStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontFeatureSettings = "tnum")
    private val rumbStyle = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    private val smallStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    private val coordStyle = TextStyle(
        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"
    )

    /** Плашка РЭБ: заголовок 17 sp и вторая строка 18 sp, оба Bold. */
    private val spoofTitleStyle = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    private val spoofSrcStyle = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    val plateStroke = Stroke(2.5f * u)
    val plateGlow = Stroke(6f * u)

    val glyphs: Array<TextLayoutResult> = Array(GLYPHS.length) { tm.measure(GLYPHS[it].toString(), bigStyle) }
    val cell: Float = (0..9).maxOf { glyphs[it].size.width }.toFloat()

    val cardLetters: Array<TextLayoutResult> = Array(4) { tm.measure("NESW"[it].toString(), cardStyle) }
    val numLabels: Array<TextLayoutResult> = Array(12) { tm.measure((it * 30).toString(), numStyle) }
    val rumbs: Array<TextLayoutResult> = Array(16) { tm.measure(RUMBS[it], rumbStyle) }

    val lblMag = tm.measure("МАГН.", smallStyle)
    var lblNoCoords = tm.measure("Поиск спутников…", smallStyle)
        private set

    var spoofTitle: TextLayoutResult? = null
        private set
    var spoofSource: TextLayoutResult? = null
        private set

    /** Высота плашки РЭБ вместе с запасом под неё, px: при зуме Земля не должна на неё налезать. */
    var spoofReserve = 0f
        private set

    fun setSpoof(level: Int) {
        spoofTitle = when (level) {
            2 -> tm.measure("⚠ Похоже на РЭБ «Lima»", spoofTitleStyle)
            1 -> tm.measure("⚠ Подмена GPS", spoofTitleStyle)
            else -> null
        }
        spoofSource = null
        val title = spoofTitle
        spoofReserve = if (title == null) 0f else {
            plateHeight(title.size.height.toFloat(), null) + 18f * u
        }
    }

    /** Полная высота плашки: два отступа 12 dp и 3 dp между строками. */
    fun plateHeight(titleH: Float, srcH: Float?): Float =
        titleH + (if (srcH != null) srcH + 3f * u else 0f) + 24f * u

    fun setStatus(text: String) {
        lblNoCoords = tm.measure(text, smallStyle)
    }
    val lblCalib = tm.measure("Покачайте телефон «восьмёркой»", smallStyle)

    /** Подпись координат под курсом; null, пока координат нет. Перемеряется только при смене текста (раз в несколько секунд GPS). */
    var coords: TextLayoutResult? = null
    private var coordText = ""

    fun setCoords(loc: CompassLocation?) {
        if (loc == null) {
            coords = null
            coordText = ""
            return
        }
        val s = formatDms(loc.latitude, loc.longitude)
        if (s == coordText) return
        coordText = s
        coords = tm.measure(s, coordStyle)
    }

    /** 3D-Земля: шейдер и текстуры создаются один раз. */
    val earth = EarthGlobe()

    /** Освещение Земли: подсолнечная точка только по времени UTC, координаты и подмена GPS не используются. */
    fun updateSun(nowMs: Long) {
        val sub = CompassAstro.subsolar(nowMs)
        earth.setSun(sub.latDeg, sub.lonDeg)
    }

    var sky: SkyState? = null
        private set
    var sunLine: TextLayoutResult? = null
        private set
    var gnss: CompassGnssCourse? = null
    var altitudeM: Double? = null
    private val chipCache = HashMap<String, TextLayoutResult>()
    val chipW = 78f * u
    val chipH = 34f * u
    val chipInset = 8f * u

    /** Зум Земли по тапу, 0..1: выставляется Canvas один раз за кадр, читают все функции отрисовки «Стрелки». */
    var expand = 0f

    fun chip(text: String): TextLayoutResult {
        if (chipCache.size > 300) chipCache.clear()
        return chipCache.getOrPut(text) { tm.measure(text, coordStyle) }
    }

    fun updateSky(s: SkyState?) {
        sky = s
        sunLine = s?.let {
            val light = when {
                it.golden -> " · золотой час"
                it.blue -> " · синий час"
                else -> ""
            }
            tm.measure("Восход ${hm(it.sunriseMs)} · Закат ${hm(it.sunsetMs)}$light", smallStyle)
        }
    }

    private fun hm(ms: Long?): String {
        if (ms == null) return "—"
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }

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
}

/** 50°27′00″ с. ш., 30°31′24″ в. д. */
private fun formatDms(lat: Double, lon: Double): String {
    fun part(v: Double, pos: String, neg: String): String {
        val a = abs(v)
        var d = a.toInt()
        var m = ((a - d) * 60.0).toInt()
        var s = Math.round(((a - d) * 60.0 - m) * 60.0).toInt()
        if (s >= 60) {
            s -= 60
            m += 1
        }
        if (m >= 60) {
            m -= 60
            d += 1
        }
        return "$d°${m.toString().padStart(2, '0')}′${s.toString().padStart(2, '0')}″ ${if (v >= 0.0) pos else neg}"
    }
    return part(lat, "с. ш.", "ю. ш.") + ", " + part(lon, "в. д.", "з. д.")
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
        CompassMode.AURORA -> Unit // рисуется отдельной композицией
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
    showCardinals: Boolean = true, labelScale: Float = 1f,
    labelR: Float = 0.66f, guideR: Float = 0.80f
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
    drawCircle(Cyan.al(0.22f * a * ringK), r * guideR, c, style = g.thin)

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
    if (aL <= 0.004f) return
    val labelRadius = r * labelR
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
                topLeft = Offset(cx - lr.size.width / 2f, cy - labelRadius - lr.size.height / 2f)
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

/**
 * Курс цифрами, под ним координаты, восход/закат и румб (МАГН. — только пока нет истинного севера).
 * При подмене координат вместо строки координат рисуется крупная красная плашка (17–18 sp Bold); она стоит только
 * в свободном месте под кольцом и не двигает циферблат. При зуме Земли ([Gfx.expand]) азимут уходит
 * к самому верху Canvas и становится компактным, остальные строки гаснут, плашка РЭБ остаётся под Землёй.
 */
private fun DrawScope.drawReadout(g: Gfx, e: CompassEngine, deg: Float, cx: Float, h: Float, ringBottom: Float, a: Float) {
    val u = g.u
    val ex = g.expand
    val fade = 1f - ex
    val room = h - ringBottom
    val n = g.putHeading(deg)
    val digitsNormal = ringBottom + room * 0.34f
    val digitsHalf = g.glyphs[0].size.height * 0.5f
    val dScale = mix(1f, 0.8f, ex)
    // при зуме азимут стоит у самого верха Canvas, вплотную к верхней панели («Назад / Compass»)
    val digitsZoom = digitsHalf * dScale - EXPAND_DIGITS_LIFT_DP * u
    val digitsY = mix(digitsNormal, digitsZoom, ex)
    if (fade > 0.01f) {
        scale(dScale, Offset(cx, digitsY)) { drawGlyphRow(g, n, cx, digitsY, Color.White.al(0.95f * a * fade)) }
    }
    // нижняя граница уже нарисованного, чтобы строки ниже не налезали
    var lowest = digitsY + digitsHalf * dScale
    val title = g.spoofTitle
    if (title != null) {
        val src = g.spoofSource
        val red = Color(0xFFFF4D4D)
        val tH = title.size.height.toFloat()
        val sH = src?.size?.height?.toFloat()
        val plateH = g.plateHeight(tH, sH)
        val plateW = maxOf(title.size.width, src?.size?.width ?: 0) + 28f * u
        // при развёрнутой Земле делаем плашку компактнее и объёмнее
        val sizeMul = mix(1f, 0.84f, ex)
        val fit = (((size.width - 16f * u) / plateW).coerceAtMost(1f)) * sizeMul
        val shownH = plateH * fit
        val normalCy = maxOf(ringBottom + room * 0.60f, digitsNormal + digitsHalf + 2f * u + shownH / 2f)
        // при зуме опускаем плашку ниже к нижнему краю экрана, оставляя воздух под Землёй
        val zoomCy = minOf(ringBottom + room * 0.56f, h - shownH / 2f - 18f * u)
        val plateCy = mix(normalCy, zoomCy, ex)
        val left = cx - plateW / 2f
        val top = plateCy - plateH / 2f
        val corner = CornerRadius(14f * u, 14f * u)
        scale(fit, Offset(cx, plateCy)) {
            // 3D-объём: мягкая нижняя тень, вертикальный градиент корпуса, верхний стеклянный блик и рамка
            drawRoundRect(Color.Black.al(0.55f * a), Offset(left, top + 3.5f * u), Size(plateW, plateH), corner)
            drawRoundRect(
                Brush.verticalGradient(
                    listOf(Color(0xFF4D0B12).al(0.96f * a), Color(0xFF220407).al(0.96f * a)),
                    startY = top, endY = top + plateH
                ),
                Offset(left, top), Size(plateW, plateH), corner
            )
            drawRoundRect(
                red.al(0.28f * a), Offset(left - 2f * u, top - 2f * u),
                Size(plateW + 4f * u, plateH + 4f * u), corner, style = g.plateGlow
            )
            drawRoundRect(
                Color.White.al(0.16f * a),
                Offset(left + 2f * u, top + 1.2f * u),
                Size(plateW - 4f * u, plateH * 0.42f),
                CornerRadius(12f * u, 12f * u)
            )
            drawRoundRect(red.al(0.92f * a), Offset(left, top), Size(plateW, plateH), corner, style = g.plateStroke)
            drawCentered(title, cx, top + 12f * u + tH / 2f, Color.White.al(a))
            if (src != null) {
                drawCentered(src, cx, top + 12f * u + tH + 3f * u + (sH ?: 0f) / 2f, Color(0xFFFF8A80).al(a))
            }
        }
        lowest = plateCy + shownH / 2f
    } else if (fade > 0.01f) {
        drawCentered(g.coords ?: g.lblNoCoords, cx, ringBottom + room * 0.58f, Accent.al(0.85f * a * fade))
    }
    if (fade <= 0.01f) return
    g.sunLine?.let {
        val y = ringBottom + room * 0.80f
        // под плашкой строка восхода/заката рисуется, только если для неё хватает места
        if (title == null || y - it.size.height * 0.5f >= lowest + 2f * u) {
            drawCentered(it, cx, y, Color.White.al(0.7f * a * fade))
        }
    }
    val rumb = g.rumbs[((deg + 11.25f) / 22.5f).toInt() % 16]
    val y = ringBottom + room * 0.92f
    if (e.isTrue) {
        drawCentered(rumb, cx, y, Cyan.al(0.95f * a * fade))
    } else {
        drawCentered(rumb, cx - 30f * g.u, y, Cyan.al(0.95f * a * fade))
        drawCentered(g.lblMag, cx + 30f * g.u, y, Color.White.al(0.65f * a * fade))
    }
}

/** Мягкая подсветка кольца в золотой и синий час. */
private fun DrawScope.drawSkyRing(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val s = g.sky ?: return
    val col = when {
        s.golden -> Color(0xFFFFB238)
        s.blue -> Color(0xFF4F7BFF)
        else -> return
    }
    val k = 0.8f + 0.2f * sin(e.orbitPhase * 2f)
    drawCircle(col.al(0.22f * k * a), r + 2f * g.u, Offset(cx, cy), style = g.glowWide)
    drawCircle(col.al(0.55f * k * a), r, Offset(cx, cy), style = g.ring)
}


/** Четыре чипа по углам вокруг кольца: высота, скорость, курс движения, наклон. */
private fun DrawScope.drawChips(g: Gfx, e: CompassEngine, cy: Float, r: Float, a: Float) {
    val gn = g.gnss?.takeIf { System.currentTimeMillis() - it.timeMs < 10_000L }
    val alt = g.altitudeM?.let { "${Math.round(it)} м" } ?: "—"
    val speed = gn?.let { "${Math.round(it.speedMps * 3.6f)} км/ч" } ?: "—"
    val course = gn?.takeIf { it.speedMps >= 1.5f }?.let { "${Math.round(it.bearingDeg) % 360}°" } ?: "—"
    val tilt = "${Math.round(acos(abs(e.levelZ).coerceAtMost(1f)) * RAD_TO_DEG)}°"
    val left = g.chipInset
    val right = size.width - g.chipW - g.chipInset
    val bottom = cy + r + 22f * g.u
    drawChip(g, "ВЫСОТА", alt, left, 8f * g.u, a)
    drawChip(g, "СКОРОСТЬ", speed, right, 8f * g.u, a)
    drawChip(g, "КУРС GPS", course, left, bottom, a)
    drawChip(g, "НАКЛОН", tilt, right, bottom, a)
}

private fun DrawScope.drawChip(g: Gfx, title: String, value: String, x: Float, y: Float, a: Float) {
    val corner = CornerRadius(10f * g.u, 10f * g.u)
    val sz = Size(g.chipW, g.chipH)
    drawRoundRect(Cyan.al(0.08f * a), Offset(x, y), sz, corner)
    drawRoundRect(Cyan.al(0.4f * a), Offset(x, y), sz, corner, style = g.thin)
    val mid = x + g.chipW / 2f
    scale(0.7f, Offset(mid, y + 9f * g.u)) { drawCentered(g.chip(title), mid, y + 9f * g.u, Cyan.al(0.9f * a)) }
    drawCentered(g.chip(value), mid, y + 23f * g.u, Color.White.al(0.95f * a))
}

// ---------- Стрелка: 3D-Земля в центре ----------

/**
 * N, E, S, W — тонкие метки: поворачиваются вместе с севером. В обычном виде стоят на кольце (буква снаружи),
 * при зуме Земли ([Gfx.expand]) остаются единственным элементом циферблата: четыре риски по внешнему краю Земли,
 * северная чуть длиннее, толще и цветная; буквы гаснут.
 */
private fun DrawScope.drawCardinalMarks(g: Gfx, e: CompassEngine, cx: Float, cy: Float, r: Float, a: Float) {
    val u = g.u
    val ex = g.expand
    val k = ((e.intro01 - 0.25f) / 0.75f).coerceIn(0f, 1f)
    if (k <= 0f) return
    // риски не должны вылезать за край экрана
    val edgeR = maxOf(size.width * 0.5f - 1.5f * u, r)
    for (i in 0 until 4) {
        val ang = (-g.earth.effectiveHeading + 90f * i) * DEG2RAD
        val sn = sin(ang)
        val cs = cos(ang)
        val lk = if (e.lockShown == i) e.northLock01 else 0f
        val col = if (i == 0) PLANET_COLORS[0] else lerp(PLANET_COLORS[i], Color.White, 0.7f * ex)
        val inR = mix(r * 0.955f, r - 2.5f * u, ex)
        val outR = minOf(mix(r * 1.045f, r + (if (i == 0) 10f else 7f) * u, ex), edgeR)
        val widthDp = mix(1.5f, if (i == 0) 2.4f else 1.6f, ex) + 1.3f * lk
        drawLine(
            col.al((0.85f + 0.15f * lk) * a * k),
            Offset(cx + inR * sn, cy - inR * cs),
            Offset(cx + outR * sn, cy - outR * cs),
            widthDp * u
        )
        // при зуме Земли буквы уходят за край экрана: плавно гаснут, метки остаются
        val lAlpha = (0.75f + 0.25f * lk) * a * k * (1f - ex)
        if (lAlpha > 0.004f) {
            val lx = cx + r * CARD_LETTER_R * sn
            val ly = cy - r * CARD_LETTER_R * cs
            scale(0.72f + 0.45f * lk, Offset(lx, ly)) {
                drawCentered(g.cardLetters[i], lx, ly, col.al(lAlpha))
            }
        }
    }
}

private fun DrawScope.drawArrowMode(g: Gfx, e: CompassEngine, a: Float) {
    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = dialCenterY(g, w, h)
    val r = dialRadius(g, w, h)
    val c = Offset(cx, cy)
    val ex = g.expand

    // экранный угол острия (по часовой от верха); во время входной анимации к курсу добавлен «раскрут»
    val spin = if (e.intro01 < 1f) 540f * (1f - easeOutBack(e.intro01)) else 0f
    val needle = -(e.arrowDeg + spin)

    // при зуме Земли циферблат, шкала, внутренняя сетка и стрелка-комета гаснут полностью и не рисуются:
    // от них остаются только четыре риски сторон света на краю Земли (drawCardinalMarks)
    val dialA = a * (1f - ex)
    if (dialA > 0.004f) {
        // буквы сторон света теперь тонкие метки на кольце (drawCardinalMarks), на циферблате их нет
        drawDial(
            g, cx, cy, r, 0f, dialA, Cyan, e.intro01, needle, 1f + 1.5f * e.cardFlash01,
            showCardinals = false, labelR = DIAL_LABEL_R, guideR = GUIDE_R
        )

        // импульс кольца в момент прохода N/E/S/W
        val cf = e.cardFlash01
        if (cf > 0.01f) {
            drawCircle(Accent.al(0.55f * cf * dialA), r + (3f + 8f * (1f - cf)) * u, c, style = g.glow)
        }
        drawSkyRing(g, e, cx, cy, r, dialA)
    }

    // Земля в центре: выезжает при входе; север глобуса смотрит на настоящий север
    val gk = ((e.intro01 - 0.15f) / 0.6f).coerceIn(0f, 1f)
    val gr = r * mix(GLOBE_R, GLOBE_R_EXP, ex) * easeOutBack(gk)
    if (gk > 0f) {
        g.earth.drawGlobe(this, cx, cy, gr, e.arrowDeg, e.parX, e.parY, a * gk, u, ex * a * gk)
    }
    // на 1-м экране (циферблат) рисуем метки сторон света, при зуме Земли убираем торчащие палки по краям
    if (dialA > 0.004f) drawCardinalMarks(g, e, cx, cy, r, dialA)

    // стрелка у внешнего края, между Землёй и кольцом (от 0.80 r до острия COMET_TIP_R): точку на Земле не закрывает
    e.tipR = COMET_TIP_R
    if (dialA > 0.004f) {
        // объём: стрелка и комета парят над циферблатом и сдвигаются против наклона, тень остаётся «на стекле»
        val nx = -e.parX * r * 0.10f
        val ny = -e.parY * r * 0.10f
        val inner = r * ARROW_BASE_R
        val tip = r * COMET_TIP_R
        val half = r * 0.045f
        g.path.reset()
        g.path.moveTo(cx, cy - tip)
        g.path.lineTo(cx - half, cy - inner)
        g.path.lineTo(cx + half, cy - inner)
        g.path.close()
        g.path2.reset()
        g.path2.moveTo(cx, cy + tip)
        g.path2.lineTo(cx - half, cy + inner)
        g.path2.lineTo(cx + half, cy + inner)
        g.path2.close()

        translate(left = 2.5f * u, top = 4f * u) {
            rotate(degrees = needle, pivot = c) {
                drawPath(g.path, Color.Black.al(0.22f * dialA))
                drawPath(g.path2, Color.Black.al(0.18f * dialA))
            }
        }

        translate(left = nx, top = ny) {
            rotate(degrees = needle, pivot = c) {
                drawPath(g.path, Accent.al(0.14f * dialA), style = g.glowWide)
                drawPath(g.path, Accent.al(0.50f * dialA))
                drawPath(g.path2, Cyan.al(0.18f * dialA))
                drawPath(g.path2, Cyan.al(0.55f * dialA), style = g.thin)
            }

            drawCometTail(g, e, cx, cy, r, dialA)

            // голова кометы на острие
            val th = needle * DEG2RAD
            val head = Offset(cx + tip * sin(th), cy - tip * cos(th))
            drawCircle(Accent.al(0.14f * dialA), 17f * u, head)
            drawCircle(Accent.al(0.30f * dialA), 10f * u, head)
            drawCircle(Accent.al(0.95f * dialA), 5.5f * u, head)
            drawCircle(Color.White.al(0.95f * dialA), 3f * u, head)
        }
    }

    // моя точка пульсирует поверх всего, что рисуется в центре
    if (gk > 0f) g.earth.drawPin(this, cx, cy, gr, a * gk, u)

    // чипы гаснут при зуме; значки Солнца и Луны (без подписей) есть только на 2-м экране (expandedEarth): появляются,
    // когда Земля почти развёрнута, и сразу гаснут при возврате; на 1-м экране их нет вовсе
    val extras = a * (1f - ex)
    if (extras > 0.01f) drawChips(g, e, cy, r, extras)

    // блик «стекла» и дужка на ободе кольца в развёрнутом режиме не нужны
    if (dialA > 0.004f) drawGlare(g, e, cx, cy, r, dialA)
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

/** Выезд с лёгким перелётом (~3 %): раскрут стрелки при входе на экран. */
private fun easeOutBack(p: Float): Float {
    val t = p - 1f
    return 1f + 1.7f * t * t * t + 0.7f * t * t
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
    val cy = dialCenterY(g, w, h)
    val r = dialRadius(g, w, h)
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
    // при зуме Земли кольца нет, дуга и лучи вокруг него не рисуются
    val kEx = 1f - g.expand
    val n = e.northLock01 * kEx
    val bst = e.northBurst01 * kEx
    if (n < 0.01f && bst < 0.01f) return

    val u = g.u
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cy = dialCenterY(g, w, h)
    val r = dialRadius(g, w, h)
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
    val cy = dialCenterY(g, w, h)
    val r = dialRadius(g, w, h)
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
