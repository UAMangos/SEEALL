package com.invisible.app.ui.screens

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.data.model.DeviceInfo
import com.invisible.app.data.system.DeviceManager
import com.invisible.app.data.system.NetSpeed
import com.invisible.app.data.system.NetSpeedMonitor
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.ScreenScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private fun NeonSpeedText(bps: Double?): String = NetSpeedMonitor.format(bps)

private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)

// ---------- выразительные неоновые акценты для каждого блока ----------

private val AccentSystem   = Color(0xFFB06CFF) // система / CPU / датчики — неоново-фиолетовый
private val AccentBattery  = Color(0xFF17E8B2) // батарея — изумрудно-бирюзовый
private val AccentRam      = Color(0xFF4E7BFF) // ОЗУ — глубокий кобальтово-синий / индиго
private val AccentStorage  = Color(0xFFFFA64D) // внутренняя память — янтарно-коралловый
private val AccentNetwork  = Color(0xFF22D3EE) // связь — чистый бирюзовый циан
private val AccentWarm     = Color(0xFFFFC857) // тёплый янтарь для второстепенных подписей
private val AccentCoral    = Color(0xFFFF5C6C) // низкий заряд АКБ

private val CalmTextPrimary = Color(0xFFEAF0FA)
private val CalmTextMuted   = Color(0xFF8E9BB3)
private val CalmBorder      = Color(0xFF26314A)

private val CARD_DEPTH = 6.dp
private val CARD_SHAPE_DP = 18.dp

// ---------- тёплые палитры для живого перелива сегментов ----------

private val WARM_PALETTE = arrayOf(
    Color(0xFFFFC857), // золотисто-янтарный
    Color(0xFFFF9A4A), // тёплый янтарь
    Color(0xFFFF6F8E), // кораллово-розовый
    Color(0xFFB27CFF), // тёплый фиолетовый
    Color(0xFF3FE6D2), // бирюзовый
    Color(0xFFFFC857)
)

private val CHARGE_PALETTE = arrayOf(
    Color(0xFF17E8B2), // изумрудно-бирюзовый
    Color(0xFF22D3EE), // бирюзовый
    Color(0xFF9D6BFF), // фиолетовый
    Color(0xFFFFB547), // янтарный
    Color(0xFF17E8B2)
)

/** Линейная интерполяция цветов без аллокаций (Color — value class). */
private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = a.alpha + (b.alpha - a.alpha) * k
    )
}

/** Плавное кольцо палитры: [u] — фаза 0..1 (циклическая). */
private fun paletteColor(palette: Array<Color>, u: Float): Color {
    val span = palette.size - 1
    val w = (((u % 1f) + 1f) % 1f) * span
    val i = w.toInt().coerceIn(0, span - 1)
    return lerpColor(palette[i], palette[i + 1], w - i)
}

// ---------- данные и расчёты ----------

private enum class DeviceIconType { PHONE, RAM, STORAGE, BATTERY, NETWORK }

private enum class GaugeMode { BATTERY, WARM_MEMORY }

private data class BatteryLiveStats(
    val currentMa: Int?,
    val currentAvgMa: Int?,
    val voltageMv: Int?,
    val powerW: Float?,
    val powerSource: String,
    val batteryHealth: String,
    val batteryTechnology: String
)

private data class BatteryForecast(
    val chargeMs: Long?,
    val dischargeMs: Long?
)

private data class DeviceSample(
    val info: DeviceInfo,
    val live: BatteryLiveStats,
    val forecast: BatteryForecast,
    val uptime: String
)

private fun fmtUptime(): String {
    val totalSec = SystemClock.elapsedRealtime() / 1000L
    val days = totalSec / 86400L
    val hours = (totalSec % 86400L) / 3600L
    val mins = (totalSec % 3600L) / 60L
    return when {
        days > 0L -> "${days}д ${hours}ч ${mins}м"
        hours > 0L -> "${hours}ч ${mins}м"
        else -> "${mins}м"
    }
}

