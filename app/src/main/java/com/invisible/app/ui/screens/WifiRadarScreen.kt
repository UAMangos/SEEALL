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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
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
