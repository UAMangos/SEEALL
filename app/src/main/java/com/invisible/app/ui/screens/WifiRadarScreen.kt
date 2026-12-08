package com.invisible.app.ui.screens

import android.content.Context
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.location.LocationManagerCompat
import com.invisible.app.audio.AudioEngine
import com.invisible.app.data.system.WifiState
import com.invisible.app.data.system.WifiTools
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.InfoRow
import com.invisible.app.ui.components.NeonCard
import com.invisible.app.ui.components.ButtonExtraHeight
import com.invisible.app.ui.components.HexPrism3D
import com.invisible.app.ui.components.Sphere3D
import com.invisible.app.ui.components.Tier3D
import com.invisible.app.ui.components.p3Shade
import com.invisible.app.ui.components.p3Tint
import com.invisible.app.ui.components.PermissionGate
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.components.SignalBars
import com.invisible.app.ui.components.frameSeconds
import com.invisible.app.ui.components.signalColor
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.InetAddress
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Голубой неон — сканирование эфира. */
private val ScanColor = Color(0xFF00E5FF)

/** Изумрудный неон — проверка локальной сети. */
private val LanColor = Color(0xFF00FF9D)

private const val TWO_PI = (2.0 * PI).toFloat()
private const val SCAN_MS = 5000L
private const val RESULT_MS = 7000L

// ============================================================================
//  Данные для списков во всплывающих окнах
// ============================================================================

/** Найденная Wi-Fi сеть. */
data class FoundNetwork(val ssid: String, val rssi: Int, val band: String, val security: String)

/** Найденное устройство в локальной сети. */
data class FoundDevice(val ip: String, val name: String?, val mac: String? = null)

// ============================================================================
//  Главный экран Wi-Fi
// ============================================================================

private enum class WifiSub { MAIN, SCAN, LAN }

/**
 * Раздел Wi-Fi целиком. Переходы на «сканировать сети WiFi» и «кто в моей сети» живут здесь,
 * в локальном состоянии, поэтому кнопки открывают нужные экраны независимо от AppNavGraph.
 * Загрузчики по умолчанию сканируют эфир (WifiManager) и подсеть /24; при желании можно подставить свои.
 */
@Composable
fun WifiRadarScreen(
    onBack: () -> Unit,
    loadNetworks: suspend (Context) -> List<FoundNetwork> = { c -> defaultNetworkLoader(c) },
    loadDevices: suspend (Context) -> List<FoundDevice> = { c -> defaultDeviceLoader(c) }
) {
    var sub by rememberSaveable { mutableStateOf(WifiSub.MAIN) }

    // системная «Назад» на подэкране возвращает на главный экран Wi-Fi
    BackHandler(enabled = sub != WifiSub.MAIN) { sub = WifiSub.MAIN }

    when (sub) {
        WifiSub.MAIN -> ScreenScaffold(title = "Wi-Fi", onBack = onBack, accent = NeonCyan) {
            PermissionGate(
                permissions = WifiTools.requiredPermissions(),
                rationale = "Чтобы показать имя и параметры сети, Android требует разрешение на геолокацию (и «Устройства поблизости» на Android 13+). Данные никуда не отправляются.",
                accent = NeonCyan
            ) {
                WifiMain(
                    onScan = { sub = WifiSub.SCAN },
                    onLan = { sub = WifiSub.LAN }
                )
            }
        }
        WifiSub.SCAN -> WifiScanScreen(onBack = { sub = WifiSub.MAIN }, loadNetworks = loadNetworks)
        WifiSub.LAN -> LanScanScreen(onBack = { sub = WifiSub.MAIN }, loadDevices = loadDevices)
    }
}

@Composable
private fun WifiMain(onScan: () -> Unit, onLan: () -> Unit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<WifiState?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var locationOn by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        while (true) {
            state = withContext(Dispatchers.IO) { WifiTools.current(context) }
            loaded = true
            locationOn = try {
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
                LocationManagerCompat.isLocationEnabled(lm)
            } catch (_: Exception) {
                true
            }
            delay(2000)
        }
    }

    val s = state

    // центральная анимация: неторопливые мягкие волны от значка Wi-Fi, цвет плавно перетекает
    CalmWifiWaves(NeonCyan)

    NeonCard(NeonCyan) {
        SectionTitle("Текущее подключение", NeonCyan)
        if (!loaded) {
            HintText("Читаю данные сети…")
        } else if (s == null || !s.connected) {
            HintText("Wi-Fi выключен или нет подключения к сети.")
        } else {
            InfoRow("Название (SSID)", s.ssid ?: "скрыто")
            SignalRow(s.rssi)
            // только значение диапазона, без скобок и МГц
            InfoRow("Частота", if (s.frequencyMhz > 0) s.band else "—")
            InfoRow("Канал", s.channel?.toString() ?: "—")
            InfoRow("Скорость линка", if (s.speedMbps > 0) "${s.speedMbps} Мбит/с" else "—")
            InfoRow("Локальный IP", s.ip ?: "—")
            InfoRow("Шлюз", s.gateway ?: "—")
            InfoRow("Маска подсети", s.mask ?: "—")
            InfoRow("Шифрование", s.security)
            if (s.ssid == null) {
                HintText(
                    if (!locationOn) "Название сети скрыто: Android отдаёт его только при включённой геолокации. Включите «Локация» в шторке телефона."
                    else "Название сети скрыто: Android отдаёт его только при выданном разрешении на геолокацию."
                )
            }
        }
    }

    // компактные объёмные кнопки разного цвета
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        VolumeButton("сканировать сети WiFi", ScanColor) {
            AudioEngine.softScan()
            onScan()
        }
        VolumeButton("кто в моей сети", LanColor) {
            AudioEngine.softScan()
            onLan()
        }
    }
}

/** Строка «Сигнал»: значение в dBm и цветные полоски (зелёный / оранжевый / красный). */
@Composable
private fun SignalRow(rssi: Int) {
    val color = signalColor(rssi)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Уровень сигнала",
            style = CaptionStyle.copy(fontSize = 14.sp),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "$rssi dBm",
            style = BodyStyle.copy(color = color, fontWeight = FontWeight.SemiBold),
            textAlign = TextAlign.End
        )
        Spacer(Modifier.width(10.dp))
        SignalBars(rssi)
    }
}

// ============================================================================
//  Покадровые часы (плавно на 60/90/120 Гц, чтение только на этапе рисования)
// ============================================================================

/** Общий кадровый таймер из GraphicsKit: один цикл кадров на всё приложение. */
@Composable
private fun rememberClock(): State<Float> = frameSeconds()

/** Фаза в «циклах» (0..1000), скорость можно менять на лету без скачков. Считается от общего таймера. */
@Composable
private fun rememberPhase(speed: Float): State<Float> {
    val sp = rememberUpdatedState(speed)
    val clock = frameSeconds()
    return remember(clock) { PhaseState(clock, sp) }
}

private class PhaseState(
    private val clock: State<Float>,
    private val speed: State<Float>
) : State<Float> {
    private var last = -1f
    private var acc = 0f
    override val value: Float
        get() {
            val now = clock.value
            if (last >= 0f) {
                val dt = (now - last).coerceIn(0f, 0.1f)
                if (dt > 0f) acc = (acc + dt * speed.value) % 1000f
            }
            last = now
            return acc
        }
}

// ============================================================================
//  Спокойные волны главного экрана
// ============================================================================

private class WavesCache(
    val u: Float,
    val cx: Float,
    val oy: Float,
    val rMax: Float,
    val radii: FloatArray,
    val glow: Brush,
    val ringWide: Stroke,
    val ringMid: Stroke,
    val ringThin: Stroke,
    val iconWide: Stroke,
    val iconThin: Stroke
)