private fun readBatteryLiveStats(context: Context): BatteryLiveStats {
    val bm = runCatching { context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager }.getOrNull()

    fun readCurrent(prop: Int): Int? = runCatching {
        val raw = bm?.getIntProperty(prop) ?: Int.MIN_VALUE
        if (raw == Int.MIN_VALUE || raw == 0) null
        else {
            val mag = abs(raw.toLong())
            // Отсечка нереальных значений (шум драйвера)
            if (mag < 5L || mag > 20_000_000L) null
            else {
                val ma = (if (mag >= 5_000L) mag / 1000L else mag).toInt()
                if (ma == 0) null else ma
            }
        }
    }.getOrNull()

    val rawNow = readCurrent(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    val rawAvg = readCurrent(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)

    val intent = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
    val rawVolt = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
    val voltageMv = rawVolt?.let { if (it < 100) it * 1000 else it }
    val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val health = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
    val tech = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.trim().orEmpty()

    fun signed(ma: Int?): Int? {
        if (ma == null || ma == 0) return null
        val mag = abs(ma)
        // На части устройств знак инвертирован — доверяем статусу зарядки.
        return if (charging) mag else -mag
    }
    val currentMa = signed(rawNow)
    val currentAvgMa = signed(rawAvg)
    val powerW = if (currentMa != null && voltageMv != null) {
        (abs(currentMa) * voltageMv) / 1_000_000f
    } else null

    val healthText = when (health) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "хорошее"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "перегрев"
        BatteryManager.BATTERY_HEALTH_DEAD -> "изношена"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "перенапряжение"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "сбой"
        BatteryManager.BATTERY_HEALTH_COLD -> "переохлаждение"
        else -> "—"
    }
    val sourceText = when (plugged) {
        BatteryManager.BATTERY_PLUGGED_AC -> "сеть (AC)"
        BatteryManager.BATTERY_PLUGGED_USB -> "USB"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "беспроводная"
        BatteryManager.BATTERY_PLUGGED_DOCK -> "док"
        else -> "не подключено"
    }

    return BatteryLiveStats(
        currentMa = currentMa,
        currentAvgMa = currentAvgMa,
        voltageMv = voltageMv,
        powerW = powerW,
        powerSource = sourceText,
        batteryHealth = healthText,
        batteryTechnology = if (tech.isBlank()) "—" else tech
    )
}

/** Полная ёмкость АКБ: оценка по уровню, проектная PowerProfile или пересчёт из CHARGE_COUNTER. */
private fun batteryFullCapacityMah(d: DeviceInfo): Double? {
    d.fullEstimateMah?.takeIf { it in 100..30_000 }?.let { return it.toDouble() }
    d.designMah?.takeIf { it in 100..30_000 }?.let { return it.toDouble() }
    // Samsung S24 / S24+ / S24 Ultra (SM-S921/SM-S926/SM-S928) — fallback без root.
    val model = d.modelCode.uppercase(Locale.US)
    if (model.startsWith("SM-S921")) return 4000.0
    if (model.startsWith("SM-S926")) return 4900.0
    if (model.startsWith("SM-S928")) return 5000.0
    val now = d.chargeNowMah?.takeIf { it > 0 } ?: return null
    if (d.batteryPercent <= 0) return null
    return now * 100.0 / d.batteryPercent
}

/**
 * Время до полного заряда: системная оценка [BatteryManager.computeChargeTimeRemaining],
 * а если она недоступна (-1) — по текущему току и оставшейся ёмкости.
 */
private fun estimateChargeRemainingMs(
    context: Context,
    d: DeviceInfo,
    avgChargeMa: Float?
): Long? {
    if (!d.charging || d.batteryPercent >= 100) return null
    val fromSystem = runCatching {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        bm?.computeChargeTimeRemaining() ?: -1L
    }.getOrDefault(-1L)
    if (fromSystem in 1L..(48L * 3_600_000L)) return fromSystem

    val currentMa = d.currentAvgMa?.takeIf { it > 5 }?.toDouble()
        ?: avgChargeMa?.takeIf { it > 5f }?.toDouble()
        ?: d.currentMa?.takeIf { it > 5 }?.toDouble()
        ?: return null
    val fullMah = batteryFullCapacityMah(d) ?: return null
    val remainMah = fullMah * (100 - d.batteryPercent) / 100.0
    if (remainMah <= 0.0) return 0L
    // запас ~10% (и больше ближе к 100%) на CV-фазу зарядки.
    val tailFactor = if (d.batteryPercent >= 85) 1.15 else 1.10
    return (remainMah / currentMa * 3_600_000.0 * tailFactor).toLong().coerceAtLeast(60_000L)
}

