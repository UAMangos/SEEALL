package com.invisible.app.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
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
 * Сцена режима: СССР и HYPERION рисуют себя сами (SovietRadioScene.kt, HyperionScene.kt).
 * ORBIT рисуется в IRadioScreen глобусом и сюда не попадает.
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
    when (mode) {
        RadioMode.SOVIET -> SovietRadioScene(state, beatFlash, onFreqSeek, onTap, modifier)
        RadioMode.HYPERION -> HyperionScene(state, beatFlash, onFreqSeek, onTap, modifier)
        RadioMode.ORBIT -> Unit
    }
}
