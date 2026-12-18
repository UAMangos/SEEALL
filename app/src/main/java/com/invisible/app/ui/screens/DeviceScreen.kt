package com.invisible.app.ui.screens

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.Canvas
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import android.os.SystemClock
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import com.invisible.app.ui.theme.NeonMagenta
import com.invisible.app.ui.theme.NeonRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private fun NeonSpeedText(bps: Double?): String = NetSpeedMonitor.format(bps)

private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)

private const val CYCLES_HIDDEN = "Скрыто системой"

// ---------- спокойная палитра и компактные визуальные компоненты ----------

private val CalmCardBg      = Color(0xFF10151E)
private val CalmChipBg      = Color(0xFF151C28)
private val CalmBorder      = Color(0xFF232E40)
private val CalmBlue        = Color(0xFF7CA7D9)
private val CalmTeal        = Color(0xFF68BFA8)
private val CalmAmber       = Color(0xFFD6A868)
private val CalmCoral       = Color(0xFFD97878)
private val CalmTextPrimary = Color(0xFFE3E8F0)
private val CalmTextMuted   = Color(0xFF8B97AB)

private enum class DeviceIconType { PHONE, RAM, STORAGE, BATTERY, NETWORK }

private data class BatteryLiveStats(
    val currentMa: Int?,
    val voltageMv: Int?,
    val powerW: Float?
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
    val rawCurrent = runCatching {
        bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)?.takeIf { it != Int.MIN_VALUE && it != 0 }
    }.getOrNull()
    val currentMa = rawCurrent?.let { if (kotlin.math.abs(it) > 20_000) it / 1000 else it }

    val intent = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
    val rawVolt = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
    val voltageMv = rawVolt?.let { if (it < 100) it * 1000 else it }

    val powerW = if (currentMa != null && voltageMv != null) {
        (kotlin.math.abs(currentMa) * voltageMv) / 1_000_000f
    } else null

    return BatteryLiveStats(currentMa, voltageMv, powerW)
}

private fun readCycleCount(context: Context): Int? {
    val intent = runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()
    val fromIntent = if (Build.VERSION.SDK_INT >= 34) {
        intent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it > 0 }
    } else null
    if (fromIntent != null) return fromIntent
    return runCatching {
        java.io.File("/sys/class/power_supply/battery/cycle_count").readText().trim().toInt()
    }.getOrNull()?.takeIf { it > 0 }
}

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