/** Время до полного разряда: остаток заряда делится на сглаженное потребление тока. */
private fun estimateDischargeRemainingMs(d: DeviceInfo, avgDischargeMa: Float?): Long? {
    if (d.charging || d.batteryPercent <= 0) return null
    val fullMah = batteryFullCapacityMah(d) ?: return null
    val remainMah = d.chargeNowMah?.takeIf { it in 1..30_000 }?.toDouble()?.coerceAtMost(fullMah * 1.05)
        ?: (fullMah * d.batteryPercent / 100.0)
    val currentMa = avgDischargeMa?.takeIf { it > 5f }?.toDouble()
        ?: d.currentAvgMa?.let { if (it < -5) -it.toDouble() else null }
        ?: d.currentMa?.let { if (it < -5) -it.toDouble() else null }
        ?: return null
    val ms = (remainMah / currentMa * 3_600_000.0).toLong()
    return if (ms > 0L) ms.coerceAtLeast(60_000L) else null
}

private fun fmtDuration(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(1L)
    val days = totalMin / 1440L
    val hours = (totalMin % 1440L) / 60L
    val mins = totalMin % 60L
    return when {
        days > 0L && hours > 0L -> "$days д $hours ч"
        days > 0L -> "$days д"
        hours > 0L && mins > 0L -> "$hours ч $mins мин"
        hours > 0L -> "$hours ч"
        else -> "$mins мин"
    }
}

private fun fmtBatteryEta(percent: Int, charging: Boolean, forecast: BatteryForecast?): String {
    return if (charging) {
        when {
            percent >= 100 -> "заряжено"
            forecast?.chargeMs != null -> "~ ${fmtDuration(forecast.chargeMs)} до 100%"
            else -> "расчёт… до 100%"
        }
    } else {
        when {
            percent >= 100 -> "полный заряд"
            forecast?.dischargeMs != null -> "~ ${fmtDuration(forecast.dischargeMs)}"
            else -> "расчёт…"
        }
    }
}

private fun batteryLevelColor(percent: Int): Color = when {
    percent <= 15 -> AccentCoral
    percent <= 35 -> Color(0xFFFFB547)
    else -> AccentBattery
}

// =====================================================================================
//  Компактные векторные иконки разделов
// =====================================================================================

