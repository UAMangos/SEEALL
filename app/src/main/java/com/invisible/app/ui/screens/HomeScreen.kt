package com.invisible.app.ui.screens

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.invisible.app.AppLifecycle
import com.invisible.app.IdleClock
import com.invisible.app.ui.components.ExitOverlay
import com.invisible.app.ui.components.NeonButton
import com.invisible.app.ui.components.NeonExitButton
import com.invisible.app.ui.components.exitAppFully
import com.invisible.app.ui.components.findActivity
import com.invisible.app.audio.AudioEngine
import com.invisible.app.ui.components.Neon3DTextButton
import com.invisible.app.ui.components.NeonBackground
import com.invisible.app.ui.components.NeonCanvas
import com.invisible.app.ui.components.NeonText
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun HomeScreen(onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    var exiting by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    // Тихий джаз главного экрана: стартует при открытии (и при возврате в приложение), гаснет при уходе с экрана.
    // IdleClock.onHome разрешает заставку по бездействию только здесь, на главном экране.
    val resumes = AppLifecycle.resumeCount
    LaunchedEffect(resumes) { AudioEngine.playHomeMusic() }
    DisposableEffect(Unit) {
        IdleClock.onHome = true
        onDispose {
            IdleClock.onHome = false
            AudioEngine.stopHomeMusic()
        }
    }

    // фаза цвета читается только там, где нужна (в отрисовке плиток и в маленьких элементах),
    // поэтому весь экран не пересобирается на каждом кадре
    val t = rememberInfiniteTransition(label = "cycle")
    val phaseState = t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(10000, easing = LinearEasing), RepeatMode.Restart),
        label = "cyclePhase"
    )

    Box(Modifier.fillMaxSize()) {
        NeonBackground()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(end = 12.dp)) { HomeClock() }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsButton3D(phaseState) {
                        AudioEngine.click()
                        onNavigate("settings")
                    }
                    SoundButton3D()
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val gap = 16.dp
                // сетка 2×4 со скроллом: сторона считается только от ширины, по высоте плитки не ужимаются
                val side: Dp = (maxWidth - gap) / 2
                val scrollState = rememberScrollState()
                val density = LocalDensity.current
                val rowStepPx = with(density) { (side + TILE_EXTRA_H + gap).toPx() }
                val rowHeightPx = with(density) { (side + TILE_EXTRA_H).toPx() }
                val viewportPx = with(density) { maxHeight.toPx() }
                // более плавная и немного более медленная инерция прокрутки, чем стандартная
                val fling = remember { SmoothFling(exponentialDecay(frictionMultiplier = FLING_FRICTION), FLING_VELOCITY_SCALE, FLING_MAX_VELOCITY) }

                Column(
                    modifier = Modifier.verticalScroll(scrollState, flingBehavior = fling),
                    verticalArrangement = Arrangement.spacedBy(gap),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.drumBend(0, scrollState, rowStepPx, rowHeightPx, viewportPx),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        NeonTile("Мой телефон", "память · батарея", 0, phaseState, 0.00f, side, { drumAmount(0, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("device") }
                        NeonTile("Погода", "небо · что надеть", 5, phaseState, 0.90f, side, { drumAmount(0, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("weather") }
                    }
                    Row(
                        modifier = Modifier.drumBend(1, scrollState, rowStepPx, rowHeightPx, viewportPx),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        NeonTile("Wi-Fi", "сети · радар", 1, phaseState, 0.20f, side, { drumAmount(1, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("wifi") }
                        NeonTile("Bluetooth", "устройства рядом", 2, phaseState, 0.40f, side, { drumAmount(1, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("bluetooth") }
                    }
                    Row(
                        modifier = Modifier.drumBend(2, scrollState, rowStepPx, rowHeightPx, viewportPx),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        NeonTile("SOTA", "сигнал · дистанция", 4, phaseState, 0.80f, side, { drumAmount(2, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("cellular") }
                        NeonTile("GPS", "координаты · сонар", 3, phaseState, 0.60f, side, { drumAmount(2, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("gps") }
                    }
                    Row(
                        modifier = Modifier.drumBend(3, scrollState, rowStepPx, rowHeightPx, viewportPx),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        NeonTile("Compass", "азимут · север", COMPASS_KIND, phaseState, 0.30f, side, { drumAmount(3, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("compass") }
                        NeonTile("Планета", "атлас · города мира", ATLAS_KIND, phaseState, 0.50f, side, { drumAmount(3, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("atlas") }
                    }
                    Row(
                        modifier = Modifier.drumBend(4, scrollState, rowStepPx, rowHeightPx, viewportPx),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        NeonTile("IRadio", "эфир · станции", IRADIO_KIND, phaseState, 0.70f, side, { drumAmount(4, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("iradio") }
                        NeonTile("Relax", "отдых · факты · загадки", RELAX_KIND, phaseState, 0.10f, side, { drumAmount(4, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("relax") }
                    }
                    Row(
                        modifier = Modifier.drumBend(5, scrollState, rowStepPx, rowHeightPx, viewportPx),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        NeonTile("TV", "скоро в эфире", TV_KIND, phaseState, 0.60f, side, { drumAmount(5, scrollState, rowStepPx, rowHeightPx, viewportPx) }) { onNavigate("tv") }
                    }
                }
            }

            // внизу: слева неоновая кнопка «ВЫХОД», справа подпись автора (переливается, по нажатию «Хо-Хо» и окно письма)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                NeonExitButton {
                    if (!exiting) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        AudioEngine.stopHomeMusic()
                        exiting = true
                    }
                }
                CopyrightFooter(phaseState) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    AudioEngine.hoHo()
                    onNavigate("mail")
                }
            }
        }

        if (exiting) {
            ExitOverlay {
                context.exitAppFully()
            }
        }

    }
}

/** Объёмная кнопка «Настройки» справа сверху; цвет переливается вместе с общей фазой. */
@Composable
private fun SettingsButton3D(phaseState: State<Float>, onClick: () -> Unit) {
    Neon3DTextButton(
        text = "Настройки",
        color = neonColor(phaseState.value + 0.6f),
        onClick = onClick
    )
}

/** Объёмная кнопка «Звук: ВКЛ / ВЫКЛ» под кнопкой «Настройки»: включает и выключает всю музыку и звуки кнопок. */
@Composable
private fun SoundButton3D() {
    var soundOn by remember { mutableStateOf(AudioEngine.enabled) }
    Neon3DTextButton(
        text = if (soundOn) "Звук: ВКЛ" else "Звук: ВЫКЛ",
        color = if (soundOn) NeonGreen else NeonCyan,
        onClick = {
            soundOn = !soundOn
            AudioEngine.enabled = soundOn
            if (soundOn) {
                AudioEngine.click()
                // мы на главном экране: тихий джаз возвращается сразу
                AudioEngine.playHomeMusic()
            }
        }
    )
}

/** Небольшая неоновая «таблетка» сверху экрана; цвет переливается вместе с общей фазой. */
@Composable
private fun NeonChip(
    phaseState: State<Float>,
    shift: Float,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    val chip = neonColor(phaseState.value + shift)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(chip.copy(alpha = 0.15f))
            .border(1.4.dp, chip, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        content()
    }
}

@Composable
private fun CopyrightFooter(phaseState: State<Float>, onClick: () -> Unit) {
    val phase = phaseState.value
    // цвета радуги сдвигаются со временем, получается переливание
    val colors = List(7) { i -> Color.hsv(((phase * 720f) + i * 55f) % 360f, 0.75f, 1f) }
    Text(
        text = "Автор: © Andrii Sheremet",
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        style = TextStyle(
            brush = Brush.horizontalGradient(colors),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.6.sp
        )
    )
}

private fun drumAmount(
    rowIndex: Int,
    scrollState: androidx.compose.foundation.ScrollState,
    rowStepPx: Float,
    rowHeightPx: Float,
    viewportPx: Float
): Float {
    if (rowStepPx <= 1f) return 0f
    val rowTop = rowIndex * rowStepPx - scrollState.value
    val inset = rowStepPx * DRUM_INSET
    val top = minOf(inset, scrollState.value.toFloat()) - rowTop
    val bottom = rowTop + rowHeightPx - viewportPx + minOf(inset, (scrollState.maxValue - scrollState.value).toFloat())
    val over = maxOf(top, bottom)
    return (over / (rowStepPx * 0.92f)).coerceIn(0f, 1f)
}

/**
 * Эффект 3D-барабана у верхней и нижней границы списка: ряд, уходящий за край, заваливается назад
 * (сверху вращение вокруг нижней кромки ряда, снизу вокруг верхней), сужается и плавно гаснет.
 * Читает прокрутку только в графическом слое, поэтому экран не перекомпонуется.
 */
private fun Modifier.drumBend(
    rowIndex: Int,
    scrollState: androidx.compose.foundation.ScrollState,
    rowStepPx: Float,
    rowHeightPx: Float,
    viewportPx: Float
): Modifier = this.graphicsLayer {
    if (rowStepPx <= 1f) return@graphicsLayer
    val rowTop = rowIndex * rowStepPx - scrollState.value
    val rowBottom = rowTop + rowHeightPx
    val zone = rowStepPx * 0.92f
    // изгиб начинается чуть раньше края, но на концах списка крайний ряд стоит ровно
    val inset = rowStepPx * DRUM_INSET
    val aboveTop = minOf(inset, scrollState.value.toFloat()) - rowTop
    val belowBottom = rowBottom - viewportPx + minOf(inset, (scrollState.maxValue - scrollState.value).toFloat())
    if (aboveTop > 0f) {
        val t = (aboveTop / zone).coerceIn(0f, 1f)
        val c = cos(t * (PI.toFloat() * 0.38f))
        rotationX = t * 76f
        scaleX = 0.76f + 0.24f * c
        alpha = (1f - t * t * 0.92f).coerceIn(0f, 1f)
        cameraDistance = 12f * density
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
    } else if (belowBottom > 0f) {
        val t = (belowBottom / zone).coerceIn(0f, 1f)
        val c = cos(t * (PI.toFloat() * 0.38f))
        rotationX = -t * 76f
        scaleX = 0.76f + 0.24f * c
        alpha = (1f - t * t * 0.92f).coerceIn(0f, 1f)
        cameraDistance = 12f * density
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
    }
}

/** Насколько раньше края начинается изгиб барабана (доля шага ряда). */
private const val DRUM_INSET = 0.25f

/** Сила трения инерции: больше значение, раньше останавливается список. */
private const val FLING_FRICTION = 1.15f

/** Доля скорости броска, с которой начинается инерция (меньше 1 - спокойнее). */
private const val FLING_VELOCITY_SCALE = 0.6f

/**
 * Потолок скорости инерции, px/с. Как бы резко ни смахнули, список проедет не больше примерно одного ряда:
 * путь инерции = скорость / (4.2 * FLING_FRICTION).
 */
private const val FLING_MAX_VELOCITY = 1650f

/** Скорость, px/с, ниже которой инерция обрывается. */
private const val FLING_STOP_VELOCITY = 90f

/** Плавная экспоненциальная инерция вместо стандартной: без резкого начала, чуть короче и медленнее. */
private class SmoothFling(
    private val decay: DecayAnimationSpec<Float>,
    private val velocityScale: Float,
    private val maxVelocity: Float
) : FlingBehavior {
    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        val v0 = (initialVelocity * velocityScale).coerceIn(-maxVelocity, maxVelocity)
        if (abs(v0) < 1f) return 0f
        var last = 0f
        var left = 0f
        AnimationState(initialValue = 0f, initialVelocity = v0).animateDecay(decay) {
            val delta = value - last
            last = value
            val consumed = scrollBy(delta)
            // почти остановились: гасим инерцию, иначе «невидимый» хвост прокрутки съедает нажатие
            if (abs(velocity) < FLING_STOP_VELOCITY) cancelAnimation()
            if (abs(delta - consumed) > 0.5f) {
                left = velocity // упёрлись в край списка
                cancelAnimation()
            }
        }
        return left
    }
}

/** Добавка к высоте плитки (≈1.1 мм): плитки стройнее, вокруг значка больше воздуха. Размер значка не меняется. */
private val TILE_EXTRA_H = 7.dp

/** Индекс значка плитки Compass в drawTileIcon. */
private const val COMPASS_KIND = 6

/** Индекс значка плитки IRadio (интернет-радио) в drawTileIcon. */
private const val IRADIO_KIND = 7

/** Индекс значка плитки «Планета» (3D-глобус, атлас мира) в drawTileIcon. */
private const val ATLAS_KIND = 8

/** Индекс значка плитки Relax (лотос) в drawTileIcon. */
private const val RELAX_KIND = 9

/** Индекс значка плитки TV (телевизор) в drawTileIcon. */
private const val TV_KIND = 10

/** Время последнего принятого нажатия на любую плитку. */
private var lastTileTap = 0L
private const val TILE_LOCK_MS = 700L

@Composable
private fun NeonTile(
    title: String,
    subtitle: String,
    kind: Int,
    phaseState: State<Float>,
    offset: Float,
    side: Dp,
    bend: () -> Float,
    onClick: () -> Unit
) {
    val phase = phaseState.value
    var pressed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val ripple = remember { Animatable(0f) }

    val interaction = remember { MutableInteractionSource() }
    val touching by interaction.collectIsPressedAsState()
    val down = pressed || touching

    // 0 = плитка выпуклая, 1 = продавлена
    val press by animateFloatAsState(
        targetValue = if (down) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium),
        label = "tilePress"
    )
    val depthDp = 26.dp

    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else if (touching) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "tileScale"
    )
    val flash by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(220),
        label = "tileFlash"
    )
    val runPhase by rememberInfiniteTransition(label = "tileRun").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart),
        label = "tileRunPhase"
    )

    val base = neonColor(phase + offset)
    val shown = lerp(base, NeonGreen, flash)
    val accent = neonColor(phase + offset + 0.25f)

    Box(
        modifier = Modifier
            .size(side, side + TILE_EXTRA_H)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationX = 9f * press
                cameraDistance = 14f * density
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.85f)
            }
            .clickable(
                interactionSource = interaction,
                indication = null
            ) {
                // один замок на все плитки: серия быстрых нажатий даёт один звук и один переход
                val now = android.os.SystemClock.uptimeMillis()
                if (!pressed && now - lastTileTap > TILE_LOCK_MS) {
                    lastTileTap = now
                    pressed = true
                    // у Compass свой аккорд (3), у IRadio — тёплый Fmaj7 (5); AudioEngine.tile сам ограничивает диапазон
                    AudioEngine.tile(
                        when (kind) {
                            COMPASS_KIND -> 3
                            IRADIO_KIND -> 5
                            ATLAS_KIND -> 2
                            RELAX_KIND -> 5
                            TV_KIND -> 1
                            else -> kind
                        }
                    )
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    scope.launch { ripple.animateTo(1f, tween(520)) }
                    scope.launch {
                        delay(260)
                        onClick()
                        // если экран не сменился (переход ещё шёл или его отменили жестом «Назад»),
                        // плитка должна снова нажиматься
                        delay(300)
                        pressed = false
                        ripple.snapTo(0f)
                    }
                }
            }
    ) {
        NeonCanvas(Modifier.size(side, side + TILE_EXTRA_H), 18.dp) { glow ->
            val inset = 10.dp.toPx()
            val depth = depthDp.toPx()
            // лицевая грань: при нажатии уходит вниз (до 90% толщины), тень и боковина сжимаются
            val sink = depth * 0.90f * press
            val faceH = size.height - inset * 2 - depth
            val tl = Offset(inset, inset + sink)
            val sz = Size(size.width - inset * 2, faceH)
            // чем сильнее ряд уходит за край «барабана», тем круглее углы плитки
            val cr = CornerRadius((26f + 30f * bend()).dp.toPx())
            // значок остаётся на прежнем месте и прежнего размера: считаем от высоты плитки без добавки
            val ctr = Offset(size.width / 2f, tl.y + (faceH - TILE_EXTRA_H.toPx()) * 0.42f)
            val iconS = size.width * 0.30f
            val faceBottom = tl.y + faceH

            if (glow) {
                drawRoundRect(shown.copy(alpha = 0.60f - 0.25f * press), tl, sz, cr, style = Stroke(12.dp.toPx()))
                drawRoundRect(shown.copy(alpha = 0.20f + 0.55f * flash), tl, sz, cr)
                drawTileIcon(kind, shown, ctr, iconS, 10.dp.toPx())
            } else {
                val sh = 1f - 0.45f * press                       // тень слабее, когда клавиша продавлена
                val shadowDy = 4.dp.toPx() - 2.dp.toPx() * press
                val sideTop = inset + depth

                // 0) цветной отсвет на «полу» под плиткой (неон отражается от поверхности)
                drawRoundRect(
                    shown.copy(alpha = 0.20f * sh),
                    Offset(inset - 7.dp.toPx(), sideTop + shadowDy + 1.dp.toPx()),
                    Size(sz.width + 14.dp.toPx(), faceH),
                    CornerRadius(cr.x + 7.dp.toPx())
                )
                // 1) мягкая многослойная тень на фоне под клавишей
                for (k in 0 until 4) {
                    val grow = (2f + 2.5f * k).dp.toPx()
                    drawRoundRect(
                        Color.Black.copy(alpha = (0.20f - 0.035f * k) * sh),
                        Offset(inset - grow, sideTop + shadowDy - grow * 0.15f),
                        Size(sz.width + grow * 2f, faceH + grow * 0.6f),
                        CornerRadius(cr.x + grow)
                    )
                }
                // 2) плотная контактная тень прямо под нижней кромкой
                drawRoundRect(
                    Color.Black.copy(alpha = 0.75f * sh),
                    Offset(inset + 1.dp.toPx(), sideTop + shadowDy),
                    Size(sz.width - 2.dp.toPx(), faceH),
                    cr
                )
                // 3) боковина-«толщина» клавиши: 10 слоёв-экструзия от лицевой грани вниз, цвет темнеет к низу
                val layers = 10
                for (k in layers downTo 1) {
                    val f = k / layers.toFloat()
                    drawRoundRect(
                        lerp(lerp(shown, Color.Black, 0.30f), lerp(shown, Color.Black, 0.90f), f),
                        Offset(inset, tl.y + (sideTop - tl.y) * f), sz, cr
                    )
                }
                // 3b) блик на левом ребре боковины и тёмная нижняя кромка
                drawRoundRect(
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.35f),
                        0.35f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.55f),
                        start = Offset(inset, sideTop),
                        end = Offset(inset + sz.width, sideTop + faceH)
                    ),
                    Offset(inset, sideTop), sz, cr, style = Stroke(2.dp.toPx())
                )
                // 4) непрозрачная основа лицевой грани, чтобы боковина не просвечивала
                drawRoundRect(lerp(Color(0xFF0A0F22), shown, 0.18f), tl, sz, cr)
                // 5) стеклянная заливка с переходом между двумя неоновыми цветами
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(
                            shown.copy(alpha = 0.34f + 0.45f * flash),
                            accent.copy(alpha = 0.08f + 0.25f * flash)
                        ),
                        start = tl,
                        end = Offset(tl.x + sz.width, tl.y + sz.height)
                    ),
                    tl, sz, cr
                )
                // 6) выпуклость: световое пятно в левом верхнем углу (при нажатии гаснет)
                drawRoundRect(
                    Brush.radialGradient(
                        0f to Color.White.copy(alpha = 0.42f * (1f - 0.7f * press)),
                        0.55f to Color.White.copy(alpha = 0.08f),
                        1f to Color.Transparent,
                        center = Offset(tl.x + sz.width * 0.28f, tl.y + faceH * 0.22f),
                        radius = sz.width * 0.85f
                    ),
                    tl, sz, cr
                )
                // 7) выпуклость: затемнение к правому нижнему углу и «губа» у нижней кромки
                drawRoundRect(
                    Brush.linearGradient(
                        0f to Color.Transparent,
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.40f),
                        start = Offset(tl.x + sz.width * 0.25f, tl.y + faceH * 0.25f),
                        end = Offset(tl.x + sz.width, tl.y + sz.height)
                    ),
                    tl, sz, cr
                )
                drawRoundRect(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.38f),
                        startY = tl.y,
                        endY = faceBottom
                    ),
                    tl, sz, cr
                )
                // 7b) стеклянный блик: светлая линза на верхней половине грани, при нажатии гаснет
                drawRoundRect(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.34f * (1f - 0.8f * press)),
                        1f to Color.White.copy(alpha = 0.02f),
                        startY = tl.y + 6.dp.toPx(),
                        endY = tl.y + faceH * 0.52f
                    ),
                    Offset(tl.x + 7.dp.toPx(), tl.y + 6.dp.toPx()),
                    Size(sz.width - 14.dp.toPx(), faceH * 0.46f),
                    CornerRadius(cr.x - 8.dp.toPx())
                )
                // 8) рамка: светлая сверху-слева, цветная в середине, тёмная снизу-справа
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(
                            lerp(shown, Color.White, 0.60f),
                            shown,
                            lerp(accent, Color.Black, 0.45f)
                        ),
                        start = tl,
                        end = Offset(tl.x + sz.width, tl.y + sz.height)
                    ),
                    tl, sz, cr, style = Stroke(3.dp.toPx())
                )
                // 9) фаска: яркий блик по верхней и левой кромке внутри рамки
                drawRoundRect(
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.95f * (1f - 0.6f * press)),
                        0.35f to Color.White.copy(alpha = 0.12f),
                        0.60f to Color.Transparent,
                        start = tl,
                        end = Offset(tl.x + sz.width, tl.y + sz.height)
                    ),
                    Offset(tl.x + 1.5.dp.toPx(), tl.y + 1.5.dp.toPx()),
                    Size(sz.width - 3.dp.toPx(), sz.height - 3.dp.toPx()),
                    CornerRadius(cr.x - 1.5.dp.toPx()),
                    style = Stroke(1.8.dp.toPx())
                )
                // 10) фаска: тёмная внутренняя тень по нижней и правой кромке
                drawRoundRect(
                    Brush.linearGradient(
                        0f to Color.Transparent,
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.55f),
                        start = tl,
                        end = Offset(tl.x + sz.width, tl.y + sz.height)
                    ),
                    Offset(tl.x + 4.dp.toPx(), tl.y + 4.dp.toPx()),
                    Size(sz.width - 8.dp.toPx(), sz.height - 8.dp.toPx()),
                    CornerRadius(cr.x - 4.dp.toPx()),
                    style = Stroke(2.dp.toPx())
                )
                // 11) продавливание: грань темнеет и получает внутреннюю тень сверху
                if (press > 0.01f) {
                    drawRoundRect(Color.Black.copy(alpha = 0.22f * press), tl, sz, cr)
                    drawRoundRect(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.45f * press),
                            0.25f to Color.Transparent,
                            startY = tl.y,
                            endY = faceBottom
                        ),
                        tl, sz, cr
                    )
                }
                // иконка с «толщиной»: 5 тёмных копий вниз, мягкая тень, затем светящийся контур
                val ex = 1.2.dp.toPx() * (1f - 0.8f * press)
                drawTileIcon(kind, Color.Black.copy(alpha = 0.35f), Offset(ctr.x, ctr.y + ex * 7f), iconS, 5.dp.toPx())
                for (k in 5 downTo 1) {
                    drawTileIcon(kind, lerp(shown, Color.Black, 0.35f + 0.10f * k), Offset(ctr.x, ctr.y + ex * k), iconS, 4.5.dp.toPx())
                }
                drawTileIcon(kind, shown, ctr, iconS, 4.5.dp.toPx())
                drawTileIcon(kind, Color.White.copy(alpha = 0.92f), ctr, iconS, 1.7.dp.toPx())
            }

            // бегущий огонёк по периметру плитки: почти невидимый (alpha 0.12-0.18)
            val path = Path().apply {
                addRoundRect(RoundRect(tl.x, tl.y, tl.x + sz.width, tl.y + sz.height, cr))
            }
            val pm = PathMeasure()
            pm.setPath(path, false)
            val len = pm.length
            val seg = len * 0.20f
            val start = runPhase * len
            val spot = lerp(shown, Color.White, 0.75f).copy(alpha = if (glow) 0.12f else 0.16f)
            val sw = if (glow) 10.dp.toPx() else 4.dp.toPx()
            val piece = Path()
            if (start + seg <= len) {
                pm.getSegment(start, start + seg, piece, true)
                drawPath(piece, spot, style = Stroke(sw, cap = StrokeCap.Round))
            } else {
                pm.getSegment(start, len, piece, true)
                drawPath(piece, spot, style = Stroke(sw, cap = StrokeCap.Round))
                val piece2 = Path()
                pm.getSegment(0f, start + seg - len, piece2, true)
                drawPath(piece2, spot, style = Stroke(sw, cap = StrokeCap.Round))
            }

            // ударная волна при нажатии
            val rp = ripple.value
            if (!glow && rp > 0f && rp < 1f) {
                drawCircle(
                    NeonGreen.copy(alpha = (1f - rp) * 0.9f),
                    rp * size.maxDimension * 0.85f,
                    Offset(size.width / 2f, tl.y + faceH / 2f),
                    style = Stroke(5.dp.toPx() * (1f - rp) + 1.dp.toPx())
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .graphicsLayer { translationY = depthDp.toPx() * 0.90f * press }
                .padding(bottom = depthDp + 18.dp, start = 14.dp, end = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(shown.copy(alpha = 0.95f), Offset.Zero, 16f)
                )
            )
            Text(
                text = subtitle,
                textAlign = TextAlign.Center,
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.65f), fontSize = 10.5.sp)
            )
        }
    }
}

