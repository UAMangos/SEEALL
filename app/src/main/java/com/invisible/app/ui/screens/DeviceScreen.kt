package com.invisible.app.ui.screens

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

private data class UfsStats(
    val tempC: Float?,
    val tempLabel: String,
    val writtenBytes: Long?,
    val writeOps: Long?,
    val readBytes: Long?,
    val readOps: Long?,
    val wearText: String?,
    val wearSub: String
)

private val cachedThermalZones: List<Pair<File, String>> by lazy {
    val thermalDir = File("/sys/class/thermal")
    val zones = runCatching { thermalDir.listFiles()?.filter { it.name.startsWith("thermal_zone") } }.getOrNull().orEmpty()
    val priority = listOf("ufs", "flash", "storage", "emmc", "pcb", "skin")
    zones.mapNotNull { z ->
        val type = runCatching { File(z, "type").readText().trim().lowercase(Locale.US) }.getOrNull() ?: return@mapNotNull null
        val rank = priority.indexOfFirst { type.contains(it) }
        if (rank >= 0) Triple(z, type, rank) else null
    }.sortedBy { it.third }.map { it.first to it.second }
}

private fun fmtBytes(bytes: Long?): String {
    if (bytes == null || bytes < 0L) return "—"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return "${fmt1(gb)} ГБ"
    val mb = bytes / (1024.0 * 1024.0)
    return "${fmt1(mb)} МБ"
}

private fun fmtOps(ops: Long?): String {
    if (ops == null || ops < 0L) return "—"
    return when {
        ops >= 1_000_000L -> "${fmt1(ops / 1_000_000.0)}M"
        ops >= 1_000L -> "${fmt1(ops / 1_000.0)}K"
        else -> ops.toString()
    }
}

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

private var probed = false

private fun probe(path: String): String = try {
    File(path).readText().trim().take(40)
} catch (e: Exception) {
    "${e.javaClass.simpleName}: ${e.message}"
}

private fun readUfsStats(fallbackTempC: Float?): UfsStats {
    if (!probed) {
        probed = true
        listOf(
            "/sys/class/thermal/thermal_zone0/type",
            "/sys/class/thermal/thermal_zone0/temp",
            "/proc/diskstats",
            "/sys/block/sda/stat",
            "/sys/block/sda/device/health_descriptor/life_time_estimation_a"
        ).forEach { android.util.Log.d("PROBE", "$it -> ${probe(it)}") }
    }
    var tempC: Float? = null
    var tempLabel = "Температура (АКБ)"
    val storageKeys = listOf("ufs", "flash", "storage", "emmc")
    for ((z, type) in cachedThermalZones) {
        val raw = runCatching { File(z, "temp").readText().trim().toDouble() }.getOrNull() ?: continue
        val c = when {
            raw > 1000.0 -> (raw / 1000.0).toFloat()
            raw > 150.0 -> (raw / 10.0).toFloat()
            else -> raw.toFloat()
        }
        if (c in 5f..110f) {
            tempC = c
            tempLabel = if (storageKeys.any { type.contains(it) }) "Температура UFS" else "Температура (корпус)"
            break
        }
    }
    if (tempC == null && fallbackTempC != null) {
        tempC = fallbackTempC
        tempLabel = "Температура (АКБ)"
    }

    var readBytes: Long? = null
    var writeBytes: Long? = null
    var readOps: Long? = null
    var writeOps: Long? = null
    runCatching {
        val lines = File("/proc/diskstats").readLines()
        val target = lines.map { it.trim().split(Regex("\\s+")) }
            .firstOrNull { it.size >= 14 && it[2] == "sda" }
            ?: lines.map { it.trim().split(Regex("\\s+")) }
                .firstOrNull { it.size >= 14 && it[2].startsWith("dm-") && (it[9].toLongOrNull() ?: 0L) > 0L }
        if (target != null) {
            readOps = target[3].toLongOrNull()
            val rSectors = target[5].toLongOrNull()
            writeOps = target[7].toLongOrNull()
            val wSectors = target[9].toLongOrNull()
            if (rSectors != null) readBytes = rSectors * 512L
            if (wSectors != null) writeBytes = wSectors * 512L
        }
    }

    val wearPaths = listOf(
        "/sys/block/sda/device/health_descriptor/life_time_estimation_a",
        "/sys/devices/platform/soc/1d84000.ufshc/health_descriptor/life_time_estimation_a"
    )
    var wearText: String? = null
    var wearSub = "нужен root"
    for (wp in wearPaths) {
        val raw = runCatching { File(wp).readText().trim().removePrefix("0x").removePrefix("0X") }.getOrNull() ?: continue
        val code = raw.toIntOrNull(16)
        if (code != null && code in 1..11) {
            wearText = when {
                code == 1 -> "до 10%"
                code >= 11 -> "более 100%"
                else -> "${(code - 1) * 10}–${code * 10}%"
            }
            wearSub = "ресурс UFS"
            break
        }
    }

    return UfsStats(tempC, tempLabel, writeBytes, writeOps, readBytes, readOps, wearText, wearSub)
}