@Composable
private fun SectionIcon(type: DeviceIconType, tint: Color, charging: Boolean = false) {
    Canvas(Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.4.dp.toPx()
        when (type) {
            DeviceIconType.PHONE -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.24f, h * 0.08f),
                    size = Size(w * 0.52f, h * 0.84f),
                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
                    style = Stroke(width = sw)
                )
                drawLine(tint, Offset(w * 0.43f, h * 0.19f), Offset(w * 0.57f, h * 0.19f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = 1.dp.toPx(), center = Offset(w * 0.50f, h * 0.80f))
            }
            DeviceIconType.RAM -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.24f, h * 0.24f),
                    size = Size(w * 0.52f, h * 0.52f),
                    cornerRadius = CornerRadius(1.8.dp.toPx(), 1.8.dp.toPx()),
                    style = Stroke(width = sw)
                )
                drawRect(tint.copy(alpha = 0.35f), topLeft = Offset(w * 0.36f, h * 0.36f), size = Size(w * 0.28f, h * 0.28f))
                for (i in 0..2) {
                    val p = w * (0.34f + i * 0.16f)
                    drawLine(tint, Offset(p, h * 0.08f), Offset(p, h * 0.22f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(p, h * 0.78f), Offset(p, h * 0.92f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.08f, p), Offset(w * 0.22f, p), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.78f, p), Offset(w * 0.92f, p), strokeWidth = sw, cap = StrokeCap.Round)
                }
            }
            DeviceIconType.STORAGE -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.18f, h * 0.14f),
                    size = Size(w * 0.64f, h * 0.72f),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    style = Stroke(width = sw)
                )
                drawLine(tint, Offset(w * 0.32f, h * 0.36f), Offset(w * 0.68f, h * 0.36f), strokeWidth = sw, cap = StrokeCap.Round)
                drawCircle(tint, radius = 1.1.dp.toPx(), center = Offset(w * 0.62f, h * 0.68f))
            }
            DeviceIconType.BATTERY -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.10f, h * 0.26f),
                    size = Size(w * 0.72f, h * 0.48f),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    style = Stroke(width = sw)
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.84f, h * 0.39f),
                    size = Size(w * 0.09f, h * 0.22f),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                )
                if (charging) {
                    val bolt = Path().apply {
                        moveTo(w * 0.49f, h * 0.31f)
                        lineTo(w * 0.38f, h * 0.51f)
                        lineTo(w * 0.47f, h * 0.51f)
                        lineTo(w * 0.43f, h * 0.69f)
                        lineTo(w * 0.56f, h * 0.48f)
                        lineTo(w * 0.47f, h * 0.48f)
                        close()
                    }
                    drawPath(bolt, color = tint)
                } else {
                    drawRect(tint.copy(alpha = 0.55f), topLeft = Offset(w * 0.20f, h * 0.36f), size = Size(w * 0.46f, h * 0.28f))
                }
            }
            DeviceIconType.NETWORK -> {
                val cx = w * 0.50f
                val cy = h * 0.80f
                drawCircle(tint, radius = 1.4.dp.toPx(), center = Offset(cx, cy))
                for (i in 1..3) {
                    val r = w * (0.18f * i)
                    drawArc(
                        color = tint,
                        startAngle = 225f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(cx - r, cy - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = sw, cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

// =====================================================================================
//  Живые шкалы-сегменты: Zero-GC отрисовка на Canvas, плавный перелив без миганий
// =====================================================================================

/**
 * Шкала из объёмных сегментов-квадратиков. Все цвета считаются в draw-фазе
 * (перерисовывается только сам Canvas, без рекомпозиции и аллокаций):
 *  - [GaugeMode.BATTERY]: заполненные светятся цветом уровня, а при зарядке по пустым
 *    бежит разноцветная волна от текущего уровня до конца шкалы;
 *  - [GaugeMode.WARM_MEMORY]: заполненные мягко переливаются тёплой неоновой палитрой
 *    (золото → янтарь → коралл → фиолетовый → бирюза).
 */
@Composable
private fun CellGauge(
    fraction: Float,
    cells: Int,
    accent: Color,
    timeState: State<Float>,
    modifier: Modifier = Modifier,
    mode: GaugeMode = GaugeMode.WARM_MEMORY,
    charging: Boolean = false,
    levelColor: Color = accent
) {
    Canvas(modifier) {
        val t = timeState.value
        val pad = 3.dp.toPx()
        val gap = 2.2.dp.toPx()
        val outerR = 7.dp.toPx()

        // корпус шкалы: тёмная ниша с неоновой окантовкой в цвет блока
        drawRoundRect(color = Color(0xFF060B16), cornerRadius = CornerRadius(outerR, outerR))
        drawRoundRect(
            color = accent.copy(alpha = 0.34f),
            cornerRadius = CornerRadius(outerR, outerR),
            style = Stroke(1.dp.toPx())
        )

        val innerW = size.width - pad * 2f
        val innerH = size.height - pad * 2f
        if (innerW <= 0f || innerH <= 0f) return@Canvas
        val cellW = (innerW - gap * (cells - 1)) / cells
        if (cellW <= 0f) return@Canvas
        val cr = minOf(cellW * 0.26f, 3.dp.toPx())
        val cellR = CornerRadius(cr, cr)
        val filled = ((fraction.coerceIn(0f, 1f) * cells) + 0.5f).toInt().coerceIn(0, cells)

        // проход 1: тёмные основания всех ячеек (с лёгкой внутренней тенью сверху)
        for (i in 0 until cells) {
            val x = pad + i * (cellW + gap)
            drawRoundRect(
                color = Color(0xFF0D1628),
                topLeft = Offset(x, pad),
                size = Size(cellW, innerH),
                cornerRadius = cellR
            )
            drawRoundRect(
                color = Color(0xFF060B15),
                topLeft = Offset(x, pad),
                size = Size(cellW, innerH * 0.32f),
                cornerRadius = cellR
            )
        }

        // проход 2: мягкое свечение активных ячеек (рисуется до ядер, чтобы не перекрывать соседей)
        val glowPad = 1.25.dp.toPx()
        val glowR = CornerRadius(cr + glowPad * 0.6f, cr + glowPad * 0.6f)
        for (i in 0 until cells) {
            val x = pad + i * (cellW + gap)
            var glowColor = Color.Transparent
            var glowAlpha = 0f
            if (i < filled) {
                if (mode == GaugeMode.BATTERY) {
                    glowColor = levelColor
                    glowAlpha = 0.20f + 0.08f * sin(t * 1.5f + i * 0.22f)
                } else {
                    glowColor = paletteColor(WARM_PALETTE, t * 0.075f + (i.toFloat() / cells) * 0.92f)
                    glowAlpha = 0.16f + 0.10f * (0.5f + 0.5f * sin(t * 1.25f + i * 0.32f))
                }
            } else if (mode == GaugeMode.BATTERY && charging) {
                val wave = 0.5f + 0.5f * sin(t * 2.6f - (i - filled) * 0.92f)
                glowColor = paletteColor(CHARGE_PALETTE, i * 0.13f - t * 0.30f)
                glowAlpha = 0.08f + 0.26f * wave
            }
            if (glowAlpha > 0f) {
                drawRoundRect(
                    color = glowColor.copy(alpha = glowAlpha),
                    topLeft = Offset(x - glowPad, pad - glowPad),
                    size = Size(cellW + glowPad * 2f, innerH + glowPad * 2f),
                    cornerRadius = glowR
                )
            }
        }

        // проход 3: ядра сегментов, верхний стеклянный блик и бегущая волна зарядки
        val glossR = CornerRadius(cr * 0.5f, cr * 0.5f)
        for (i in 0 until cells) {
            val x = pad + i * (cellW + gap)
            val topLeft = Offset(x, pad)
            val cellSize = Size(cellW, innerH)
            val glossTop = Offset(x + cellW * 0.13f, pad + innerH * 0.10f)
            val glossSize = Size(cellW * 0.74f, innerH * 0.25f)
            if (i < filled) {
                val coreColor: Color
                if (mode == GaugeMode.BATTERY) {
                    coreColor = levelColor
                } else {
                    coreColor = paletteColor(WARM_PALETTE, t * 0.075f + (i.toFloat() / cells) * 0.92f)
                }
                drawRoundRect(color = coreColor, topLeft = topLeft, size = cellSize, cornerRadius = cellR)
                // нижняя грань чуть темнее для объёма
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.16f),
                    topLeft = Offset(x, pad + innerH * 0.70f),
                    size = Size(cellW, innerH * 0.30f),
                    cornerRadius = cellR
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.38f),
                    topLeft = glossTop,
                    size = glossSize,
                    cornerRadius = glossR
                )
            } else if (mode == GaugeMode.BATTERY && charging) {
                val wave = 0.5f + 0.5f * sin(t * 2.6f - (i - filled) * 0.92f)
                val waveCol = paletteColor(CHARGE_PALETTE, i * 0.13f - t * 0.30f)
                drawRoundRect(
                    color = waveCol.copy(alpha = 0.24f + 0.66f * wave),
                    topLeft = topLeft,
                    size = cellSize,
                    cornerRadius = cellR
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.08f + 0.24f * wave),
                    topLeft = glossTop,
                    size = glossSize,
                    cornerRadius = glossR
                )
            }
        }
    }
}