@Composable
private fun RamModuleStrip(fraction: Float, accent: Color) {
    val totalChips = 16
    val activeChips = (fraction.coerceIn(0f, 1f) * totalChips).toInt().coerceIn(0, totalChips)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(CalmChipBg)
            .border(1.dp, CalmBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(10.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            for (i in 0 until totalChips) {
                val active = i < activeChips
                val chipColor = when {
                    !active -> Color.White.copy(alpha = 0.06f)
                    i >= 13 -> CalmCoral
                    i >= 10 -> CalmAmber
                    else -> accent
                }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(chipColor)
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(2.5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            for (i in 0 until 28) {
                val gap = i == 15
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (gap) Color.Transparent else CalmAmber.copy(alpha = 0.45f))
                )
            }
        }
    }
}
@Composable
private fun BatteryCellGauge(percent: Int, accent: Color, modifier: Modifier = Modifier) {
    val cells = 10
    val filled = ((percent.coerceIn(0, 100) + 5) / 10).coerceIn(0, cells)
    Row(modifier.height(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(5.dp))
                .background(CalmChipBg)
                .border(1.dp, CalmBorder, RoundedCornerShape(5.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.5.dp)
        ) {
            for (i in 0 until cells) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (i < filled) accent else Color.White.copy(alpha = 0.06f))
                )
            }
        }
        Spacer(Modifier.width(2.dp))
        Box(
            Modifier
                .width(3.dp)
                .height(8.dp)
                .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                .background(CalmBorder)
        )
    }
}
@Composable
private fun MiniStatChip(
    label: String,
    value: String,
    accent: Color,
    sub: String? = null,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(CalmChipBg)
            .border(1.dp, CalmBorder, shape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        BasicText(
            label,
            maxLines = 1,
            style = TextStyle(color = accent, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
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
private fun SectionGroupHeader(title: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BasicText(
            title.uppercase(Locale.US),
            style = TextStyle(color = CalmTextMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        )
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(CalmBorder)
        )
    }
}
@Composable
private fun CCard(
    accent: Color,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(CalmCardBg)
            .border(1.dp, CalmBorder, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
        content = content
    )
}
@Composable
private fun CTitle(text: String, color: Color = CalmBlue, icon: DeviceIconType? = null, charging: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) {
            SectionIcon(type = icon, tint = color, charging = charging)
        }
        BasicText(
            text,
            style = TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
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
            .height(6.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.07f))
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(6.dp)
                .clip(shape)
                .background(color)
        )
    }
}
@Composable
fun DeviceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var info by remember { mutableStateOf<DeviceInfo?>(null) }
    var cycleText by remember { mutableStateOf(CYCLES_HIDDEN) }
    var batLive by remember { mutableStateOf<BatteryLiveStats?>(null) }
    var uptimeText by remember { mutableStateOf(fmtUptime()) }
    LaunchedEffect(Unit) {
        while (true) {
            val dev = withContext(Dispatchers.IO) { DeviceManager.read(context) }
            val cycles = withContext(Dispatchers.IO) { readCycleCount(context) }
            val live = withContext(Dispatchers.IO) { readBatteryLiveStats(context) }
            info = dev
            cycleText = cycles?.toString() ?: CYCLES_HIDDEN
            batLive = live
            uptimeText = fmtUptime()
            delay(2000)
        }
    }
    var speed by remember { mutableStateOf<NetSpeed?>(null) }
    LaunchedEffect(Unit) {
        NetSpeedMonitor.flow(context).collect { speed = it }
    }
    val scrollState = rememberScrollState()
    ScreenScaffold(title = "", onBack = onBack, accent = CalmBlue) {
        val d = info
        if (d == null) {
            HintText("Загрузка…")
        } else {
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
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // ================= ГРУППА 1: МОДЕЛЬ И ЖЕЛЕЗО =================
                    SectionGroupHeader("Модель и железо")
                    CCard(CalmBlue, Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Устройство", CalmBlue, icon = DeviceIconType.PHONE)
                            BasicText(
                                "аптайм $uptimeText",
                                style = TextStyle(color = CalmTextMuted, fontSize = 10.sp)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniStatChip(
                                label = "ИМЯ",
                                value = d.deviceName,
                                accent = CalmBlue,
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatChip(
                                label = "МОДЕЛЬ",
                                value = if (d.modelFriendly != null) "${d.modelFriendly} (${d.modelCode})" else d.modelCode,
                                accent = CalmTeal,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniStatChip(
                                label = "ПРОИЗВОДИТЕЛЬ",
                                value = d.manufacturer.replaceFirstChar { it.uppercase() },
                                accent = CalmTextMuted,
                                modifier = Modifier.weight(0.8f)
                            )
                            MiniStatChip(
                                label = "ПРОЦЕССОР",
                                value = d.processor,
                                accent = CalmBlue,
                                modifier = Modifier.weight(1.2f)
                            )
                        }
                    }
                    // ================= ГРУППА 2: ПАМЯТЬ И НАКОПИТЕЛЬ =================
                    SectionGroupHeader("Память и накопитель")
                    CCard(CalmBlue, Modifier.fillMaxWidth()) {
                        val ramTotalGb = d.ramTotalMb / 1024.0
                        val ramUsedGb = d.ramUsedMb / 1024.0
                        val ramFreeGb = ((d.ramTotalMb - d.ramUsedMb) / 1024.0).coerceAtLeast(0.0)
                        val ramFrac = if (d.ramTotalMb > 0) d.ramUsedMb.toFloat() / d.ramTotalMb else 0f
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Оперативная память (RAM)", CalmBlue, icon = DeviceIconType.RAM)
                            BasicText(
                                "${fmt1(ramUsedGb)} / ${fmt1(ramTotalGb)} ГБ",
                                style = TextStyle(color = CalmTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                        RamModuleStrip(ramFrac, CalmBlue)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            BasicText(
                                "Занято: ${fmt1(ramUsedGb)} ГБ (${(ramFrac * 100).toInt()}%)",
                                style = TextStyle(color = CalmTextMuted, fontSize = 10.sp)
                            )
                            BasicText(
                                "Свободно: ${fmt1(ramFreeGb)} ГБ",
                                style = TextStyle(color = CalmTeal, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                    CCard(CalmTeal, Modifier.fillMaxWidth()) {
                        val stFrac = if (d.storageTotalGb > 0) (d.storageUsedGb / d.storageTotalGb).toFloat() else 0f
                        val stFree = (d.storageTotalGb - d.storageUsedGb).coerceAtLeast(0.0)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Внутренняя память", CalmTeal, icon = DeviceIconType.STORAGE)
                            BasicText(
                                "${fmt1(d.storageUsedGb)} / ${fmt1(d.storageTotalGb)} ГБ",
                                style = TextStyle(color = CalmTextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                        CBar(stFrac, CalmTeal)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            BasicText(
                                "Занято: ${fmt1(d.storageUsedGb)} ГБ (${(stFrac * 100).toInt()}%)",
                                style = TextStyle(color = CalmTextMuted, fontSize = 10.sp)
                            )
                            BasicText(
                                "Свободно: ${fmt1(stFree)} ГБ",
                                style = TextStyle(color = CalmTeal, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                    // ================= ГРУППА 3: ПИТАНИЕ И СВЯЗЬ =================
                    SectionGroupHeader("Питание и связь")
                    CCard(CalmTeal, Modifier.fillMaxWidth()) {
                        val batColor = if (d.batteryPercent <= 20) CalmCoral else CalmTeal
                        val fullMah = d.fullEstimateMah
                        val designMah = d.designMah
                        val healthText = if (fullMah != null && designMah != null && designMah > 0) {
                            "≈ ${(fullMah * 100 / designMah).toInt().coerceIn(0, 100)}%"
                        } else {
                            "—"
                        }
                        val live = batLive
                        val currentText = live?.currentMa?.let { "${if (it > 0) "+" else ""}$it мА" } ?: "—"
                        val powerSub = when {
                            live?.powerW != null && live.voltageMv != null ->
                            "${fmt1(live.powerW.toDouble())} Вт · ${fmt1(live.voltageMv / 1000.0)} В"
                            live?.voltageMv != null -> "${fmt1(live.voltageMv / 1000.0)} В"
                            else -> "ток АКБ"
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle(
                                text = if (d.charging) "Батарея · заряжается" else "Батарея",
                                color = batColor,
                                icon = DeviceIconType.BATTERY,
                                charging = d.charging
                            )
                            BasicText(
                                "${d.batteryPercent}%",
                                style = TextStyle(color = batColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                        BatteryCellGauge(d.batteryPercent, batColor, Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniStatChip(
                                label = "ТОК / МОЩН.",
                                value = currentText,
                                sub = powerSub,
                                accent = batColor,
                                modifier = Modifier.weight(1.15f)
                            )
                            MiniStatChip(
                                label = "НАГРЕВ",
                                value = d.batteryTempC?.let { "${fmt1(it.toDouble())} °C" } ?: "—",
                                sub = "АКБ",
                                accent = CalmAmber,
                                modifier = Modifier.weight(0.9f)
                            )
                            MiniStatChip(
                                label = "ЦИКЛЫ / РЕС.",
                                value = if (cycleText == CYCLES_HIDDEN) healthText else "$cycleText ц.",
                                sub = if (cycleText == CYCLES_HIDDEN) "ресурс АКБ" else healthText,
                                accent = CalmBlue,
                                modifier = Modifier.weight(0.95f)
                            )
                        }
                    }
                    CCard(CalmTeal, Modifier.fillMaxWidth()) {
                        CTitle("Скорость интернета", CalmTeal, icon = DeviceIconType.NETWORK)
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
                            CBar(frac, CalmTeal)
                            CRow("Подключение", sp.transport)
                            CRow("Загрузка ↓", NeonSpeedText(sp.downBps), CalmTeal)
                            CRow("Отдача ↑", NeonSpeedText(sp.upBps), CalmBlue)
                        }
                    }
                }
            }
        }
    }
}