private fun Density.buildWavesCache(w: Float, h: Float, color: Color): WavesCache {
    val u = 1.dp.toPx()
    val cx = w / 2f
    val oy = h * 0.88f
    val rMax = min(w * 0.46f, oy * 0.98f)
    return WavesCache(
        u = u, cx = cx, oy = oy, rMax = rMax,
        radii = floatArrayOf(rMax * 0.20f, rMax * 0.36f, rMax * 0.52f),
        // радиус 1: реальный размер задаётся масштабом при рисовании
        glow = Brush.radialGradient(
            listOf(color.copy(alpha = 0.55f), Color.Transparent),
            center = Offset(cx, oy),
            radius = 1f
        ),
        ringWide = Stroke(18f * u, cap = StrokeCap.Round),
        ringMid = Stroke(8f * u, cap = StrokeCap.Round),
        ringThin = Stroke(2f * u, cap = StrokeCap.Round),
        iconWide = Stroke(12f * u, cap = StrokeCap.Round),
        iconThin = Stroke(4f * u, cap = StrokeCap.Round)
    )
}

@Composable
private fun CalmWifiWaves(color: Color) {
    val clock = rememberClock()
    val accent = Color(0xFF6C8CFF)
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .drawWithCache {
                // кисти, Stroke и массивы строятся один раз на размер/цвет, а не на каждый кадр
                val c = buildWavesCache(size.width, size.height, color)
                onDrawBehind { drawCalmWaves(c, clock.value, color, accent) }
            }
    )
}

private fun DrawScope.drawCalmWaves(c: WavesCache, t: Float, color: Color, accent: Color) {
    val cx = c.cx
    val oy = c.oy
    val rMax = c.rMax
    val sway = 5f * sin(t / 3.1f * TWO_PI)

    // расходящиеся кольца: неторопливо, с мягким появлением и затуханием
    for (k in 0..3) {
        val tt = ((t / 5.2f) + k / 4f) % 1f
        val e = FastOutSlowInEasing.transform(tt)
        val r = rMax * (0.18f + 0.82f * e)
        val a = (1f - tt).pow(1.6f) * (tt * 6f).coerceAtMost(1f)
        if (a > 0.01f) {
            val col = colorLerp(color, accent, tt)
            val tl = Offset(cx - r, oy - r)
            val sz = Size(r * 2f, r * 2f)
            val st = -145f + sway
            drawArc(col.copy(alpha = 0.08f * a), st, 110f, false, tl, sz, style = c.ringWide)
            drawArc(col.copy(alpha = 0.18f * a), st, 110f, false, tl, sz, style = c.ringMid)
            drawArc(col.copy(alpha = 0.70f * a), st, 110f, false, tl, sz, style = c.ringThin)
        }
    }

    // значок Wi-Fi: «бегущая» яркость от точки наружу
    for (i in c.radii.indices) {
        val r = c.radii[i]
        val pulse = (0.5f + 0.5f * sin(TWO_PI * (t / 2.4f - i * 0.22f))).pow(2f)
        val a = 0.30f + 0.70f * pulse
        val tl = Offset(cx - r, oy - r)
        val sz = Size(r * 2f, r * 2f)
        drawArc(color.copy(alpha = 0.15f * a), -140f, 100f, false, tl, sz, style = c.iconWide)
        drawArc(colorLerp(color, Color.White, 0.25f * pulse).copy(alpha = a), -140f, 100f, false, tl, sz, style = c.iconThin)
    }
    val breathe = 0.5f + 0.5f * sin(t / 2.4f * TWO_PI)
    val center = Offset(cx, oy)
    scale((18f + 8f * breathe) * c.u, (18f + 8f * breathe) * c.u, center) {
        drawCircle(c.glow, 1f, center)
    }
    drawCircle(colorLerp(color, Color.White, 0.5f), radius = 4.5f * c.u, center = center)
}

// ============================================================================
//  Общие элементы (используются также в GpsSonarScreen.kt и вложенных экранах)
// ============================================================================

internal fun lightenColor(c: Color, f: Float): Color = colorLerp(c, Color.White, f)
internal fun darkenColor(c: Color, f: Float): Color = colorLerp(c, Color.Black, f)

/**
 * Объёмная кнопка: нижняя «ступенька» глубиной 6.dp (своя тень и обводка), выпуклая глянцевая грань с бликом
 * и обводкой. При тапе грань пружинно вдавливается в ступеньку (spring с лёгким отскоком), при отпускании возвращается.
 * Состояние вдавливания читается только на этапе компоновки слоя (offset-лямбда), поэтому кадры не перекомпонуются.
 */
@Composable
internal fun VolumeButton(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val depth = 6.dp
    val press = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "btnPress"
    )
    val shape = RoundedCornerShape(14.dp)
    val base = if (enabled) color else color.copy(alpha = 0.35f)
    val faceBrush = remember(base) {
        Brush.verticalGradient(listOf(lightenColor(base, 0.55f), lightenColor(base, 0.10f), base, darkenColor(base, 0.30f)))
    }
    val stepBrush = remember(base) {
        Brush.verticalGradient(listOf(darkenColor(base, 0.45f), darkenColor(base, 0.68f)))
    }
    val borderBrush = remember {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.10f)))
    }
    val stepBorder = remember(base) { Brush.verticalGradient(listOf(darkenColor(base, 0.25f), darkenColor(base, 0.75f))) }

    Box(
        modifier = modifier.clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
    ) {
        // нижняя 3D-ступенька: тень + тёмный корпус + обводка
        Box(
            Modifier
                .matchParentSize()
                .padding(top = depth)
                .shadow(12.dp, shape, ambientColor = base, spotColor = base)
                .background(stepBrush, shape)
                .border(1.dp, stepBorder, shape)
        )
        // лицевая грань: пружинное вдавливание
        Box(
            modifier = Modifier
                .padding(bottom = depth)
                .offset { IntOffset(0, (depth.toPx() * press.value).roundToInt()) }
                .clip(shape)
                .background(faceBrush, shape)
                .border(1.2.dp, borderBrush, shape)
                .drawWithCache {
                    // верхний глянцевый блик и нижняя кромка: кисти и размеры строятся один раз на размер кнопки
                    val hl = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.50f), Color.White.copy(alpha = 0.06f)),
                        endY = size.height * 0.52f
                    )
                    val hlSize = Size(size.width - 8.dp.toPx(), size.height * 0.46f)
                    val hlTL = Offset(4.dp.toPx(), 2.5.dp.toPx())
                    val hlRadius = CornerRadius(11.dp.toPx())
                    val rimY = size.height - 2.dp.toPx()
                    val rimA = Offset(10.dp.toPx(), rimY)
                    val rimB = Offset(size.width - 10.dp.toPx(), rimY)
                    val rimW = 1.5.dp.toPx()
                    onDrawBehind {
                        drawRoundRect(brush = hl, topLeft = hlTL, size = hlSize, cornerRadius = hlRadius)
                        drawLine(Color.Black.copy(alpha = 0.22f), rimA, rimB, rimW)
                    }
                }
                .padding(horizontal = 20.dp, vertical = 11.dp + ButtonExtraHeight / 2),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                maxLines = 1,
                style = BodyStyle.copy(
                    color = Color(0xFF021018),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            )
        }
    }
}

// ============================================================================
//  Роутер
// ============================================================================

private val ROUTER_ROOTS = floatArrayOf(0.16f, 0.50f, 0.84f)
private val ROUTER_BASE_ANG = floatArrayOf(-20f, 0f, 20f)
private val ROUTER_LENS = floatArrayOf(0.36f, 0.42f, 0.36f)
private val ROUTER_LED_X = floatArrayOf(0.09f, 0.165f, 0.24f, 0.315f)

/** Плавный 0..1 (smoothstep) для локальных переходов в 3D-сценах. */
private fun ease01(x: Float): Float {
    val v = x.coerceIn(0f, 1f)
    return v * v * (3f - 2f * v)
}