@Composable
private fun BatteryGauge(
    percent: Int,
    accent: Color,
    levelColor: Color,
    charging: Boolean,
    timeState: State<Float>,
    modifier: Modifier = Modifier
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CellGauge(
            fraction = percent.coerceIn(0, 100) / 100f,
            cells = 10,
            accent = accent,
            timeState = timeState,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            mode = GaugeMode.BATTERY,
            charging = charging,
            levelColor = levelColor
        )
        Spacer(Modifier.width(2.dp))
        Box(
            Modifier
                .width(3.dp)
                .height(9.dp)
                .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                .background(accent.copy(alpha = 0.62f))
        )
    }
}

// =====================================================================================
//  Объёмные 3D-карточки и вспомогательные элементы
// =====================================================================================

@Composable
private fun MiniStatChip(
    label: String,
    value: String,
    accent: Color,
    sub: String? = null,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A1020), Color(0xFF111A2E))
                )
            )
            .border(
                1.dp,
                Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.46f), accent.copy(alpha = 0.12f))
                ),
                shape
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.5.dp)
    ) {
        BasicText(
            label,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(color = accent, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp)
        )
        BasicText(
            value,
            maxLines = 2,
            style = TextStyle(color = CalmTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        )
        if (sub != null) {
            BasicText(
                sub,
                maxLines = 1,
                style = TextStyle(color = CalmTextMuted, fontSize = 9.sp)
            )
        }
    }
}

