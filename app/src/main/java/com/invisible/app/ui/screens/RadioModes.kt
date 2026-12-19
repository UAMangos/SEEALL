package com.invisible.app.ui.screens

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Режимы сцены радио-экрана. Общий экран (HUD, карточка эфира, пульт, список, каталог)
 * один; режимы отличаются только «сценой» под ним.
 */
enum class RadioMode(val id: String, val label: String, val hudTitle: String) {
    SOVIET("soviet", "СССР", "СССР • НЕОН-ЭФИР"),
    ORBIT("orbit", "ORBIT DX", "ORBIT_SHORTWAVE • DX TUNER"),
    HYPERION("hyperion", "HYPERION 2099", "HYPERION 2099");

    companion object {
        fun fromId(id: String?): RadioMode = entries.firstOrNull { it.id == id } ?: ORBIT
    }
}

/** Выбранный режим хранится отдельно от SettingsRepository, чтобы не трогать его файл. */
object RadioModeStore {
    private const val PREFS = "radio_ui"
    private const val KEY = "mode"

    fun load(context: Context): RadioMode =
        RadioMode.fromId(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, mode: RadioMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode.id).apply()
    }
}

/**
 * Контракт сцены: всё, что нужно любому режиму. Сцена только рисует и сообщает о жестах;
 * выбором станций, плеером и каталогом занимается общий экран.
 */
@Immutable
class RadioSceneState(
    val stationName: String,
    val freqMhz: Float,
    val index: Int,
    val count: Int,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val status: String,
)

private val Amber = Color(0xFFFFB347)
private val Cream = Color(0xFFFFE9C9)
private val Cyan = Color(0xFF4DD8E8)
private val Coral = Color(0xFFFF6B4A)

private const val FREQ_MIN = 88f
private const val FREQ_SPAN = 20f

/**
 * Переключатель режимов: три чипа в верхнем HUD; свайп по самому переключателю
 * листает режимы (не конфликтует ни с глобусом, ни со свайпом карточки эфира).
 */
@Composable
fun RadioModeSwitcher(
    mode: RadioMode,
    onSelect: (RadioMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(mode)
    val select by rememberUpdatedState(onSelect)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                var acc = 0f
                detectHorizontalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = {
                        val all = RadioMode.entries
                        val i = all.indexOf(current)
                        if (acc <= -60f && i < all.lastIndex) select(all[i + 1])
                        else if (acc >= 60f && i > 0) select(all[i - 1])
                        acc = 0f
                    },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        acc += amount
                    },
                )
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (m in RadioMode.entries) {
            val sel = m == mode
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(
                        if (sel) Amber.copy(alpha = 0.24f) else Color(0x33FFFFFF),
                        RoundedCornerShape(12.dp),
                    )
                    .clickable { onSelect(m) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    m.label,
                    color = if (sel) Cream else Color.White.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Сцена режима. SOVIET и HYPERION пока показывают рабочую заготовку (рамка, название станции,
 * шкала, которой можно выбирать станции); полноценная графика придёт в шагах 5 и 6.
 * ORBIT рисуется в IRadioScreen самим глобусом и сюда не попадает.
 */
@Composable
fun RadioModeScene(
    mode: RadioMode,
    state: RadioSceneState,
    beatFlash: Float,
    onFreqSeek: (Float) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (mode == RadioMode.SOVIET) {
        SovietRadioScene(state, beatFlash, onFreqSeek, onTap, modifier)
        return
    }
    val accent = if (mode == RadioMode.HYPERION) Cyan else Amber
    val title = if (mode == RadioMode.HYPERION) "HYPERION 2099" else "СССР • НЕОН-ЭФИР"
    val subtitle = if (mode == RadioMode.HYPERION) "реактор и лазерные дуги — шаг 6" else "приёмник и волна между антеннами — шаг 5"
    val seek by rememberUpdatedState(onFreqSeek)
    val tap by rememberUpdatedState(onTap)

    Box(
        modifier = modifier
            .background(Color(0xFF080706))
            .pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }
            .pointerInput(Unit) {
                // шкала — нижняя часть сцены: ведём палец, стрелка и станция следуют за ним
                var onScale = false
                fun fx(x: Float) = FREQ_MIN + FREQ_SPAN * (x / size.width).coerceIn(0f, 1f)
                detectDragGestures(
                    onDragStart = { o ->
                        onScale = o.y > size.height * 0.55f
                        if (onScale) seek(fx(o.x))
                    },
                    onDrag = { change, _ ->
                        if (onScale) {
                            change.consume()
                            seek(fx(change.position.x))
                        }
                    },
                    onDragEnd = { onScale = false },
                    onDragCancel = { onScale = false },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val glow = 0.25f + 0.5f * beatFlash.coerceIn(0f, 1f)
            // рамка сцены
            drawRoundRect(
                color = accent.copy(alpha = 0.10f + 0.12f * beatFlash.coerceIn(0f, 1f)),
                topLeft = Offset(w * 0.08f, h * 0.20f),
                size = Size(w * 0.84f, h * 0.34f),
                cornerRadius = CornerRadius(28f, 28f),
            )
            drawRoundRect(
                color = accent.copy(alpha = glow),
                topLeft = Offset(w * 0.08f, h * 0.20f),
                size = Size(w * 0.84f, h * 0.34f),
                cornerRadius = CornerRadius(28f, 28f),
                style = Stroke(width = 2.5f),
            )
            // шкала 88..108: 41 деление, каждое пятое длиннее
            val y = h * 0.66f
            val x0 = w * 0.06f
            val x1 = w * 0.94f
            drawLine(accent.copy(alpha = 0.55f), Offset(x0, y), Offset(x1, y), strokeWidth = 2f)
            for (i in 0..40) {
                val x = x0 + (x1 - x0) * i / 40f
                val len = if (i % 5 == 0) 22f else 11f
                drawLine(accent.copy(alpha = 0.6f), Offset(x, y - len), Offset(x, y), strokeWidth = 1.5f)
            }
            // стрелка
            val frac = ((state.freqMhz - FREQ_MIN) / FREQ_SPAN).coerceIn(0f, 1f)
            val nx = x0 + (x1 - x0) * frac
            drawLine(Coral, Offset(nx, y - 46f), Offset(nx, y + 18f), strokeWidth = 4f)
            drawCircle(Coral, radius = 7f, center = Offset(nx, y - 46f))
        }
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = 230.dp, start = 40.dp, end = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(subtitle, color = Cream.copy(alpha = 0.6f), fontSize = 11.sp, textAlign = TextAlign.Center)
            Text(
                state.stationName,
                color = Color.White,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 14.dp),
            )
            Text(
                "${state.index + 1} / ${state.count} • %.1f MHz".format(java.util.Locale.US, state.freqMhz),
                color = Coral,
                fontSize = 12.sp,
            )
        }
    }
}