/** Всё, что в роутере зависит только от размера и цветов: геометрия, кисти, пути, Stroke. */
private class RouterCache(
    val u: Float,
    val w: Float,
    val h: Float,
    val fw: Float,
    val fh: Float,
    val dx: Float,
    val dy: Float,
    val fl: Float,
    val ft: Float,
    val plate: Tier3D,
    val plateTopY: Float,
    val glow: Brush,
    val rightPath: Path,
    val rightBrush: Brush,
    val frontBrush: Brush,
    val sheen: Brush,
    val chamferBrush: Brush,
    val topPath: Path,
    val topBrush: Brush,
    val topGloss: Path,
    val panelTL: Offset,
    val panelSize: Size,
    val panelCorner: CornerRadius,
    val panelBrush: Brush,
    val ledColors: Array<Color>,
    val ledGlow: Array<Brush>,
    val ledDome: Array<Brush>,
    val hingeBall: Brush,
    val antBrush: Brush,
    val antPath: Path,
    val tipBall: Brush,
    val tipGlow: Brush,
    val waveWide: Stroke,
    val waveMid: Stroke,
    val waveThin: Stroke,
    val waveDepth: Stroke,
    val edge: Stroke,
    val portRing: Stroke,
    val holoRing: Stroke
)

private fun Density.buildRouterCache(w: Float, h: Float, color: Color, color2: Color): RouterCache {
    val u = 1.dp.toPx()
    val cx = w / 2f
    val fw = w * 0.50f
    val fh = h * 0.17f
    // глубина корпуса увеличена: правая и верхняя грани читаются как настоящий объём
    val dx = w * 0.10f
    val dy = h * 0.12f
    val fl = cx - fw / 2f - dx / 2f
    val ft = h * 0.69f
    val ledY = ft + fh * 0.52f
    val ledColors = arrayOf(color, color, Color(0xFF00FF9D), Color(0xFFFFB300))
    val wB = 9f * u
    val wT = 3.6f * u

    val plateRx = fw * 0.72f
    val plateTop = ft + fh - dy * 0.35f
    val plateSq = min(0.22f, h * 0.13f / plateRx)

    return RouterCache(
        u = u, w = w, h = h, fw = fw, fh = fh, dx = dx, dy = dy, fl = fl, ft = ft,
        // ступень-постамент под роутером
        plate = Tier3D(
            cx = cx, topY = plateTop, rx = plateRx, sq = plateSq, thk = h * 0.028f,
            topLight = Color(0xFF4A6580), topDark = Color(0xFF16222F),
            sideDark = Color(0xFF070D14), sideLight = Color(0xFF2B4058), u = u
        ),
        plateTopY = plateTop,
        // свечение под роутером: прозрачность задаётся при рисовании
        glow = Brush.radialGradient(
            listOf(color, Color.Transparent),
            center = Offset(cx, ft + fh + dy * 0.2f),
            radius = fw * 0.75f
        ),
        rightPath = Path().apply {
            moveTo(fl + fw, ft)
            lineTo(fl + fw + dx, ft - dy)
            lineTo(fl + fw + dx, ft - dy + fh)
            lineTo(fl + fw, ft + fh)
            close()
        },
        rightBrush = Brush.horizontalGradient(
            0f to Color(0xFF14202D),
            1f to Color(0xFF04080D),
            startX = fl + fw,
            endX = fl + fw + dx
        ),
        frontBrush = Brush.verticalGradient(
            0f to Color(0xFF30495F),
            0.45f to Color(0xFF1A2B3C),
            1f to Color(0xFF09121B),
            startY = ft,
            endY = ft + fh
        ),
        // «шлифованный металл»: широкая светлая полоса поперёк лицевой грани
        sheen = Brush.horizontalGradient(
            0f to Color.Transparent,
            0.30f to Color.White.copy(alpha = 0.10f),
            0.42f to Color.White.copy(alpha = 0.03f),
            1f to Color.Transparent,
            startX = fl,
            endX = fl + fw
        ),
        chamferBrush = Brush.verticalGradient(
            listOf(Color(0xFF7C9BB8), Color(0xFF3B556E)),
            startY = ft,
            endY = ft + fh * 0.10f
        ),
        topPath = Path().apply {
            moveTo(fl, ft)
            lineTo(fl + fw, ft)
            lineTo(fl + fw + dx, ft - dy)
            lineTo(fl + dx, ft - dy)
            close()
        },
        topBrush = Brush.verticalGradient(
            listOf(Color(0xFF86A4C1), Color(0xFF3A5269)),
            startY = ft - dy,
            endY = ft
        ),
        topGloss = Path().apply {
            moveTo(fl + fw * 0.08f, ft)
            lineTo(fl + fw * 0.34f, ft)
            lineTo(fl + dx + fw * 0.52f, ft - dy)
            lineTo(fl + dx + fw * 0.26f, ft - dy)
            close()
        },
        panelTL = Offset(fl + fw * 0.035f, ft + fh * 0.22f),
        panelSize = Size(fw * 0.41f, fh * 0.56f),
        panelCorner = CornerRadius(3f * u),
        panelBrush = Brush.verticalGradient(
            listOf(Color(0xFF03060A), Color(0xFF0C1722)),
            startY = ft + fh * 0.22f,
            endY = ft + fh * 0.78f
        ),
        ledColors = ledColors,
        ledGlow = Array(4) { i ->
            val lx = fl + fw * ROUTER_LED_X[i]
            Brush.radialGradient(
                listOf(ledColors[i].copy(alpha = 0.6f), Color.Transparent),
                center = Offset(lx, ledY),
                radius = 9f * u
            )
        },
        // «стеклянный» купол светодиода: центр в (0,0), на кадре сдвигается через translate
        ledDome = Array(4) { i ->
            Brush.radialGradient(
                0f to p3Tint(ledColors[i], 0.75f),
                0.5f to ledColors[i],
                1f to p3Shade(ledColors[i], 0.55f),
                center = Offset(-1f * u, -1.2f * u),
                radius = 4.4f * u
            )
        },
        hingeBall = Brush.radialGradient(
            0f to Color(0xFFE6F1FB),
            0.5f to Color(0xFF506A82),
            1f to Color(0xFF0E1822),
            center = Offset(-1.8f * u, -2f * u),
            radius = 8f * u
        ),
        // металл конуса: локальные координаты (ось антенны = x 0), блик смещён к левому краю
        antBrush = Brush.horizontalGradient(
            0f to Color(0xFF0F1A26),
            0.20f to Color(0xFF5E7F9C),
            0.38f to Color(0xFFEAF4FF),
            0.56f to Color(0xFF7A9AB6),
            0.85f to Color(0xFF1B2A3A),
            1f to Color(0xFF0A1118),
            startX = -wB / 2f,
            endX = wB / 2f
        ),
        antPath = Path(),
        tipBall = Brush.radialGradient(
            0f to Color.White,
            0.45f to colorLerp(color, color2, 0.5f),
            1f to p3Shade(colorLerp(color, color2, 0.5f), 0.6f),
            center = Offset(-1.2f * u, -1.3f * u),
            radius = 5f * u
        ),
        // свечение на кончике антенны: центр в (0,0), на кадре сдвигается через translate
        tipGlow = Brush.radialGradient(
            listOf(colorLerp(color, color2, 0.5f).copy(alpha = 0.9f), Color.Transparent),
            center = Offset.Zero,
            radius = 16f * u
        ),
        waveWide = Stroke(14f * u, cap = StrokeCap.Round),
        waveMid = Stroke(7f * u, cap = StrokeCap.Round),
        waveThin = Stroke(2.2f * u, cap = StrokeCap.Round),
        waveDepth = Stroke(3.2f * u, cap = StrokeCap.Round),
        edge = Stroke(1.2f * u),
        portRing = Stroke(0.8f * u),
        holoRing = Stroke(1.3f * u)
    )
}

/**
 * Объёмный роутер на Canvas (псевдо-3D, вид сверху-справа). Корпус с фаской, вентиляционными прорезями,
 * выпуклыми светодиодами и ступенчатым постаментом; при scanning = true конусные антенны выдвигаются вверх,
 * на них играют металлические блики, а над роутером поднимаются 3D-кольца радиоволн (задняя дуга кольца
 * рисуется ДО корпуса, передняя — ПОСЛЕ, поэтому кольца обходят роутер).
 *
 * boost (0..1) — усиленный режим: устройство крупнее, волны шире, плотнее и быстрее.
 * sizeScale — базовое увеличение устройства. color2 — второй цвет волн (по умолчанию = color).
 * Для прежних вызовов (GpsSonarScreen) значения по умолчанию дают прежний вид.
 */