@Composable
private fun SectionGroupHeader(title: String, accent: Color) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BasicText(
            title.uppercase(Locale.US),
            style = TextStyle(color = accent.copy(alpha = 0.92f), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        )
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.06f))
                    )
                )
        )
    }
}

/**
 * Объёмная 3D-карточка в стиле Neon3DButton: тёмная боковая стенка глубиной [CARD_DEPTH],
 * многослойный градиент выпуклой грани, верхний стеклянный блик и неоновая окантовка [accent].
 */
@Composable
private fun CCard(
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(CARD_SHAPE_DP)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = CARD_DEPTH)
    ) {
        // нижняя объёмная кромка (боковая стенка)
        Box(
            Modifier
                .matchParentSize()
                .offset(y = CARD_DEPTH)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            lerpColor(Color(0xFF0B1120), accent, 0.46f),
                            lerpColor(Color(0xFF070C18), accent, 0.20f),
                            Color(0xFF03050B)
                        )
                    )
                )
                .border(1.dp, accent.copy(alpha = 0.46f), shape)
        )
        // выпуклая грань
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        0.0f to lerpColor(Color(0xFF1B2340), accent, 0.30f),
                        0.42f to Color(0xFF0F1528),
                        1.0f to Color(0xFF080C18)
                    )
                )
                .drawBehind {
                    val r = CARD_SHAPE_DP.toPx()
                    // мягкий стеклянный блик по верхней половине грани
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.11f),
                                Color.White.copy(alpha = 0.03f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height * 0.52f
                        ),
                        cornerRadius = CornerRadius(r, r)
                    )
                    // яркая световая кромка сверху
                    val inset = r * 0.82f
                    drawLine(
                        color = Color.White.copy(alpha = 0.48f),
                        start = Offset(inset, 1.6.dp.toPx()),
                        end = Offset(size.width - inset, 1.6.dp.toPx()),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                .border(
                    width = 1.4.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = 0.94f),
                            accent.copy(alpha = 0.30f),
                            accent.copy(alpha = 0.18f),
                            accent.copy(alpha = 0.66f)
                        )
                    ),
                    shape = shape
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content
        )
    }
}

@Composable
private fun CTitle(text: String, color: Color, icon: DeviceIconType? = null, charging: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) {
            SectionIcon(type = icon, tint = color, charging = charging)
        }
        BasicText(
            text,
            maxLines = 1,
            style = TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
        )
    }
}

@Composable
private fun CRow(label: String, value: String, valueColor: Color = CalmTextPrimary) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            label,
            style = TextStyle(color = CalmTextMuted, fontSize = 12.sp)
        )
        BasicText(
            value,
            style = TextStyle(color = valueColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

@Composable
private fun CBar(fraction: Float, color: Color) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(shape)
            .background(Color(0xFF060B16))
            .border(1.dp, color.copy(alpha = 0.28f), shape)
            .padding(1.5.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(shape)
                .background(
                    Brush.horizontalGradient(
                        listOf(color.copy(alpha = 0.55f), color, Color.White.copy(alpha = 0.85f))
                    )
                )
        )
    }
}