@Composable
private fun BatteryCellGauge(percent: Int, accent: Color, modifier: Modifier = Modifier) {
    val filled = ((percent.coerceIn(0, 100) + 5) / 10).coerceIn(0, 10)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            for (i in 0 until 10) {
                val active = i < filled
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (active) accent else Color.White.copy(alpha = 0.08f))
                )
            }
        }
        Box(
            Modifier
                .width(3.dp)
                .height(10.dp)
                .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                .background(accent.copy(alpha = 0.65f))
        )
    }
}

@Composable
private fun RamChipStrip(fraction: Float, accent: Color) {
    val totalChips = 20
    val activeChips = (fraction.coerceIn(0f, 1f) * totalChips).toInt().coerceIn(0, totalChips)
    Row(
        Modifier
            .fillMaxWidth()
            .height(13.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp)
    ) {
        for (i in 0 until totalChips) {
            val active = i < activeChips
            val chipColor = when {
                !active -> Color.White.copy(alpha = 0.07f)
                i >= 16 -> NeonRed
                i >= 13 -> Color(0xFFFFB74D)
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
}

@Composable
private fun UfsThermalBar(tempC: Float?, label: String) {
    val t = tempC ?: 32f
    val frac = ((t - 20f) / 45f).coerceIn(0.05f, 0.98f)
    val badgeColor = when {
        tempC == null -> Color.White.copy(alpha = 0.6f)
        tempC >= 48f -> NeonRed
        tempC >= 40f -> Color(0xFFFFB74D)
        else -> NeonGreen
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                label,
                style = TextStyle(color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp)
            )
            BasicText(
                tempC?.let { "${fmt1(it.toDouble())} °C" } ?: "недоступно",
                style = TextStyle(color = badgeColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(
                    Brush.horizontalGradient(
                        listOf(NeonCyan, NeonGreen, Color(0xFFFFB74D), NeonRed)
                    )
                )
        ) {
            if (tempC != null) {
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.fillMaxWidth(frac))
                    Box(
                        Modifier
                            .size(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White)
                    )
                }
            }
        }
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
            .background(accent.copy(alpha = 0.08f))
            .border(1.dp, accent.copy(alpha = 0.30f), shape)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        BasicText(
            label,
            maxLines = 1,
            style = TextStyle(color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        )
        BasicText(
            value,
            maxLines = 1,
            style = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        )
        if (sub != null) {
            BasicText(
                sub,
                maxLines = 1,
                style = TextStyle(color = Color.White.copy(alpha = 0.50f), fontSize = 9.sp)
            )
        }
    }
}

/**
 * Циклы заряда батареи. Проверяем по порядку:
 *  1) Intent.EXTRA_CYCLE_COUNT из ACTION_BATTERY_CHANGED (Android 14+);
 *  2) BatteryManager.BATTERY_PROPERTY_CYCLE_COUNT (константа берётся через рефлексию —
 *     в публичном SDK её может не быть, тогда шаг тихо пропускается);
 *  3) файлы ядра cycle_count (battery, bms, max170xx_battery).
 * Значения <= 0 считаем «не отдаётся»: многие прошивки пишут 0 или -1 как заглушку.
 * Если все пути закрыты системой — null (экран покажет «Скрыто системой»).
 */
private fun readCycleCount(context: Context): Int? {
    // 1) Intent (Android 14+)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val c = intent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) ?: -1
        if (c > 0) return c
    }

    // 2) BatteryManager.getIntProperty(BATTERY_PROPERTY_CYCLE_COUNT) через рефлексию
    val prop = runCatching {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val id = BatteryManager::class.java.getField("BATTERY_PROPERTY_CYCLE_COUNT").getInt(null)
        bm.getIntProperty(id)
    }.getOrNull()
    if (prop != null && prop > 0 && prop != Int.MIN_VALUE) return prop

    // 3) файлы ядра
    val paths = listOf(
        "/sys/class/power_supply/battery/cycle_count",
        "/sys/class/power_supply/bms/cycle_count",
        "/sys/class/power_supply/max170xx_battery/cycle_count"
    )
    for (p in paths) {
        val v = runCatching { File(p).readText().trim().toInt() }.getOrNull()
        if (v != null && v > 0) return v
    }
    return null
}

// ---------- компактные элементы оформления (меньше отступов и шрифты) ----------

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
            .background(accent.copy(alpha = 0.06f))
            .border(1.dp, accent.copy(alpha = 0.55f), shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        content = content
    )
}