@Composable
internal fun RouterScanView(
    scanning: Boolean,
    modifier: Modifier = Modifier,
    color: Color = ScanColor,
    color2: Color = Color.Unspecified,
    boost: Float = 0f,
    sizeScale: Float = 1f,
    baseHeight: Dp = 230.dp
) {
    val ext = animateFloatAsState(
        targetValue = if (scanning) 1f else 0f,
        animationSpec = tween(1100, easing = FastOutSlowInEasing),
        label = "antennas"
    )
    val clock = rememberClock()
    val phase = rememberPhase((1f / 2.8f) * (1f + 0.65f * boost))
    val c2 = if (color2 == Color.Unspecified) color else color2
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(baseHeight)
            .graphicsLayer {
                val s = sizeScale * (1f + 0.18f * boost)
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0.5f, 0.75f)
            }
            .drawWithCache {
                val c = buildRouterCache(size.width, size.height, color, c2)
                onDrawBehind { drawRouter(c, ext.value, phase.value, clock.value, boost, color, c2) }
            }
    )
}

/**
 * 3D-кольца радиоволн: горизонтальные эллипсы, поднимающиеся над роутером и расходящиеся шире.
 * [front] = false — задняя дуга (до корпуса, тусклее), true — передняя дуга (после корпуса, ярче, с «толщиной»).
 */
private fun DrawScope.drawRouterRings(c: RouterCache, waveOn: Float, phase: Float, boost: Float, color: Color, color2: Color, front: Boolean) {
    if (waveOn <= 0.01f) return
    val ox = c.w / 2f
    val oy = c.ft - c.dy / 2f
    val rMaxX = c.w * 0.47f
    val lift = c.h * (0.36f + 0.06f * boost)
    val aMul = (0.65f + 0.35f * boost) * (if (front) 1f else 0.45f)
    val startA = if (front) 0f else 180f
    for (k in 0..4) {
        val tt = (phase + k / 5f) % 1f
        val a = waveOn * aMul * (1f - tt) * (1f - tt) * (tt * 7f).coerceAtMost(1f)
        if (a <= 0.01f) continue
        val rr = rMaxX * (0.20f + 0.80f * tt)
        val ry = rr * 0.30f
        val cy = oy - lift * tt
        val col = colorLerp(color, color2, tt)
        val tl = Offset(ox - rr, cy - ry)
        val sz = Size(rr * 2f, ry * 2f)
        if (front) {
            // «толщина» кольца: тёмная нижняя кромка со смещением вниз
            drawArc(p3Shade(col, 0.55f).copy(alpha = 0.55f * a), 0f, 180f, false, Offset(tl.x, tl.y + 3f * c.u), sz, style = c.waveDepth)
        }
        drawArc(col.copy(alpha = 0.10f * a), startA, 180f, false, tl, sz, style = c.waveWide)
        drawArc(col.copy(alpha = 0.22f * a), startA, 180f, false, tl, sz, style = c.waveMid)
        drawArc(p3Tint(col, 0.35f).copy(alpha = 0.80f * a), startA, 180f, false, tl, sz, style = c.waveThin)
    }
}