@Composable
fun DeviceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var sample by remember { mutableStateOf<DeviceSample?>(null) }
    var speed by remember { mutableStateOf<NetSpeed?>(null) }

    // Единый кадровый такт для плавных переливов шкал: читается только в draw-фазе Canvas.
    val flowTime = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    flowTime.floatValue += ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                }
                last = now
            }
        }
    }

    LaunchedEffect(Unit) {
        // скользящее среднее тока (мА) для устойчивого прогноза без root.
        var avgDischargeMa: Float? = null
        var avgChargeMa: Float? = null
        var lastCharging: Boolean? = null
        var samples = 0
        while (true) {
            val next = withContext(Dispatchers.IO) {
                val dev = DeviceManager.read(context)
                val live = readBatteryLiveStats(context)
                val chargingNow = dev.charging
                if (lastCharging != null && lastCharging != chargingNow) {
                    // смена режима: сбрасываем сглаживание, чтобы прогноз не врал.
                    avgDischargeMa = null
                    avgChargeMa = null
                    samples = 0
                }
                lastCharging = chargingNow
                // для прогноза берём CURRENT_AVERAGE (стабильнее на Samsung S24), иначе CURRENT_NOW.
                val cur = dev.currentAvgMa ?: dev.currentMa
                if (cur != null) {
                    if (cur < -5) {
                        val mag = (-cur).toFloat()
                        avgDischargeMa = avgDischargeMa?.let { it + (mag - it) * 0.20f } ?: mag
                        avgChargeMa = null
                    } else if (cur > 5) {
                        avgChargeMa = avgChargeMa?.let { it + (cur - it) * 0.20f } ?: cur.toFloat()
                        avgDischargeMa = null
                    }
                }
                samples += 1
                val stable = samples >= 2
                val chargeMs = if (chargingNow && stable) estimateChargeRemainingMs(context, dev, avgChargeMa) else null
                val dischargeMs = if (!chargingNow && stable) estimateDischargeRemainingMs(dev, avgDischargeMa) else null
                DeviceSample(dev, live, BatteryForecast(chargeMs, dischargeMs), fmtUptime())
            }
            sample = next
            delay(2500)
        }
    }

    LaunchedEffect(Unit) {
        NetSpeedMonitor.flow(context).collect { speed = it }
    }

    val scrollState = rememberScrollState()
    ScreenScaffold(title = "", onBack = onBack, accent = AccentSystem) {
        val s = sample
        if (s == null) {
            HintText("Загрузка…")
        } else {
            val d = s.info
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val scrollModifier = if (constraints.hasBoundedHeight) {
                    Modifier.verticalScroll(scrollState)
                } else {
                    Modifier
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(scrollModifier),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // ================= ГРУППА 1: СИСТЕМА, МОДЕЛЬ И ЖЕЛЕЗО (фиолетовый) =================
                    SectionGroupHeader("Модель и железо", AccentSystem)
                    CCard(AccentSystem) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Устройство", AccentSystem, icon = DeviceIconType.PHONE)
                            BasicText(
                                "аптайм ${s.uptime}",
                                style = TextStyle(color = AccentSystem.copy(alpha = 0.88f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniStatChip(
                                label = "ИМЯ",
                                value = d.deviceName,
                                accent = AccentSystem,
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatChip(
                                label = "МОДЕЛЬ",
                                value = if (d.modelFriendly != null) "${d.modelFriendly} (${d.modelCode})" else d.modelCode,
                                accent = AccentRam,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniStatChip(
                                label = "ПРОИЗВОДИТЕЛЬ",
                                value = d.manufacturer.replaceFirstChar { it.uppercase() },
                                accent = Color(0xFF9AA8C8),
                                modifier = Modifier.weight(0.8f)
                            )
                            MiniStatChip(
                                label = "ПРОЦЕССОР",
                                value = d.processor,
                                accent = AccentSystem,
                                modifier = Modifier.weight(1.2f)
                            )
                        }
                    }

                    // ================= ГРУППА 2: ПАМЯТЬ И НАКОПИТЕЛЬ =================
                    SectionGroupHeader("Память и накопитель", AccentRam)
                    CCard(AccentRam) {
                        val ramTotalGb = d.ramTotalMb / 1024.0
                        val ramUsedGb = d.ramUsedMb / 1024.0
                        val ramFreeGb = ((d.ramTotalMb - d.ramUsedMb) / 1024.0).coerceAtLeast(0.0)
                        val ramFrac = if (d.ramTotalMb > 0) d.ramUsedMb.toFloat() / d.ramTotalMb else 0f
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Оперативная память (RAM)", AccentRam, icon = DeviceIconType.RAM)
                            BasicText(
                                "${fmt1(ramUsedGb)} / ${fmt1(ramTotalGb)} ГБ",
                                style = TextStyle(color = CalmTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                        CellGauge(
                            fraction = ramFrac,
                            cells = 16,
                            accent = AccentRam,
                            timeState = flowTime,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(20.dp),
                            mode = GaugeMode.WARM_MEMORY
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            BasicText(
                                "Занято: ${fmt1(ramUsedGb)} ГБ (${(ramFrac * 100).toInt()}%)",
                                style = TextStyle(color = CalmTextMuted, fontSize = 10.sp)
                            )
                            BasicText(
                                "Свободно: ${fmt1(ramFreeGb)} ГБ",
                                style = TextStyle(color = AccentRam, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                    CCard(AccentStorage) {
                        val stFrac = if (d.storageTotalGb > 0) (d.storageUsedGb / d.storageTotalGb).toFloat() else 0f
                        val stFree = (d.storageTotalGb - d.storageUsedGb).coerceAtLeast(0.0)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Внутренняя память", AccentStorage, icon = DeviceIconType.STORAGE)
                            BasicText(
                                "${fmt1(d.storageUsedGb)} / ${fmt1(d.storageTotalGb)} ГБ",
                                style = TextStyle(color = CalmTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                        CellGauge(
                            fraction = stFrac,
                            cells = 16,
                            accent = AccentStorage,
                            timeState = flowTime,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(20.dp),
                            mode = GaugeMode.WARM_MEMORY
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            BasicText(
                                "Занято: ${fmt1(d.storageUsedGb)} ГБ (${(stFrac * 100).toInt()}%)",
                                style = TextStyle(color = CalmTextMuted, fontSize = 10.sp)
                            )
                            BasicText(
                                "Свободно: ${fmt1(stFree)} ГБ",
                                style = TextStyle(color = AccentStorage, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }

                    // ================= ГРУППА 3: ПИТАНИЕ И СВЯЗЬ =================
                    SectionGroupHeader("Питание и связь", AccentBattery)
                    CCard(AccentBattery) {
                        val percent = d.batteryPercent.coerceIn(0, 100)
                        val levelColor = batteryLevelColor(percent)
                        val etaText = fmtBatteryEta(percent, d.charging, s.forecast)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Батарея", AccentBattery, icon = DeviceIconType.BATTERY, charging = d.charging)
                            BasicText(
                                "$percent%",
                                style = TextStyle(color = levelColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                        BatteryGauge(
                            percent = percent,
                            accent = AccentBattery,
                            levelColor = levelColor,
                            charging = d.charging,
                            timeState = flowTime,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(20.dp)
                        )
                        val fullMah = d.fullEstimateMah
                        val designMah = d.designMah
                        val healthText = if (fullMah != null && designMah != null && designMah > 0) {
                            "≈ ${(fullMah * 100.0 / designMah).roundToInt().coerceIn(0, 100)}%"
                        } else {
                            "—"
                        }
                        val live = s.live
                        val shownCurrent = live.currentAvgMa ?: live.currentMa
                        val currentText = shownCurrent?.let {
                            val sign = if (it > 0) "+" else ""
                            "$sign$it мА"
                        } ?: "—"
                        val currentSub = when {
                            live.powerW != null && live.voltageMv != null -> {
                                val base = "${String.format(Locale.US, "%.1f", live.powerW)} Вт \u00B7 ${live.voltageMv} мВ"
                                if (live.currentAvgMa != null) "$base \u00B7 усредн." else base
                            }
                            live.voltageMv != null -> "${live.voltageMv} мВ"
                            live.currentAvgMa != null -> "усреднённый ток"
                            live.currentMa != null -> "мгновенный ток"
                            else -> "ток недоступен"
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniStatChip(
                                label = "ТОК / МОЩН.",
                                value = currentText,
                                sub = currentSub,
                                accent = AccentBattery,
                                modifier = Modifier.weight(1.15f)
                            )
                            MiniStatChip(
                                label = "НАГРЕВ",
                                value = d.batteryTempC?.let { "${fmt1(it.toDouble())} °C" } ?: "—",
                                sub = "АКБ",
                                accent = AccentWarm,
                                modifier = Modifier.weight(0.85f)
                            )
                            MiniStatChip(
                                label = "ОСТАТОК РЕСУРСА",
                                value = healthText,
                                sub = " · ",
                                accent = AccentBattery,
                                modifier = Modifier.weight(1.0f)
                            )
                        }
                        CRow("Источник питания", live.powerSource)
                        CRow("Состояние АКБ", live.batteryHealth)
                        CRow("Технология", live.batteryTechnology)
                    }
                    CCard(AccentNetwork) {
                        CTitle("Скорость интернета", AccentNetwork, icon = DeviceIconType.NETWORK)
                        val sp = speed
                        if (sp == null) {
                            HintText("Измеряю…")
                        } else {
                            val linkDown = sp.linkDownKbps
                            val frac = if (sp.downBps != null && linkDown != null && linkDown > 0) {
                                (sp.downBps / 1000.0 / linkDown).toFloat()
                            } else {
                                0f
                            }
                            CBar(frac, AccentNetwork)
                            CRow("Подключение", sp.transport)
                            CRow("Загрузка ↓", NeonSpeedText(sp.downBps), AccentNetwork)
                            CRow("Отдача ↑", NeonSpeedText(sp.upBps), AccentRam)
                        }
                    }
                }
            }
        }
    }
}