@Composable
private fun CTitle(text: String, color: Color = NeonCyan) {
    BasicText(
        text,
        style = TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
    )
}

@Composable
private fun CRow(label: String, value: String, valueColor: Color = Color.White) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            label,
            style = TextStyle(color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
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
            .background(Color.White.copy(alpha = 0.08f))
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
    var ufs by remember { mutableStateOf<UfsStats?>(null) }
    var uptimeText by remember { mutableStateOf(fmtUptime()) }

    // Обновляем данные каждые 2 секунды, пока экран открыт
    LaunchedEffect(Unit) {
        while (true) {
            val (read, cycles, ufsRead) = withContext(Dispatchers.IO) {
                val dev = DeviceManager.read(context)
                Triple(dev, readCycleCount(context), readUfsStats(dev.batteryTempC?.toFloat()))
            }
            info = read
            cycleText = cycles?.toString() ?: CYCLES_HIDDEN
            ufs = ufsRead
            uptimeText = fmtUptime()
            delay(2000)
        }
    }

    var speed by remember { mutableStateOf<NetSpeed?>(null) }
    LaunchedEffect(Unit) {
        NetSpeedMonitor.flow(context).collect { speed = it }
    }

    // Заголовок внутри экрана убран (пустой title), все 5 виджетов идут одним столбцом
    val scrollState = rememberScrollState()
    ScreenScaffold(title = "", onBack = onBack, accent = NeonCyan) {
        val d = info
        if (d == null) {
            HintText("Загрузка…")
        } else {
            // Прокрутка включается только если высота ограничена: вложенный scroll внутри
            // уже прокручиваемого контейнера иначе роняет приложение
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
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 1. Устройство — компактная матрица 2x2
                    CCard(NeonCyan, Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Устройство", NeonCyan)
                            BasicText(
                                "аптайм $uptimeText",
                                style = TextStyle(color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            MiniStatChip(
                                label = "ИМЯ",
                                value = d.deviceName,
                                accent = NeonCyan,
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatChip(
                                label = "МОДЕЛЬ",
                                value = if (d.modelFriendly != null) "${d.modelFriendly} (${d.modelCode})" else d.modelCode,
                                accent = NeonGreen,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            MiniStatChip(
                                label = "ПРОИЗВОДИТЕЛЬ",
                                value = d.manufacturer,
                                accent = NeonMagenta,
                                modifier = Modifier.weight(0.85f)
                            )
                            MiniStatChip(
                                label = "ПРОЦЕССОР",
                                value = d.processor,
                                accent = NeonCyan,
                                modifier = Modifier.weight(1.15f)
                            )
                        }
                    }

                    // 2. Оперативная память — 20 чип-сегментов
                    CCard(NeonMagenta, Modifier.fillMaxWidth()) {
                        val ramTotalGb = d.ramTotalMb / 1024.0
                        val ramUsedGb = d.ramUsedMb / 1024.0
                        val ramFreeGb = ((d.ramTotalMb - d.ramUsedMb) / 1024.0).coerceAtLeast(0.0)
                        val ramFrac = if (d.ramTotalMb > 0) d.ramUsedMb.toFloat() / d.ramTotalMb else 0f
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Оперативная память (RAM)", NeonMagenta)
                            BasicText(
                                "${fmt1(ramUsedGb)} / ${fmt1(ramTotalGb)} ГБ",
                                style = TextStyle(color = NeonMagenta, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                        RamChipStrip(ramFrac, NeonMagenta)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            BasicText(
                                "Занято: ${fmt1(ramUsedGb)} ГБ (${(ramFrac * 100).toInt()}%)",
                                style = TextStyle(color = Color.White.copy(alpha = 0.70f), fontSize = 10.sp)
                            )
                            BasicText(
                                "Свободно: ${fmt1(ramFreeGb)} ГБ",
                                style = TextStyle(color = NeonGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                    }

                    // 3. Накопитель UFS — шкала + термобар + плитки I/O с загрузки
                    CCard(NeonGreen, Modifier.fillMaxWidth()) {
                        val stFrac = if (d.storageTotalGb > 0) (d.storageUsedGb / d.storageTotalGb).toFloat() else 0f
                        val stFree = (d.storageTotalGb - d.storageUsedGb).coerceAtLeast(0.0)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle("Накопитель UFS", NeonGreen)
                            BasicText(
                                "${fmt1(d.storageUsedGb)} / ${fmt1(d.storageTotalGb)} ГБ · св. ${fmt1(stFree)} ГБ",
                                style = TextStyle(color = NeonGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                        CBar(stFrac, NeonGreen)
                        UfsThermalBar(ufs?.tempC, ufs?.tempLabel ?: "Температура (АКБ)")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            MiniStatChip(
                                label = "↓ ЗАПИСЬ",
                                value = fmtBytes(ufs?.writtenBytes),
                                sub = "с загр. · ${fmtOps(ufs?.writeOps)}",
                                accent = NeonMagenta,
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatChip(
                                label = "↑ ЧТЕНИЕ",
                                value = fmtBytes(ufs?.readBytes),
                                sub = "с загр. · ${fmtOps(ufs?.readOps)}",
                                accent = NeonCyan,
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatChip(
                                label = "ИЗНОС UFS",
                                value = ufs?.wearText ?: "Скрыто",
                                sub = ufs?.wearSub ?: "нужен root",
                                accent = NeonGreen,
                                modifier = Modifier.weight(0.85f)
                            )
                        }
                    }

                    // 4. Батарея — сегментная ячейка + мини-плитки
                    CCard(NeonCyan, Modifier.fillMaxWidth()) {
                        val batColor = if (d.batteryPercent <= 20) NeonRed else NeonCyan
                        val fullMah = d.fullEstimateMah
                        val designMah = d.designMah
                        val healthText = if (fullMah != null && designMah != null && designMah > 0) {
                            "≈ ${(fullMah * 100 / designMah).toInt().coerceIn(0, 100)}%"
                        } else {
                            "—"
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CTitle(if (d.charging) "Батарея · заряжается" else "Батарея", batColor)
                            BasicText(
                                "${d.batteryPercent}%",
                                style = TextStyle(color = batColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                        BatteryCellGauge(d.batteryPercent, batColor, Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            MiniStatChip(
                                label = "НАГРЕВ",
                                value = d.batteryTempC?.let { "${fmt1(it.toDouble())} °C" } ?: "—",
                                accent = batColor,
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatChip(
                                label = "ЦИКЛЫ",
                                value = if (cycleText == CYCLES_HIDDEN) "Скрыто" else cycleText,
                                accent = NeonMagenta,
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatChip(
                                label = "СОСТОЯНИЕ",
                                value = healthText,
                                accent = NeonGreen,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // 5. Скорость интернета, «Подключение» первой строкой
                    CCard(NeonGreen, Modifier.fillMaxWidth()) {
                        CTitle("Скорость интернета", NeonGreen)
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
                            CBar(frac, NeonGreen)
                            CRow("Подключение", sp.transport)
                            CRow("Загрузка ↓", NeonSpeedText(sp.downBps), NeonGreen)
                            CRow("Отдача ↑", NeonSpeedText(sp.upBps), NeonCyan)
                        }
                    }
                }
            }
        }
    }
}