private fun DrawScope.drawRouter(c: RouterCache, ext: Float, phase: Float, t: Float, boost: Float, color: Color, color2: Color) {
    val u = c.u
    val w = c.w
    val h = c.h
    val cx = w / 2f
    val fw = c.fw
    val fh = c.fh
    val dx = c.dx
    val dy = c.dy
    val fl = c.fl
    val ft = c.ft
    val wig = (t / 1.9f) % 1f
    val blink = (t / 1.2f) % 1f
    val breath = 0.5f - 0.5f * cos(t / 4.0f * TWO_PI)
    val waveOn = ((ext - 0.35f) / 0.65f).coerceIn(0f, 1f)

    // --- задние дуги 3D-колец (за корпусом и антеннами) ---
    drawRouterRings(c, waveOn, phase, boost, color, color2, false)

    // --- свечение под роутером ---
    drawOval(
        brush = c.glow,
        topLeft = Offset(cx - fw * 0.8f, ft + fh - dy * 0.35f),
        size = Size(fw * 1.6f, dy * 1.5f),
        alpha = 0.20f + 0.15f * ext
    )

    // --- ступенчатый постамент с неоновой кромкой ---
    c.plate.draw(this, color2, 0.25f + 0.55f * ext)
    run {
        val pcy = c.plateTopY
        for (k in 0..1) {
            val rr = fw * (0.80f + 0.20f * k) + 5f * u * ext * sin(t * 1.6f + k)
            drawOval(
                color2.copy(alpha = (0.08f + 0.22f * ext) * (1f - 0.35f * k)),
                Offset(cx - rr, pcy - rr * 0.18f),
                Size(rr * 2f, rr * 0.36f),
                style = c.holoRing
            )
        }
        // парящие частицы
        val n = 14
        for (i in 0 until n) {
            val sp = 0.25f + 0.35f * (((i * 37) % 10) / 10f)
            val f = ((t * sp * 0.25f) + i / n.toFloat()) % 1f
            val ang = i * 2.399f + t * 0.35f
            val rad = fw * (0.45f + 0.35f * (((i * 53) % 10) / 10f))
            val px = cx + cos(ang) * rad
            val py = pcy - f * h * 0.62f + sin(ang) * rad * 0.12f
            val a = sin(f * 3.14159f) * (0.25f + 0.55f * ext)
            val col = colorLerp(color, color2, f)
            val pr = (1.2f + 1.4f * (((i * 17) % 5) / 5f)) * u
            drawCircle(col.copy(alpha = 0.25f * a), pr * 3f, Offset(px, py))
            drawCircle(col.copy(alpha = a), pr, Offset(px, py))
        }
    }
    // контактная тень корпуса на постаменте
    drawOval(
        Color.Black.copy(alpha = 0.45f),
        Offset(fl - 3f * u, ft + fh - dy * 0.95f),
        Size(fw + dx + 6f * u, dy * 1.25f)
    )

    // --- резиновые ножки ---
    drawRoundRect(Color(0xFF05090E), Offset(fl + fw * 0.06f, ft + fh), Size(fw * 0.10f, 3f * u), CornerRadius(1.5f * u))
    drawRoundRect(Color(0xFF05090E), Offset(fl + fw * 0.84f, ft + fh), Size(fw * 0.10f, 3f * u), CornerRadius(1.5f * u))

    // --- корпус: правая грань, лицевая, фаска, верхняя (пути и кисти из кэша) ---
    drawPath(c.rightPath, c.rightBrush)
    // вентиляционная решётка на правой грани: наклонные щели
    for (i in 1..5) {
        val f = i / 6f
        val sx = fl + fw + dx * f
        val sy = ft - dy * f
        drawLine(Color.Black.copy(alpha = 0.55f), Offset(sx, sy + fh * 0.22f), Offset(sx, sy + fh * 0.78f), 1.6f * u)
        drawLine(Color.White.copy(alpha = 0.07f), Offset(sx + 1.4f * u, sy + fh * 0.22f), Offset(sx + 1.4f * u, sy + fh * 0.78f), 0.8f * u)
    }
    drawRect(c.frontBrush, Offset(fl, ft), Size(fw, fh))
    drawRect(c.sheen, Offset(fl, ft), Size(fw, fh))
    drawRect(c.chamferBrush, Offset(fl, ft), Size(fw, fh * 0.10f))
    drawPath(c.topPath, c.topBrush)
    drawPath(c.topGloss, Color.White.copy(alpha = 0.10f))
    // вентиляционные прорези на крышке: тёмная щель + светлая нижняя губа
    for (i in 1..5) {
        val f = i / 6f
        val y = ft - dy * f
        val x0 = fl + dx * f + fw * 0.52f
        val x1 = fl + dx * f + fw * 0.92f
        drawLine(Color.Black.copy(alpha = 0.55f), Offset(x0, y), Offset(x1, y), 2.2f * u)
        drawLine(Color.White.copy(alpha = 0.16f), Offset(x0, y + 1.5f * u), Offset(x1, y + 1.5f * u), 0.8f * u)
    }
    // кромки: блик сверху и неоновая подсветка снизу
    drawLine(Color.White.copy(alpha = 0.60f), Offset(fl, ft), Offset(fl + fw, ft), strokeWidth = 1.5f * u)
    drawLine(Color.White.copy(alpha = 0.30f), Offset(fl + dx, ft - dy), Offset(fl + fw + dx, ft - dy), strokeWidth = 1f * u)
    drawLine(Color.White.copy(alpha = 0.22f), Offset(fl, ft), Offset(fl + dx, ft - dy), strokeWidth = 1f * u)
    drawLine(color.copy(alpha = 0.35f + 0.30f * ext), Offset(fl, ft + fh), Offset(fl + fw, ft + fh), strokeWidth = 1.5f * u)
    drawLine(color.copy(alpha = 0.35f), Offset(fl + fw, ft), Offset(fl + fw, ft + fh), strokeWidth = 1f * u)

    // --- панель светодиодов (утопленная) ---
    drawRoundRect(c.panelBrush, c.panelTL, c.panelSize, c.panelCorner)
    drawRoundRect(Color.White.copy(alpha = 0.14f), c.panelTL, c.panelSize, c.panelCorner, style = c.edge)
    val ledY = ft + fh * 0.52f
    for (i in 0..3) {
        val lx = fl + fw * ROUTER_LED_X[i]
        val b = if (ext > 0.5f) {
            val ph = ((blink * 4f - i) % 4f + 4f) % 4f
            (1f - (ph / 2f)).coerceIn(0.15f, 1f)
        } else {
            0.12f + 0.30f * breath
        }
        drawCircle(c.ledGlow[i], radius = 9f * u, center = Offset(lx, ledY), alpha = b)
        // ободок, затем выпуклый стеклянный купол со своим бликом
        drawCircle(Color(0xFF02050A), radius = 4.8f * u, center = Offset(lx, ledY))
        translate(lx, ledY) {
            drawCircle(c.ledDome[i], radius = 3.4f * u, center = Offset.Zero, alpha = 0.40f + 0.60f * b)
        }
        drawCircle(Color.White.copy(alpha = 0.55f * (0.4f + 0.6f * b)), radius = 0.9f * u, center = Offset(lx - 1f * u, ledY - 1.2f * u))
    }
    // порты справа на лицевой грани (утопленные, с нижней губой)
    for (i in 0..2) {
        val px = fl + fw * (0.62f + 0.12f * i)
        drawRoundRect(
            Color(0xFF05090E),
            topLeft = Offset(px, ledY - 5f * u),
            size = Size(fw * 0.09f, 10f * u),
            cornerRadius = CornerRadius(2f * u)
        )
        drawRoundRect(
            Color.White.copy(alpha = 0.25f),
            topLeft = Offset(px, ledY - 5f * u),
            size = Size(fw * 0.09f, 10f * u),
            cornerRadius = CornerRadius(2f * u),
            style = c.portRing
        )
        drawLine(Color.White.copy(alpha = 0.30f), Offset(px + 1.5f * u, ledY + 5.6f * u), Offset(px + fw * 0.09f - 1.5f * u, ledY + 5.6f * u), 0.9f * u)
        drawRect(Color(0xFFB8860B).copy(alpha = 0.55f), Offset(px + fw * 0.012f, ledY + 1f * u), Size(fw * 0.066f, 2f * u))
    }

    // --- конусные антенны с металлическими бликами ---
    for (i in 0..2) {
        val rx = fl + dx / 2f + fw * ROUTER_ROOTS[i]
        val ry = ft - dy / 2f
        val ang = ROUTER_BASE_ANG[i] + sin(wig * TWO_PI + i * 1.7f) * (4f + 3f * boost) * ext
        val len = h * ROUTER_LENS[i] * ext
        val wB = 9f * u
        val wT = 3.6f * u
        // основание-втулка и шаровой шарнир
        drawOval(Color(0xFF0A1118), Offset(rx - 8f * u, ry - 3f * u), Size(16f * u, 7f * u))
        drawOval(Color.White.copy(alpha = 0.18f), Offset(rx - 8f * u, ry - 3f * u), Size(16f * u, 7f * u), style = c.portRing)
        if (len > 2f * u) {
            translate(rx, ry) {
                rotate(ang, pivot = Offset.Zero) {
                    // усечённый конус
                    val p = c.antPath
                    p.reset()
                    p.moveTo(-wB / 2f, 0f)
                    p.lineTo(wB / 2f, 0f)
                    p.lineTo(wT / 2f, -len)
                    p.lineTo(-wT / 2f, -len)
                    p.close()
                    drawPath(p, c.antBrush)
                    // кольцевые рёбра: тёмный паз + светлая кромка под ним
                    for (s in 1..3) {
                        val f = s / 4f
                        val y = -len * f
                        val hw = (wB + (wT - wB) * f) / 2f
                        drawLine(Color.Black.copy(alpha = 0.55f), Offset(-hw, y), Offset(hw, y), 1.2f * u)
                        drawLine(Color.White.copy(alpha = 0.35f), Offset(-hw, y + 1.2f * u), Offset(hw, y + 1.2f * u), 0.7f * u)
                    }
                    // узкий статичный блик вдоль образующей
                    drawLine(Color.White.copy(alpha = 0.55f), Offset(-wB * 0.14f, -2f * u), Offset(-wT * 0.14f, -len + 2f * u), 0.9f * u)
                    // бегущий блик: короткая яркая полоска скользит по конусу
                    val gf = (t * 0.45f + i * 0.31f) % 1f
                    val gy0 = -len * gf
                    val gy1 = -len * (gf + 0.10f).coerceAtMost(1f)
                    val gw0 = (wB + (wT - wB) * gf) * 0.22f
                    drawLine(Color.White.copy(alpha = 0.75f * sin(gf * 3.14159f) * ext), Offset(-gw0, gy0), Offset(-gw0 * 0.9f, gy1), 1.6f * u, StrokeCap.Round)
                    // верхний торец и глянцевый шар-наконечник
                    drawOval(Color(0xFF9DB9D2), Offset(-wT / 2f, -len - 1.3f * u), Size(wT, 2.6f * u))
                    translate(0f, -len) {
                        drawCircle(c.tipGlow, radius = 16f * u, center = Offset.Zero, alpha = waveOn)
                        drawCircle(c.tipBall, radius = 4.2f * u, center = Offset.Zero)
                    }
                }
            }
        }
        translate(rx, ry - 1f * u) {
            drawCircle(c.hingeBall, radius = 6.2f * u, center = Offset.Zero)
        }
    }

    // --- передние дуги 3D-колец (поверх корпуса) ---
    drawRouterRings(c, waveOn, phase, boost, color, color2, true)
}

// ============================================================================
//  Сканер сети (для «кто в моей сети»): ядро-сфера на ярусной платформе → стеклянный купол-локатор
//  и шестигранные призмы-узлы на полу
// ============================================================================

/** Всё, что в сканере зависит только от размера и цветов. */
private class ScannerCache(
    val u: Float,
    val w: Float,
    val h: Float,
    val floorY: Float,
    val tiers: Array<Tier3D>,
    val baseY: Float,
    val dr: Float,
    val hoverY: Float,
    val coreY: Float,
    val sphere: Sphere3D,
    val prism: HexPrism3D,
    val glow: Brush,
    val sweep1: Brush,
    val sweep2: Brush,
    val domePath: Path,
    val domeGloss: Path,
    val domeBrush: Brush,
    val ringWide: Stroke,
    val ringThin: Stroke,
    val ringDepth: Stroke,
    val equator: Stroke,
    val domeRim: Stroke,
    val meridian: Stroke,
    val thread: Stroke
)