/** Один лепесток лотоса: две дуги, сходящиеся внизу в [bottom] и вверху на высоте [h]. */
private fun DrawScope.lotusPetal(color: Color, bottom: Offset, h: Float, sw: Float) {
    val r = h * 0.75f
    val half = h * 0.5f
    val d = kotlin.math.sqrt(r * r - half * half)
    val th = Math.toDegrees(kotlin.math.asin((half / r).toDouble())).toFloat()
    val midY = bottom.y - half
    val st = Stroke(sw, cap = StrokeCap.Round)
    drawArc(
        color = color, startAngle = -th, sweepAngle = 2f * th, useCenter = false,
        topLeft = Offset(bottom.x - d - r, midY - r), size = Size(r * 2f, r * 2f), style = st
    )
    drawArc(
        color = color, startAngle = 180f - th, sweepAngle = 2f * th, useCenter = false,
        topLeft = Offset(bottom.x + d - r, midY - r), size = Size(r * 2f, r * 2f), style = st
    )
}

private fun DrawScope.drawTileIcon(kind: Int, color: Color, c: Offset, s: Float, sw: Float) {
    val cap = StrokeCap.Round
    when (kind) {
        0 -> { // телефон
            val w = s * 0.62f
            val h = s * 1.05f
            drawRoundRect(
                color,
                Offset(c.x - w / 2f, c.y - h / 2f),
                Size(w, h),
                CornerRadius(s * 0.14f),
                style = Stroke(sw)
            )
            drawLine(
                color,
                Offset(c.x - w * 0.16f, c.y + h * 0.36f),
                Offset(c.x + w * 0.16f, c.y + h * 0.36f),
                sw,
                cap = cap
            )
            drawLine(
                color,
                Offset(c.x - w * 0.08f, c.y - h * 0.38f),
                Offset(c.x + w * 0.08f, c.y - h * 0.38f),
                sw,
                cap = cap
            )
        }
        1 -> { // Wi-Fi
            val base = Offset(c.x, c.y + s * 0.45f)
            for (i in 1..3) {
                val r = s * 0.34f * i
                drawArc(
                    color = color,
                    startAngle = -135f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(base.x - r, base.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(sw, cap = cap)
                )
            }
            drawCircle(color, sw * 1.1f, base)
        }
        2 -> { // Bluetooth
            val u = s * 0.5f
            val p = Path().apply {
                moveTo(c.x - u, c.y - u * 0.6f)
                lineTo(c.x + u, c.y + u * 0.6f)
                lineTo(c.x, c.y + u * 1.4f)
                lineTo(c.x, c.y - u * 1.4f)
                lineTo(c.x + u, c.y - u * 0.6f)
                lineTo(c.x - u, c.y + u * 0.6f)
            }
            drawPath(p, color, style = Stroke(sw, cap = cap, join = StrokeJoin.Round))
        }
        3 -> { // GPS
            val r = s * 0.6f
            drawCircle(color, r, c, style = Stroke(sw))
            drawCircle(color, r * 0.3f, c)
            drawLine(color, Offset(c.x, c.y - r * 1.4f), Offset(c.x, c.y - r * 0.6f), sw, cap = cap)
            drawLine(color, Offset(c.x, c.y + r * 0.6f), Offset(c.x, c.y + r * 1.4f), sw, cap = cap)
            drawLine(color, Offset(c.x - r * 1.4f, c.y), Offset(c.x - r * 0.6f, c.y), sw, cap = cap)
            drawLine(color, Offset(c.x + r * 0.6f, c.y), Offset(c.x + r * 1.4f, c.y), sw, cap = cap)
        }
        5 -> { // погода: солнце и облако
            val sc = Offset(c.x - s * 0.22f, c.y - s * 0.26f)
            val r = s * 0.24f
            drawCircle(color, r, sc, style = Stroke(sw))
            for (i in 0 until 6) {
                val a = ((110f + i * 48f) * (PI / 180.0)).toFloat()
                drawLine(
                    color,
                    Offset(sc.x + cos(a) * r * 1.45f, sc.y + sin(a) * r * 1.45f),
                    Offset(sc.x + cos(a) * r * 1.95f, sc.y + sin(a) * r * 1.95f),
                    sw,
                    cap = cap
                )
            }
            val cx = c.x + s * 0.10f
            val b = c.y + s * 0.50f
            val l = cx - s * 0.45f
            val rr = cx + s * 0.45f
            val cloud = Path().apply {
                moveTo(l + s * 0.15f, b)
                arcTo(Rect(l, b - s * 0.30f, l + s * 0.30f, b), 90f, 180f, false)
                arcTo(Rect(cx - s * 0.25f, b - s * 0.52f, cx + s * 0.15f, b - s * 0.12f), 180f, 180f, false)
                arcTo(Rect(rr - s * 0.30f, b - s * 0.30f, rr, b), 270f, 180f, false)
                close()
            }
            drawPath(cloud, color, style = Stroke(sw, cap = cap, join = StrokeJoin.Round))
        }
        COMPASS_KIND -> { // компас: кольцо, 4 засечки, стрелка (без букв)
            val r = s * 0.72f
            drawCircle(color, r, c, style = Stroke(sw))
            for (i in 0 until 4) {
                val a = (i * 90f * (PI / 180.0)).toFloat()
                val ax = sin(a)
                val ay = -cos(a)
                drawLine(
                    color,
                    Offset(c.x + ax * r * 0.72f, c.y + ay * r * 0.72f),
                    Offset(c.x + ax * r * 0.94f, c.y + ay * r * 0.94f),
                    sw,
                    cap = cap
                )
            }
            // стрелка-ромб, повёрнутая на 35°
            val ang = (35f * (PI / 180.0)).toFloat()
            val ux = sin(ang)
            val uy = -cos(ang)
            val px = -uy
            val py = ux
            val tip = Offset(c.x + ux * r * 0.55f, c.y + uy * r * 0.55f)
            val tail = Offset(c.x - ux * r * 0.55f, c.y - uy * r * 0.55f)
            val lft = Offset(c.x - px * r * 0.16f, c.y - py * r * 0.16f)
            val rgt = Offset(c.x + px * r * 0.16f, c.y + py * r * 0.16f)
            drawLine(color, tip, lft, sw * 0.8f, cap = cap)
            drawLine(color, tip, rgt, sw * 0.8f, cap = cap)
            drawLine(color, tail, lft, sw * 0.8f, cap = cap)
            drawLine(color, tail, rgt, sw * 0.8f, cap = cap)
        }
        IRADIO_KIND -> { // IRadio: передатчик с симметричными дугами радиоволн
            val apex = Offset(c.x, c.y - s * 0.60f)
            val footY = c.y + s * 0.78f
            // антенна-ромб на вершине мачты
            val head = Path().apply {
                moveTo(apex.x, apex.y)
                lineTo(c.x + s * 0.17f, apex.y + s * 0.24f)
                lineTo(c.x, apex.y + s * 0.46f)
                lineTo(c.x - s * 0.17f, apex.y + s * 0.24f)
                close()
            }
            drawPath(head, color, style = Stroke(sw * 0.95f, cap = cap, join = StrokeJoin.Round))
            // мачта с двумя перекладинами и опорой
            drawLine(color, Offset(c.x, apex.y + s * 0.44f), Offset(c.x, footY), sw, cap = cap)
            drawLine(
                color,
                Offset(c.x - s * 0.24f, footY - s * 0.06f),
                Offset(c.x + s * 0.24f, footY - s * 0.06f),
                sw,
                cap = cap
            )
            drawLine(
                color,
                Offset(c.x - s * 0.14f, apex.y + s * 0.74f),
                Offset(c.x + s * 0.14f, apex.y + s * 0.74f),
                sw * 0.85f,
                cap = cap
            )
            // симметричные дуги радиоволн слева и справа от вершины
            for (i in 1..2) {
                val r = s * 0.08f + s * 0.30f * i
                val arcStroke = Stroke(sw * 0.85f, cap = cap)
                drawArc(
                    color = color,
                    startAngle = 132f,
                    sweepAngle = 96f,
                    useCenter = false,
                    topLeft = Offset(apex.x - r, apex.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = arcStroke
                )
                drawArc(
                    color = color,
                    startAngle = -48f,
                    sweepAngle = 96f,
                    useCenter = false,
                    topLeft = Offset(apex.x - r, apex.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = arcStroke
                )
            }
        }
        ATLAS_KIND -> { // Планета: глобус с меридианами, параллелями и орбитальным кольцом
            val r = s * 0.60f
            drawCircle(color, r, c, style = Stroke(sw))
            // меридианы: центральный и овал
            drawOval(color, Offset(c.x - r * 0.45f, c.y - r), Size(r * 0.9f, r * 2f), style = Stroke(sw * 0.8f))
            drawLine(color, Offset(c.x, c.y - r), Offset(c.x, c.y + r), sw * 0.8f, cap = cap)
            // экватор и две параллели
            drawLine(color, Offset(c.x - r, c.y), Offset(c.x + r, c.y), sw * 0.8f, cap = cap)
            val dy = r * 0.5f
            val dx = kotlin.math.sqrt(r * r - dy * dy)
            drawLine(color, Offset(c.x - dx, c.y - dy), Offset(c.x + dx, c.y - dy), sw * 0.7f, cap = cap)
            drawLine(color, Offset(c.x - dx, c.y + dy), Offset(c.x + dx, c.y + dy), sw * 0.7f, cap = cap)
            // орбитальное кольцо: нижняя дуга спереди глобуса
            drawArc(
                color = color,
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(c.x - r * 1.28f, c.y - r * 0.34f),
                size = Size(r * 2.56f, r * 0.68f),
                style = Stroke(sw * 0.8f, cap = cap)
            )
        }
        RELAX_KIND -> { // Relax: лотос из трёх лепестков над линией воды
            val bottom = Offset(c.x, c.y + s * 0.42f)
            lotusPetal(color, bottom, s * 1.0f, sw * 0.9f)
            rotate(-42f, pivot = bottom) { lotusPetal(color, bottom, s * 0.86f, sw * 0.9f) }
            rotate(42f, pivot = bottom) { lotusPetal(color, bottom, s * 0.86f, sw * 0.9f) }
            drawLine(
                color,
                Offset(c.x - s * 0.62f, bottom.y + sw * 2f),
                Offset(c.x + s * 0.62f, bottom.y + sw * 2f),
                sw * 0.8f,
                cap = cap
            )
        }
        TV_KIND -> { // TV: телевизор с антеннами
            val top = c.y - s * 0.28f
            drawLine(color, Offset(c.x, top), Offset(c.x - s * 0.4f, c.y - s * 0.7f), sw, cap = cap)
            drawLine(color, Offset(c.x, top), Offset(c.x + s * 0.4f, c.y - s * 0.7f), sw, cap = cap)
            drawRoundRect(color, Offset(c.x - s * 0.75f, top), Size(s * 1.5f, s * 0.95f), CornerRadius(s * 0.18f), style = Stroke(sw))
            drawRoundRect(color, Offset(c.x - s * 0.58f, top + s * 0.16f), Size(s * 0.88f, s * 0.63f), CornerRadius(s * 0.1f), style = Stroke(sw * 0.6f))
            drawCircle(color, sw * 0.9f, Offset(c.x + s * 0.53f, c.y))
            drawCircle(color, sw * 0.9f, Offset(c.x + s * 0.53f, c.y + s * 0.28f))
            drawLine(color, Offset(c.x - s * 0.4f, top + s * 0.95f), Offset(c.x - s * 0.52f, top + s * 1.14f), sw, cap = cap)
            drawLine(color, Offset(c.x + s * 0.4f, top + s * 0.95f), Offset(c.x + s * 0.52f, top + s * 1.14f), sw, cap = cap)
        }
        else -> { // вышка
            val top = Offset(c.x, c.y - s * 0.55f)
            val bl = Offset(c.x - s * 0.5f, c.y + s * 0.65f)
            val br = Offset(c.x + s * 0.5f, c.y + s * 0.65f)
            drawLine(color, top, bl, sw, cap = cap)
            drawLine(color, top, br, sw, cap = cap)
            drawLine(color, Offset(c.x - s * 0.25f, c.y + s * 0.1f), Offset(c.x + s * 0.25f, c.y + s * 0.1f), sw, cap = cap)
            drawCircle(color, sw * 1.1f, top)
            for (i in 1..2) {
                val r = s * 0.28f * i
                drawArc(
                    color = color,
                    startAngle = -50f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(top.x - r, top.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(sw * 0.8f, cap = cap)
                )
                drawArc(
                    color = color,
                    startAngle = 130f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(top.x - r, top.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(sw * 0.8f, cap = cap)
                )
            }
        }
    }
}