private fun Density.buildScannerCache(w: Float, h: Float, color: Color, color2: Color): ScannerCache {
    val u = 1.dp.toPx()
    val cx = w / 2f
    val sq = 0.30f
    val floorY = h * 0.80f
    val thk = h * 0.038f
    // три яруса: нижний широкий, средний, верхний (под куполом)
    val rx0 = w * 0.25f
    val rx1 = w * 0.19f
    val rx2 = w * 0.13f
    val y0 = floorY
    val y1 = y0 - thk * 0.9f
    val y2 = y1 - thk * 0.9f
    val tiers = arrayOf(
        Tier3D(cx, y0, rx0, sq, thk, Color(0xFF4F6A84), Color(0xFF16222F), Color(0xFF060B11), Color(0xFF2B4058), u),
        Tier3D(cx, y1, rx1, sq, thk, Color(0xFF5A7690), Color(0xFF1B2A3B), Color(0xFF070D14), Color(0xFF30475F), u),
        Tier3D(cx, y2, rx2, sq, thk, Color(0xFF6B88A3), Color(0xFF223446), Color(0xFF080E16), Color(0xFF3A536C), u)
    )
    val dr = rx2 * 1.02f
    val baseY = y2
    val rS = w * 0.072f
    val hoverY = y2 - rS * 1.35f
    val coreY = baseY - dr * 0.50f
    val pivot = Offset(cx, floorY)

    // купол-полусфера: верхняя полуокружность + передняя половина эллипса основания
    val domePath = Path().apply {
        arcTo(Rect(cx - dr, baseY - dr, cx + dr, baseY + dr), 180f, 180f, true)
        arcTo(Rect(cx - dr, baseY - dr * sq, cx + dr, baseY + dr * sq), 0f, 180f, false)
        close()
    }
    // изогнутый блик стекла (серп)
    val domeGloss = Path().apply {
        arcTo(Rect(cx - dr * 0.86f, baseY - dr * 0.86f, cx + dr * 0.86f, baseY + dr * 0.86f), 200f, 55f, true)
        arcTo(Rect(cx - dr * 0.70f, baseY - dr * 0.62f, cx + dr * 0.70f, baseY + dr * 0.78f), 255f, -55f, false)
        close()
    }
    return ScannerCache(
        u = u, w = w, h = h, floorY = floorY, tiers = tiers, baseY = baseY, dr = dr, hoverY = hoverY, coreY = coreY,
        sphere = Sphere3D(rS, colorLerp(Color(0xFF2A4258), color, 0.45f), colorLerp(color, color2, 0.4f), u),
        prism = HexPrism3D(u),
        glow = Brush.radialGradient(
            listOf(color, Color.Transparent),
            center = Offset(cx, floorY + thk),
            radius = rx0 * 1.9f
        ),
        sweep1 = Brush.sweepGradient(
            0f to Color.Transparent,
            0.78f to Color.Transparent,
            1f to color.copy(alpha = 0.55f),
            center = pivot
        ),
        sweep2 = Brush.sweepGradient(
            0f to Color.Transparent,
            0.80f to Color.Transparent,
            1f to color2.copy(alpha = 0.50f),
            center = pivot
        ),
        domePath = domePath,
        domeGloss = domeGloss,
        // стекло: светлее у верхнего левого края, тёмный цветной низ, лёгкий внутренний свет
        domeBrush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.26f),
            0.45f to color.copy(alpha = 0.10f),
            1f to color.copy(alpha = 0.34f),
            center = Offset(cx - dr * 0.30f, baseY - dr * 0.62f),
            radius = dr * 1.45f
        ),
        ringWide = Stroke(12f * u),
        ringThin = Stroke(2f * u),
        ringDepth = Stroke(3f * u),
        equator = Stroke(1.4f * u),
        domeRim = Stroke(1.6f * u),
        meridian = Stroke(1.3f * u),
        thread = Stroke(1f * u)
    )
}

@Composable
internal fun NetworkScannerView(
    scanning: Boolean,
    modifier: Modifier = Modifier,
    color: Color = LanColor,
    color2: Color = Color.Unspecified,
    boost: Float = 0f,
    sizeScale: Float = 1f,
    baseHeight: Dp = 260.dp
) {
    val ext = animateFloatAsState(
        targetValue = if (scanning) 1f else 0f,
        animationSpec = tween(1100, easing = FastOutSlowInEasing),
        label = "scannerWake"
    )
    val clock = rememberClock()
    val phase = rememberPhase((1f / 2.6f) * (1f + 0.8f * boost))
    val c2 = if (color2 == Color.Unspecified) color else color2
    Spacer(
        modifier = modifier
            .fillMaxWidth()
            .height(baseHeight)
            .graphicsLayer {
                val s = sizeScale * (1f + 0.18f * boost)
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0.5f, 0.75f)
            }
            .drawWithCache {
                val c = buildScannerCache(size.width, size.height, color, c2)
                onDrawBehind { drawScanner(c, ext.value, phase.value, clock.value, boost, color, c2) }
            }
    )
}

/**
 * Узел-призма на полу. [front] = false — узлы за платформой (рисуются до неё), true — перед ней.
 * Положение считается по времени, ничего не хранится и не создаётся.
 */
private fun DrawScope.drawScannerNodes(c: ScannerCache, ext: Float, t: Float, boost: Float, color: Color, color2: Color, front: Boolean) {
    if (ext <= 0.01f) return
    val u = c.u
    val cx = c.w / 2f
    val squash = 0.30f
    val rx0 = c.w * 0.25f
    val nodes = 12
    for (i in 0 until nodes) {
        val vis = if (i < 8) 1f else boost
        if (vis <= 0.01f) continue
        val ang = i * TWO_PI / nodes + t * (0.55f + 0.45f * boost) * (if (i % 2 == 0) 1f else -0.7f)
        val sn = sin(ang)
        if ((sn >= 0f) != front) continue
        val rad = rx0 * (1.22f + 0.36f * ((i * 37) % 10) / 10f)
        val nx = cx + cos(ang) * rad
        val ny = c.floorY + sn * rad * squash
        val twinkle = 0.5f + 0.5f * sin(t * 3f + i)
        val a = ext * vis * (0.55f + 0.45f * twinkle)
        val col = colorLerp(color, color2, (i % 4) / 3f)
        // нить от верхушки призмы к ядру
        drawLine(col.copy(alpha = 0.18f * a), Offset(nx, ny - 9f * u), Offset(cx, c.coreY), strokeWidth = 1f * u)
        // ближе к зрителю — чуть крупнее (перспектива)
        val persp = 0.85f + 0.30f * (0.5f + 0.5f * sn)
        c.prism.draw(
            s = this,
            c = Offset(nx, ny),
            r = 6.8f * u * persp,
            hgt = 9f * u * persp * (0.8f + 0.2f * twinkle),
            sq = 0.55f,
            rot = t * 0.9f + i,
            col = col,
            lit = 0.45f + 0.55f * twinkle,
            alpha = a
        )
    }
}

private fun DrawScope.drawScanner(c: ScannerCache, ext: Float, phase: Float, t: Float, boost: Float, color: Color, color2: Color) {
    val u = c.u
    val w = c.w
    val cx = w / 2f
    val squash = 0.30f
    val rx0 = w * 0.25f
    val floorY = c.floorY
    val breath = 0.5f - 0.5f * cos(t / 4.0f * TWO_PI)
    val e = ease01(ext)

    // свечение под платформой
    drawOval(
        brush = c.glow,
        topLeft = Offset(cx - rx0 * 1.9f, floorY - rx0 * 0.7f),
        size = Size(rx0 * 3.8f, rx0 * 1.7f),
        alpha = 0.18f + 0.22f * ext
    )

    // --- расходящиеся кольца в плоскости пола (с «толщиной») ---
    if (ext > 0.01f) {
        for (k in 0..3) {
            val tt = (phase + k / 4f) % 1f
            val rr = rx0 * (0.95f + (0.95f + 0.60f * boost) * tt)
            val a = ext * (1f - tt).pow(1.5f) * (tt * 6f).coerceAtMost(1f) * (0.65f + 0.35f * boost)
            if (a > 0.01f) {
                val col = colorLerp(color, color2, tt)
                val tl = Offset(cx - rr, floorY - rr * squash)
                val sz = Size(rr * 2f, rr * 2f * squash)
                drawOval(p3Shade(col, 0.6f).copy(alpha = 0.40f * a), Offset(tl.x, tl.y + 3f * u), sz, style = c.ringDepth)
                drawOval(col.copy(alpha = 0.10f * a), tl, sz, style = c.ringWide)
                drawOval(p3Tint(col, 0.3f).copy(alpha = 0.80f * a), tl, sz, style = c.ringThin)
            }
        }
        // вращающийся луч (в усиленном режиме — два, второй другого цвета)
        val sweepR = rx0 * (1.9f + 0.55f * boost)
        val pivot = Offset(cx, floorY)
        scale(1f, squash, pivot) {
            rotate((t * (90f + 80f * boost)) % 360f, pivot) {
                drawCircle(c.sweep1, sweepR, pivot, alpha = ext)
            }
            if (boost > 0.01f) {
                rotate((t * (90f + 80f * boost) + 180f) % 360f, pivot) {
                    drawCircle(c.sweep2, sweepR, pivot, alpha = ext * boost)
                }
            }
        }
    }

    // --- узлы позади платформы ---
    drawScannerNodes(c, ext, t, boost, color, color2, false)

    // --- многоуровневая платформа: нижний ярус → верхний ---
    c.tiers[0].draw(this, color, 0.30f + 0.50f * ext)
    c.tiers[1].draw(this, color2, 0.25f + 0.55f * ext)
    c.tiers[2].draw(this, color, 0.35f + 0.55f * ext)
    // кольцевая «бегущая» огибающая на среднем ярусе: светящаяся дуга бежит по передней кромке
    run {
        val t1 = c.tiers[1]
        val a0 = (t * 140f) % 360f
        drawArc(
            p3Tint(color2, 0.4f).copy(alpha = (0.25f + 0.65f * ext)),
            a0, 55f, false,
            Offset(cx - t1.rx, t1.topY - t1.rx * squash), Size(t1.rx * 2f, t1.rx * 2f * squash),
            style = c.equator
        )
    }

    // --- ядро: в ожидании парит сферой над платформой, при сканировании уходит под купол ---
    val hover = c.hoverY + sin(t / 2.8f * TWO_PI) * c.u * 2.2f * (1f - e)
    val coreCy = hover + (c.coreY - hover) * e
    val coreScale = 1f - 0.42f * e
    val corePulse = if (ext > 0.5f) 0.55f + 0.45f * (0.5f + 0.5f * sin(t * 5f)) else 0.10f + 0.22f * breath
    val sphereC = Offset(cx, coreCy)
    // отражение на верхнем ярусе: перевёрнутая сплюснутая копия
    run {
        val t2 = c.tiers[2]
        val refl = 0.22f * (1f - 0.6f * e)
        scale(1f, -0.22f, Offset(cx, t2.topY)) {
            scale(coreScale, sphereC) {
                c.sphere.draw(this, sphereC, refl, color, 0.5f)
            }
        }
        // световое пятно от ядра на крышке яруса
        drawOval(
            color.copy(alpha = (0.10f + 0.28f * corePulse) * (0.5f + 0.5f * e + 0.3f)),
            Offset(cx - t2.rx * 0.8f, t2.topY - t2.rx * 0.8f * squash),
            Size(t2.rx * 1.6f, t2.rx * 1.6f * squash)
        )
    }
    scale(coreScale, sphereC) {
        c.sphere.drawHalo(this, sphereC, 0.20f + 0.65f * corePulse * (0.4f + 0.6f * e))
        c.sphere.draw(this, sphereC, 0.88f + 0.12f * e, color, 0.30f + 0.50f * ext)
    }

    // --- стеклянный купол-локатор: вырастает из платформы при пробуждении ---
    if (e > 0.01f) {
        val dr = c.dr
        val baseY = c.baseY
        val ds = 0.60f + 0.40f * e
        scale(ds, Offset(cx, baseY)) {
            drawPath(c.domePath, c.domeBrush, alpha = e)
            // три вращающихся меридиана: эллипсы с шириной |cos| создают эффект объёмного вращения
            for (k in 0..2) {
                val a = t * 0.9f + k * 1.0471976f
                val cw = abs(cos(a))
                if (cw > 0.04f) {
                    drawArc(
                        colorLerp(color, color2, k / 2f).copy(alpha = e * (0.30f + 0.55f * cw)),
                        180f, 180f, false,
                        Offset(cx - dr * cw, baseY - dr), Size(dr * 2f * cw, dr * 2f),
                        style = c.meridian
                    )
                }
            }
            // экватор основания и луч локатора по плоскости основания
            drawOval(color.copy(alpha = 0.85f * e), Offset(cx - dr, baseY - dr * squash), Size(dr * 2f, dr * 2f * squash), style = c.equator)
            val ba = t * (2.2f + 1.2f * boost)
            val bx = cx + cos(ba) * dr * 0.96f
            val by = baseY + sin(ba) * dr * squash * 0.96f
            drawLine(color.copy(alpha = 0.18f * e), Offset(cx, baseY), Offset(bx, by), 7f * u, StrokeCap.Round)
            drawLine(p3Tint(color, 0.6f).copy(alpha = 0.85f * e), Offset(cx, baseY), Offset(bx, by), 1.5f * u, StrokeCap.Round)
            // блик стекла и кромка (Френель)
            drawPath(c.domeGloss, Color.White.copy(alpha = 0.24f * e))
            drawPath(c.domePath, color.copy(alpha = (0.35f + 0.45f * e) * e), style = c.domeRim)
        }
    }

    // --- узлы перед платформой ---
    drawScannerNodes(c, ext, t, boost, color, color2, true)
}

// ============================================================================
//  «zzz» над спящим устройством
// ============================================================================

@Composable
private fun ZzzOverlay(visible: Boolean, color: Color, modifier: Modifier = Modifier) {
    val clock = rememberClock()
    val vis by animateFloatAsState(if (visible) 1f else 0f, tween(500), label = "zzzVis")
    if (vis <= 0.01f) return
    val letters = listOf("z" to 18, "Z" to 24, "Z" to 30)
    Box(modifier.size(120.dp, 130.dp)) {
        letters.forEachIndexed { i, (ch, sz) ->
            Text(
                text = ch,
                color = colorLerp(color, Color.White, 0.35f),
                fontSize = sz.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(shadow = Shadow(color.copy(alpha = 0.85f), blurRadius = 16f)),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .graphicsLayer {
                        val p = (clock.value / 3.6f + i * 0.30f) % 1f
                        val fade = sin(PI.toFloat() * p).coerceAtLeast(0f).pow(1.2f)
                        alpha = fade * 0.95f * vis
                        translationX = p * 56.dp.toPx() + sin(p * TWO_PI * 1.5f + i) * 5.dp.toPx()
                        translationY = -p * 86.dp.toPx()
                        val sc = 0.65f + 0.55f * p
                        scaleX = sc
                        scaleY = sc
                    }
            )
        }
    }
}

// ============================================================================
//  Общий сценарий вложенных экранов: сон → пробуждение и 5 с сканирования → окно результатов → сон
// ============================================================================

private enum class ScanStage { SLEEP, SCAN, DONE }

@Composable
private fun <T> SleepScanScreen(
    startText: String,
    dialogTitle: String,
    emptyText: String,
    accent: Color,
    accent2: Color,
    onBack: () -> Unit,
    loader: suspend (Context) -> List<T>,
    playScan: () -> Unit,
    device: @Composable (scanning: Boolean, color: Color, color2: Color) -> Unit,
    row: @Composable (T) -> Unit
) {
    val context = LocalContext.current
    var stage by remember { mutableStateOf(ScanStage.SLEEP) }
    var token by remember { mutableStateOf(0) }       // 0 — не запускали; каждое нажатие стартовой кнопки запускает поиск заново
    var results by remember { mutableStateOf<List<T>>(emptyList()) }

    // ровно 5 секунд анимации, затем окно с результатами (во сне звука нет)
    LaunchedEffect(token) {
        if (token == 0) return@LaunchedEffect
        stage = ScanStage.SCAN
        playScan()
        val job = async(Dispatchers.IO) { runCatching { loader(context) }.getOrDefault(emptyList()) }
        delay(SCAN_MS)
        results = withTimeoutOrNull(2500L) { job.await() } ?: emptyList()
        stage = ScanStage.DONE
    }

    ScreenScaffold(title = "", onBack = onBack, accent = accent) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.TopCenter) {
                device(stage != ScanStage.SLEEP, accent, accent2)
                Row(Modifier.fillMaxSize().padding(top = 36.dp)) {
                    Spacer(Modifier.weight(0.60f))
                    Box(Modifier.weight(0.40f)) {
                        ZzzOverlay(stage == ScanStage.SLEEP, accent)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // подпись только во время поиска (надписи «устройство спит» больше нет)
            Text(
                text = if (stage == ScanStage.SCAN) "сканирую…" else "",
                style = CaptionStyle.copy(fontSize = 14.sp),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            // Кнопка есть только пока устройство спит. После нажатия она исчезает; когда окно результатов
            // закрылось и устройство снова уснуло, снова появляется та же стартовая кнопка.
            Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.Center) {
                if (stage == ScanStage.SLEEP) {
                    VolumeButton(text = startText, color = accent) {
                        token += 1
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    // окно результатов исчезает через 7 секунд (или раньше, по касанию экрана),
    // после чего устройство снова засыпает
    LaunchedEffect(stage) {
        if (stage == ScanStage.DONE) {
            delay(RESULT_MS)
            stage = ScanStage.SLEEP
        }
    }

    if (stage == ScanStage.DONE) {
        Dialog(
            onDismissRequest = { stage = ScanStage.SLEEP },
            properties = DialogProperties(dismissOnClickOutside = true, usePlatformDefaultWidth = false)
        ) {
            val shape = RoundedCornerShape(18.dp)
            // единая плотная тёмная подкладка для заголовка и списка; касание в любом месте закрывает окно
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .clip(shape)
                    .background(Color(0xFF060D14).copy(alpha = 0.92f), shape)
                    .border(1.dp, accent.copy(alpha = 0.6f), shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { stage = ScanStage.SLEEP }
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = dialogTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = BodyStyle.copy(color = accent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                )
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (results.isEmpty()) {
                        Text(text = emptyText, style = CaptionStyle.copy(fontSize = 14.sp))
                    } else {
                        results.forEach { row(it) }
                    }
                }
            }
        }
    }
}

// ============================================================================
//  Подэкран «сканировать сети WiFi»
// ============================================================================

/**
 * @param loadNetworks загрузчик сетей: контекст → список найденных сетей.
 *        Подключите сюда ваш сканер из WifiTools.
 */
@Composable
fun WifiScanScreen(
    onBack: () -> Unit,
    loadNetworks: suspend (Context) -> List<FoundNetwork>
) {
    SleepScanScreen<FoundNetwork>(
        startText = "начать сканировать сети WiFi",
        dialogTitle = "найдено сетей",
        emptyText = "Сети не найдены. Проверьте, что Wi-Fi и геолокация включены.",
        accent = ScanColor,
        accent2 = Color(0xFF7C4DFF),
        onBack = onBack,
        loader = loadNetworks,
        playScan = { AudioEngine.playWifiScan1() },
        device = { scanning, c1, c2 ->
            CyberRouterView(
                scanning = scanning,
                color = c1,
                color2 = c2,
                boost = 0f
            )
        },
        row = { n ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = n.ssid.ifBlank { "скрытая сеть" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = BodyStyle.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                    )
                    Text(text = "${n.band} · ${n.security}", style = CaptionStyle.copy(fontSize = 12.sp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${n.rssi} dBm",
                    style = BodyStyle.copy(color = signalColor(n.rssi), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                )
                Spacer(Modifier.width(8.dp))
                SignalBars(n.rssi)
            }
        }
    )
}

// ============================================================================
//  Подэкран «кто в моей сети»
// ============================================================================

/**
 * @param loadDevices загрузчик устройств: контекст → список устройств сети.
 *        Подключите сюда ваш сканер локальной сети.
 */
@Composable
fun LanScanScreen(
    onBack: () -> Unit,
    loadDevices: suspend (Context) -> List<FoundDevice>
) {
    SleepScanScreen<FoundDevice>(
        startText = "сканировать нашу сеть",
        dialogTitle = "найдено устройств",
        emptyText = "Устройства не найдены.",
        accent = LanColor,
        accent2 = Color(0xFF00B8FF),
        onBack = onBack,
        loader = loadDevices,
        playScan = { AudioEngine.playLanScan1() },
        device = { scanning, c1, c2 ->
            CyberLanNodeView(scanning = scanning, color = c1, color2 = c2)
        },
        row = { d ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = d.name?.takeIf { it.isNotBlank() } ?: "неизвестное устройство",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = BodyStyle.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                    )
                    d.mac?.let { Text(text = it, style = CaptionStyle.copy(fontSize = 12.sp)) }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = d.ip,
                    style = BodyStyle.copy(color = LanColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                )
            }
        }
    )
}


// ============================================================================
//  Загрузчики по умолчанию
// ============================================================================

private fun bandOf(mhz: Int): String = when {
    mhz in 2400..2500 -> "2.4 ГГц"
    mhz in 4900..5900 -> "5 ГГц"
    mhz >= 5925 -> "6 ГГц"
    else -> "—"
}

private fun securityOf(caps: String): String = when {
    caps.contains("SAE") || caps.contains("WPA3") -> "WPA3"
    caps.contains("WPA2") || caps.contains("RSN") -> "WPA2"
    caps.contains("WPA") -> "WPA"
    caps.contains("WEP") -> "WEP"
    else -> "открытая"
}

/** Сети из эфира: запускаем сканирование, ждём результаты и читаем список (без доступа вернётся пустой). */
@Suppress("DEPRECATION")
private suspend fun defaultNetworkLoader(context: Context): List<FoundNetwork> =
    withContext(Dispatchers.IO) {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return@withContext emptyList()
        runCatching { wm.startScan() }
        delay(1400L)
        val raw: List<ScanResult> = try {
            wm.scanResults ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
        raw.map {
            FoundNetwork(
                ssid = (it.SSID ?: "").trim('"'),
                rssi = it.level,
                band = bandOf(it.frequency),
                security = securityOf(it.capabilities ?: "")
            )
        }
            .distinctBy { it.ssid + "|" + it.band }
            .sortedByDescending { it.rssi }
    }

/**
 * Устройства подсети /24: параллельная проверка доступности хостов плюс таблица ARP, если система её отдаёт.
 * Шлюз и сам телефон добавляются всегда, когда известны.
 */
private suspend fun defaultDeviceLoader(context: Context): List<FoundDevice> =
    withContext(Dispatchers.IO) {
        val st = runCatching { WifiTools.current(context) }.getOrNull()
        val myIp = st?.ip ?: return@withContext emptyList()
        val parts = myIp.split(".")
        if (parts.size != 4) return@withContext emptyList()
        val prefix = parts.take(3).joinToString(".")
        val gateway = st.gateway
        val timeout = 300

        val found = LinkedHashMap<String, FoundDevice>()
        found[myIp] = FoundDevice(myIp, "Этот телефон")
        if (gateway != null) found[gateway] = FoundDevice(gateway, "Роутер (шлюз)")

        val sem = Semaphore(64)
        val alive = coroutineScope {
            (1..254).map { n ->
                async {
                    val ip = "$prefix.$n"
                    if (ip == myIp) null
                    else sem.withPermit {
                        val ok = runCatching { InetAddress.getByName(ip).isReachable(timeout) }.getOrDefault(false)
                        if (ok) ip else null
                    }
                }
            }.awaitAll()
        }
        for (ip in alive) if (ip != null && ip !in found) found[ip] = FoundDevice(ip, null)

        // ARP: на новых Android обычно закрыт, тогда просто пропускаем
        runCatching {
            File("/proc/net/arp").readLines().drop(1).forEach { line ->
                val c = line.trim().split(Regex("\\s+"))
                if (c.size >= 4 && c[0].startsWith("$prefix.") && c[3] != "00:00:00:00:00:00") {
                    val old = found[c[0]]
                    found[c[0]] = FoundDevice(c[0], old?.name, c[3])
                }
            }
        }

        found.values.sortedBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 0 }
    }
